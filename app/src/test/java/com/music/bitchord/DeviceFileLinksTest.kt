package com.music.bitchord

import com.music.bitchord.data.DeviceFileSearch
import com.music.bitchord.data.SpotifyDeviceLinks
import com.music.bitchord.data.SpotifyOrigins
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.playlistsync.isSpotifyLocalRow
import com.music.bitchord.data.playlistsync.isSpotifyRowId
import com.music.bitchord.data.playlistsync.pairOf
import com.music.bitchord.data.playlistsync.rematched
import com.music.bitchord.data.playlistsync.syncSides
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spotify songs tied to files of the device: the search of the music folder, the stored link, the sync page's lists. */
class DeviceFileLinksTest {
    private fun file(id: Int, title: String, artist: String, album: String? = null) = Song(
        videoId = "content://media/external/audio/media/$id",
        title = title,
        artist = artist,
        thumbnailUrl = null,
        albumName = album,
        durationText = "3:05",
        localUri = "content://media/external/audio/media/$id",
    )

    private fun row(id: String) = Song(videoId = id, title = id, artist = "", thumbnailUrl = null)

    private val local = "spotify:local:Two+Feathers:Warframe:Stygia:245"

    @Test
    fun `the folder search finds a file by words of its title and artist`() {
        val files = listOf(
            file(1, "Stygia", "Two Feathers", "Warframe"),
            file(2, "Other Song", "Someone Else"),
            file(3, "Stygia (Live)", "Another Band"),
        )
        fun ids(query: String) = DeviceFileSearch.search(files, query).map { it.videoId.substringAfterLast('/').toInt() }
        // The title and the artist: only the file that has them.
        assertEquals(listOf(1), ids("Stygia Two Feathers"))
        // The title alone: the file with just that title first, then the other with it in a longer title.
        assertEquals(listOf(1, 3), ids("Stygia"))
    }

    @Test
    fun `the folder search ignores case and accents`() {
        val files = listOf(file(1, "Beyoncé Medley", "Café del Mar"))
        assertEquals(1, DeviceFileSearch.search(files, "beyonce cafe").size)
        assertEquals(1, DeviceFileSearch.search(files, "BEYONCÉ").size)
    }

    @Test
    fun `a file with fewer than half of the words is not an answer`() {
        val files = listOf(file(1, "Stygia", "Two Feathers"))
        assertTrue(DeviceFileSearch.search(files, "Totally Different Words Here").isEmpty())
        assertTrue(DeviceFileSearch.search(files, "   ").isEmpty())
        assertTrue(DeviceFileSearch.search(emptyList(), "Stygia").isEmpty())
    }

    @Test
    fun `the folder search answers at most the limit, each file once`() {
        val files = (1..100).map { file(it, "Song $it", "Band") } + file(1, "Song 1", "Band")
        val found = DeviceFileSearch.search(files, "Song Band", limit = 10)
        assertEquals(10, found.size)
        assertEquals(found.size, found.map { it.localUri }.toSet().size)
    }

    @Test
    fun `a link keeps what is needed to play the file again`() {
        val entry = SpotifyDeviceLinks.entryOf(file(7, "Stygia", "Two Feathers", "Warframe"))!!
        val song = entry.toSong()
        assertEquals("content://media/external/audio/media/7", song.localUri)
        assertEquals("Stygia", song.title)
        assertEquals("Warframe", song.albumName)
        assertEquals("3:05", song.durationText)
    }

    @Test
    fun `only a file of the device can be linked`() {
        assertNull(SpotifyDeviceLinks.entryOf(Song(videoId = "abc123", title = "T", artist = "A", thumbnailUrl = null)))
    }

    @Test
    fun `links are written and read back`() {
        val links = mapOf(
            "local:Two+Feathers:Warframe:Stygia:245" to SpotifyDeviceLinks.entryOf(file(7, "Stygia", "Two Feathers"))!!,
            "abc" to SpotifyDeviceLinks.entryOf(file(8, "Other", "Band", "Album"))!!,
        )
        assertEquals(links, SpotifyDeviceLinks.decode(SpotifyDeviceLinks.encode(links)))
    }

