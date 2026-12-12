package com.music.bitchord

import com.music.bitchord.data.NerdStats
import com.music.bitchord.data.TelemetryProvenance
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which bitrate the stats line shows; see [NerdStats.shownBitrate]. */
class ShownBitrateTest {

    /** A stream whose format states nothing, with [pickedKbps] left over from YouTube. */
    private fun shown(
        mimeType: String,
        isDsd: Boolean = false,
        averageBps: Int = -1,
        peakBps: Int = -1,
        localKbps: Int? = null,
        declaredKbps: Int? = null,
        pickedKbps: Int? = null,
        cachedKbps: Int? = null,
        pcmKbps: Int? = 1411,
    ) = NerdStats.shownBitrate(
        mimeType, isDsd, averageBps, peakBps, localKbps, declaredKbps, pickedKbps, cachedKbps, pcmKbps,
    )

    @Test
    fun `lossless stream does not take the YouTube figure picked before the upgrade`() {
        assertEquals(1411 to TelemetryProvenance.DERIVED, shown("audio/flac", pickedKbps = 149))
    }

    @Test
    fun `lossless stream takes no claimed or cached figure`() {
        assertEquals(
            1411 to TelemetryProvenance.DERIVED,
            shown("audio/alac", declaredKbps = 320, cachedKbps = 149),
        )
    }

    @Test
    fun `lossless stream with no known sample format shows nothing`() {
        assertEquals(null to TelemetryProvenance.UNKNOWN, shown("audio/flac", pickedKbps = 149, pcmKbps = null))
    }

    @Test
    fun `lossless local file keeps its own average`() {
        assertEquals(
            912 to TelemetryProvenance.AUTHORITATIVE,
            shown("audio/flac", localKbps = 912, pickedKbps = 149),
        )
    }

    @Test
    fun `lossless stream keeps a rate its format states`() {
        assertEquals(
            888 to TelemetryProvenance.AUTHORITATIVE,
            shown("audio/flac", averageBps = 887_600, pickedKbps = 149),
        )
    }

    @Test
    fun `lossy stream still shows the picked figure`() {
        assertEquals(
            149 to TelemetryProvenance.AUTHORITATIVE,
            shown("audio/opus", pickedKbps = 149, cachedKbps = 160, pcmKbps = null),
        )
    }

    @Test
    fun `lossy stream prefers the source's claim to the picked figure`() {
        assertEquals(
            320 to TelemetryProvenance.AUTHORITATIVE,
            shown("audio/mp4a-latm", declaredKbps = 320, pickedKbps = 149, pcmKbps = null),
        )
    }

    @Test
    fun `DSD keeps its own stream rate and never the PCM rate`() {
        assertEquals(
            5645 to TelemetryProvenance.AUTHORITATIVE,
            shown("audio/raw", isDsd = true, averageBps = 5_644_800, pcmKbps = 8467),
        )
        assertEquals(null to TelemetryProvenance.UNKNOWN, shown("audio/raw", isDsd = true, pcmKbps = 8467))
        assertEquals(
            149 to TelemetryProvenance.AUTHORITATIVE,
            shown("audio/raw", isDsd = true, pickedKbps = 149, pcmKbps = 8467),
        )
    }
}
