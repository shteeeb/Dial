package com.music.bitchord.data

import android.content.Context
import com.music.bitchord.data.model.ArtistRef
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.spotify.SpotifyMatchMemory
import com.music.bitchord.data.spotify.SpotifyTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The YouTube Music song that a search found for each Spotify track, kept on
 * this device. A Spotify page then searches only for the songs it has not
 * found before, and not for all of them each time it opens.
 *
 * Only what a search found: a song picked by hand is kept with its link
 * ([LocalLinks.spotifyLink], [SpotifyDeviceLinks]) and wins over this. A track
 * with no match is not kept, so it is searched for again.
 *
 * [videosOf]: the video a Spotify page found for each track before this was kept
 * ([SpotifyOrigins]). It is enough to play the song, with what Spotify says of it.
 */
class SpotifyMatchStore(
    private val file: File,
    private val videosOf: (Set<String>) -> Map<String, String> = { emptyMap() },
    private val now: () -> Long = System::currentTimeMillis,
) : SpotifyMatchMemory {
    @Serializable
    internal data class Artist(val name: String, val id: String? = null)

    @Serializable
    internal data class Entry(
        val at: Long,
        val video: String,
        val title: String,
        val artist: String,
        val art: String? = null,
        val length: String? = null,
        val artistId: String? = null,
        val artists: List<Artist> = emptyList(),
        val albumId: String? = null,
        val album: String? = null,
        val explicit: Boolean? = null,
    )

    private var entries: LinkedHashMap<String, Entry>? = null
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writePending = AtomicBoolean(false)

    override suspend fun songsFor(tracks: List<SpotifyTrack>): Map<String, Song> = withContext(Dispatchers.IO) {
        val unknown = mutableListOf<SpotifyTrack>()
        val songs = HashMap<String, Song>()
        synchronized(this@SpotifyMatchStore) {
            val all = loaded()
            val oldest = now() - KEPT_MS
            tracks.forEach { track ->
                val entry = all[track.id]
                when {
                    entry == null -> unknown += track
                    entry.at >= oldest -> songs[track.id] = SongMetadataFixes.apply(entry.toSong())
                    // Too old: searched for again.
                    else -> Unit
                }
            }
        }
        if (unknown.isNotEmpty()) {
            val videos = videosOf(unknown.mapTo(HashSet()) { it.id })
            unknown.forEach { track ->
                val song = videos[track.id]?.let { Song(it, track.title, track.artist, track.imageUrl, albumName = track.album) }
                if (song?.hasYouTubeId() == true) songs[track.id] = SongMetadataFixes.apply(song)
            }
        }
        songs
    }

    /** Keeps [song] for [trackId] where no song is kept for it: a match that something else than a Spotify page made. */
    suspend fun note(trackId: String, song: Song) {
        val kept = withContext(Dispatchers.IO) { synchronized(this@SpotifyMatchStore) { trackId in loaded() } }
        if (!kept) keep(trackId, song)
    }

    override suspend fun keep(trackId: String, song: Song) {
        withContext(Dispatchers.IO) {
            synchronized(this@SpotifyMatchStore) {
                val all = loaded()
                all.remove(trackId)
                all[trackId] = song.toEntry(now())
                while (all.size > LIMIT) all.remove(all.keys.first())
            }
        }
        // Written together: a page finds hundreds of them in a row.
        if (writePending.compareAndSet(false, true)) {
            writeScope.launch {
                delay(WRITE_DELAY_MS)
                writePending.set(false)
                write()
            }
        }
    }

    internal fun write() {
        runCatching {
            val text = synchronized(this) { json.encodeToString<Map<String, Entry>>(loaded()) }
            synchronized(file) {
                val part = File(file.path + ".tmp")
                part.writeText(text)
                if (!part.renameTo(file)) {
                    file.delete()
                    part.renameTo(file)
                }
            }
        }
    }

    /** What is kept, read from the file the first time. Called with the lock held. */
    private fun loaded(): LinkedHashMap<String, Entry> = entries ?: LinkedHashMap<String, Entry>().also { all ->
        runCatching { if (file.isFile) all.putAll(json.decodeFromString<Map<String, Entry>>(file.readText())) }
        entries = all
    }

    private fun Song.toEntry(at: Long) = Entry(
        at = at,
        video = videoId,
        title = title,
        artist = artist,
        art = thumbnailUrl,
        length = durationText,
        artistId = artistId,
        artists = artists.map { Artist(it.name, it.browseId) },
        albumId = albumId,
        album = albumName,
        explicit = isExplicit,
    )

    private fun Entry.toSong() = Song(
        videoId = video,
        title = title,
        artist = artist,
        thumbnailUrl = art,
        durationText = length,
        artistId = artistId,
        artists = artists.map { ArtistRef(it.name, it.id) },
        albumId = albumId,
        albumName = album,
        isExplicit = explicit,
    )

    companion object {
        private const val FILE = "spotify_matches.json"
        private const val LIMIT = 6_000
        private const val WRITE_DELAY_MS = 3_000L

        /** After this a song is searched for again: YouTube Music can have a better one, or have lost this one. */
        internal const val KEPT_MS = 30L * 24 * 60 * 60 * 1000

        private val json = Json { ignoreUnknownKeys = true }

        /** The app's own; null until [init]. */
        @Volatile
        var app: SpotifyMatchStore? = null
            private set

        fun init(context: Context): SpotifyMatchStore =
            SpotifyMatchStore(File(context.filesDir, FILE), SpotifyOrigins::videosOf).also { app = it }
    }
}
