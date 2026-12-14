package com.music.bitchord.connect

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.music.bitchord.data.sources.TrackMatcher
import com.music.bitchord.playback.queueEntryId
import com.music.bitchord.playback.toMediaItem
import com.music.bitchord.playback.toSong

/**
 * A media3 player whose state is another device's playback. The controller puts
 * it in its media session while attached, so the whole UI (mini player, full
 * player, notification, headset keys) shows and controls the host with no
 * change at the call sites. It plays no audio.
 *
 * The state comes from one [ConnectClient]. A command goes out as a wire
 * command and its future ends when the host answers (or after 2 s); until then
 * media3 shows a placeholder state, so a tap on Pause shows at once. After a
 * good answer the new value is held until the host's next state frame arrives,
 * so the button does not flip back for a moment.
 */
class RemoteMirrorPlayer(
    looper: Looper,
    private val client: ConnectClient,
    private val now: () -> Long,
    /** The host refused a command: "locked", "unavailable", ... Called on the main thread. */
    private val onRefused: (String?) -> Unit = {},
    /** A song that exists only on this device was tapped while attached (stage 6). */
    private val onDeviceOnly: () -> Unit = {},
) : SimpleBasePlayer(looper) {

    private val handler = Handler(looper)
    @Volatile private var released = false
    private val onChange: () -> Unit = { handler.post { if (!released) invalidateState() } }

    // What the last good command said, held until a newer state frame arrives.
    private var holdRev = -1L
    private var holdPlay: Boolean? = null
    private var holdPositionMs: Long? = null
    private var holdPositionAt = 0L
    private var holdRepeat: Int? = null

    // The MediaItems of the queue window are made once for each queue message.
    private var cachedQueue: WireQueue? = null
    private var cachedSongs: List<Pair<WireSong, MediaItem>> = emptyList()

    // The playlist made from them, made again only when what it shows changes; see [playlist].
    private val playlistCache = MirrorPlaylistCache<MediaItemData>()

    init {
        client.listeners.add(onChange)
    }

    fun detachClient() {
        released = true
        client.listeners.remove(onChange)
    }

    private fun items(queue: WireQueue?): List<Pair<WireSong, MediaItem>> {
        if (queue == null) return emptyList()
        if (queue === cachedQueue) return cachedSongs
        cachedQueue = queue
        cachedSongs = queue.songs.map { it to it.toSong().toMediaItem() }
        return cachedSongs
    }

    override fun getState(): State {
        val snap = client.snapshot.value
        val st = snap.state
        val queue = snap.queue
        val builder = State.Builder()
        val songs = items(queue)
        val offset = queue?.offset ?: 0
        if (st == null || songs.isEmpty()) {
            return builder
                .setAvailableCommands(Player.Commands.Builder().add(Player.COMMAND_GET_TIMELINE).build())
                .setPlaybackState(Player.STATE_IDLE)
                .setDeviceInfo(DEVICE)
                .build()
        }
        val held = holdRev == st.rev
        var current = st.index - offset
        if (current !in songs.indices || (st.entryId != null && songs[current].first.queueEntryId != st.entryId)) {
            val byEntry = st.entryId?.let { id -> songs.indexOfFirst { it.first.queueEntryId == id } } ?: -1
            current = if (byEntry >= 0) byEntry else current.coerceIn(0, songs.lastIndex)
        }
        val playlist = playlist(songs, current, st.durationMs)
        val playWhenReady = if (held) holdPlay ?: st.playWhenReady else st.playWhenReady
        val playbackState = when {
            st.ended -> Player.STATE_ENDED
            st.buffering -> Player.STATE_BUFFERING
            else -> Player.STATE_READY
        }
        val playing = if (held && holdPlay != null) holdPlay == true else st.playing
        val repeat = if (held) holdRepeat ?: st.repeat else st.repeat
        val received = snap.stateAt
        val position = if (held && holdPositionMs != null) {
            PositionSupplier {
                ConnectRules.positionAt(holdPositionMs!!, holdPositionAt, now(), st.speed, playing, st.durationMs)
            }
        } else {
            PositionSupplier {
                ConnectRules.positionAt(st.positionMs, received, now(), st.speed, playing, st.durationMs)
            }
        }
        val commands = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_PREPARE,
            Player.COMMAND_STOP,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK,
            Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_SET_REPEAT_MODE,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
            Player.COMMAND_GET_TIMELINE,
            Player.COMMAND_GET_METADATA,
            Player.COMMAND_GET_DEVICE_VOLUME,
            Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
            Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
            Player.COMMAND_SET_MEDIA_ITEM,
            Player.COMMAND_CHANGE_MEDIA_ITEMS,
        ).also {
            if (st.canNext) it.addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        }.build()
        return builder
            .setAvailableCommands(commands)
            .setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(playbackState)
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(current)
            .setContentPositionMs(position)
            .setPlaybackParameters(PlaybackParameters(st.speed))
            .setRepeatMode(repeat)
            .setShuffleModeEnabled(st.shuffle)
            .setIsLoading(false)
            .setDeviceInfo(DEVICE)
            .setDeviceVolume(if (st.volume >= 0) st.volume else 50)
            .build()
    }

    /**
     * The playlist media3 shows. Every state frame (a heartbeat each 5 s while
     * playing, and each player event) asks for it, but it only changes with the
     * queue message (its songs, their metadata and the window's offset), with the
     * item that is current and with that item's duration. Position, play state and
     * commands are set apart from it in [getState], so they stay current.
     */
    private fun playlist(songs: List<Pair<WireSong, MediaItem>>, current: Int, currentDurationMs: Long): List<MediaItemData> =
        playlistCache.get(songs, current, currentDurationMs) {
            songs.mapIndexed { i, (wire, item) ->
                val durationMs = if (i == current) currentDurationMs else (TrackMatcher.secondsOf(wire.durationText)?.let { it * 1000L } ?: 0L)
                MediaItemData.Builder(wire.queueEntryId ?: "$i:${wire.videoId}")
                    .setMediaItem(item)
                    .setMediaMetadata(item.mediaMetadata)
                    .setIsSeekable(true)
                    .setDurationUs(if (durationMs > 0) durationMs * 1000L else C.TIME_UNSET)
                    .build()
            }
        }

    // ── Commands ────────────────────────────────────────────────────────────

    private fun send(command: WireCommand, onOk: () -> Unit = {}): ListenableFuture<*> {
        val answer = SettableFuture.create<Any?>()
        client.send(command).whenComplete { result, _ ->
            handler.post {
                if (result?.ok == true) {
                    holdRev = client.snapshot.value.state?.rev ?: -1L
                    onOk()
                } else if (!released) {
                    onRefused(result?.reason)
                }
                answer.set(null)
            }
        }
        return answer
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> =
        send(WireCommand(name = if (playWhenReady) ConnectCommands.PLAY else ConnectCommands.PAUSE)) {
            holdPlay = playWhenReady
            // The playhead stays where it was shown; it only starts or stops moving.
            val snap = client.snapshot.value
            holdPositionMs = snap.state?.let { ConnectRules.positionAt(it.positionMs, snap.stateAt, now(), it.speed, it.playing, it.durationMs) }
            holdPositionAt = now()
        }

    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleStop(): ListenableFuture<*> = send(WireCommand(name = ConnectCommands.PAUSE)) { holdPlay = false }

    override fun handleRelease(): ListenableFuture<*> {
        detachClient()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> =
        send(WireCommand(name = ConnectCommands.REPEAT, mode = repeatMode)) { holdRepeat = repeatMode }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val snap = client.snapshot.value
        val offset = snap.queue?.offset ?: 0
        return when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM ->
                send(WireCommand(name = ConnectCommands.NEXT))
            Player.COMMAND_SEEK_TO_PREVIOUS -> send(WireCommand(name = ConnectCommands.PREVIOUS))
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> send(WireCommand(name = ConnectCommands.PREVIOUS_ITEM))
            else -> {
                val state = snap.state
                val currentInWindow = (state?.index ?: -1) - offset
                val at = if (positionMs == C.TIME_UNSET) 0L else positionMs
                if (mediaItemIndex == currentInWindow) {
                    send(WireCommand(name = ConnectCommands.SEEK, positionMs = at)) {
                        holdPositionMs = at
                        holdPositionAt = now()
                        holdPlay = state?.playWhenReady
                    }
                } else {
                    val entry = snap.queue?.songs?.getOrNull(mediaItemIndex)?.queueEntryId
                    send(WireCommand(name = ConnectCommands.JUMP, index = offset + mediaItemIndex, entryId = entry, positionMs = at))
                }
            }
        }
    }

    override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int): ListenableFuture<*> =
        send(WireCommand(name = ConnectCommands.VOLUME, level = deviceVolume.coerceIn(0, 100)))

    override fun handleIncreaseDeviceVolume(flags: Int): ListenableFuture<*> =
        send(WireCommand(name = ConnectCommands.VOLUME_STEP, delta = VOLUME_STEP))

    override fun handleDecreaseDeviceVolume(flags: Int): ListenableFuture<*> =
        send(WireCommand(name = ConnectCommands.VOLUME_STEP, delta = -VOLUME_STEP))

    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> =
        playSongs(mediaItems.map { it.toSong() }, startIndex, startPositionMs)

    /**
     * Starts [songs] on the host from [startIndex]. A long list is cut to a window around the
     * start song, so the message stays small. A start song that cannot play elsewhere says so
     * and does nothing; other device-only songs are left out.
     */
    fun playSongs(songs: List<com.music.bitchord.data.model.Song>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        val first = startIndex.coerceIn(0, (songs.size - 1).coerceAtLeast(0))
        val from = (first - WINDOW_BEFORE).coerceAtLeast(0)
        val to = (first + WINDOW_AFTER).coerceAtMost(songs.size)
        val wire = ArrayList<WireSong>()
        var start = 0
        for (i in from until to) {
            val w = WireSong.from(songs[i])
            if (w == null) {
                if (i == first) {
                    handler.post(onDeviceOnly)
                    return Futures.immediateVoidFuture()
                }
            } else {
                if (i == first) start = wire.size
                wire += w
            }
        }
        ConnectLog.add("play songs: wire=${wire.size} of ${songs.size} start=$start")
        if (wire.isEmpty()) return Futures.immediateVoidFuture()
        val at = if (startPositionMs == C.TIME_UNSET) 0L else startPositionMs
        return send(WireCommand(name = ConnectCommands.PLAY_SONGS, songs = wire, startIndex = start, positionMs = at))
    }

    override fun handleAddMediaItems(index: Int, mediaItems: List<MediaItem>): ListenableFuture<*> {
        val offset = client.snapshot.value.queue?.offset ?: 0
        val wire = mediaItems.mapNotNull { WireSong.from(it.toSong()) }
        if (wire.isEmpty()) return Futures.immediateVoidFuture()
        return send(WireCommand(name = ConnectCommands.INSERT, index = offset + index, songs = wire))
    }

    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int): ListenableFuture<*> {
        if (toIndex - fromIndex != 1) return Futures.immediateVoidFuture()
        val snap = client.snapshot.value
        val offset = snap.queue?.offset ?: 0
        val entry = snap.queue?.songs?.getOrNull(fromIndex)?.queueEntryId
        return send(WireCommand(name = ConnectCommands.MOVE, from = offset + fromIndex, to = offset + newIndex, entryId = entry))
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        val snap = client.snapshot.value
        val offset = snap.queue?.offset ?: 0
        var last: ListenableFuture<*> = Futures.immediateVoidFuture()
        for (i in toIndex - 1 downTo fromIndex) {
            val entry = snap.queue?.songs?.getOrNull(i)?.queueEntryId
            last = send(WireCommand(name = ConnectCommands.REMOVE, index = offset + i, entryId = entry))
        }
        return last
    }

    private companion object {
        const val VOLUME_STEP = 7
        const val WINDOW_BEFORE = 100
        const val WINDOW_AFTER = 300
        val DEVICE: DeviceInfo = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMinVolume(0).setMaxVolume(100).build()
    }
}
