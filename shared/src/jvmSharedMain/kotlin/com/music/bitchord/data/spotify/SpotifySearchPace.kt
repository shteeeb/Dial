package com.music.bitchord.data.spotify

import kotlin.math.ceil
import kotlin.math.min

/**
 * How fast the songs of Spotify pages are searched for on YouTube Music.
 *
 * A page needs one search for each of its songs. More than a thousand of them
 * as fast as they go made YouTube refuse the network ("automated queries"),
 * and every song after that was refused too. So the first [burst] searches go
 * at once, enough for the rows on the screen, and the rest at [perSecond].
 *
 * A search that is refused holds all of them for a while, longer each time,
 * and after the last of [waits] the page stops asking.
 *
 * Shared by all pages: the limit is the network's, not a page's. Pure: the
 * clock is passed in, in milliseconds.
 */
class SpotifySearchPace(
    private val now: () -> Long,
    private val burst: Int = 20,
    private val perSecond: Double = 3.0,
    private val waits: List<Long> = listOf(2_000L, 10_000L, 30_000L),
) {
    private var turns = burst.toDouble()
    private var countedAt = now()
    private var until = Long.MIN_VALUE
    private var step = 0

    /** The pages have stopped asking, until [begin]. */
    @Volatile
    var ended = false
        private set

    /** A page starts to ask: it gets all of the waits again, but not a new burst. */
    @Synchronized
    fun begin() {
        ended = false
        step = 0
    }

    /** Takes a turn to search: 0 where it is taken, else how long to wait before asking for one again. */
    @Synchronized
    fun turn(): Long {
        val t = now()
        if (t < until) return until - t
        turns = min(burst.toDouble(), turns + (t - countedAt) * perSecond / 1000)
        countedAt = t
        if (turns >= 1) {
            turns -= 1
            return 0
        }
        return ceil((1 - turns) * 1000 / perSecond).toLong().coerceAtLeast(1)
    }

    /** A search that began at [askedAt] got an answer. One from before the wait says nothing about now. */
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
            return
        }
        until = now() + waits[step++]
        // No burst after a refusal: one at a time from there.
        turns = 1.0
        countedAt = until
    }
}
