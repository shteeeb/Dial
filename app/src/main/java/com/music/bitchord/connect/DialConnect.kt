package com.music.bitchord.connect

import android.content.Context
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.Player
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.music.bitchord.R
import com.music.bitchord.data.sync.CloudSync
import com.music.bitchord.data.sync.DeviceIdentity
import com.music.bitchord.data.sync.SyncProvider
import com.music.bitchord.playback.ACTION_BEGIN_RADIO_QUEUE
import com.music.bitchord.playback.toSong
import com.music.bitchord.playback.ACTION_CLEAR_BOUNDED_CONTEXT
import com.music.bitchord.playback.ACTION_COMMIT_RADIO_QUEUE
import com.music.bitchord.playback.ACTION_QUEUE_DRAG
import com.music.bitchord.playback.ACTION_START_BOUNDED_CONTEXT
import com.music.bitchord.playback.BoundedContextRequests
import com.music.bitchord.playback.EXTRA_BOUNDED_CONTEXT_SONGS
import com.music.bitchord.playback.ACTION_TOGGLE_FAVORITE
import com.music.bitchord.playback.ACTION_TOGGLE_SHUFFLE
import com.music.bitchord.ui.components.DialToasts
import com.music.bitchord.ui.components.ToastGlyph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/** One trusted device as the chooser and the Settings list show it. */
data class ConnectDevice(
    val id: String,
    val name: String,
    val allowed: Boolean,
    val keyChanged: Boolean,
    /** Seen on this network now (discovery, or a live link). */
    val found: Boolean,
    val connected: Boolean,
    val playing: Boolean,
    val title: String?,
    val artist: String?,
    val attached: Boolean,
    /** The other device speaks a newer protocol than this one. */
    val outdated: Boolean,
    /** Found on the network, but its link did not open (it does not answer). */
    val unreachable: Boolean = false,
)

/** What the speaker button needs, in one value. */
data class ConnectUi(
    val enabled: Boolean = false,
    /** Trusted devices that are switched on. */
    val trusted: Int = 0,
    val found: Boolean = false,
    val connecting: Boolean = false,
    val attachedId: String? = null,
    val attachedName: String? = null,
) {
    val look: ConnectLook get() = ConnectRules.look(enabled, trusted, found, connecting, attachedId != null)
}

/**
 * Dial Connect: control the playback of another synced Dial device on the same
 * network. This object runs both roles.
 *
 * - **Host** (this device plays): while the main switch is on, a device is
 *   trusted, the playback service is alive and the network is Wi-Fi or Ethernet,
 *   a port is open, advertised on the network, and trusted controllers may
 *   connect ([ConnectHost]).
 * - **Controller** (this device shows another's playback): only while the app is
 *   on screen (+30 s). It finds trusted devices, keeps a link to each, and when
 *   attached puts a [RemoteMirrorPlayer] in the media session so the whole UI
 *   follows the host.
 *
 * A device is never host and controller at once. All state changes are on the
 * main thread.
 */
object DialConnect {

