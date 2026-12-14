package com.music.bitchord.playback

import android.content.Context
import android.content.SharedPreferences
import com.google.common.util.concurrent.ListenableFuture
import com.music.bitchord.data.model.Song
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A bounded queue snapshot for restoring playback after process death.
 *
 * Queue contents are serialized only when Media3 reports that the playlist
 * changed. The frequently changing index and position are stored separately as
 * primitives, so progress sampling never walks or serializes the song list.
 *
 * They live in a file of their own, too. SharedPreferences rewrites its whole
 * file on every change, so a position kept beside the queue put the queue's
 * JSON back on disk at every progress sample.
 *
 * Every write and clear goes to [RestartSnapshotWriter], in the order they
 * are asked for; the caller gives plain [Song]s it already read from the
 * player. The JSON is made and the disk is waited on there, never on the
 * main thread. [load] does not wait for the writer either: what this process
 * asked for last is kept in memory ([latest]) and read from there.
 */
object LastPlayed {

    class Snapshot(val songs: List<Song>, val index: Int, val positionMs: Long)

    private lateinit var prefs: SharedPreferences

    /** Index and position only; see the class note. */
    private lateinit var progress: SharedPreferences
    private val json = Json { ignoreUnknownKeys = true }

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        progress = context.getSharedPreferences(PROGRESS_PREFS_NAME, Context.MODE_PRIVATE)
    }

    /** Test-only: two in-memory files, and writes run at once. */
    internal fun initForTesting(queuePrefs: SharedPreferences, progressPrefs: SharedPreferences) {
        prefs = queuePrefs
        progress = progressPrefs
        synchronized(lock) { latest = null }
        RestartSnapshotWriter.runDirectlyForTesting()
    }

    /** Test-only: forget what this process asked for, as a new process would. */
    internal fun forgetMemoryForTesting() {
        synchronized(lock) { latest = null }
    }

    /**
     * What this process asked for last. [cleared] with no [tracks]: there is no
     * queue. A null field is not known here: [load] reads it from the files,
     * where no queued write changes it. Null as a whole until this process
     * writes anything.
     */
    private class Latest(
        val seq: Long,
        val cleared: Boolean,
        val tracks: List<Song>?,
        val index: Int?,
        val positionMs: Long?,
    )

    private val lock = Any()
    private var latest: Latest? = null
    private var seq = 0L

    /** Records [next] as the newest; gives its mark. Call with [lock] held. */
    private fun remember(cleared: Boolean, tracks: List<Song>?, index: Int?, positionMs: Long?): Long {
        seq += 1
        latest = Latest(seq, cleared, tracks, index, positionMs)
        return seq
    }

    /** The writer could not encode the queue of [mark]: unless something newer came, read the files. */
    private fun forgetIfStill(mark: Long) {
        synchronized(lock) { if (latest?.seq == mark) latest = null }
    }

    internal fun window(size: Int, index: Int): IntRange {
        if (size <= 0) return IntRange.EMPTY
        val safeIndex = index.coerceIn(0, size - 1)
        val start = (safeIndex - MAX_QUEUE_HISTORY).coerceAtLeast(0)
        return start until (safeIndex + 1 + KEEP_AHEAD).coerceAtMost(size)
    }

    /** Persist at most 25 previous entries, the current one, and 50 upcoming entries. */
    fun saveQueue(songs: List<Song>, index: Int) {
        if (songs.isEmpty()) {
            clear()
            return
        }
        val safeIndex = index.coerceIn(songs.indices)
        val bounds = window(songs.size, safeIndex)
        val tracks = songs.subList(bounds.first, bounds.last + 1).toList()
        val mark = synchronized(lock) {
            val before = latest
            // This write leaves the position on disk as it is; after a clear there is none (0).
            val position = before?.positionMs ?: if (before?.cleared == true) 0L else null
            remember(cleared = false, tracks = tracks, index = safeIndex - bounds.first, positionMs = position)
        }
        RestartSnapshotWriter.execute {
            val encoded = encode(tracks)
            if (encoded == null) {
                forgetIfStill(mark)
                return@execute
            }
            prefs.edit().putString(KEY_QUEUE, encoded).apply()
            progress.edit().putInt(KEY_INDEX, safeIndex - bounds.first).apply()
        }
    }

    private fun encode(tracks: List<Song>): String? = runCatching {
        json.encodeToString(StoredQueue.serializer(), StoredQueue(tracks = tracks.map { StoredTrack.from(it) }))
    }.getOrNull()

    /**
     * Replaces the restart snapshot with `commit()`. The future ends when it
     * is on disk: true, or false when a write failed. Used at an explicit
     * queue boundary, where restoring the queue from before that boundary
     * would be worse than a wait; the wait is on the writer, not the caller.
     */
    fun saveQueueImmediately(songs: List<Song>, index: Int, positionMs: Long): ListenableFuture<Boolean> {
        if (songs.isEmpty()) return clearImmediately()
        val safeIndex = index.coerceIn(songs.indices)
        val bounds = window(songs.size, safeIndex)
        val tracks = songs.subList(bounds.first, bounds.last + 1).toList()
        val position = positionMs.coerceAtLeast(0L)
        val mark = synchronized(lock) {
            remember(cleared = false, tracks = tracks, index = safeIndex - bounds.first, positionMs = position)
        }
        return RestartSnapshotWriter.submit {
            val encoded = encode(tracks)
            if (encoded == null) {
                forgetIfStill(mark)
                return@submit false
            }
            val queueOk = prefs.edit().putString(KEY_QUEUE, encoded).commit()
            val progressOk = progress.edit()
                .putInt(KEY_INDEX, safeIndex - bounds.first)
                .putLong(KEY_POSITION, position)
                .commit()
            queueOk && progressOk
        }
    }

    /** Update only cheap scalar state; this performs no queue conversion or JSON work. */
    fun savePlaybackState(index: Int, positionMs: Long) {
        synchronized(lock) {
            val before = latest
            // No queue since the last clear: nothing to move, as on disk.
            if (before == null || !before.cleared || before.tracks != null) {
                seq += 1
                latest = Latest(seq, before?.cleared ?: false, before?.tracks, index.coerceAtLeast(0), positionMs.coerceAtLeast(0L))
            }
        }
        // After the queue writes asked for before it, so it is checked against that queue.
        RestartSnapshotWriter.execute {
            if (!prefs.contains(KEY_QUEUE)) return@execute
            progress.edit()
                .putInt(KEY_INDEX, index.coerceAtLeast(0))
                .putLong(KEY_POSITION, positionMs.coerceAtLeast(0L))
                .apply()
        }
    }

    fun load(): Snapshot? {
        val now = synchronized(lock) { latest }
        if (now != null && now.cleared && now.tracks == null) return null
        val files = if (now?.tracks != null && now.index != null && now.positionMs != null) null else loadFromFiles()
        // Through the stored form, so a song reads the same as after a restart.
        val songs = now?.tracks?.map { StoredTrack.from(it).toSong() } ?: files?.songs ?: return null
        if (songs.isEmpty()) return null
        val index = now?.index ?: files?.index ?: 0
        val positionMs = now?.positionMs ?: files?.positionMs ?: 0L
        return Snapshot(songs = songs, index = index.coerceIn(songs.indices), positionMs = positionMs.coerceAtLeast(0L))
    }

    private fun loadFromFiles(): Snapshot? {
        val raw = prefs.getString(KEY_QUEUE, null) ?: return null
        val stored = runCatching { json.decodeFromString<StoredQueue>(raw) }.getOrNull()
            ?: return null
        if (stored.tracks.isEmpty()) return null
        val songs = stored.tracks.map(StoredTrack::toSong)
        // The progress file first; then the queue's own file, where builds
        // before the split kept them; then the snapshot itself, older still.
        val index = when {
            progress.contains(KEY_INDEX) -> progress.getInt(KEY_INDEX, 0)
            prefs.contains(KEY_INDEX) -> prefs.getInt(KEY_INDEX, 0)
            else -> stored.legacyIndex ?: 0
        }
        val positionMs = when {
            progress.contains(KEY_POSITION) -> progress.getLong(KEY_POSITION, 0L)
            prefs.contains(KEY_POSITION) -> prefs.getLong(KEY_POSITION, 0L)
            else -> stored.legacyPositionMs ?: 0L
        }
        return Snapshot(
            songs = songs,
            index = index.coerceIn(songs.indices),
            positionMs = positionMs.coerceAtLeast(0L),
        )
    }

    fun clear() {
        synchronized(lock) { remember(cleared = true, tracks = null, index = null, positionMs = null) }
        RestartSnapshotWriter.execute {
            prefs.edit().clear().apply()
            progress.edit().clear().apply()
        }
    }

    /** Remove a stale queue before another one is installed. The future ends when that is on disk. */
    fun clearImmediately(): ListenableFuture<Boolean> {
        synchronized(lock) { remember(cleared = true, tracks = null, index = null, positionMs = null) }
        return RestartSnapshotWriter.submit {
            val queueOk = prefs.edit().clear().commit()
            val progressOk = progress.edit().clear().commit()
            queueOk && progressOk
        }
    }

    @Serializable
    private data class StoredQueue(
        val tracks: List<StoredTrack>,
        /** Compatibility with queue snapshots written before scalar state was separated. */
        val index: Int? = null,
        /** Compatibility with queue snapshots written before scalar state was separated. */
        val positionMs: Long? = null,
    ) {
        val legacyIndex: Int? get() = index
        val legacyPositionMs: Long? get() = positionMs
    }

    @Serializable
    private data class StoredTrack(
        val id: String,
        val title: String,
        val artist: String,
        val artwork: String? = null,
        val auto: Boolean = false,
        val tier: String? = null,
        val entryId: String? = null,
        val local: String? = null,
        val path: String? = null,
        val duration: String? = null,
        val album: String? = null,
        val explicit: Boolean? = null,
        val video: Boolean = false,
        /** A podcast episode: the player shows its picture after a restart too. */
        val episode: Boolean = false,
        val radio: String? = null,
        val source: String? = null,
        val sourceType: String? = null,
        val sourceId: String? = null,
    ) {
        fun toSong(): Song {
            val resolvedTier = when (tier) {
                "USER_QUEUE" -> com.music.bitchord.data.model.QueueTier.USER_QUEUE
                "CONTEXT" -> com.music.bitchord.data.model.QueueTier.CONTEXT
                "AUTOPLAY" -> com.music.bitchord.data.model.QueueTier.AUTOPLAY
                else -> if (auto) com.music.bitchord.data.model.QueueTier.AUTOPLAY else com.music.bitchord.data.model.QueueTier.CONTEXT
            }
            return Song(
                videoId = id,
                title = title,
                artist = artist,
                thumbnailUrl = artwork,
                durationText = duration,
                albumName = album,
                isExplicit = explicit,
                isVideo = video,
                episode = if (episode) com.music.bitchord.data.model.EpisodeInfo() else null,
                queueTier = resolvedTier,
                queueEntryId = entryId,
                radioName = radio,
                playbackSource = source,
                playbackSourceType = sourceType?.let {
                    runCatching { com.music.bitchord.data.model.PlaybackSourceType.valueOf(it) }.getOrNull()
                },
                playbackSourceId = sourceId,
                localUri = local,
                localPath = path,
            )
        }

        companion object {
            fun from(song: Song) = StoredTrack(
                id = song.videoId,
                title = song.title,
                artist = song.artist,
                artwork = song.thumbnailUrl,
                auto = song.fromAutoplay,
                tier = song.queueTier.name,
                entryId = song.queueEntryId,
                local = song.localUri,
                path = song.localPath,
                duration = song.durationText,
                album = song.albumName,
                explicit = song.isExplicit,
                video = song.isVideo,
                episode = song.episode != null,
                radio = song.radioName,
                source = song.playbackSource,
                sourceType = song.playbackSourceType?.name,
                sourceId = song.playbackSourceId,
            )
        }
    }

    private const val KEEP_AHEAD = 50
    private const val PREFS_NAME = "bitchord_last_played"
    private const val PROGRESS_PREFS_NAME = "bitchord_last_played_progress"
    private const val KEY_QUEUE = "queue"
    private const val KEY_INDEX = "index"
    private const val KEY_POSITION = "position"
}
