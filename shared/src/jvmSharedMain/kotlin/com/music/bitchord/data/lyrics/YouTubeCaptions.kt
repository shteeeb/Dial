package com.music.bitchord.data.lyrics

import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.innertube.Innertube
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The captions of the exact playing video, as lines with times. For songs and,
 * above all, for podcast episodes.
 *
 * YouTube Music's transcript request, which this used before, is refused, so
 * it never found anything. The captions are listed by the player answer and
 * fetched as `json3`.
 */
object YouTubeCaptionLyrics {

    /** A caption track of a video. [automatic]: YouTube wrote it from the sound. */
    internal data class Track(val url: String, val language: String, val automatic: Boolean)

    /** The videos whose lines came from an automatic track, so the player can say so. */
    private val automaticVideos: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun isAutomatic(videoId: String): Boolean = videoId in automaticVideos

    /** YouTube would not say whether there are captions, which is not the same as there being none. */
    internal class Refused(status: String?) : Exception("captions refused: $status")

    /**
     * The captions of [videoId], or null when it has none. Throws when YouTube
     * refused or did not answer, so that [LyricsRepository] does not keep a
     * refusal as "no captions".
     */
    suspend fun lyrics(videoId: String): List<LyricLine>? = withContext(Dispatchers.IO) {
        if (!VIDEO_ID.matches(videoId)) return@withContext null
        var status: String? = null
        var requests = 0
        var found = 0
        var lines = emptyList<LyricLine>()
        var failure: String? = null
        try {
            val player = answered {
                requests += 1
                Innertube.captionPlayer(videoId).also { status = status(it) }
            }
            val tracks = tracks(player)
            found = tracks.size
            val track = pick(tracks, Innertube.captionLanguage()) ?: return@withContext null
            lines = parse(Json.parseToJsonElement(Innertube.captionText(track.url)))
            if (lines.isEmpty()) return@withContext null
            if (track.automatic) automaticVideos += videoId else automaticVideos -= videoId
            lines
        } catch (cancelled: CancellationException) {
            failure = "cancelled"
            throw cancelled
        } catch (e: Exception) {
            failure = e::class.simpleName
            throw e
        } finally {
            // In the Copy Log of a release build too, where a refusal could not be told from "none".
            TrackLog.d(
                TAG,
                "captions: status=$status requests=$requests tracks=$found lines=${lines.size}" +
                    failure?.let { " failed=$it" }.orEmpty(),
                about = videoId,
            )
        }
    }

    /**
     * Says in the log what became of an episode's captions after they were
     * asked for: [shown], or [found] and passed over, or none.
     */
    fun logOutcome(videoId: String, shown: LyricsRepository.Result?, found: LyricsRepository.Result?, durationMs: Long) {
        TrackLog.d(TAG, outcome(shown, found, durationMs), about = videoId)
    }

    internal fun outcome(shown: LyricsRepository.Result?, found: LyricsRepository.Result?, durationMs: Long): String {
        val length = "length=${durationMs / 1000}s"
        return when {
            shown != null -> "captions: shown lines=${shown.lines.size} $length"
            found == null -> "captions: not shown, none came back, $length"
            else -> "captions: not shown, ${if (found.isShort) "too short" else "passed over"}, lines=${found.lines.size} $length"
        }
    }

    /** Asks until YouTube answers, three times at most (see [RETRY_WAITS_MS]); then throws [Refused]. */
    internal suspend fun answered(wait: suspend (Long) -> Unit = { delay(it) }, ask: suspend () -> JsonObject): JsonObject {
        var player = ask()
        for (pause in RETRY_WAITS_MS) {
            if (!refused(player)) return player
            wait(pause)
            player = ask()
        }
        if (refused(player)) throw Refused(status(player))
        return player
    }

    /** "Sign in to confirm you're not a bot", in whatever language it is said. */
    internal fun refused(player: JsonElement): Boolean = status(player) == "LOGIN_REQUIRED" && tracks(player).isEmpty()

    private fun status(player: JsonElement): String? =
        (((player as? JsonObject)?.get("playabilityStatus") as? JsonObject)?.get("status") as? JsonPrimitive)?.contentOrNull

    /**
     * The line that says a file's lyrics are its captions. An episode's file
     * without it can hold a song's words, which older versions looked for.
     */
    const val FILE_MARK = "[by:YouTube captions]"