    private lateinit var app: Context
    private var inited = false
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "dial-connect-io").apply { isDaemon = true } }

    private lateinit var book: ConnectTrustBook
    private var key: ConnectKey? = null

    // Service side.
    private var bridge: ConnectServiceBridge? = null
    private var host: ConnectHost? = null
    private var adapter: HostPlayerAdapter? = null
    private var hostStarting = false
    private var wifiLock: WifiManager.WifiLock? = null

    // Controller side.
    private var discovery: ConnectDiscovery? = null
    private var discoveryJob: kotlinx.coroutines.Job? = null
    private var appVisible = false
    private var controllerOn = false
    private val clients = HashMap<String, ConnectClient>()
    private var mirror: RemoteMirrorPlayer? = null
    private val detachedAt = HashMap<String, Long>()
    private var lastEnabled = false

    /** True while this device shows another device's playback. Read by the service hooks. */
    @Volatile
    var controlling: Boolean = false
        private set

    private val _attachedId = MutableStateFlow<String?>(null)
    val attachedId: StateFlow<String?> = _attachedId.asStateFlow()

    private val _devices = MutableStateFlow<List<ConnectDevice>>(emptyList())
    val devices: StateFlow<List<ConnectDevice>> = _devices.asStateFlow()

    private val _ui = MutableStateFlow(ConnectUi())
    val ui: StateFlow<ConnectUi> = _ui.asStateFlow()

    /** The chooser is asked for (by the speaker button); [ConnectDialogHost] shows it. */
    private val _chooser = MutableStateFlow(false)
    val chooser: StateFlow<Boolean> = _chooser.asStateFlow()

    fun showChooser() { _chooser.value = true }
    fun hideChooser() { _chooser.value = false }

    @Synchronized
    fun init(context: Context) {
        if (inited) return
        inited = true
        app = context.applicationContext
        ConnectSettings.init(app)
        DeviceIdentity.init(app)
        book = ConnectTrust.get(app)
        main.post { start() }
    }

    private fun start() {
        scope.launch {
            ConnectSettings.enabled.collect { on ->
                if (on && !lastEnabled) askForSync()
                lastEnabled = on
                evaluate()
            }
        }
        scope.launch { book.entries.collect { evaluate() } }
        scope.launch { ConnectSettings.showOthers.collect { publish() } }
        runCatching {
            ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    appVisible = true
                    main.removeCallbacks(leave)
                    evaluate()
                }

                override fun onStop(owner: LifecycleOwner) {
                    appVisible = false
                    main.postDelayed(leave, LEAVE_MS)
                }
            })
        }
        runCatching {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { main.post { onNetworkChanged() } }
                override fun onLost(network: Network) { main.post { onNetworkChanged() } }
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { main.post { onNetworkChanged() } }
            })
        }
        main.postDelayed(retry, RETRY_MS)
    }

    private val leave = Runnable {
        if (!appVisible) controllerOff()
    }

    private val retry = object : Runnable {
        override fun run() {
            if (controllerOn) connectKnown()
            main.postDelayed(this, RETRY_MS)
        }
    }

    /** The main switch went on: have the manifest show this device's key soon. */
    private fun askForSync() {
        val provider = CloudSync.provider.value
        if ((provider == SyncProvider.GOOGLE_DRIVE || provider == SyncProvider.WEBDAV) && CloudSync.firstSyncDone) {
            runCatching { CloudSync.start() }
        }
    }

    // ── Service side ────────────────────────────────────────────────────────

    /** The playback service built its session. */
    fun onServiceCreated(b: ConnectServiceBridge) {
        main.post {
            bridge = b
            adapter = HostPlayerAdapter({ bridge }, app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
            evaluate()
        }
    }

    fun onServiceDestroyed() {
        main.post {
            detach(byUser = false)
            stopHost("closing")
            bridge = null
            adapter = null
        }
    }

    /** The service put a new local session player in its session (a handoff or an output rebuild). */
    fun onLocalSessionPlayer(p: Player) {
        main.post { adapter?.rebind() }
    }

    private fun networkOk(): Boolean = runCatching {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }.getOrDefault(false)

    // The host stays up through a short network change (a Wi-Fi blip drops no controller); it only answers local addresses anyway.
    private fun wantsHost(): Boolean =
        ConnectSettings.enabled.value && book.activeCount() > 0 && bridge != null

    private fun startHost() {
        if (host != null || hostStarting) return
        hostStarting = true
        io.execute {
            val k = ConnectIdentity.get(app)
            main.post {
                hostStarting = false
                val a = adapter
                if (k == null || a == null || !wantsHost() || host != null) return@post
                key = k
                val h = ConnectHost(
                    myId = DeviceIdentity.id.value,
                    myKey = k,
                    keyOf = { id -> book.keyOf(id) },
                    player = a,
                    welcome = {
                        WireWelcome(
                            name = DeviceIdentity.name.value,
                            appVersion = CloudSync.appVersion,
                            caps = listOf("transport", "queue", "volume", "play"),
                        )
                    },
                    busy = { controlling },
                    log = ConnectLog::add,
                    onControllers = { n -> main.post { wifiLock(n > 0) } },
                )
                host = h
                io.execute {
                    val port = runCatching { h.start() }.getOrDefault(0)
                    main.post { if (port > 0) discovery().register(port) }
                }
            }
        }
    }

    private fun stopHost(reason: String) {
        val h = host ?: return
        host = null
        io.execute { h.stop(reason) }
        discovery?.unregister()
        wifiLock(false)
    }

    private fun discovery(): ConnectDiscovery = discovery ?: ConnectDiscovery(app).also { discovery = it }

    @Suppress("DEPRECATION")
    private fun wifiLock(held: Boolean) {
        runCatching {
            if (wifiLock == null) {
                wifiLock = (app.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Dial:connect").apply { setReferenceCounted(false) }
            }
            val lock = wifiLock!!
            if (held && !lock.isHeld) lock.acquire() else if (!held && lock.isHeld) lock.release()
        }
    }

    private fun onNetworkChanged() {
        host?.let { h -> if (h.isRunning) discovery().register(h.port) }
        evaluate()
    }

    // ── Both roles ──────────────────────────────────────────────────────────

    private fun evaluate() {
        if (!inited) return
        if (wantsHost()) startHost() else stopHost(if (ConnectSettings.enabled.value) "closing" else "off")
        val wantController = ConnectSettings.enabled.value && book.activeCount() > 0 && appVisible && networkOk()
        if (wantController) controllerStart() else if (controllerOn && (!ConnectSettings.enabled.value || book.activeCount() == 0)) controllerOff()
        // A device that was switched off, or whose key changed, loses its link now.
        val allowed = book.trusted().mapTo(HashSet()) { it.id }
        clients.keys.filter { it !in allowed }.forEach { id ->
            if (_attachedId.value == id) detach(byUser = false)
            clients.remove(id)?.close()
            host?.drop(id)
        }
        host?.let { h -> book.entries.value.filter { !it.isTrusted }.forEach { h.drop(it.id) } }
        publish()
    }

    // ── Controller side ─────────────────────────────────────────────────────

    private fun controllerStart() {
        if (controllerOn) return
        controllerOn = true
        val d = discovery()
        d.start()
        discoveryJob = scope.launch { d.found.collect { connectKnown() } }
        connectKnown()
    }

    private fun controllerOff() {
        if (!controllerOn) {
            publish()
            return
        }
        controllerOn = false
        detach(byUser = false)
        discoveryJob?.cancel()
        discoveryJob = null
        discovery?.stop()
        clients.values.forEach { it.close() }
        clients.clear()
        linkFailures.clear()
        publish()
    }

    /** Opens a link to each trusted device that has none: at the address mDNS gave, else the last one that worked. */
    private fun connectKnown() {
        if (!controllerOn) return
        val myKey = key ?: run {
            io.execute {
                val k = ConnectIdentity.get(app)
                main.post { if (k != null) { key = k; connectKnown() } }
            }
            return
        }
        val found = discovery?.found?.value.orEmpty()
        book.trusted().forEach { device ->
            val existing = clients[device.id]
            if (existing != null && existing.status.value !is ClientStatus.Closed) return@forEach
            val short = DeviceIdentity.shortId(device.id)
            val target = found[short]?.let { it.host to it.port }
                ?: device.lastHost?.takeIf { device.lastPort > 0 }?.let { it to device.lastPort }
                ?: return@forEach
            clients.remove(device.id)?.close()
            val c = ConnectClient(
                peerId = device.id,
                host = target.first,
                port = target.second,
                myId = DeviceIdentity.id.value,
                myKey = myKey,
                keyOf = { id -> book.keyOf(id) },
                now = SystemClock::elapsedRealtime,
                log = ConnectLog::add,
            )
            c.listeners.add { main.post { onClientChanged(device.id, c) } }
            clients[device.id] = c
            c.start()
        }
        publish()
    }

    private fun onClientChanged(id: String, c: ConnectClient) {
        if (clients[id] !== c) return
        val status = c.status.value
        if (status == ClientStatus.Ready) linkFailures.remove(id)
        if (status == ClientStatus.Ready && c.snapshot.value.welcome != null) {
            // Remember where it answered, to try first next time.
            val address = discovery?.found?.value?.get(DeviceIdentity.shortId(id))
            if (address != null) book.rememberAddress(id, address.host, address.port)
        }
        if (status is ClientStatus.Closed) {
            ConnectLog.add("client closed ${id.take(8)}: ${status.reason}")
            if (c.snapshot.value.welcome == null) linkFailures[id] = (linkFailures[id] ?: 0) + 1
            clients.remove(id)
            if (_attachedId.value == id) {
                val name = book.entry(id)?.name.orEmpty()
                detach(byUser = false)
                toast(app.getString(R.string.connect_toast_lost, name), ToastGlyph.WIFI_OFF)
            }
        }
        publish()
    }

    // ── Attach and detach ───────────────────────────────────────────────────

    /**
     * Controls the device [id] (it must have a ready link). Returns false with a toast when it cannot.
     * When the user chose the device ([manual]) and this device is playing, its queue moves to the
     * device first and keeps playing there ([ConnectRules.attachPlan]); otherwise the device's own queue shows.
     */
    fun attach(id: String, manual: Boolean = true): Boolean {
        val b = bridge ?: return false
        val c = clients[id]
        val name = book.entry(id)?.name.orEmpty()
        if (c == null || c.status.value != ClientStatus.Ready) {
            val unreachable = _devices.value.firstOrNull { it.id == id }?.let { it.found && it.unreachable } == true
            toast(app.getString(if (unreachable) R.string.connect_toast_unreachable else R.string.connect_toast_not_found, name), ToastGlyph.WIFI_OFF)
            return false
        }
        if (b.inParty()) {
            toast(app.getString(R.string.connect_toast_leave_party), ToastGlyph.LOCK)
            return false
        }
        if (b.isCasting()) {
            toast(app.getString(R.string.connect_toast_stop_casting), ToastGlyph.INFO)
            return false
        }
        if (_attachedId.value == id) return true
        if (movingTo != null) return true
        if (controlling) detach(byUser = false)
        val local = b.localPlayer()
        if (manual && local != null) {
            val songs = (0 until local.mediaItemCount).map { local.getMediaItemAt(it).toSong() }
            val plan = ConnectRules.attachPlan(
                manual = true,
                localPlaying = local.playWhenReady && songs.isNotEmpty(),
                casting = false,
                inParty = false,
                playable = songs.map { WireSong.from(it) != null },
                current = local.currentMediaItemIndex,
            )
            when (plan.kind) {
                ConnectRules.AttachKind.MOVE -> {
                    moveAndAttach(id, c, b, local, songs, plan, name)
                    return true
                }
                ConnectRules.AttachKind.DEVICE_ONLY -> toast(app.getString(R.string.connect_toast_stays_here), ToastGlyph.INFO)
                ConnectRules.AttachKind.MIRROR -> Unit
            }
        }
        attachMirror(id, c, b, name)
        return true
    }

    /** Sends this device's queue to the host, waits for its answer, then controls it; this device keeps playing until then. */
    private fun moveAndAttach(
        id: String,
        c: ConnectClient,
        b: ConnectServiceBridge,
        local: Player,
        songs: List<com.music.bitchord.data.model.Song>,
        plan: ConnectRules.AttachPlan,
        name: String,
    ) {
        val wire = plan.keep.mapNotNull { WireSong.from(songs[it]) }
        val command = WireCommand(
            name = ConnectCommands.PLAY_SONGS,
            songs = wire,
            startIndex = plan.startIndex,
            positionMs = (local.currentPosition + ConnectRules.LINK_DELAY_MS).coerceAtLeast(0L),
            mode = local.repeatMode,
        )
        movingTo = id
        ConnectLog.add("move queue: ${wire.size} of ${songs.size} songs")
        c.send(command, 3_000).whenComplete { result, _ ->
            main.post {
                movingTo = null
                val live = clients[id] === c && c.status.value == ClientStatus.Ready && !controlling && bridge === b
                if (result?.ok == true && live) {
                    attachMirror(id, c, b, name)
                } else if (!live || result?.reason == "closed" || result?.reason == "timeout") {
                    // The host did not take it: this device plays on.
                    toast(app.getString(R.string.connect_toast_lost, name), ToastGlyph.WIFI_OFF)
                } else {
                    onRefused(result?.reason, name)
                }
            }
        }
    }

    private fun attachMirror(id: String, c: ConnectClient, b: ConnectServiceBridge, name: String) {
        // This device plays nothing while it controls another.
        b.pauseLocal()
        val m = RemoteMirrorPlayer(
            looper = Looper.getMainLooper(),
            client = c,
            now = SystemClock::elapsedRealtime,
            onRefused = { reason -> onRefused(reason, name) },
            onDeviceOnly = { toast(app.getString(R.string.connect_toast_device_only, name), ToastGlyph.INFO) },
        )
        mirror = m
        controlling = true
        _attachedId.value = id
        b.setSessionPlayer(m)
        publish()
    }

    /** Back to this device's own playback. [byUser] remembers that the user chose it, so auto-attach leaves it for a while. */
    fun detach(byUser: Boolean = true) {
        val id = _attachedId.value
        if (!controlling && id == null) return
        controlling = false
        _attachedId.value = null
        bridge?.setSessionPlayer(null)
        mirror?.detachClient()
        mirror = null
        if (byUser && id != null) detachedAt[id] = SystemClock.elapsedRealtime()
        publish()
    }

    private var movingFrom: String? = null

    /**
     * The user takes the music back to this device. The host's song, position, queue, repeat and
     * play or pause state come to this device: the host pauses first, then this device starts at the
     * position the host stopped at. A song that cannot play here ends the move (the local queue stays,
     * paused) with a short toast. When the link is lost no host answers, so [detach] is used as before.
     */
    fun detachToThisDevice() {
        val id = _attachedId.value ?: return
        if (movingFrom == id) return
        val c = clients[id]
        val snap = c?.snapshot?.value
        val st = snap?.state
        val queue = snap?.queue
        val name = book.entry(id)?.name.orEmpty()
        if (c == null || c.status.value != ClientStatus.Ready || st == null || queue == null || queue.songs.isEmpty() || bridge == null) {
            detach(byUser = true)
            return
        }
        var current = st.index - queue.offset
        if (current !in queue.songs.indices || (st.entryId != null && queue.songs[current].queueEntryId != st.entryId)) {
            val byEntry = st.entryId?.let { e -> queue.songs.indexOfFirst { it.queueEntryId == e } } ?: -1
            current = if (byEntry >= 0) byEntry else current
        }
        val hostPlaying = st.playing || st.playWhenReady
        val estimate = ConnectRules.positionAt(st.positionMs, snap.stateAt, SystemClock.elapsedRealtime(), st.speed, st.playing, st.durationMs)
        val plan = ConnectRules.takeOver(queue.songs.map { !WireSong.isDeviceOnly(it.toSong()) }, current, estimate, hostPlaying)
        if (plan == null) {
            toast(app.getString(R.string.connect_toast_cannot_move, name), ToastGlyph.INFO)
            detach(byUser = true)
            return
        }
        val songs = plan.keep.map { queue.songs[it].toSong() }
        val repeat = st.repeat
        fun finish(position: Long, play: Boolean) {
            movingFrom = null
            if (_attachedId.value != id) return
            detach(byUser = true)
            val b = bridge ?: return
            b.playSongs(songs, plan.startIndex, position, play)
            b.localPlayer()?.repeatMode = repeat
            ConnectLog.add("took over ${songs.size} songs, play=$play")
        }
        if (!plan.play) {
            finish(plan.positionMs, false)
            return
        }
        movingFrom = id
        c.send(WireCommand(name = ConnectCommands.PAUSE), 1_500).whenComplete { result, _ ->
            main.post {
                if (result?.ok == true) {
                    finish(result.positionMs ?: plan.positionMs, true)
                } else {
                    // The host did not answer: it may still play. Do not start a second sound here.
                    movingFrom = null
                    if (_attachedId.value == id) detach(byUser = true)
                    toast(app.getString(R.string.connect_toast_lost, name), ToastGlyph.WIFI_OFF)
                }
            }
        }
    }

    private fun onRefused(reason: String?, name: String) {
        when (reason) {
            "locked" -> toast(app.getString(R.string.listen_together_host_only_notice), ToastGlyph.LOCK)
            "unavailable", "closed" -> Unit
            else -> Unit
        }
    }

    /** A tap on the speaker button (plan 6.1). */
    fun onButtonTap(): ConnectTap {
        val u = _ui.value
        val tap = ConnectRules.tap(u.trusted, u.found, u.connecting, u.attachedId != null)
        val only = book.trusted().singleOrNull()
        when (tap) {
            ConnectTap.TOAST_NOT_FOUND -> toast(app.getString(R.string.connect_toast_not_found, only?.name.orEmpty()), ToastGlyph.WIFI_OFF)
            ConnectTap.ATTACH -> only?.let { attach(it.id) }
            ConnectTap.DETACH -> detachToThisDevice()
            ConnectTap.OPEN_CHOOSER -> showChooser()
            ConnectTap.NOTHING -> Unit
        }
        return tap
    }

    // ── What the UI reads ───────────────────────────────────────────────────

    private val lastSeen = HashMap<String, Long>()

    /** Links that failed to open since the last good one, by device id. */
    private val linkFailures = HashMap<String, Int>()
    private var movingTo: String? = null
    private val republish = Runnable { publish() }

    /** [raw] found now, held for a few seconds after the last sighting so the icon does not flicker. */
    private fun seen(id: String, raw: Boolean): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (raw) {
            lastSeen[id] = now
            return true
        }
        val held = ConnectRules.heldFound(lastSeen[id], now)
        if (held) {
            main.removeCallbacks(republish)
            main.postDelayed(republish, ConnectRules.FOUND_HOLD_MS + 100)
        }
        return held
    }

    private fun publish() {
        if (!inited) return
        val trusted = book.entries.value
        val found = discovery?.found?.value.orEmpty()
        val list = trusted.map { t ->
            val c = clients[t.id]
            val snap = c?.snapshot?.value
            val ready = c?.status?.value == ClientStatus.Ready && snap?.welcome != null
            val state = snap?.state
            val song = snap?.queue?.songs?.let { songs ->
                state?.let { s -> songs.getOrNull(s.index - (snap.queue?.offset ?: 0)) }
            }
            ConnectDevice(
                id = t.id,
                name = t.name,
                allowed = t.allowed,
                keyChanged = t.keyChanged,
                found = seen(t.id, ready || found.containsKey(DeviceIdentity.shortId(t.id))),
                connected = ready,
                playing = ready && state?.playing == true,
                title = song?.title,
                artist = song?.artist,
                attached = _attachedId.value == t.id,
                outdated = (snap?.welcome?.proto ?: 0) > ConnectMessages.PROTO,
                unreachable = !ready && (linkFailures[t.id] ?: 0) > 0 && c?.status?.value !is ClientStatus.Ready,
            )
        }
        _devices.value = list
        val active = list.filter { it.allowed && !it.keyChanged }
        val attached = _attachedId.value
        _ui.value = ConnectUi(
            enabled = ConnectSettings.enabled.value,
            trusted = active.size,
            found = active.any { it.found },
            connecting = active.any { it.found && !it.connected && !it.unreachable } && attached == null,
            attachedId = attached,
            attachedName = attached?.let { id -> list.firstOrNull { it.id == id }?.name },
        )
        autoAttach(active)
    }

    private fun autoAttach(active: List<ConnectDevice>) {
        val b = bridge ?: return
        if (_attachedId.value != null) return
        val now = SystemClock.elapsedRealtime()
        val id = ConnectRules.autoAttach(
            showOthers = ConnectSettings.showOthers.value,
            onScreen = appVisible && controllerOn,
            localPlayWhenReady = b.localPlayer()?.playWhenReady == true,
            casting = b.isCasting(),
            inParty = b.inParty(),
            hosts = active.map { ConnectRules.HostView(it.id, it.connected, it.playing) },
            recentlyDetached = { id -> detachedAt[id]?.let { now - it < NO_AUTO_MS } == true },
        ) ?: return
        attach(id, manual = false)
    }

    // ── Service hooks ───────────────────────────────────────────────────────

    /**
     * A custom command that reached the session while attached. Returns the answer, or
     * null to let the service handle it as usual (it then works on the mirror's item).
     */
    fun onCustomCommand(command: SessionCommand, args: Bundle): ListenableFuture<SessionResult>? {
        val ok = Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        val name = book.entry(_attachedId.value ?: "")?.name.orEmpty()
        ConnectLog.add("custom ${command.customAction.substringAfterLast('.')}")
        return when (command.customAction) {
            ACTION_TOGGLE_FAVORITE -> null
            ACTION_TOGGLE_SHUFFLE -> {
                clients[_attachedId.value]?.send(WireCommand(name = ConnectCommands.SHUFFLE_TOGGLE))
                ok
            }
            // A tap on a song in a list: the host plays that list from that song.
            ACTION_START_BOUNDED_CONTEXT -> {
                val token = args.getString(EXTRA_BOUNDED_CONTEXT_SONGS)
                val request = token?.let { BoundedContextRequests.take(it) }
                ConnectLog.add("start list: request=${request != null} songs=${request?.songs?.size} index=${request?.startIndex} mirror=${mirror != null}")
                if (request != null) mirror?.playSongs(request.songs, request.startIndex, 0L)
                ok
            }
            // Radio sets its songs afterwards through the player, which the host plays.
            ACTION_CLEAR_BOUNDED_CONTEXT, ACTION_QUEUE_DRAG, ACTION_COMMIT_RADIO_QUEUE, ACTION_BEGIN_RADIO_QUEUE -> ok
            else -> {
                toast(app.getString(R.string.connect_toast_unavailable, name), ToastGlyph.INFO)
                ok
            }
        }
    }

    private fun toast(text: String, glyph: ToastGlyph) {
        if (!DialToasts.show(text, glyph)) {
            runCatching { android.widget.Toast.makeText(app, text, android.widget.Toast.LENGTH_SHORT).show() }
        }
    }

    /** Debug: the state of both roles, for a log line. Never keys or song data. */
    fun summary(): String =
        "enabled=${ConnectSettings.enabled.value} trusted=${book.activeCount()} host=${host?.isRunning == true} " +
            "controllers=${host?.controllerCount ?: 0} controller=$controllerOn clients=${clients.size} attached=${_attachedId.value?.take(8)} " +
            "mdns=${discovery?.found?.value?.size ?: -1} lock=${wifiLock?.isHeld == true} " +
            "status=" + clients.entries.joinToString(",") { "${it.key.take(8)}:${it.value.status.value}" }

    private const val LEAVE_MS = 30_000L
    private const val RETRY_MS = 10_000L
    private const val NO_AUTO_MS = 10 * 60_000L
}
