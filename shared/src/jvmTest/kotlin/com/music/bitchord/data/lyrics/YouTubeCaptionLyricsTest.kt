package com.music.bitchord.data.lyrics

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The YouTube captions source: which track is taken, and how its lines are read. */
class YouTubeCaptionLyricsTest {
    private fun track(language: String, automatic: Boolean) =
        YouTubeCaptionLyrics.Track("https://www.youtube.com/api/timedtext?lang=$language", language, automatic)

    @Test
    fun `the tracks of a player answer ask for json3, and only YouTube is asked`() {
        val answer = Json.parseToJsonElement(
            """{"captions":{"playerCaptionsTracklistRenderer":{"captionTracks":[
                {"baseUrl":"https://www.youtube.com/api/timedtext?v=x&fmt=srv3","languageCode":"en","kind":"asr"},
                {"baseUrl":"https://www.youtube.com/api/timedtext?v=x","languageCode":"de"},
                {"baseUrl":"https://example.com/api/timedtext","languageCode":"fr"}
            ]}}}""",
        )
        val tracks = YouTubeCaptionLyrics.tracks(answer)
        assertEquals(listOf("en" to true, "de" to false), tracks.map { it.language to it.automatic })
        assertEquals("https://www.youtube.com/api/timedtext?v=x&fmt=json3", tracks.first().url)
        assertEquals(emptyList<Any>(), YouTubeCaptionLyrics.tracks(Json.parseToJsonElement("{}")))
    }

    @Test
    fun `the listener's language first, and written before automatic`() {
        val tracks = listOf(track("ja", true), track("de", false), track("en-GB", false), track("ja", false))
        assertEquals("en-GB", YouTubeCaptionLyrics.pick(tracks, "en")?.language)
        // None in the listener's language: the one spoken, written by a person.
        assertEquals(track("ja", false), YouTubeCaptionLyrics.pick(tracks, "ko"))
        assertEquals(track("en", true), YouTubeCaptionLyrics.pick(listOf(track("de", false), track("en", true)), "en"))
        assertEquals("de", YouTubeCaptionLyrics.pick(listOf(track("de", false)), "en")?.language)
        assertNull(YouTubeCaptionLyrics.pick(emptyList(), "en"))
    }

    @Test
    fun `json3 events become lines that do not run into each other`() {
        val answer = Json.parseToJsonElement(
            """{"events":[
                {"tStartMs":0,"dDurationMs":100},
                {"tStartMs":1200,"dDurationMs":5000,"segs":[{"utf8":"All right,"},{"utf8":" so here\nwe are"}]},
                {"tStartMs":2000,"aAppend":1,"segs":[{"utf8":"\n"}]},
                {"tStartMs":5318,"dDurationMs":2656,"segs":[{"utf8":"♪ the cool thing ♪"}]}
            ]}""",
        )
        val lines = YouTubeCaptionLyrics.parse(answer)
        assertEquals(listOf("All right, so here we are", "the cool thing"), lines.map { it.text })
        assertEquals(listOf(1200L, 5318L), lines.map { it.timeMs })
        assertEquals(5318L, lines.first().sungUntilMs)
        assertEquals(7974L, lines.last().sungUntilMs)
    }

    @Test
    fun `a long run-up is its own break, and an empty answer has no lines`() {
        val answer = Json.parseToJsonElement("""{"events":[{"tStartMs":20000,"segs":[{"utf8":"hello"}]}]}""")
        assertEquals(listOf("", "hello"), YouTubeCaptionLyrics.parse(answer).map { it.text })
        assertEquals(emptyList<LyricLine>(), YouTubeCaptionLyrics.parse(Json.parseToJsonElement("{}")))
    }
}