    @Test
    fun `links that cannot be read are none`() {
        assertTrue(SpotifyDeviceLinks.decode(null).isEmpty())
        assertTrue(SpotifyDeviceLinks.decode("").isEmpty())
        assertTrue(SpotifyDeviceLinks.decode("{ not json").isEmpty())
    }

    @Test
    fun `a local file is known by its uri`() {
        assertTrue(isSpotifyLocalRow(local))
        assertFalse(isSpotifyLocalRow("spotify:track:abc"))
        assertTrue(isSpotifyRowId(local))
        assertTrue(isSpotifyRowId("spotify:track:abc"))
        assertFalse(isSpotifyRowId("dQw4w9WgXcQ"))
    }

    @Test
    fun `local files have their own list, apart from the songs with no match`() {
        val sides = syncSides(
            tracks = emptyMap(),
            youTube = emptyList(),
            remote = listOf(row("spotify:track:a"), row(local)),
        )
        assertEquals(listOf("spotify:track:a"), sides.notOnYouTube.map { it.videoId })
        assertEquals(listOf(local), sides.localFiles.map { it.videoId })
        assertTrue(sides.onDevice.isEmpty())
    }

    @Test
    fun `a song tied to a file is listed as on this device, wherever it came from`() {
        val sides = syncSides(
            tracks = emptyMap(),
            youTube = emptyList(),
            remote = listOf(row("spotify:track:a"), row(local), row("spotify:track:b")),
            onDevice = setOf(local, "spotify:track:a"),
        )
        assertEquals(listOf("spotify:track:b"), sides.notOnYouTube.map { it.videoId })
        assertTrue(sides.localFiles.isEmpty())
        assertEquals(listOf("spotify:track:a", local), sides.onDevice.map { it.videoId })
    }

    @Test
    fun `a matched song stays matched when a file is also tied to it`() {
        val sides = syncSides(
            tracks = mapOf("v1" to local),
            youTube = listOf(row("v1")),
            remote = listOf(row(local)),
            onDevice = setOf(local),
        )
        assertEquals(listOf("v1"), sides.synced.map { it.videoId })
        assertTrue(sides.localFiles.isEmpty() && sides.onDevice.isEmpty())
    }

    @Test
    fun `a row is found by either id of its pair`() {
        val tracks = mapOf("v1" to "spotify:track:a", "v2" to local)
        assertEquals("v1" to "spotify:track:a", pairOf(tracks, "v1"))
        assertEquals("v1" to "spotify:track:a", pairOf(tracks, "spotify:track:a"))
        assertEquals("v2" to local, pairOf(tracks, local))
        assertNull(pairOf(tracks, "nothing"))
    }

    @Test
    fun `a new match takes the place of the old one`() {
        val tracks = mapOf("v1" to "spotify:track:a", "v2" to "spotify:track:b")
        assertEquals(mapOf("v3" to "spotify:track:a", "v2" to "spotify:track:b"), rematched(tracks, "spotify:track:a", "v3"))
        // The same song again changes nothing.
        assertEquals(tracks, rematched(tracks, "spotify:track:a", "v1"))
    }

    @Test
    fun `a match to a file leaves the song with no match in the playlist`() {
        val tracks = mapOf("v1" to "spotify:track:a", "v2" to "spotify:track:b")
        assertEquals(mapOf("v2" to "spotify:track:b"), rematched(tracks, "spotify:track:a", null))
    }

    @Test
    fun `a song cannot take the match of another song`() {
        val tracks = mapOf("v1" to "spotify:track:a", "v2" to "spotify:track:b")
        assertNull(rematched(tracks, "spotify:track:a", "v2"))
    }

    @Test
    fun `the origin of a song is remembered, the latest page wins`() {
        SpotifyOrigins.note("vid-1", "trackA")
        assertEquals("trackA", SpotifyOrigins.trackOf("vid-1"))
        SpotifyOrigins.note("vid-1", "trackB")
        assertEquals("trackB", SpotifyOrigins.trackOf("vid-1"))
        assertNull(SpotifyOrigins.trackOf("never-seen"))
        SpotifyOrigins.note("", "trackC")
        assertNull(SpotifyOrigins.trackOf(""))
    }
}
