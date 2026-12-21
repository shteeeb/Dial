package com.music.bitchord.data.lyrics

import com.music.bitchord.data.innertube.Innertube
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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

    suspend fun lyrics(videoId: String): List<LyricLine>? = withContext(Dispatchers.IO) {
        if (!VIDEO_ID.matches(videoId)) return@withContext null
        try {
            val track = pick(tracks(Innertube.captionPlayer(videoId)), Innertube.captionLanguage())
                ?: return@withContext null
            val lines = parse(Json.parseToJsonElement(Innertube.captionText(track.url)))
            if (lines.isEmpty()) return@withContext null
            if (track.automatic) automaticVideos += videoId else automaticVideos -= videoId
            lines
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // No captions is an ordinary answer: the next source has its turn.
            null
        }
    }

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
            }.replace(SPACES, " ").trim(' ', '♪')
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

    private val VIDEO_ID = Regex("""[A-Za-z0-9_-]{11}""")
    private val SPACES = Regex("""\s+""")
}
