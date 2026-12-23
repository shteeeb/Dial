package com.music.bitchord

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
import com.music.bitchord.data.spotify.SpotifyMatchPause
import com.music.bitchord.data.spotify.SpotifyTrack
import com.music.bitchord.data.spotifyTrackOfRow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** A search that YouTube Music does not answer is not a song that YouTube Music does not have. */
class SpotifyMatchFailureTest {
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
        assertEquals(listOf(hit, rows[1], hit, rows[3], rows[4]), rowsWithFound(rows, "t1", hit))
        assertSame(rows, rowsWithFound(rows, "t3", hit))
    }

    @Test
    fun `searches that fail together are one failure, and the page stops after the last wait`() {
        var time = 0L
        val pause = SpotifyMatchPause({ time }, listOf(100, 200))
        assertEquals(0, pause.remaining())
        time = 10
        repeat(6) { pause.failed(askedAt = 0) }
        assertEquals(100, pause.remaining())
        time = 110
        assertEquals(0, pause.remaining())
        pause.failed(askedAt = 110)
        assertEquals(200, pause.remaining())
        assertFalse(pause.ended)
        time = 310
        pause.failed(askedAt = 310)
        assertTrue(pause.ended)
    }

    @Test
    fun `an answer starts the waits again, but not one from before the pause`() {
        var time = 0L
        val pause = SpotifyMatchPause({ time }, listOf(100, 200))
        pause.failed(askedAt = 0)
        pause.answered(askedAt = 0)
        time = 100
        pause.failed(askedAt = 100)
        assertEquals(200, pause.remaining())
        time = 300
        pause.answered(askedAt = 300)
        pause.failed(askedAt = 300)
        assertEquals(100, pause.remaining())
    }
}
