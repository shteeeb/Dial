package com.music.bitchord.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarQueueExpansionTest {
    private fun ids(n: Int) = (0 until n).map { "song$it" }

    @Test
    fun tappedSongStartsTheWholeFolder() {
        val folder = ids(5)
        val queue = expandFromFolder(folder, { it }, "song2")!!
        assertEquals(folder, queue.items)
        assertEquals(2, queue.startIndex)
    }

    @Test
    fun songOutsideTheFolderIsLeftAlone() {
        assertNull(expandFromFolder(ids(5), { it }, "other"))
    }

    @Test
    fun emptyFolderIsLeftAlone() {
        assertNull(expandFromFolder(emptyList<String>(), { it }, "song0"))
    }

    @Test
    fun longFolderIsCutAroundTheTappedSong() {
        val folder = ids(5000)
        val queue = expandFromFolder(folder, { it }, "song2000")!!
        assertEquals(CAR_QUEUE_MAX, queue.items.size)
        assertEquals("song2000", queue.items[queue.startIndex])
        assertEquals(50, queue.startIndex)
    }

    @Test
    fun longFolderTappedNearTheEndKeepsTheEnd() {
        val folder = ids(5000)
        val queue = expandFromFolder(folder, { it }, "song4999")!!
        assertEquals("song4999", queue.items[queue.startIndex])
        assertEquals("song4999", queue.items.last())
    }

    @Test
    fun longFolderTappedAtTheStartKeepsTheStart() {
        val queue = expandFromFolder(ids(5000), { it }, "song3")!!
        assertEquals(3, queue.startIndex)
        assertEquals("song0", queue.items.first())
    }
}
