package com.music.bitchord

import com.music.bitchord.playback.isDeviceFileId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Read-ahead must not ask YouTube for a file that is on the device (issue 245's log). */
class DeviceFileIdTest {
    @Test
    fun `a file on the device is known by its address`() {
        assertTrue(isDeviceFileId("content://media/external/audio/media/1000119241"))
        assertTrue(isDeviceFileId("file:///storage/emulated/0/Music/song.flac"))
    }

    @Test
    fun `a YouTube id and a source key are not`() {
        assertFalse(isDeviceFileId("DOGva5C1-5U"))
        assertFalse(isDeviceFileId("src:2530bfb9::RGNyXz9b"))
    }
}
