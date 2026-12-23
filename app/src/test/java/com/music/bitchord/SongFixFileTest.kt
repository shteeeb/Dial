package com.music.bitchord

import com.music.bitchord.data.FileTie
import com.music.bitchord.data.LocalLinks
import com.music.bitchord.data.SpotifyOrigins
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.planFileTie
import com.music.bitchord.data.spotify.SPOTIFY_PAGE_PREFIX
import com.music.bitchord.data.spotifyTrackToFix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Fix song match" in the player, with a file of this device. */
class SongFixFileTest {
    private val songA = Song(videoId = "AAAAAAAAAAA", title = "A", artist = "Artist", thumbnailUrl = null)
    private val songB = Song(videoId = "BBBBBBBBBBB", title = "B", artist = "Artist", thumbnailUrl = null)

    private fun file(n: Int) = "content://media/external/audio/media/$n".let { uri ->
        Song(videoId = uri, title = "File $n", artist = "Artist", thumbnailUrl = null, localUri = uri)
    }

    private val nothing: (String) -> String? = { null }

    @Test
    fun `a Spotify track is fixed only for a song played from a Spotify page`() {
        val origins = mapOf("AAAAAAAAAAA" to "t1")
        val fromSpotify = songA.copy(playbackSourceId = SPOTIFY_PAGE_PREFIX + "p")
        assertEquals("t1", spotifyTrackToFix(fromSpotify, origins::get))
        assertNull(spotifyTrackToFix(songA.copy(playbackSourceId = "VLp"), origins::get))
        assertNull(spotifyTrackToFix(songA, origins::get))
    }

    @Test
    fun `a file picked for a YouTube Music song is tied to it`() {
        assertEquals(FileTie(song = songA.videoId, tie = true), planFileTie(songA, file(1), nothing, nothing))
    }

    @Test
    fun `another file takes the place of the one tied before`() {
        val tied = mapOf(songA.videoId to file(1).localUri!!)
        val plan = planFileTie(songA, file(2), nothing, tied::get)
        assertEquals(FileTie(song = songA.videoId, tie = true, letGo = file(1).localUri), plan)
    }

    @Test
    fun `a song picked instead of the file lets the file go`() {
        // The playing entry is the tied file itself.
        val songs = mapOf(file(1).localUri!! to songA.videoId)
        assertEquals(
            FileTie(song = songA.videoId, letGo = file(1).localUri),
            planFileTie(file(1), songA, songs::get, nothing),
        )
        // The entry is the song, which plays from the file.
        val files = mapOf(songA.videoId to file(1).localUri!!)
        assertEquals(FileTie(song = songA.videoId, letGo = file(1).localUri), planFileTie(songA, songB, nothing, files::get))
    }

    @Test
    fun `a song with no YouTube Music song behind it only changes what plays now`() {
        assertEquals(FileTie(), planFileTie(file(1), file(2), nothing, nothing))
    }

    @Test
    fun `a file picked by hand plays for its song until the device no longer has it`() {
        val picked = file(41)
        LocalLinks.tiePicked(picked, songA)
        assertEquals(picked.localUri, LocalLinks.pickedFileFor(songA.videoId))
        assertEquals(songA.videoId, LocalLinks.songTiedTo(picked.localUri!!))

        LocalLinks.seen(listOf(file(42).localUri!!))
        assertNull(LocalLinks.pickedFileFor(songA.videoId))
        LocalLinks.seen(listOf(picked.localUri!!))
        assertEquals(picked.localUri, LocalLinks.pickedFileFor(songA.videoId))

        LocalLinks.untie(picked.localUri!!)
        assertNull(LocalLinks.pickedFileFor(songA.videoId))
        LocalLinks.seen(emptyList())
    }

    @Test
    fun `the Spotify notes come back after a restart`() {
        SpotifyOrigins.note("CCCCCCCCCCC", "local:A:B:C:100")
        val kept = SpotifyOrigins.encode()
        SpotifyOrigins.note("CCCCCCCCCCC", "newer")
        // A note made since the list was written stays.
        SpotifyOrigins.restore(kept)
        assertEquals("newer", SpotifyOrigins.trackOf("CCCCCCCCCCC"))
        SpotifyOrigins.restore("""{"DDDDDDDDDDD":"t9"}""")
        assertEquals("t9", SpotifyOrigins.trackOf("DDDDDDDDDDD"))
        SpotifyOrigins.restore("not json")
    }
}
