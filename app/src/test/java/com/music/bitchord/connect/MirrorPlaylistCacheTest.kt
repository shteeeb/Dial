package com.music.bitchord.connect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class MirrorPlaylistCacheTest {

    private val cache = MirrorPlaylistCache<String>()
    private fun build(songs: List<String>, current: Int, duration: Long) = { songs.mapIndexed { i, s -> if (i == current) "$s@$duration" else s } }

    @Test
    fun `a heartbeat with the same queue, item and duration makes nothing`() {
        val songs = listOf("a", "b", "b") // the same track twice
        val first = cache.get(songs, 1, 200_000L, build(songs, 1, 200_000L))
        repeat(10) { assertSame(first, cache.get(songs, 1, 200_000L, build(songs, 1, 200_000L))) }
        assertEquals(1, cache.builds)
    }

    @Test
    fun `a new queue message, a seek to another item or a new duration makes it again`() {
        val songs = listOf("a", "b", "b")
        cache.get(songs, 1, 200_000L, build(songs, 1, 200_000L))
        // The duplicate track is current now: a new current index.
        assertEquals(listOf("a", "b", "b@200000"), cache.get(songs, 2, 200_000L, build(songs, 2, 200_000L)))
        // The duration became known.
        assertEquals(listOf("a", "b", "b@201000"), cache.get(songs, 2, 201_000L, build(songs, 2, 201_000L)))
        // A new message with equal content (a window shift or reconnect sends a new one): still made again.
        val moved = listOf("a", "b", "b")
        cache.get(moved, 2, 201_000L, build(moved, 2, 201_000L))
        assertEquals(4, cache.builds)
    }
}
