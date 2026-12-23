package com.music.bitchord.data.lyrics

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    private fun spoken(vararg texts: String) = YouTubeCaptionLyrics.parse(
        json(texts.withIndex().joinToString(",", """{"events":[""", "]}") { (index, text) ->
            """{"tStartMs":${index * 1_000},"dDurationMs":1000,"segs":[{"utf8":"$text"}]}"""
        }),
    ).map { it.text }

    @Test
    fun `the mark of a new speaker is taken out, wherever it is and however it is written`() {
        assertEquals(
            listOf("Hello.", "Yes. No. Maybe.", "Three.", "Wide.", "Written.", "Twice written.", "By number.", "Song"),
            spoken(
                ">> Hello.", "Yes. >> No.>>Maybe.", ">>> Three.", "＞＞ Wide.", "&gt;&gt; Written.",
                "&amp;gt;&amp;gt; Twice written.", "&#62;&#62; By number.", ">> ♪ Song ♪",
            ),
        )
    }

    @Test
    fun `one mark alone is text, and a line that was only the mark goes`() {
        assertEquals(listOf("5 > 3", "a &gt; b", "after"), spoken("5 > 3", "a &gt; b", ">>", " &gt;&gt; ", "after"))
    }

    @Test
    fun `lines saved with the marks lose them, and keep their times and breaks`() {
        val break_ = LyricLine(0, "")
        val saved = listOf(
            break_,
            LyricLine(12_000, ">> Hello.", sungUntilMs = 13_000),
            LyricLine(13_000, ">>", sungUntilMs = 14_000),
            LyricLine(14_000, "Bye.", sungUntilMs = 15_000),
        )
        assertEquals(
            listOf(break_, LyricLine(12_000, "Hello.", sungUntilMs = 13_000), saved.last()),
            YouTubeCaptionLyrics.withoutSpeakerMarks(saved),
        )
        // Nothing to take out: the same list, not a copy of it.
        assertTrue(YouTubeCaptionLyrics.withoutSpeakerMarks(toTheEnd) === toTheEnd)
    }

    @Test
    fun `a long run-up is its own break, and an empty answer has no lines`() {
        val answer = Json.parseToJsonElement("""{"events":[{"tStartMs":20000,"segs":[{"utf8":"hello"}]}]}""")
        assertEquals(listOf("", "hello"), YouTubeCaptionLyrics.parse(answer).map { it.text })
        assertEquals(emptyList<LyricLine>(), YouTubeCaptionLyrics.parse(Json.parseToJsonElement("{}")))
    }

    private val refusal = json("""{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Sign in"}}""")
    private val none = json("""{"playabilityStatus":{"status":"OK"}}""")

    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun `a refusal is asked again, and an answer with no captions is not`() = runBlocking {
        val waits = mutableListOf<Long>()
        val answers = ArrayDeque(listOf(refusal, refusal, none, none))
        assertEquals(none, YouTubeCaptionLyrics.answered({ waits += it }) { answers.removeFirst() })
        assertEquals(2, waits.size)
        assertEquals(1, answers.size)

        var asked = 0
        assertEquals(none, YouTubeCaptionLyrics.answered({}) { asked += 1; none })
        assertEquals(1, asked)
    }

    @Test
    fun `a refusal that goes on is thrown, so it is not kept as no captions`() = runBlocking {
        var asked = 0
        val thrown = runCatching { YouTubeCaptionLyrics.answered({}) { asked += 1; refusal } }.exceptionOrNull()
        assertTrue(thrown is YouTubeCaptionLyrics.Refused)
        assertEquals(3, asked)
    }

    @Test
    fun `an episode asks for its captions alone, and for nothing with those off`() {
        val all = LyricsSource.offered.toSet()
        assertEquals(setOf(LyricsSource.YOUTUBE_TRANSCRIPT), LyricsSource.askedFor(all, episode = true))
        assertEquals(emptySet<LyricsSource>(), LyricsSource.askedFor(all - LyricsSource.YOUTUBE_TRANSCRIPT, episode = true))
        assertEquals(all, LyricsSource.askedFor(all, episode = false))
    }

    @Test
    fun `the mark in a file is not read as a line`() {
        val lines = LrcLib.parseLrc(YouTubeCaptionLyrics.FILE_MARK + "\n[00:01.00]hello")
        assertEquals(listOf("hello"), lines.map { it.text })
    }

    /** What [LyricsRepository.lyrics] gives for lines [source] has already answered with. */
    private fun looked(source: LyricsSource, videoId: String, lines: List<LyricLine>, durationMs: Long) = runBlocking {
        LyricsRepository.answers.put(LyricsResultCache.keyOf(source, videoId, "Show", "Host", durationMs, null), lines)
        LyricsRepository.lyrics(videoId, "Show", "Host", durationMs, sources = setOf(source), order = listOf(source))
    }

    @Test
    fun `the log says whether the captions were shown, and why not`() {
        val some = LyricsRepository.Result(LyricsSource.YOUTUBE_TRANSCRIPT, toTheEnd)
        val stub = some.copy(lines = toTheEnd.take(2))
        assertEquals("captions: shown lines=3000 length=4980s", YouTubeCaptionLyrics.outcome(some, some, rowLengthMs))
        assertEquals("captions: not shown, none came back, length=4980s", YouTubeCaptionLyrics.outcome(null, null, rowLengthMs))
        assertEquals("captions: not shown, too short, lines=2 length=4980s", YouTubeCaptionLyrics.outcome(null, stub, rowLengthMs))
    }

    /** Captions to the end of an episode of 1:23:45, whose row says "1 hr 23 min". */
    private val toTheEnd = List(3_000) { LyricLine(it * 1_675L, "line $it") }
    private val rowLengthMs = (1 * 3_600 + 23 * 60) * 1_000L

    @Test
    fun `captions are shown when the episode's row gives its length without the seconds`() {
        assertTrue(toTheEnd.last().timeMs > rowLengthMs + 10_000)
        val found = looked(LyricsSource.YOUTUBE_TRANSCRIPT, "captionLen1", toTheEnd, rowLengthMs)
        assertEquals(toTheEnd, found?.lines)
        // The lines of any other source are still dropped when they go on past the track.
        assertNull(looked(LyricsSource.LRCLIB, "captionLen1", toTheEnd, rowLengthMs))
    }
}
