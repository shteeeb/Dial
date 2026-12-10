package com.music.bitchord.data

/**
 * What the last full reads of the library saw, kept on disk (see
 * [LibraryDiskCache]), so the next launch can tell whether anything changed.
 *
 * The head of a list is its first page: a new like, or a new song, is at the
 * top of its list.
 */
data class LibraryMeta(
    /** The ids of Liked Music's first page at the last full read of it. */
    val likedHead: List<String> = emptyList(),
    /** When that read was, on the wall clock. */
    val likedFullAtMs: Long = 0,
)

/**
 * Whether a list has to be read in full again, or the copy on disk still
 * stands for it. It does while the list's first page is the same as at the
 * last full read, and for a day at the most: a change further down the list,
 * made on another device, is seen then, or at once on a pull to refresh.
 *
 * Pure, so every rule here is tested without a device.
 */
object LibraryFreshness {
    const val FULL_READ_EVERY_MS = 24 * 60 * 60_000L

    fun likedUnchanged(meta: LibraryMeta?, head: List<String>, now: Long): Boolean =
        meta != null && unchanged(meta.likedHead, meta.likedFullAtMs, head, now)

    private fun unchanged(kept: List<String>, fullAtMs: Long, head: List<String>, now: Long): Boolean =
        // A clock moved back makes the age negative: read again.
        head.isNotEmpty() && head == kept && now - fullAtMs in 0 until FULL_READ_EVERY_MS
}
