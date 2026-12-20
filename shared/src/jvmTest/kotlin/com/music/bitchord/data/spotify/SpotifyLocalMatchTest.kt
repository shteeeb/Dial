package com.music.bitchord.data.spotify

import com.music.bitchord.data.model.Song
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The strict rule for the YouTube Music song of a Spotify local file. */
class SpotifyLocalMatchTest {
    private val wanted = SpotifyLocalMatch.Wanted(
        title = "Stygia",
        artist = "Two Feathers",
        album = "Warframe",
        durationSec = 245,
    )

    private fun song(
        title: String = "Stygia",
        artist: String = "Two Feathers",
        album: String? = "Warframe",
        duration: String? = "4:05",
        id: String = "v1",
    ) = Song(videoId = id, title = title, artist = artist, thumbnailUrl = null, albumName = album, durationText = duration)

    private fun sure(candidate: Song, want: SpotifyLocalMatch.Wanted = wanted): Boolean =
        runBlocking { SpotifyLocalMatch.pick(want, listOf(candidate)) { null } } != null

    @Test
    fun theSameSongIsASureMatch() {
        assertTrue(sure(song()))
    }

    @Test
    fun theTitleMustBeTheSameIgnoringCase() {
        assertTrue(sure(song(title = "STYGIA")))
        assertTrue(sure(song(title = "stygia")))
        assertFalse(sure(song(title = "Stygia (Live)")))
        assertFalse(sure(song(title = "Stygia Prime")))
        assertFalse(sure(song(title = "")))
        assertFalse(sure(song(), wanted.copy(title = "")))
    }

    @Test
    fun theArtistMustBeTheSameIgnoringCase() {
        assertTrue(sure(song(artist = "TWO FEATHERS")))
        assertTrue(sure(song(artist = "two feathers")))
        assertFalse(sure(song(artist = "Three Feathers")))
        assertFalse(sure(song(artist = "")))
        assertFalse(sure(song(), wanted.copy(artist = "")))
    }

    @Test
    fun everyArtistMustBeThereInAnyOrder() {
        val two = wanted.copy(artist = "Two Feathers, Bob Ross")
        assertTrue(sure(song(artist = "Bob Ross & Two Feathers"), two))
        assertTrue(sure(song(artist = "Bob Ross, Two Feathers"), two))
        // One artist of two is not the same song.
        assertFalse(sure(song(artist = "Two Feathers"), two))
        assertFalse(sure(song(artist = "Two Feathers, Bob Ross, Third One"), two))
    }

    @Test
    fun theRuntimeMayDifferByTwoSecondsEitherWay() {
        // 245 s wanted.
        assertTrue(sure(song(duration = "4:05")))
        assertTrue(sure(song(duration = "4:03")))
        assertTrue(sure(song(duration = "4:07")))
        assertFalse(sure(song(duration = "4:02")))
        assertFalse(sure(song(duration = "4:08")))
    }

    @Test
    fun aMissingRuntimeIsNotAMatch() {
        assertFalse(sure(song(duration = null)))
        assertFalse(sure(song(duration = "")))
        assertFalse(sure(song(), wanted.copy(durationSec = null)))
    }

    @Test
    fun theAlbumMustBeTheSameIgnoringCase() {
        assertTrue(sure(song(album = "WARFRAME")))
        assertTrue(sure(song(album = "warframe")))
        assertFalse(sure(song(album = "Warframe: Gold")))
        assertFalse(sure(song(album = "Another Album")))
    }

    @Test
    fun extraTextOnTheAlbumIsIgnored() {
        listOf(
            "Warframe (Remastered)",
            "Warframe (Remastered 2011)",
            "Warframe (Deluxe)",
            "Warframe (Deluxe Edition)",
            "Warframe [Bonus Tracks]",
            "Warframe - Remastered 2011",
            "Warframe - Deluxe Edition",
            "Warframe Deluxe Edition",
            "Warframe (Deluxe) [Remastered]",
        ).forEach { album ->
            assertTrue(sure(song(album = album)), "$album should match")
        }
        // It works from the Spotify side too.
        assertTrue(sure(song(album = "Warframe"), wanted.copy(album = "Warframe (Remastered 2011)")))
    }

    @Test
    fun aMissingAlbumOnEitherSideIsNotAMatch() {
        assertFalse(sure(song(album = null)))
        assertFalse(sure(song(album = "")))
        assertFalse(sure(song(), wanted.copy(album = null)))
        assertFalse(sure(song(), wanted.copy(album = "  ")))
        // An album that is only extra text says nothing.
        assertFalse(sure(song(album = "(Deluxe)")))
        assertFalse(sure(song(), wanted.copy(album = "(Deluxe Edition)")))
    }

    @Test
    fun accentsAreNotFolded() {
        val cafe = wanted.copy(title = "Café")
        assertTrue(sure(song(title = "Café"), cafe))
        assertTrue(sure(song(title = "CAFÉ"), cafe))
        assertFalse(sure(song(title = "Cafe"), cafe))
    }

    @Test
    fun anAlbumTheSearchRowLacksIsAskedFor() = runBlocking {
        val asked = mutableListOf<String>()
        val found = SpotifyLocalMatch.pick(wanted, listOf(song(album = null))) { candidate ->
            asked += candidate.videoId
            "Warframe (Deluxe Edition)"
        }
        assertEquals("v1", found?.videoId)
        assertEquals(listOf("v1"), asked)
        // The answer is wrong, or none comes: no match.
        assertNull(SpotifyLocalMatch.pick(wanted, listOf(song(album = null))) { "Other" })
        assertNull(SpotifyLocalMatch.pick(wanted, listOf(song(album = null))) { null })
    }

    @Test
    fun theAlbumIsNotAskedForWhenAnotherPartDiffers() = runBlocking {
        var asked = 0
        val found = SpotifyLocalMatch.pick(wanted, listOf(song(title = "Other", album = null), song(duration = "5:00", album = null))) {
            asked++
            "Warframe"
        }
        assertNull(found)
        assertEquals(0, asked)
    }

    @Test
    fun theFirstSureSongWins() = runBlocking {
        val found = SpotifyLocalMatch.pick(
            wanted,
            listOf(song(id = "wrong", album = "Other"), song(id = "right"), song(id = "later")),
        ) { null }
        assertEquals("right", found?.videoId)
    }

    @Test
    fun noCandidateIsNoMatch() = runBlocking {
        assertNull(SpotifyLocalMatch.pick(wanted, emptyList()) { null })
        // A local file with no album is never looked up.
        var asked = 0
        assertNull(SpotifyLocalMatch.pick(wanted.copy(album = null), listOf(song(album = null))) { asked++; "Warframe" })
        assertEquals(0, asked)
    }

    @Test
    fun theWantedSideComesFromTheSpotifyAnswerRoundedToASecond() {
        fun track(ms: Int, album: String? = "Warframe") = SpotifyTrack(
            id = "local:a:b:c:245", title = "Stygia", artist = "Two Feathers", album = album,
            durationMs = ms, imageUrl = null, uri = "spotify:local:a:b:c:245",
        )
        assertEquals(245, SpotifyLocalMatch.wantedOf(track(245_400)).durationSec)
        assertEquals(246, SpotifyLocalMatch.wantedOf(track(245_500)).durationSec)
        assertNull(SpotifyLocalMatch.wantedOf(track(0)).durationSec)
        assertNull(SpotifyLocalMatch.wantedOf(track(245_000, album = null)).album)
    }
}
