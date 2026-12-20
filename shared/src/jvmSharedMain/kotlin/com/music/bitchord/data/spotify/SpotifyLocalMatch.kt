package com.music.bitchord.data.spotify

import com.music.bitchord.data.model.Song
import com.music.bitchord.data.sources.TrackMatcher
import kotlin.math.abs

/**
 * The strict rule for finding the YouTube Music song of a Spotify local file.
 *
 * A local file is the listener's own copy of a song, tagged by hand. Its tags
 * are not Spotify's catalogue. A wrong match plays another song, so a song
 * from the search is taken only when it is surely the same recording:
 *
 * - the title is the same, ignoring case;
 * - every artist is the same, ignoring case and the order of the artists;
 * - the runtime is the same, within [RUNTIME_SLACK_SEC] seconds either way;
 * - the album is the same, ignoring case and extra text such as
 *   "(Remastered 2011)", "(Deluxe Edition)" or "- Remastered 2011".
 *
 * A part that is missing on either side is not a match. Accents are not
 * folded: "é" and "e" are two letters, as in [TrackMatcher.normalize].
 * Normal Spotify tracks do not use this rule.
 */
object SpotifyLocalMatch {
    /** The most seconds the two runtimes may differ by. */
    const val RUNTIME_SLACK_SEC = 2

    /** What the Spotify local file says about itself. */
    data class Wanted(
        val title: String,
        val artist: String,
        val album: String?,
        val durationSec: Int?,
    )

    fun wantedOf(track: SpotifyTrack) = Wanted(
        title = track.title,
        artist = track.artist,
        album = track.album,
        // Rounded, as a player shows the length.
        durationSec = track.durationMs.takeIf { it > 0 }?.let { (it + 500) / 1000 },
    )

    /** Whether [candidate] has the title, the artists and the runtime of [wanted]. The album is checked apart. */
    fun sameSong(wanted: Wanted, candidate: Song): Boolean {
        val title = key(wanted.title)
        if (title.isEmpty() || title != key(candidate.title)) return false
        val artists = TrackMatcher.artistNames(wanted.artist)
        if (artists.isEmpty() || artists != TrackMatcher.artistNames(candidate.artist)) return false
        val wantedSec = wanted.durationSec ?: return false
        val gotSec = TrackMatcher.secondsOf(candidate.durationText) ?: return false
        return abs(wantedSec - gotSec) <= RUNTIME_SLACK_SEC
    }

    /** Whether the albums [wanted] and [got] are the same release, ignoring extra text. False if either is missing. */
    fun sameAlbum(wanted: String?, got: String?): Boolean {
        val a = albumKey(wanted) ?: return false
        val b = albumKey(got) ?: return false
        return a == b
    }

    /**
     * The first of [candidates] that is surely [wanted]; null where none is.
     * A candidate that does not say its album is asked for it through
     * [albumOf], after the cheaper parts agree.
     */
    suspend fun pick(wanted: Wanted, candidates: List<Song>, albumOf: suspend (Song) -> String?): Song? {
        if (albumKey(wanted.album) == null) return null
        for (candidate in candidates.filter { sameSong(wanted, it) }.take(MAX_ALBUM_LOOKUPS)) {
            val album = candidate.albumName?.takeIf { it.isNotBlank() } ?: albumOf(candidate)
            if (sameAlbum(wanted.album, album)) return candidate
        }
        return null
    }

    private const val MAX_ALBUM_LOOKUPS = 5

    private val SPACES = Regex("""\s+""")
    private val BRACKETED = Regex("""[(\[]([^()\[\]]*)[)\]]""")
    private val DASH_TAIL = Regex("""\s+[-–—|]+\s+.*$""")
    private val WORDS = Regex("""[^\p{L}\p{N}]+""")

    /** Words that only say which edition an album is. */
    private val EDITION_WORDS = setOf(
        "deluxe", "edition", "expanded", "remaster", "remastered", "version", "explicit", "clean",
        "bonus", "anniversary", "special", "limited",
    )

    private fun key(text: String): String =
        TrackMatcher.normalize(text).trim().replace(SPACES, " ")

    internal fun albumKey(album: String?): String? {
        var text = TrackMatcher.normalize(album.orEmpty()).trim()
        if (text.isEmpty()) return null
        repeat(3) { text = BRACKETED.replace(text, " ") }
        // A tail after a dash that says an edition: "- remastered 2011".
        text = DASH_TAIL.replace(text) { tail ->
            if (tail.value.split(WORDS).any { it in EDITION_WORDS }) " " else tail.value
        }
        return text.split(WORDS)
            .filter { it.isNotEmpty() && it !in EDITION_WORDS }
            .joinToString(" ")
            .takeIf { it.isNotEmpty() }
    }
}
