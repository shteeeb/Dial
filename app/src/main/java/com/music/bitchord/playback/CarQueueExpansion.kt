package com.music.bitchord.playback

/**
 * The queue that a car builds from one tapped song.
 *
 * Android Auto lists the songs of a folder (a playlist, Liked, Downloads) and
 * sends only the tapped song back to the session. Without help the queue holds
 * one item, so the car shows no next button. [expandFromFolder] gives the
 * session the whole folder, started at the tapped song.
 */
internal data class ExpandedQueue<T>(val items: List<T>, val startIndex: Int)

/** The most songs one tap puts in the queue. A very long folder is cut around the tapped song. */
internal const val CAR_QUEUE_MAX = 500

/** How many songs before the tapped one stay in a cut queue, so "previous" still works. */
private const val CAR_QUEUE_BEHIND = 50

/**
 * Returns [folder] with the start on [tappedId], or null when [tappedId] is not
 * in [folder] (then the caller keeps the single song it got).
 */
internal fun <T> expandFromFolder(
    folder: List<T>,
    idOf: (T) -> String,
    tappedId: String,
): ExpandedQueue<T>? {
    val tapped = folder.indexOfFirst { idOf(it) == tappedId }
    if (tapped < 0) return null
    if (folder.size <= CAR_QUEUE_MAX) return ExpandedQueue(folder, tapped)
    val from = (tapped - CAR_QUEUE_BEHIND).coerceAtLeast(0)
    val to = (from + CAR_QUEUE_MAX).coerceAtMost(folder.size)
    return ExpandedQueue(folder.subList(from, to), tapped - from)
}
