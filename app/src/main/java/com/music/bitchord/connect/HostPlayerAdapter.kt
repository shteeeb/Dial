package com.music.bitchord.connect

import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.music.bitchord.playback.queueEntryId
import com.music.bitchord.playback.toSong
import com.music.bitchord.data.sources.TrackMatcher

/**
 * A [HostPlayer] on top of the local session player (the object that
 * [com.music.bitchord.playback.PlaybackService] puts in its media session). Commands
 * go in through the same door as every user action, so Listen Together and Cast
 * rules apply with no new code. The state is read on the main thread, on each
 * player event, and kept in a field that any thread can read.
 */
class HostPlayerAdapter(
    private val bridge: () -> ConnectServiceBridge?,
    private val audio: AudioManager?,
    /** Runs a task on the main thread, after the ones posted before it. Tests run it at once. */
    postToMain: ((Runnable) -> Unit)? = null,
) : HostPlayer {

    private val main = Handler(Looper.getMainLooper())
    private val post: (Runnable) -> Unit = postToMain ?: { main.post(it) }
    private var player: Player? = null
    @Volatile private var sink: HostSink? = null

    /**
     * Bumped by each attach and detach. A rebind posted by an attach runs only
     * if no detach came after it, so a late callback cannot put the listener
     * back on a player after the host stopped.
     */
    @Volatile private var attachment = 0
    private var rev = 0L
    private var queueRev = 0L
    private var queueDirty = true
    private var queueOffset = 0
    private var queueCount = 0

    @Volatile private var state = WireState()
    @Volatile private var stateTakenAt = 0L
    @Volatile private var queue = WireQueue()

    private val listener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) queueDirty = true
        }

        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    override fun attach(sink: HostSink) {
        val token = synchronized(this) {
            this.sink = sink
            ++attachment
        }
        post { if (token == attachment) rebind() }
    }

    override fun detach() {
        synchronized(this) {
            sink = null
            attachment++
        }
        post { unbind() }
    }

    /** Main thread: stop listening. */
    private fun unbind() {
        player?.removeListener(listener)
        player = null
    }

    /**
     * The state as it is now. The playhead moves between player events, so a state that is only
     * resent (the heartbeat, a ping) is moved on by the time since it was taken.
     */
    override fun currentState(): WireState {
        val s = state
        if (!s.playing) return s
        val elapsed = (SystemClock.elapsedRealtime() - stateTakenAt).coerceAtLeast(0L)
        val moved = s.positionMs + (elapsed * s.speed.coerceIn(0.1f, 4f)).toLong()
        return s.copy(positionMs = if (s.durationMs > 0) moved.coerceIn(0L, s.durationMs) else moved)
    }

    override fun currentQueue(): WireQueue = queue

    /**
     * The service replaced its session player (handoff or output rebuild): listen to the new one.
     * Main thread. With no host attached (Dial Connect off, or no host running) it only lets go
     * of the old player: nobody reads the state, so it is not kept up to date on each player event.
     */
    fun rebind() {
        if (sink == null) {
            unbind()
            return
        }
        val next = bridge()?.localPlayer()
        if (next === player) return
        player?.removeListener(listener)
        player = next
        next?.addListener(listener)
        queueDirty = true
        refresh()
    }

    private fun refresh() {
        val p = player ?: return
        val item = p.currentMediaItem
        val index = p.currentMediaItemIndex
        val count = p.mediaItemCount
        // The queue window is sent again when it changed, or when the playhead nears its edge.
        val nearEdge = count > 0 && index >= 0 && (
            (index < queueOffset + EDGE && queueOffset > 0) ||
                (index >= queueOffset + queueCount - EDGE && queueOffset + queueCount < count)
            )
        if (queueDirty || nearEdge || count != queue.total) {
            buildQueue(p, index, count)
            queueDirty = false
            sink?.queueChanged()
        }
        val ended = p.playbackState == Player.STATE_ENDED
        val buffering = p.playbackState == Player.STATE_BUFFERING
        stateTakenAt = SystemClock.elapsedRealtime()
        state = WireState(
            rev = ++rev,
            playing = p.isPlaying,
            playWhenReady = p.playWhenReady,
            buffering = buffering,
            ended = ended,
            positionMs = p.currentPosition.coerceAtLeast(0L),
            speed = p.playbackParameters.speed,
            durationMs = durationOf(p, item),
            queueRev = queueRev,
            index = if (count == 0) -1 else index,
            entryId = item?.queueEntryId,
            repeat = p.repeatMode,
            shuffle = bridge()?.shuffleEnabled() ?: false,
            volume = volumeOf(p),
            canNext = p.hasNextMediaItem(),
            canPrevious = p.hasPreviousMediaItem(),
            locked = bridge()?.controlsLocked() ?: false,
            error = p.playerError?.let { "Playback failed" },
        )
        sink?.stateChanged()
    }

    private fun buildQueue(p: Player, index: Int, count: Int) {
        val from = (index - WINDOW_BEFORE).coerceAtLeast(0)
        val to = (index + WINDOW_AFTER).coerceAtMost(count)
        val songs = (from until to).map { WireSong.of(p.getMediaItemAt(it).toSong()) }
        queueOffset = from
        queueCount = songs.size
        queue = WireQueue(queueRev = ++queueRev, offset = from, total = count, songs = songs)
    }

    private fun durationOf(p: Player, item: MediaItem?): Long {
        val d = p.duration
        if (d != C.TIME_UNSET && d > 0) return d
        val text = item?.toSong()?.durationText
        return TrackMatcher.secondsOf(text)?.let { it * 1000L } ?: 0L
    }

    private fun volumeOf(p: Player): Int {
        val info = p.deviceInfo
        if (info.playbackType == androidx.media3.common.DeviceInfo.PLAYBACK_TYPE_REMOTE) {
            val range = (info.maxVolume - info.minVolume).coerceAtLeast(1)
            return ((p.deviceVolume - info.minVolume) * 100 / range).coerceIn(0, 100)
        }
        val a = audio ?: return -1
        val max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return (a.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max).coerceIn(0, 100)
    }

    // ── Commands ────────────────────────────────────────────────────────────

    override fun execute(command: WireCommand, reply: (WireResult) -> Unit) {
        main.post {
            val result = try {
                run(command)
            } catch (e: Exception) {
                ConnectLog.add("cmd ${command.name} threw ${e.javaClass.simpleName} ${e.message?.take(80)}")
                WireResult(command.id, false, "error")
            }
            reply(result)
        }
    }

    private var playToken = 0

    /**
     * Android can refuse the audio focus of a service that is not in the foreground yet (a host with
     * the screen off). The media service moves to the foreground a moment after the first play, so
     * the request is made again twice, unless a pause came in between.
     */
    private fun ensurePlaying(p: Player) {
        val token = ++playToken
        for (delay in RETRY_PLAY_MS) {
            main.postDelayed({
                if (token == playToken && !p.playWhenReady && p.mediaItemCount > 0) {
                    ConnectLog.add("play again after ${delay}ms")
                    p.play()
                }
            }, delay)
        }
    }

    private fun run(c: WireCommand): WireResult {
        val p = player ?: return WireResult(c.id, false, "unavailable")
        val ok = WireResult(c.id, true)
        if (bridge()?.controlsLocked() == true) return WireResult(c.id, false, "locked")
        // A queue restored at start is not prepared; a local tap on Play prepares it first.
        if (p.playbackState == Player.STATE_IDLE && p.mediaItemCount > 0 && c.name in NEEDS_PREPARE) p.prepare()
        when (c.name) {
            ConnectCommands.PLAY -> {
                p.play()
                ensurePlaying(p)
            }
            ConnectCommands.PAUSE -> {
                playToken++
                p.pause()
                return WireResult(c.id, true, positionMs = p.currentPosition.coerceAtLeast(0L))
            }
            ConnectCommands.SEEK -> p.seekTo((c.positionMs ?: 0L).coerceAtLeast(0L))
            ConnectCommands.NEXT -> p.seekToNextMediaItem()
            ConnectCommands.PREVIOUS -> p.seekToPrevious()
            ConnectCommands.PREVIOUS_ITEM -> p.seekToPreviousMediaItem()
            ConnectCommands.JUMP -> {
                val index = resolve(p, c.index ?: -1, c.entryId) ?: return stale(c)
                p.seekTo(index, (c.positionMs ?: 0L).coerceAtLeast(0L))
            }
            ConnectCommands.REPEAT -> p.repeatMode = (c.mode ?: Player.REPEAT_MODE_OFF).coerceIn(0, 2)
            ConnectCommands.SHUFFLE_TOGGLE -> bridge()?.toggleShuffle()
            ConnectCommands.VOLUME -> setVolume(p, (c.level ?: return WireResult(c.id, false, "bad")).coerceIn(0, 100))
            ConnectCommands.VOLUME_STEP -> setVolume(p, (volumeOf(p).coerceAtLeast(0) + (c.delta ?: 0)).coerceIn(0, 100))
            ConnectCommands.MOVE -> {
                val from = resolve(p, c.from ?: -1, c.entryId) ?: return stale(c)
                val to = (c.to ?: -1)
                if (to !in 0 until p.mediaItemCount) return stale(c)
                p.moveMediaItem(from, to)
            }
            ConnectCommands.REMOVE -> {
                val index = resolve(p, c.index ?: -1, c.entryId) ?: return stale(c)
                p.removeMediaItem(index)
            }
            ConnectCommands.PLAY_SONGS -> {
                val songs = c.songs.map { it.toSong() }
                if (songs.isEmpty()) return WireResult(c.id, false, "bad")
                bridge()?.playSongs(songs, (c.startIndex ?: 0).coerceIn(0, songs.lastIndex), c.positionMs ?: 0L)
                    ?: return WireResult(c.id, false, "unavailable")
                c.mode?.let { p.repeatMode = it.coerceIn(0, 2) }
                ensurePlaying(p)
            }
            ConnectCommands.INSERT -> {
                val songs = c.songs.map { it.toSong() }
                if (songs.isEmpty()) return WireResult(c.id, false, "bad")
                bridge()?.insertSongs((c.index ?: p.mediaItemCount).coerceIn(0, p.mediaItemCount), songs)
                    ?: return WireResult(c.id, false, "unavailable")
            }
            else -> return WireResult(c.id, false, "unknown")
        }
        return ok
    }

    /** The index of the queue entry the controller meant, or null when it is gone (the queue changed meanwhile). */
    private fun resolve(p: Player, index: Int, entryId: String?): Int? {
        val count = p.mediaItemCount
        if (index in 0 until count && (entryId == null || p.getMediaItemAt(index).queueEntryId == entryId)) return index
        if (entryId == null) return null
        for (i in 0 until count) if (p.getMediaItemAt(i).queueEntryId == entryId) return i
        return null
    }

    private fun stale(c: WireCommand): WireResult {
        queueDirty = true
        refresh()
        return WireResult(c.id, false, "stale")
    }

    private fun setVolume(p: Player, level: Int) {
        val info = p.deviceInfo
        if (info.playbackType == androidx.media3.common.DeviceInfo.PLAYBACK_TYPE_REMOTE &&
            p.isCommandAvailable(Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS)
        ) {
            val target = info.minVolume + (info.maxVolume - info.minVolume) * level / 100
            p.setDeviceVolume(target, 0)
            return
        }
        val a = audio ?: return
        val max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        a.setStreamVolume(AudioManager.STREAM_MUSIC, (max * level / 100f).toInt().coerceIn(0, max), 0)
    }

    private companion object {
        val NEEDS_PREPARE = setOf(
            ConnectCommands.PLAY, ConnectCommands.SEEK, ConnectCommands.NEXT, ConnectCommands.PREVIOUS,
            ConnectCommands.PREVIOUS_ITEM, ConnectCommands.JUMP,
        )
        val RETRY_PLAY_MS = longArrayOf(700L, 2_000L)
        const val WINDOW_BEFORE = 100
        const val WINDOW_AFTER = 400
        const val EDGE = 30
    }
}
