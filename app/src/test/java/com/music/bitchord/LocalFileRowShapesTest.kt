package com.music.bitchord

import com.music.bitchord.data.model.Song
import com.music.bitchord.data.playlistsync.asSyncRow
import com.music.bitchord.data.playlistsync.sureLocalMatch
import com.music.bitchord.data.playlistsync.syncSides
import com.music.bitchord.data.playlistsync.toSyncSong
import com.music.bitchord.data.spotify.parseTrackPage
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/**
 * Each known shape of a Spotify local file, from the answer's JSON to the sync
 * page's "Local files" list and the strict match. The JSON files are the shared
 * module's test fixtures.
 */
class LocalFileRowShapesTest {
    private val shapes = listOf(
        "local-full", "local-empty-artist", "local-missing-album", "local-missing-duration", "local-uri-only",
    )

    private fun fixtures(): File = listOf("../shared", "shared")
        .map { File("$it/src/jvmTest/resources/spotify") }
        .first { it.isDirectory }

    /** The sync page's row of the one track in the fixture [name]. */
    private fun row(name: String): Song {
        val root = Json.parseToJsonElement(File(fixtures(), "$name.json").readText()).jsonObject
        return parseTrackPage(root).first.single().asSyncRow()
    }

    @Test
    fun `every local shape is listed under Local files`() {
        val rows = shapes.map { row(it) }
        val sides = syncSides(emptyMap(), youTube = emptyList(), remote = rows + row("playlist-track"))
        assertEquals(rows.map { it.videoId }, sides.localFiles.map { it.videoId })
        assertEquals(listOf("spotify:track:0000000000000000000001"), sides.notOnYouTube.map { it.videoId })
    }

    @Test
    fun `a playlist track has a runtime on the sync page`() {
        assertEquals("3:35", row("playlist-track").durationText)
    }

    @Test
    fun `the sync matches only the shapes that hold all four parts`() = runBlocking {
        suspend fun matched(name: String): Boolean {
            val file = row(name)
            // A search that answers with the very same tags, and fills what the file lacks.
            val candidate = file.copy(
                videoId = "found",
                artist = file.artist.ifEmpty { "Someone" },
                albumName = file.albumName ?: "Some Album",
                durationText = file.durationText ?: "2:21",
            )
            return sureLocalMatch(file.toSyncSong(), listOf(candidate)) != null
        }
        assertEquals(listOf("local-full", "local-uri-only"), shapes.filter { matched(it) })
    }

    @Test
    fun `the rows keep what the file said`() {
        val full = row("local-full")
        assertEquals(Triple("Home Band", "Basement Tapes", "2:21"), Triple(full.artist, full.albumName, full.durationText))
        assertEquals("", row("local-empty-artist").artist)
        assertNull(row("local-missing-album").albumName)
        assertNull(row("local-missing-duration").durationText)
        assertNotNull(row("local-uri-only").albumName)
    }
}
