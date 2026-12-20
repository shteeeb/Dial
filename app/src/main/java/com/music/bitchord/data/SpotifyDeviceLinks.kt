package com.music.bitchord.data

import android.content.Context
import android.content.SharedPreferences
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * The file on this device that stands in for a Spotify track: a song of a
 * Spotify playlist that YouTube Music does not have (a local file of the
 * listener's own, say) and that the listener found in their music folder.
 *
 * A Spotify page plays the file for the track ([SpotifyImporter.pinned]).
 * The sync treats the track as matched, and keeps it out of the YouTube
 * Music playlist: a file cannot be in a playlist on the server. Keyed by the
 * Spotify track id ([com.music.bitchord.data.spotify.spotifyTrackId]). The
 * file's content uri is this device's own, so the links stay on this device,
 * apart from the settings a backup carries.
 */
object SpotifyDeviceLinks {
    /** What is kept of the file, so a Spotify page can play it without looking at the device again. */
    @Serializable
    data class Entry(
        val id: String,
        val uri: String,
        val path: String? = null,
        val title: String,
        val artist: String,
        val album: String? = null,
        val duration: String? = null,
        val art: String? = null,
    ) {
        fun toSong(): Song = Song(
            videoId = id,
            title = title,
            artist = artist,
            thumbnailUrl = art,
            durationText = duration,
            albumName = album,
            localUri = uri,
            localPath = path,
        )
    }

    private const val PREF_NAME = "spotify_device_links"
    private const val KEY_LINKS = "links"

    private val json = Json { ignoreUnknownKeys = true }
    private var prefs: SharedPreferences? = null
    private val _links = MutableStateFlow<Map<String, Entry>>(emptyMap())

    /** A Spotify track id to the file that stands in for it. */
    val links: StateFlow<Map<String, Entry>> = _links.asStateFlow()

    fun init(context: Context) {
        val p = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs = p
        _links.value = decode(p.getString(KEY_LINKS, null))
    }

    /** The file for the Spotify track [trackId], as a song to play, or null. */
    fun songFor(trackId: String): Song? = _links.value[trackId]?.toSong()

    fun has(trackId: String): Boolean = trackId in _links.value

    /** Ties the Spotify track [trackId] to [file], which must be a file of this device. False for anything else. */
    fun link(trackId: String, file: Song): Boolean {
        val entry = entryOf(file) ?: return false
        _links.update { it + (trackId to entry) }
        persist()
        return true
    }

    fun unlink(trackId: String) {
        if (trackId !in _links.value) return
        _links.update { it - trackId }
        persist()
    }

    /** [file] as what is kept of it; null for a song that is not a file of this device. */
    internal fun entryOf(file: Song): Entry? {
        val uri = file.localUri?.takeIf { it.isNotBlank() } ?: return null
        return Entry(
            id = file.videoId,
            uri = uri,
            path = file.localPath,
            title = file.title,
            artist = file.artist,
            album = file.albumName,
            duration = file.durationText,
            art = file.thumbnailUrl,
        )
    }

    internal fun encode(links: Map<String, Entry>): String = json.encodeToString(links)

    /** The links in [raw]; none where it is missing or cannot be read. */
    internal fun decode(raw: String?): Map<String, Entry> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { json.decodeFromString<Map<String, Entry>>(raw) }.getOrDefault(emptyMap())
    }

    private fun persist() {
        val p = prefs ?: return
        p.edit().putString(KEY_LINKS, encode(_links.value)).apply()
    }
}
