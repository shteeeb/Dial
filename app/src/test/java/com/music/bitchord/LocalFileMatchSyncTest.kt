package com.music.bitchord

import com.music.bitchord.data.model.Song
import com.music.bitchord.data.playlistsync.SyncSong
import com.music.bitchord.data.playlistsync.asSyncRow
import com.music.bitchord.data.playlistsync.sureLocalMatch
import com.music.bitchord.data.spotify.SpotifyTrack
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The strict match of a Spotify local file, as the sync asks for it. */
class LocalFileMatchSyncTest {
    private val file = SyncSong(
        videoId = "spotify:local:Two+Feathers:Warframe:Stygia:245",
        title = "Stygia",
        artist = "Two Feathers",
        album = "Warframe",
        durationSec = 245,
    )

    private fun candidate(id: String, title: String = "Stygia", duration: String = "4:05", album: String? = "Warframe") =
        Song(videoId = id, title = title, artist = "Two Feathers", thumbnailUrl = null, albumName = album, durationText = duration)

    @Test
    fun `the sync takes a song that is the same in every part`() = runBlocking {
        val found = sureLocalMatch(file, listOf(candidate("other", title = "Other"), candidate("right")))
        assertEquals("right", found?.videoId)
    }

    @Test
    fun `the sync takes no song that differs in a part`() = runBlocking {
        assertNull(sureLocalMatch(file, listOf(candidate("a", duration = "4:09"), candidate("b", album = "Different"))))
        assertNull(sureLocalMatch(file.copy(durationSec = null), listOf(candidate("a"))))
        assertNull(sureLocalMatch(file.copy(album = null), listOf(candidate("a"))))
        assertNull(sureLocalMatch(file, emptyList()))
    }

    @Test
    fun `a local file row has its runtime to the nearest second, a track row to the floor`() {
        fun row(uri: String, ms: Int) = SpotifyTrack(
            id = uri.removePrefix("spotify:"), title = "T", artist = "A", album = null, durationMs = ms, imageUrl = null, uri = uri,
        ).asSyncRow().durationText
        assertEquals("4:05", row("spotify:local:a:b:c:245", 245_400))
        assertEquals("4:06", row("spotify:local:a:b:c:245", 245_500))
        assertEquals("4:05", row("spotify:track:abc", 245_900))
    }
}
