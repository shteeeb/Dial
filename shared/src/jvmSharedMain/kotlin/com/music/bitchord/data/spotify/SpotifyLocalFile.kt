package com.music.bitchord.data.spotify

import java.net.URLDecoder

/** The log tag of what Spotify sends; a tester turns "Debug Logging" on to record it. */
internal const val SPOTIFY_LOG_TAG = "DialSpotify"

/** The tags that a local file's uri holds: `spotify:local:artist:album:title:seconds`, each part URL-encoded. */
data class SpotifyLocalTags(val artist: String, val album: String, val title: String, val seconds: Int)

/**
 * The tags in the uri of a local file, or null unless all four parts are there.
 * A part is empty where the file had no such tag ("spotify:local:::Title:141");
 * then nothing is read from the uri at all.
 */
fun spotifyLocalTags(uri: String): SpotifyLocalTags? {
    if (!uri.startsWith(SPOTIFY_LOCAL_PREFIX)) return null
    val parts = uri.removePrefix(SPOTIFY_LOCAL_PREFIX).split(':')
    if (parts.size != 4) return null
    val (artist, album, title) = parts.take(3).map { part ->
        // "+" is a space and "%xx" a byte; a part that does not decode is no tag.
        runCatching { URLDecoder.decode(part, "UTF-8") }.getOrDefault("").trim()
    }
    val seconds = parts[3].toIntOrNull() ?: return null
    if (artist.isEmpty() || album.isEmpty() || title.isEmpty() || seconds <= 0) return null
    return SpotifyLocalTags(artist, album, title, seconds)
}

/**
 * What one local file row held, for a log: which fields were there, and none of
 * their words.
 */
internal fun localRowLine(
    type: String?,
    title: String,
    artist: String,
    album: String?,
    durationMs: Int,
    uri: String,
): String {
    fun there(present: Boolean) = if (present) "yes" else "no"
    val parts = uri.removePrefix(SPOTIFY_LOCAL_PREFIX).split(':')
    val inUri = listOf("artist", "album", "title", "length").zip(parts)
        .joinToString(" ") { (name, part) -> "$name=${there(part.isNotEmpty())}" }
    return "local file row: type=${type ?: "none"} title=${there(title.isNotBlank())} " +
        "artist=${there(artist.isNotBlank())} album=${there(!album.isNullOrBlank())} " +
        "length=${there(durationMs > 0)} uriParts=${parts.size} ($inUri)"
}