    /** The tracks a player answer lists, each address set to answer as `json3`. */
    internal fun tracks(player: JsonElement): List<Track> {
        val list = ((player as? JsonObject)?.get("captions") as? JsonObject)
            ?.get("playerCaptionsTracklistRenderer")
            ?.let { (it as? JsonObject)?.get("captionTracks") as? JsonArray }
            ?: return emptyList()
        return list.mapNotNull { element ->
            val track = element as? JsonObject ?: return@mapNotNull null
            val address = (track["baseUrl"] as? JsonPrimitive)?.contentOrNull?.toHttpUrlOrNull()
                ?: return@mapNotNull null
            // Only YouTube's own host is asked, whatever an answer names.
            if (address.host != "www.youtube.com" && address.host != "youtube.com") return@mapNotNull null
            val language = (track["languageCode"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            Track(
                url = address.newBuilder().setQueryParameter("fmt", "json3").build().toString(),
                language = language,
                automatic = (track["kind"] as? JsonPrimitive)?.contentOrNull == "asr",
            )
        }
    }

    /**
     * The listener's language first, written by a person before written by
     * YouTube; then the language spoken (an automatic track's); then whatever
     * there is.
     */
    internal fun pick(tracks: List<Track>, language: String): Track? {
        val wanted = primary(language)
        val spoken = tracks.firstOrNull { it.automatic }?.let { primary(it.language) }
        return tracks.firstOrNull { !it.automatic && primary(it.language) == wanted }
            ?: tracks.firstOrNull { it.automatic && primary(it.language) == wanted }
            ?: tracks.firstOrNull { !it.automatic && primary(it.language) == spoken }
            ?: tracks.firstOrNull { it.automatic }
            ?: tracks.firstOrNull()
    }

    private fun primary(language: String): String =
        language.substringBefore('-').substringBefore('_').lowercase(Locale.ROOT)

    /** The lines of a `json3` answer. An automatic track's lines overlap: each ends where the next starts. */
    internal fun parse(answer: JsonElement): List<LyricLine> {
        val events = (answer as? JsonObject)?.get("events") as? JsonArray ?: return emptyList()
        val cues = events.mapNotNull { element ->
            val event = element as? JsonObject ?: return@mapNotNull null
            val start = (event["tStartMs"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
            val segments = event["segs"] as? JsonArray ?: return@mapNotNull null
            val text = segments.joinToString("") {
                ((it as? JsonObject)?.get("utf8") as? JsonPrimitive)?.contentOrNull.orEmpty()
            }.replace(SPEAKER_MARK, " ").replace(SPACES, " ").trim(' ', '♪')
            if (text.isEmpty()) return@mapNotNull null
            val end = (event["dDurationMs"] as? JsonPrimitive)?.longOrNull?.let { start + it }
            Triple(start, end, text)
        }.sortedBy { it.first }
        val lines = cues.mapIndexed { index, (start, end, text) ->
            val next = cues.getOrNull(index + 1)?.first
            val until = listOfNotNull(end, next).minOrNull()
            LyricLine(start, text, sungUntilMs = until?.takeIf { it > start })
        }
        val first = lines.firstOrNull() ?: return lines
        // Nothing stands for the intro, so give the run-up its own break.
        return if (first.timeMs >= MIN_GAP_MS) listOf(LyricLine(0L, "")) + lines else lines
    }

    /**
     * [lines] with no mark where another person starts to speak (">>"), for
     * captions saved before [parse] took it out. A line that was only the mark
     * goes; a break, which has no text to begin with, stays.
     */
    fun withoutSpeakerMarks(lines: List<LyricLine>): List<LyricLine> {
        if (lines.none { SPEAKER_MARK.containsMatchIn(it.text) }) return lines
        return lines.mapNotNull { line ->
            if (!SPEAKER_MARK.containsMatchIn(line.text)) return@mapNotNull line
            val text = line.text.replace(SPEAKER_MARK, " ").replace(SPACES, " ").trim(' ', '♪')
            // The words are timed pieces of the text, so they do not outlive a change to it.
            if (text.isEmpty()) null else line.copy(text = text, words = emptyList())
        }
    }

    private const val TAG = "BitChord"
    private val RETRY_WAITS_MS = listOf(400L, 1_200L)
    private val VIDEO_ID = Regex("""[A-Za-z0-9_-]{11}""")
    private val SPACES = Regex("""\s+""")

    /** Two or more ">" together, also full-width or written as HTML. One alone is text. */
    private val SPEAKER_MARK = Regex("""(?:[>＞]|&(?:amp;)*(?:gt|#62|#x3e);){2,}""", RegexOption.IGNORE_CASE)
}
