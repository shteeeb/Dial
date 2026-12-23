package com.music.bitchord

import com.music.bitchord.ui.player.VideoBuffers
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The picture players stay well inside the app's heap (the out of memory crash of 2.0.6-test). */
class VideoBuffersTest {
    @Test
    fun `three clips and one video fit in a third of a 256 MB heap`() {
        val most = 3L * VideoBuffers.CLIP_BYTES + VideoBuffers.VIDEO_BYTES
        assertTrue(most <= 256L * 1024 * 1024 / 3)
    }

    @Test
    fun `both load controls can be built`() {
        assertNotNull(VideoBuffers.clip())
        assertNotNull(VideoBuffers.video())
    }
}
