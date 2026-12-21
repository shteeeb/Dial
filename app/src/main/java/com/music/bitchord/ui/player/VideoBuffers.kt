package com.music.bitchord.ui.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl

/*
 * How much the picture players hold in memory. Media3's own limit is 125 MB of
 * Java heap for each video player, and Dial's whole heap is 256 MB: two or three
 * animated covers at a quick change of songs filled it, and the app stopped.
 * A clip is short and is read again from the disk cache, so it needs little.
 */
@OptIn(UnstableApi::class)
internal object VideoBuffers {
    /** For a looped clip: an animated cover or a Canvas. Several can be up at once. */
    const val CLIP_BYTES = 16 * 1024 * 1024

    /** For a music video or a podcast's picture: there is one such player. */
    const val VIDEO_BYTES = 32 * 1024 * 1024

    fun clip(): LoadControl = control(CLIP_BYTES, minMs = 5_000, maxMs = 10_000, startMs = 500, resumeMs = 1_000)

    fun video(): LoadControl = control(VIDEO_BYTES, minMs = 15_000, maxMs = 30_000, startMs = 1_000, resumeMs = 2_000)

    private fun control(bytes: Int, minMs: Int, maxMs: Int, startMs: Int, resumeMs: Int): LoadControl =
        DefaultLoadControl.Builder()
            .setBufferDurationsMs(minMs, maxMs, startMs, resumeMs)
            .setTargetBufferBytes(bytes)
            // The bytes are the limit, whatever the time they are.
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
}
