package com.music.bitchord.data.spotify

/**
 * When the searches of one Spotify page wait, and when they end.
 *
 * A page asks YouTube Music for each of its songs, several at a time. When
 * YouTube Music refuses, or the network is gone, all of them fail together,
 * and to go on at the same speed only gets the rest refused too. So a failure
 * holds every search of the page for a while, longer each time, and after the
 * last of [waits] the page stops asking.
 *
 * Pure: the clock is passed in, in milliseconds.
 */
class SpotifyMatchPause(
    private val now: () -> Long,
    private val waits: List<Long> = listOf(2_000L, 10_000L, 30_000L),
) {
    private var until = Long.MIN_VALUE
    private var step = 0

    /** The page has stopped asking. */
    @Volatile
    var ended = false
        private set

    /** How long a search has to wait before it may ask; 0 is not at all. */
    @Synchronized
    fun remaining(): Long = if (until == Long.MIN_VALUE) 0 else (until - now()).coerceAtLeast(0)

    /** A search that began at [askedAt] got an answer. One from before the pause says nothing about now. */
    @Synchronized
    fun answered(askedAt: Long) {
        if (askedAt >= until) step = 0
    }

    /** A search that began at [askedAt] failed. The ones that fail beside it count as one failure. */
    @Synchronized
    fun failed(askedAt: Long) {
        if (ended || askedAt < until) return
        if (step == waits.size) {
            ended = true
        } else {
            until = now() + waits[step++]
        }
    }
}
