package com.music.bitchord.connect

import com.music.bitchord.data.model.ArtistRef
import com.music.bitchord.data.model.QueueTier
import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectProtocolTest {

    private val song = Song(
        videoId = "dQw4w9WgXcQ", title = "Title", artist = "Artist", thumbnailUrl = "https://x/y.jpg",
        durationText = "3:33", artistId = "UC1", artists = listOf(ArtistRef("Artist", "UC1")),
        albumId = "MPREb", albumName = "Album", queueTier = QueueTier.USER_QUEUE, queueEntryId = "e1",
    )

    @Test fun everyMessageEncodesAndDecodes() {
        val state = WireState(rev = 3, playing = true, positionMs = 1234, index = 2, entryId = "e1", volume = 40)
        assertEquals(state, ConnectMessages.state(ConnectMessages.encode(state)))
        val queue = WireQueue(queueRev = 2, offset = 0, total = 1, songs = listOf(WireSong.from(song)!!))
        assertEquals(queue, ConnectMessages.queue(ConnectMessages.encode(queue)))
        val command = WireCommand(id = 5, name = ConnectCommands.JUMP, index = 3, entryId = "e9", positionMs = 10)
        assertEquals(command, ConnectMessages.command(ConnectMessages.encode(command)))
        val result = WireResult(5, false, "stale")
        assertEquals(result, ConnectMessages.result(ConnectMessages.encode(result)))
        val welcome = WireWelcome(name = "Tablet", appVersion = "2.0.5", caps = listOf("transport"))
        assertEquals(welcome, ConnectMessages.welcome(ConnectMessages.encode(welcome)))
        assertEquals(WireBye("busy"), ConnectMessages.bye(ConnectMessages.encode(WireBye("busy"))))
        assertEquals(WirePing(9), ConnectMessages.ping(ConnectMessages.encode(WirePing(9))))
    }

    @Test fun unknownFieldsAreIgnored() {
        val body = """{"rev":1,"playing":true,"futureField":{"a":1},"positionMs":50}""".encodeToByteArray()
        val state = ConnectMessages.state(body)
        assertTrue(state.playing)
        assertEquals(50L, state.positionMs)
    }

    @Test fun aSongRoundTripsWithItsIds() {
        val back = WireSong.from(song)!!.toSong()
        assertEquals(song.videoId, back.videoId)
        assertEquals(song.title, back.title)
        assertEquals(song.artists, back.artists)
        assertEquals(song.queueEntryId, back.queueEntryId)
        assertEquals(QueueTier.USER_QUEUE, back.queueTier)
    }

    @Test fun theWireSongNeverCarriesAPath() {
        val withPaths = song.copy(localUri = "content://media/1", localPath = "/sdcard/a.mp3", downloadFormat = "opus")
        val wire = WireSong.from(withPaths)!!
        val text = ConnectMessages.json.encodeToString(WireSong.serializer(), wire)
        assertFalse(text.contains("content://"))
        assertFalse(text.contains("/sdcard"))
        assertFalse(text.contains("localUri"))
        assertFalse(text.contains("downloadFormat"))
        assertNull(wire.toSong().localUri)
    }

    @Test fun songsOnlyOnThisDeviceGiveNull() {
        assertNull(WireSong.from(song.copy(videoId = "content://media/external/audio/media/9")))
        assertNull(WireSong.from(song.copy(videoId = "file:///sdcard/a.mp3")))
        assertNull(WireSong.from(song.copy(videoId = "src:plex1::123")))
        assertNotNull(WireSong.from(song.copy(videoId = "https://feeds.example/ep1.mp3")))
    }

    @Test fun aMusicVideoArrivesAsAudio() {
        val video = song.copy(isVideo = true, isVideoOrigin = true)
        assertFalse(WireSong.from(video)!!.toSong().isVideo)
    }
}
