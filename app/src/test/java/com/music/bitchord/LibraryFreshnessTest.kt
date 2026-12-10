package com.music.bitchord

import com.music.bitchord.data.LibraryFreshness
import com.music.bitchord.data.LibraryMeta
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryFreshnessTest {
    private val now = 1_800_000_000_000L
    private val hour = 60 * 60_000L
    private val head = listOf("a", "b", "c")
    private val liked = LibraryMeta(likedHead = head, likedFullAtMs = now - hour)

    @Test
    fun `the same first page a short time after a full read is unchanged`() {
        assertTrue(LibraryFreshness.likedUnchanged(liked, head, now))
    }

    @Test
    fun `a new like at the top, or another order, is a change`() {
        assertFalse(LibraryFreshness.likedUnchanged(liked, listOf("new", "a", "b"), now))
        assertFalse(LibraryFreshness.likedUnchanged(liked, listOf("b", "a", "c"), now))
    }

    @Test
    fun `an empty first page or no record is read`() {
        assertFalse(LibraryFreshness.likedUnchanged(LibraryMeta(likedFullAtMs = now), emptyList(), now))
        assertFalse(LibraryFreshness.likedUnchanged(null, head, now))
    }

    @Test
    fun `a full read is due after a day`() {
        val day = LibraryFreshness.FULL_READ_EVERY_MS
        assertTrue(LibraryFreshness.likedUnchanged(liked.copy(likedFullAtMs = now - day + 1), head, now))
        assertFalse(LibraryFreshness.likedUnchanged(liked.copy(likedFullAtMs = now - day), head, now))
    }

    @Test
    fun `a clock moved back reads again`() {
        assertFalse(LibraryFreshness.likedUnchanged(liked.copy(likedFullAtMs = now + hour), head, now))
    }
}
