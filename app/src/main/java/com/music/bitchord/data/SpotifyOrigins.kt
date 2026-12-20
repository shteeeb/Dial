package com.music.bitchord.data

/**
 * Which Spotify track each song that a Spotify page played stands for: the
 * song the page found for the track, by its id. The player's song fix uses
 * this to change the match of the Spotify track, not only of the song.
 *
 * Kept for this run only: a song restored into the player after a restart has
 * no entry, and its fix is the one of any YouTube Music song.
 */
object SpotifyOrigins {
    private const val LIMIT = 4_000

    private val byVideo = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean = size > LIMIT
    }

    /** Notes that the song [videoId] stands for the Spotify track [trackId]. The latest page to find it wins. */
    @Synchronized
    fun note(videoId: String, trackId: String) {
        if (videoId.isNotBlank() && trackId.isNotBlank()) byVideo[videoId] = trackId
    }

    /** The Spotify track the song [videoId] stands for, or null. */
    @Synchronized
    fun trackOf(videoId: String): String? = byVideo[videoId]
}
