package com.music.bitchord.data.spotify

import com.music.bitchord.data.DebugLog
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The rows of a playlist as Spotify's web player query sends them, each in a
 * file under resources/spotify. The shapes follow real answers that other
 * projects have written down; the names in them are made up.
 */
class SpotifyRowShapesTest {
    private fun row(name: String): SpotifyTrack {
        val text = javaClass.getResource("/spotify/$name.json")!!.readText()
        return parseTrackPage(Json.parseToJsonElement(text).jsonObject).first.single()
    }

    /** The song of the search that is the file's own tags, with [duration] as its runtime. */
    private fun same(track: SpotifyTrack, duration: String) = Song(
        videoId = "v", title = track.title, artist = track.artist, thumbnailUrl = null,
        albumName = track.album, durationText = duration,
    )

    private fun sure(track: SpotifyTrack, candidate: Song): Boolean = runBlocking {
        SpotifyLocalMatch.pick(SpotifyLocalMatch.wantedOf(track), listOf(candidate)) { null }
    } != null

    @Test
    fun aPlaylistTrackHasItsRuntime() {
        val track = row("playlist-track")
        assertEquals("Catalogue Song", track.title)
        assertEquals("Catalogue Artist", track.artist)
        assertEquals("Catalogue Album", track.album)
        assertEquals(215484, track.durationMs)
        assertEquals(false, track.isLocalFile)
    }

    @Test
    fun aLocalFileWithEveryTag() {
        val track = row("local-full")
        assertTrue(track.isLocalFile)
        assertEquals("Two Word Title", track.title)
        assertEquals("Home Band", track.artist)
        assertEquals("Basement Tapes", track.album)
        assertEquals(141000, track.durationMs)
        assertEquals("local:Home+Band:Basement+Tapes:Two+Word+Title:141", track.id)
        assertEquals("local-full", track.uid)
        assertTrue(sure(track, same(track, "2:21")))
        assertFalse(sure(track, same(track, "2:30")))
    }

    @Test
    fun aLocalFileWithNoArtistAndNoAlbumIsNeverASureMatch() {
        val track = row("local-empty-artist")
        assertTrue(track.isLocalFile)
        assertEquals("Untagged (3) Poems", track.title)
        assertEquals("", track.artist)
        assertNull(track.album)
        assertEquals(141000, track.durationMs)
        assertFalse(sure(track, same(track, "2:21").copy(artist = "Someone", albumName = "Some Album")))
    }

    @Test
    fun aLocalFileWithNoAlbumIsNeverASureMatch() {
        val track = row("local-missing-album")
        assertEquals("Home Band", track.artist)
        assertNull(track.album)
        assertFalse(sure(track, same(track, "2:21").copy(albumName = "Basement Tapes")))
    }

    @Test
    fun aLocalFileWithNoLengthIsNeverASureMatch() {
        val track = row("local-missing-duration")
        assertEquals("Basement Tapes", track.album)
        assertEquals(0, track.durationMs)
        assertFalse(sure(track, same(track, "2:21")))
    }

    @Test
    fun aRowThatHoldsOnlyTheUriIsReadFromIt() {
        val track = row("local-uri-only")
        assertTrue(track.isLocalFile)
        assertEquals("Rock & Roll + One", track.title)
        assertEquals("Café Band", track.artist)
        assertEquals("Live: Part 1", track.album)
        assertEquals(65000, track.durationMs)
        assertTrue(sure(track, same(track, "1:05")))
    }

    @Test
    fun theUriIsReadOnlyWhereAllFourPartsAreThere() {
        assertNotNull(spotifyLocalTags("spotify:local:A:B:C:1"))
        assertEquals(SpotifyLocalTags("A B", "C", "D", 9), spotifyLocalTags("spotify:local:A+B:C:D:9"))
        listOf(
            "spotify:local:::Title:141",
            "spotify:local:Artist::Title:141",
            "spotify:local:Artist:Album::141",
            "spotify:local:Artist:Album:Title:",
            "spotify:local:Artist:Album:Title:0",
            "spotify:local:Artist:Album:Title:soon",
            "spotify:local:Artist:Album:Title",
            "spotify:local:Artist:Album:Title:1:2",
            "spotify:local:+:Album:Title:5",
            "spotify:local:%zz:Album:Title:5",
            "spotify:track:abc",
        ).forEach { uri -> assertNull(spotifyLocalTags(uri), uri) }
    }

    @Test
    fun aRowWithNoNameAndAPartMissingFromItsUriIsDropped() {
        val root = Json.parseToJsonElement(
            """{"data":{"playlistV2":{"content":{"totalCount":1,"items":[
              {"itemV2":{"data":{"__typename":"LocalTrack","uri":"spotify:local:::Title:5"}}}]}}}}""",
        ).jsonObject
        val (tracks, total, raw) = parseTrackPage(root)
        assertEquals(emptyList(), tracks)
        assertEquals(1, total)
        assertEquals(1, raw)
    }

    @Test
    fun theLogSaysWhichFieldsWereThereAndNoneOfTheirWords() {
        val lines = mutableListOf<String>()
        val before = DebugLog.sink
        DebugLog.sink = DebugLog.Sink { _, tag, message, _ -> if (tag == "DialSpotify") lines += message }
        try {
            row("local-missing-album")
        } finally {
            DebugLog.sink = before
        }
        assertEquals(
            "local file row: type=LocalTrack title=yes artist=yes album=no length=yes uriParts=4 " +
                "(artist=yes album=no title=yes length=yes)",
            lines.first(),
        )
        assertEquals("playlist page: rows=1 localFiles=1 withoutLength=0", lines.last())
        lines.forEach { line ->
            assertFalse(line.contains("Home") || line.contains("Word"), line)
        }
    }
}
