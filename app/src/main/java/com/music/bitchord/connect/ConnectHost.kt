package com.music.bitchord.connect

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Tells the host that something changed, so it can send the new state or queue. */
interface HostSink {
    fun stateChanged()
    fun queueChanged()
}

/**
 * The player a host serves. [HostPlayerAdapter] in the app, a fake in the tests.
 * [currentState] and [currentQueue] must be safe to call from any thread.
 */
interface HostPlayer {
    fun attach(sink: HostSink)
    fun detach()
    fun currentState(): WireState
    fun currentQueue(): WireQueue

    /** Does [command] on the host's player, then calls [reply] one time (any thread). */
    fun execute(command: WireCommand, reply: (WireResult) -> Unit)
}

/**
 * The listening side of Dial Connect. Pure JVM: sockets, the handshake of
 * [ConnectLink], and the messages of [ConnectMessages]. What it serves comes
 * from a [HostPlayer].
 *
 * Limits (plan 3.4): only local addresses, handshake in 5 s, frames up to
 * 1 MiB, 4 controllers, 8 sockets in the handshake, 5 failed handshakes from
 * one address in 1 min puts that address out for 5 min.
 */
class ConnectHost(
    private val myId: String,
    private val myKey: ConnectKey,
    private val keyOf: (String) -> ByteArray?,
    private val player: HostPlayer,
    private val welcome: () -> WireWelcome,
    private val addressOk: (InetAddress) -> Boolean = ConnectRules::isLocalAddress,
    /** True while this device is itself a controller: it answers every controller with `bye busy`. */
    private val busy: () -> Boolean = { false },
    private val handshakeMs: Long = ConnectLink.HANDSHAKE_MS,
    private val maxControllers: Int = 4,
    private val maxHandshakes: Int = 8,
    private val now: () -> Long = System::currentTimeMillis,
    private val onControllers: (Int) -> Unit = {},
    /** Event names and short ids only. */
    private val log: (String) -> Unit = {},
) : HostSink {

    private class Session(val socket: Socket, val link: ConnectLink) {
        val outbox = LinkedBlockingQueue<Pair<String, ByteArray>>(OUTBOX_LIMIT)
        @Volatile var lastState = 0L
        @Volatile var closed = false
    }

    private val running = AtomicBoolean(false)
    private var server: ServerSocket? = null
    private val sessions = CopyOnWriteArrayList<Session>()
    private val handshakes = AtomicInteger(0)
    private val failures = ConcurrentHashMap<String, MutableList<Long>>()
    private val bannedUntil = ConcurrentHashMap<String, Long>()
    private var pool = Executors.newCachedThreadPool(::daemon)
    private var timer: ScheduledExecutorService? = null
    private var pendingState: ScheduledFuture<*>? = null
    private var pendingQueue: ScheduledFuture<*>? = null

    val port: Int get() = server?.localPort ?: 0
    val isRunning: Boolean get() = running.get()
    val controllerCount: Int get() = sessions.size

    /** Opens the port (the preferred one first, then any free one) and returns it. */
    @Synchronized
    fun start(preferredPort: Int = DEFAULT_PORT): Int {
        if (running.get()) return port
        val socket = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(preferredPort)) } }
            .getOrElse { ServerSocket(0) }
        server = socket
        running.set(true)
        pool = Executors.newCachedThreadPool(::daemon)
        timer = Executors.newSingleThreadScheduledExecutor(::daemon).also {
            it.scheduleWithFixedDelay(::heartbeat, 1, 1, TimeUnit.SECONDS)
        }
        player.attach(this)
        pool.execute { acceptLoop(socket) }
        log("host started")
        return socket.localPort
    }

    /** Closes every link with `bye` [reason], then the port. */
    @Synchronized
    fun stop(reason: String = "off") {
        if (!running.getAndSet(false)) return
        runCatching { server?.close() }
        server = null
        player.detach()
        val bye = ConnectMessages.encode(WireBye(reason))
        sessions.forEach { s ->
            runCatching { s.link.send(ConnectMessages.BYE, bye) }
            closeSession(s)
        }
        timer?.shutdownNow()
        timer = null
        pool.shutdownNow()
        log("host stopped")
    }

    /** Closes the links of [id] (the user switched that device off). */
    fun drop(id: String, reason: String = "off") {
        sessions.filter { it.link.peerId == id }.forEach { s ->
            runCatching { s.link.send(ConnectMessages.BYE, ConnectMessages.encode(WireBye(reason))) }
            closeSession(s)
        }
    }

    // ── Changes from the player ─────────────────────────────────────────────

    override fun stateChanged() {
        val t = timer ?: return
        if (pendingState?.isDone == false) return
        pendingState = runCatching { t.schedule({ broadcastState() }, STATE_COLLECT_MS, TimeUnit.MILLISECONDS) }.getOrNull()
    }

    override fun queueChanged() {
        val t = timer ?: return
        if (pendingQueue?.isDone == false) return
        pendingQueue = runCatching { t.schedule({ broadcastQueue() }, QUEUE_COLLECT_MS, TimeUnit.MILLISECONDS) }.getOrNull()
    }

    // With no controller connected nothing is encoded. A controller that connects later
    // gets the state and the queue as they are then (see serve).
    private fun broadcastState() {
        if (sessions.isEmpty()) return
        val body = ConnectMessages.encode(player.currentState())
        val at = now()
        sessions.forEach { it.lastState = at; enqueue(it, ConnectMessages.STATE, body) }
    }

    private fun broadcastQueue() {
        if (sessions.isEmpty()) return
        val body = ConnectMessages.encode(player.currentQueue())
        sessions.forEach { enqueue(it, ConnectMessages.QUEUE, body) }
    }

    private fun heartbeat() {
        if (sessions.isEmpty()) return
        val state = player.currentState()
        val every = if (state.playing) PLAYING_BEAT_MS else PAUSED_BEAT_MS
        val at = now()
        sessions.forEach { s ->
            if (at - s.lastState >= every) {
                s.lastState = at
                enqueue(s, ConnectMessages.STATE, ConnectMessages.encode(state))
            }
        }
    }

    // ── Accepting ───────────────────────────────────────────────────────────

    private fun acceptLoop(server: ServerSocket) {
        while (running.get() && !server.isClosed) {
            val socket = try {
                server.accept()
            } catch (e: IOException) {
                break
            }
            val address = socket.inetAddress
            val key = address.hostAddress.orEmpty()
            val why = when {
                !addressOk(address) -> "address"
                isBanned(key) -> "banned"
                sessions.size >= maxControllers -> "full"
                handshakes.get() >= maxHandshakes -> "busy"
                else -> null
            }
            if (why != null) {
                log("accept refused: $why")
                runCatching { socket.close() }
                continue
            }
            handshakes.incrementAndGet()
            runCatching { pool.execute { serve(socket, key) } }.onFailure {
                handshakes.decrementAndGet()
                runCatching { socket.close() }
            }
        }
    }

    private fun serve(socket: Socket, address: String) {
        var session: Session? = null
        try {
            socket.tcpNoDelay = true
            val link = try {
                ConnectLink.open(socket, initiator = false, myId = myId, myKey = myKey, keyOf = keyOf, timeoutMs = handshakeMs)
            } catch (e: IOException) {
                noteFailure(address)
                log("handshake refused: ${e.javaClass.simpleName} ${e.message?.take(60)}")
                return
            } finally {
                handshakes.decrementAndGet()
            }
            if (sessions.size >= maxControllers) return
            val s = Session(socket, link)
            session = s
            if (busy()) {
                runCatching { link.send(ConnectMessages.BYE, ConnectMessages.encode(WireBye("busy"))) }
                return
            }
            sessions.add(s)
            onControllers(sessions.size)
            log("controller connected ${link.peerId.take(8)}")
            pool.execute { writeLoop(s) }
            // Idle time out: a controller pings every few seconds.
            socket.soTimeout = IDLE_MS
            enqueue(s, ConnectMessages.WELCOME, ConnectMessages.encode(welcome()))
            s.lastState = now()
            enqueue(s, ConnectMessages.STATE, ConnectMessages.encode(player.currentState()))
            enqueue(s, ConnectMessages.QUEUE, ConnectMessages.encode(player.currentQueue()))
            readLoop(s)
        } catch (e: Exception) {
            // A closed or broken link ends here; nothing is logged beyond the event name.
        } finally {
            session?.let(::closeSession) ?: runCatching { socket.close() }
        }
    }

    private fun readLoop(s: Session) {
        while (!s.closed && running.get()) {
            val (type, body) = s.link.receive()
            when (type) {
                ConnectMessages.CMD -> {
                    val command = runCatching { ConnectMessages.command(body) }.onFailure {
                        log("cmd undecodable: ${it.javaClass.simpleName} ${body.size} bytes")
                    }.getOrNull() ?: continue
                    log("cmd received ${command.name} (${body.size} bytes)")
                    player.execute(command) { result ->
                        log("cmd ${command.name} ${if (result.ok) "ok" else result.reason}")
                        enqueue(s, ConnectMessages.RESULT, ConnectMessages.encode(result))
                        if (!result.ok && result.reason == "stale") {
                            enqueue(s, ConnectMessages.QUEUE, ConnectMessages.encode(player.currentQueue()))
                            enqueue(s, ConnectMessages.STATE, ConnectMessages.encode(player.currentState()))
                        }
                    }
                }
                ConnectMessages.PING -> enqueue(s, ConnectMessages.STATE, ConnectMessages.encode(player.currentState()))
                else -> Unit // Unknown types are ignored, so a later version can add some.
            }
        }
    }

    private fun writeLoop(s: Session) {
        try {
            while (!s.closed) {
                val (type, body) = s.outbox.poll(500, TimeUnit.MILLISECONDS) ?: continue
                s.link.send(type, body)
            }
        } catch (e: Exception) {
            closeSession(s)
        }
    }

    private fun enqueue(s: Session, type: String, body: ByteArray) {
        if (s.closed) return
        if (!s.outbox.offer(type to body)) closeSession(s) // A peer that does not read is dropped.
    }

    private fun closeSession(s: Session) {
        if (s.closed) return
        s.closed = true
        runCatching { s.socket.close() }
        if (sessions.remove(s)) {
            onControllers(sessions.size)
            log("controller left ${s.link.peerId.take(8)}")
        }
    }

    private fun noteFailure(address: String) {
        val at = now()
        val list = failures.getOrPut(address) { CopyOnWriteArrayList() }
        synchronized(list) {
            list.removeAll { at - it > FAIL_WINDOW_MS }
            list.add(at)
            if (list.size >= FAIL_LIMIT) {
                bannedUntil[address] = at + BAN_MS
                list.clear()
            }
        }
    }

    private fun isBanned(address: String): Boolean {
        val until = bannedUntil[address] ?: return false
        if (now() >= until) {
            bannedUntil.remove(address)
            return false
        }
        return true
    }

    private fun daemon(r: Runnable): Thread = Thread(r, "dial-connect-host").apply { isDaemon = true }

    companion object {
        const val DEFAULT_PORT = 47836
        private const val OUTBOX_LIMIT = 256
        private const val STATE_COLLECT_MS = 50L
        private const val QUEUE_COLLECT_MS = 250L
        private const val PLAYING_BEAT_MS = 5_000L
        private const val PAUSED_BEAT_MS = 10_000L
        private const val IDLE_MS = 25_000
        private const val FAIL_WINDOW_MS = 60_000L
        private const val FAIL_LIMIT = 5
        private const val BAN_MS = 5 * 60_000L
    }
}
