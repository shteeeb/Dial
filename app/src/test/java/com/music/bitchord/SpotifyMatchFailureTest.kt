package com.music.bitchord

import com.music.bitchord.data.SpotifyMatchStore
import com.music.bitchord.data.model.SPOTIFY_FAILED_PREFIX
import com.music.bitchord.data.model.SPOTIFY_MISSING_PREFIX
import com.music.bitchord.data.model.SPOTIFY_PENDING_PREFIX
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.isMatchFailed
import com.music.bitchord.data.model.isMatchMissing
import com.music.bitchord.data.model.isUnresolvedSpotify
import com.music.bitchord.data.rowsWithFound
import com.music.bitchord.data.spotify.SpotifyImporter
import com.music.bitchord.data.spotify.SpotifySearchPace
import com.music.bitchord.data.spotify.SpotifyTrack
import com.music.bitchord.data.spotifyTrackOfRow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** A search that YouTube Music does not answer is not a song that YouTube Music does not have. */
class SpotifyMatchFailureTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val track = SpotifyTrack(
        id = "t1",
        title = "Dağlarına Dargınım",
        artist = "Ufuk Uzun",
        album = "Dağlarına Dargınım",
        durationMs = 280_000,
        imageUrl = null,
        uri = "spotify:track:t1",
    )

    private fun row(id: String, title: String = "Song", artist: String = "Artist", length: String? = null) =
        Song(videoId = id, title = title, artist = artist, thumbnailUrl = null, durationText = length)

    private val hit = row("yt1", "Dağlarına Dargınım", "Ufuk Uzun", "4:41")

    @Test
    fun `a refused search is a failure, not a missing song`() = runBlocking {
        val answer = SpotifyImporter.lookUp(track, search = { _, _ -> Result.failure(IOException("403")) })
        assertTrue(answer.isFailure)
    }

    @Test
    fun `a search with no hits is a missing song`() = runBlocking {
        val answer = SpotifyImporter.lookUp(track, search = { _, _ -> Result.success(emptyList()) })
        assertTrue(answer.isSuccess)
        assertNull(answer.getOrThrow())
    }

    @Test
    fun `a Turkish song is matched a second off`() = runBlocking {
        val cover = row("yt2", "Dağlarına Dargınım", "Derva.", "4:12")
        val answer = SpotifyImporter.lookUp(
            track,
            search = { _, _ -> Result.success(listOf(SearchResult.Track(cover), SearchResult.Track(hit))) },
        )
        assertEquals("yt1", answer.getOrThrow()?.videoId)
    }

    @Test
    fun `only a song the listener asked for is searched with the account`() = runBlocking {
        val asked = mutableListOf<Boolean>()
        val search: suspend (String, Boolean) -> Result<List<SearchResult>> = { _, anonymous ->
            asked += anonymous
            if (anonymous) Result.failure(IOException("403")) else Result.success(listOf(SearchResult.Track(hit)))
        }
        assertTrue(SpotifyImporter.lookUp(track, asked = false, signedIn = { true }, search = search).isFailure)
        assertEquals(listOf(true), asked)

        asked.clear()
        val found = SpotifyImporter.lookUp(track, asked = true, signedIn = { true }, search = search)
        assertEquals("yt1", found.getOrThrow()?.videoId)
        assertEquals(listOf(true, false), asked)

        asked.clear()
        assertTrue(SpotifyImporter.lookUp(track, asked = true, signedIn = { false }, search = search).isFailure)
        assertEquals(listOf(true), asked)
    }

    @Test
    fun `a row with no answer cannot be queued, and is not called missing`() {
        val failed = row(SPOTIFY_FAILED_PREFIX + "t1")
        assertTrue(failed.isMatchFailed)
        assertTrue(failed.isUnresolvedSpotify)
        assertFalse(failed.isMatchMissing)
        assertEquals("t1", spotifyTrackOfRow(failed) { null })
    }

    @Test
    fun `a found song goes in every row that waits for its track, and in no other`() {
        val rows = listOf(
            row(SPOTIFY_FAILED_PREFIX + "t1"),
            row(SPOTIFY_PENDING_PREFIX + "t2"),
            row(SPOTIFY_PENDING_PREFIX + "t1"),
            row(SPOTIFY_MISSING_PREFIX + "t1"),
            row("other"),
        )
        assertEquals(listOf(hit, rows[1], hit, rows[3], rows[4]), rowsWithFound(rows, mapOf("t1" to hit)))
        assertSame(rows, rowsWithFound(rows, mapOf("t3" to hit)))
    }

    @Test
    fun `the first searches go at once and the rest at the pace`() {
        var time = 0L
        val pace = SpotifySearchPace({ time }, burst = 3, perSecond = 2.0)
        repeat(3) { assertEquals(0, pace.turn()) }
        assertEquals(500, pace.turn())
        time = 500
        assertEquals(0, pace.turn())
        assertEquals(500, pace.turn())
        // A new page gets no new burst.
        pace.begin()
        assertEquals(500, pace.turn())
        // Rest gives the burst back, and no more than that.
        time = 60_000
        repeat(3) { assertEquals(0, pace.turn()) }
        assertEquals(500, pace.turn())
    }

    @Test
    fun `searches that fail together are one failure, and the page stops after the last wait`() {
        var time = 0L
        val pace = SpotifySearchPace({ time }, burst = 20, perSecond = 10.0, waits = listOf(100, 200))
        time = 10
        repeat(6) { pace.failed(askedAt = 0) }
        assertEquals(100, pace.turn())
        time = 110
        // One at a time after a refusal.
        assertEquals(0, pace.turn())
        assertEquals(100, pace.turn())
        pace.failed(askedAt = 110)
        assertEquals(200, pace.turn())
        assertFalse(pace.ended)
        time = 310
        pace.failed(askedAt = 310)
        assertTrue(pace.ended)
        pace.begin()
        assertFalse(pace.ended)
    }

    @Test
    fun `an answer starts the waits again, but not one from before the wait`() {
        var time = 0L
        val pace = SpotifySearchPace({ time }, waits = listOf(100, 200))
        pace.failed(askedAt = 0)
        pace.answered(askedAt = 0)
        time = 100
        pace.failed(askedAt = 100)
        assertEquals(200, pace.turn())
        time = 300
        pace.answered(askedAt = 300)
        pace.failed(askedAt = 300)
        assertEquals(100, pace.turn())
    }

    @Test
    fun `a song found before is not searched for again, until it is old`() = runBlocking {
        var time = 1_000L
        val file = File(folder.root, "matches.json")
        val store = SpotifyMatchStore(file, now = { time })
        store.keep("t1", hit.copy(albumName = "Dağlarına Dargınım", isExplicit = false))
        store.write()

        SpotifyImporter.memory = SpotifyMatchStore(file, now = { time })
        try {
            var searches = 0
            val search: suspend (String, Boolean) -> Result<List<SearchResult>> = { _, _ ->
                searches++
                Result.success(emptyList())
            }
            val found = SpotifyImporter.lookUp(track, search = search).getOrThrow()
            assertEquals("yt1", found?.videoId)
            assertEquals("Dağlarına Dargınım", found?.albumName)
            assertEquals("4:41", found?.durationText)
            assertEquals(0, searches)

            time += SpotifyMatchStore.KEPT_MS + 1
            assertNull(SpotifyImporter.lookUp(track, search = search).getOrThrow())
            assertEquals(1, searches)
        } finally {
            SpotifyImporter.memory = null
        }
    }

    @Test
    fun `the video a page found before is enough, and a match made by a like is kept`() = runBlocking {
        val videos = mapOf("t1" to "abcdefghijk", "t2" to "content://media/7")
        val store = SpotifyMatchStore(File(folder.root, "likes.json"), videosOf = { ids -> videos.filterKeys { it in ids } })
        val song = store.songsFor(listOf(track, track.copy(id = "t2")))
        assertEquals(setOf("t1"), song.keys)
        assertEquals("abcdefghijk", song["t1"]?.videoId)
        assertEquals("Ufuk Uzun", song["t1"]?.artist)

        store.note("t1", hit)
        assertEquals("yt1", store.songsFor(listOf(track))["t1"]?.videoId)
        // One that is kept already stays.
        store.note("t1", hit.copy(videoId = "yt9"))
        assertEquals("yt1", store.songsFor(listOf(track))["t1"]?.videoId)
    }

    @Test
    fun `a search that found a song keeps it, and a failed one keeps nothing`() = runBlocking {
        SpotifyImporter.memory = SpotifyMatchStore(File(folder.root, "kept.json"))
        try {
            SpotifyImporter.lookUp(track, search = { _, _ -> Result.failure(IOException("403")) })
            assertTrue(SpotifyImporter.known(listOf(track)).isEmpty())
            SpotifyImporter.lookUp(track, search = { _, _ -> Result.success(listOf(SearchResult.Track(hit))) })
            assertEquals("yt1", SpotifyImporter.known(listOf(track))["t1"]?.videoId)
        } finally {
            SpotifyImporter.memory = null
        }
    }
}
