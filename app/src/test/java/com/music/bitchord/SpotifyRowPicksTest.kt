package com.music.bitchord

import com.music.bitchord.data.LocalLinks
import com.music.bitchord.data.SpotifyDeviceLinks
import com.music.bitchord.data.changedPicks
import com.music.bitchord.data.model.SPOTIFY_MISSING_PREFIX
import com.music.bitchord.data.model.SPOTIFY_PENDING_PREFIX
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.isUnresolvedSpotify
import com.music.bitchord.data.queuedFilePick
import com.music.bitchord.data.rowsFromPlayback
import com.music.bitchord.data.rowsWithPicks
import com.music.bitchord.data.spotify.SPOTIFY_PAGE_PREFIX
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** A pick made by hand reaches the rows of a Spotify page that is up already. */
class SpotifyRowPicksTest {
    private fun row(id: String, title: String = id) = Song(videoId = id, title = title, artist = "Artist", thumbnailUrl = null)

    private val file = Song(
        videoId = "content://media/external/audio/media/7",
        title = "File Title",
        artist = "File Artist",
        thumbnailUrl = "content://media/external/audio/albumart/3",
        durationText = "4:05",
        localUri = "content://media/external/audio/media/7",
    )

    private val localId = "local:Two+Feathers:Warframe:Stygia:245"

    private val noOrigin: (String) -> String? = { null }

    @Test
    fun `a row with no match becomes the file picked for it, and can then be played`() {
        val rows = listOf(row("abc"), row(SPOTIFY_MISSING_PREFIX + localId))
        val next = rowsWithPicks(rows, setOf(localId), noOrigin) { file }
        assertSame(rows[0], next[0])
        assertEquals(file, next[1])
        assertFalse(next[1].isUnresolvedSpotify)
    }

    @Test
    fun `a row still waiting for its search takes the pick at once`() {
        val next = rowsWithPicks(listOf(row(SPOTIFY_PENDING_PREFIX + "t1")), setOf("t1"), noOrigin) { file }
        assertEquals(listOf(file), next)
    }

    @Test
    fun `a matched row takes a new pick for the track it stands for`() {
        val origins = mapOf("wrongSong" to "t1", "otherSong" to "t2")
        val rows = listOf(row("wrongSong"), row("otherSong"))
        val next = rowsWithPicks(rows, setOf("t1"), origins::get) { file }
        assertEquals(file, next[0])
        assertSame(rows[1], next[1])
    }

    @Test
    fun `a matched row is replaced where it stands, and the list does not grow`() {
        val rows = listOf(row("first"), row("oldMatch"), row("last"))
        val next = rowsWithPicks(rows, setOf("t1"), mapOf("oldMatch" to "t1")::get) { file }
        assertEquals(listOf("first", file.videoId, "last"), next.map { it.videoId })
        // The player still lists the old song: a Spotify page does not take it back as one more row.
        assertEquals(emptyList<Song>(), rowsFromPlayback(SPOTIFY_PAGE_PREFIX + "p", next, rows))
    }

    @Test
    fun `other playlist pages still take the songs the player has read further`() {
        val gained = rowsFromPlayback("VLp", listOf(row("a")), listOf(row("a"), row("b"), row("b")))
        assertEquals(listOf("b"), gained.map { it.videoId })
    }

    @Test
    fun `a queued entry of a Spotify page becomes the file, and keeps its place in the queue`() {
        val entry = row("oldMatch").copy(queueEntryId = "q7", playbackSourceId = SPOTIFY_PAGE_PREFIX + "p")
        val origins = mapOf("oldMatch" to "t1")
        val pick = queuedFilePick(entry, setOf("t1"), origins::get) { file }!!
        assertEquals(file.localUri, pick.localUri)
        assertEquals("q7", pick.queueEntryId)
        assertEquals(entry.playbackSourceId, pick.playbackSourceId)

        // Not for another track, not for a song queued from elsewhere, not for the file itself.
        assertNull(queuedFilePick(entry, setOf("t2"), origins::get) { file })
        assertNull(queuedFilePick(entry.copy(playbackSourceId = "VLp"), setOf("t1"), origins::get) { file })
        assertNull(queuedFilePick(pick, setOf("t1"), { "t1" }) { file })
    }

    @Test
    fun `the list is left as it is where no row changes`() {
        val rows = listOf(row("abc"), row(SPOTIFY_MISSING_PREFIX + "t1"))
        assertSame(rows, rowsWithPicks(rows, setOf("t9"), noOrigin) { file })
        // Nothing to put there: the row keeps its state.
        assertSame(rows, rowsWithPicks(rows, setOf("t1"), noOrigin) { null })
    }

    @Test
    fun `a pick counts as changed when it is new or another one, not when it is let go`() {
        val before = mapOf<String, Any>("kept" to "a", "swapped" to "b", "gone" to "c")
        val after = mapOf<String, Any>("kept" to "a", "swapped" to "d", "new" to "e")
        assertEquals(setOf("swapped", "new"), changedPicks(before, after))
    }

    @Test
    fun `the picks name the file of a Spotify local file, and the song that takes its place`() = runBlocking {
        val id = "local:A:B:C:100"
        LocalLinks.linkSpotify(id, row("ytSong"))
        assertEquals("ytSong", (LocalLinks.spotifyPicks.first()[id] as LocalLinks.Link).videoId)

        assertTrue(LocalLinks.linkSpotifyFile(id, file))
        val entry = LocalLinks.spotifyPicks.first()[id] as SpotifyDeviceLinks.Entry
        assertEquals(file.localUri, entry.uri)
        assertEquals(file.localUri, entry.toSong().localUri)
        assertFalse(entry.toSong().isUnresolvedSpotify)

        LocalLinks.linkSpotify(id, row("ytSong2"))
        assertEquals("ytSong2", (LocalLinks.spotifyPicks.first()[id] as LocalLinks.Link).videoId)
        assertNull(SpotifyDeviceLinks.songFor(id))
        LocalLinks.unlinkSpotify(id)
    }
}
