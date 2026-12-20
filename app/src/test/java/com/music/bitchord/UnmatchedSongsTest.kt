package com.music.bitchord

import com.music.bitchord.data.playlistsync.RemoteEntry
import com.music.bitchord.data.playlistsync.SPOTIFY_TRACK_PREFIX
import com.music.bitchord.data.playlistsync.SyncService
import com.music.bitchord.data.playlistsync.SyncSong
import com.music.bitchord.data.playlistsync.SyncTarget
import com.music.bitchord.data.playlistsync.asSyncRow
import com.music.bitchord.data.playlistsync.entriesOfSongs
import com.music.bitchord.data.playlistsync.remoteIdOf
import com.music.bitchord.data.playlistsync.removeSongs
import com.music.bitchord.data.spotify.SpotifyTrack
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Taking songs that have no match out of a playlist, and the ids that needs. */
class UnmatchedSongsTest {

    /** A playlist held in memory: each row is its song's id; a row's entry id is "e" and its place. */
    private class Fake(vararg start: String) : SyncTarget {
        val songs = start.toMutableList()
        var removeCalls = 0
        override val service = SyncService.SPOTIFY
        override val connected = true
        override suspend fun playlistNamed(name: String): String? = null
        override suspend fun find(song: SyncSong): String? = null
        override suspend fun create(name: String, trackIds: List<String>) = "p"
        override suspend fun entries(playlistId: String) = songs.mapIndexed { i, id -> RemoteEntry("e$i-$id", id) }
        override suspend fun add(playlistId: String, trackIds: List<String>) {
            songs += trackIds
        }
        override suspend fun remove(playlistId: String, entries: List<RemoteEntry>) {
            removeCalls++
            val gone = entries.map { it.entryId }.toSet()
            val kept = songs.mapIndexedNotNull { i, id -> id.takeUnless { "e$i-$id" in gone } }
            songs.clear()
            songs += kept
        }
        override suspend fun reorder(playlistId: String, current: List<RemoteEntry>, wanted: List<RemoteEntry>) = Unit
        override suspend fun delete(playlistId: String) = Unit
    }

    private val local = "spotify:local:Two+Feathers:Warframe:Stygia:245"

    @Test
    fun `a spotify local file is named by its uri, a track by its track id`() {
        val file = SpotifyTrack(
            id = "local:Two+Feathers:Warframe:Stygia:245", title = "Stygia", artist = "Two Feathers",
            album = null, durationMs = 245_000, imageUrl = null, uri = local,
        ).asSyncRow()
        assertEquals(local, remoteIdOf(SyncService.SPOTIFY, file.videoId))
        assertEquals("spotify:track:abc", remoteIdOf(SyncService.SPOTIFY, SPOTIFY_TRACK_PREFIX + "abc"))
        // YouTube Music rows are named by their video id already.
        assertEquals("vid1", remoteIdOf(SyncService.YOUTUBE_MUSIC, "vid1"))
    }

    @Test
    fun `only the named songs are taken, every row of each`() {
        val rows = listOf("a", local, "b", local).mapIndexed { i, id -> RemoteEntry("e$i", id) }
        assertEquals(listOf("e1", "e3"), entriesOfSongs(rows, listOf(local)).map { it.entryId })
        assertTrue(entriesOfSongs(rows, listOf("zzz")).isEmpty())
        assertTrue(entriesOfSongs(rows, emptyList()).isEmpty())
    }

    @Test
    fun `a song the sync matched is never taken, whatever is asked`() {
        val rows = listOf("a", "b").mapIndexed { i, id -> RemoteEntry("e$i", id) }
        assertEquals(listOf("e1"), entriesOfSongs(rows, listOf("a", "b"), keep = listOf("a")).map { it.entryId })
    }

    @Test
    fun `removing leaves every other song in place`() = runBlocking {
        val target = Fake("a", local, "b")
        assertEquals(1, removeSongs(target, "p", listOf(local)))
        assertEquals(listOf("a", "b"), target.songs)
    }

    @Test
    fun `a second try finds nothing to remove and changes nothing`() = runBlocking {
        val target = Fake("a", local)
        removeSongs(target, "p", listOf(local))
        assertEquals(0, removeSongs(target, "p", listOf(local)))
        assertEquals(1, target.removeCalls)
        assertEquals(listOf("a"), target.songs)
    }

    @Test
    fun `matched songs stay in a playlist even when they are asked for`() = runBlocking {
        val target = Fake("a", "b")
        assertEquals(1, removeSongs(target, "p", listOf("a", "b"), keep = listOf("a")))
        assertEquals(listOf("a"), target.songs)
    }
}
