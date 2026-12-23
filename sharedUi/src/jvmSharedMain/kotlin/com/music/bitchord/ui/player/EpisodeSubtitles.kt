package com.music.bitchord.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.data.lyrics.LyricLine

/** A silence shorter than this between two captions keeps the first one up, so the text does not blink. */
private const val CAPTION_HOLD_MS = 300L

/** How long a caption stays when nothing says where it ends, as in a downloaded file. */
private const val CAPTION_MAX_MS = 7_000L

/** The most characters a caption may have to stand on one row, under the one before it. */
private const val ROLLING_COLUMNS = 48

/** Text larger than this would put two rows over the transport on a phone held sideways. */
private const val MAX_CAPTION_FONT_SCALE = 1.3f

internal const val SUBTITLES_TAG = "episodeSubtitles"

/** The captions on screen: places in the list of lines, [previous] -1 when [current] is alone. */
internal data class Subtitle(val previous: Int, val current: Int)

/** Whether the full-screen video offers captions: a podcast episode's own, where it has any. */
internal fun offersSubtitles(episode: Boolean, lines: List<LyricLine>?): Boolean =
    episode && lines != null && lines.any { it.text.isNotBlank() }

/** The last line that has started at [positionMs], or -1. A binary search: an episode has thousands. */
private fun startedAt(lines: List<LyricLine>, positionMs: Long): Int {
    var low = 0
    var high = lines.size
    while (low < high) {
        val middle = (low + high) ushr 1
        if (lines[middle].timeMs <= positionMs) low = middle + 1 else high = middle
    }
    return low - 1
}

/** Where the caption at [index] leaves the screen: its own end, or the next one's start. */
private fun goneAt(lines: List<LyricLine>, index: Int): Long {
    val line = lines[index]
    val end = line.sungUntilMs ?: (line.timeMs + CAPTION_MAX_MS)
    val next = lines.getOrNull(index + 1)?.timeMs ?: return end
    return if (next - end <= CAPTION_HOLD_MS) next else end
}

/** Whether [text] is short enough for one row of the two that [EpisodeSubtitles] rolls. */
private fun fitsRow(text: String): Boolean = columns(text) <= ROLLING_COLUMNS

/** How wide [text] is in characters of a Latin script: those of Chinese, Japanese and Korean count twice. */
private fun columns(text: String): Int = text.sumOf { if (it.code >= 0x1100) 2 else 1 }

/**
 * What is said at [positionMs], or null in a pause.
 *
 * [rolling] is for captions YouTube wrote itself. They are short and follow
 * each other without a break, so the one before stays above the new one, as
 * YouTube shows them; one written by a person is shown alone, as it was laid out.
 */
internal fun subtitleAt(lines: List<LyricLine>, positionMs: Long, rolling: Boolean): Subtitle? {
    val index = startedAt(lines, positionMs)
    if (index < 0 || lines[index].text.isBlank() || positionMs >= goneAt(lines, index)) return null
    val before = lines.getOrNull(index - 1)
    val joined = rolling && before != null && before.text.isNotBlank() &&
        goneAt(lines, index - 1) >= lines[index].timeMs &&
        fitsRow(before.text) && fitsRow(lines[index].text)
    return Subtitle(previous = if (joined) index - 1 else -1, current = index)
}

/** The position at which [subtitleAt] next gives something else: until then the clock can rest. */
internal fun nextSubtitleChangeMs(lines: List<LyricLine>, positionMs: Long): Long {
    val index = startedAt(lines, positionMs)
    if (index >= 0) {
        val gone = goneAt(lines, index)
        if (positionMs < gone) return gone
    }
    return lines.getOrNull(index + 1)?.timeMs ?: Long.MAX_VALUE
}

/**
 * An episode's captions over its picture, as a video player shows them: white
 * on a black box, for as long as they are said.
 *
 * It follows the playhead by itself and recomposes when the caption changes,
 * not with the clock. It has no touch handling, so a tap goes to the video.
 */
@Composable
internal fun EpisodeSubtitles(
    lines: List<LyricLine>,
    trackKey: Any,
    playhead: LyricPlayhead,
    /** Whether the playhead is moving. */
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val rolling = LocalLyricsAutomatic.current
    val clock = rememberLyricClock(trackKey, playhead, isPlaying) { nextSubtitleChangeMs(lines, it) }
    val shown by remember(lines, clock, rolling) { derivedStateOf { subtitleAt(lines, clock.longValue, rolling) } }
    val subtitle = shown ?: return
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(MAX_CAPTION_FONT_SCALE)),
    ) {
        val current = lines[subtitle.current].text
        val previous = lines.getOrNull(subtitle.previous)?.text
        if (!rolling || !fitsRow(current)) {
            CaptionText(current, maxLines = 2, textAlign = TextAlign.Center, modifier = modifier.testTag(SUBTITLES_TAG))
        } else {
            // One width for all of them and a fixed left edge, as YouTube has it:
            // a caption moves straight up when the next one comes.
            val width = with(LocalDensity.current) { (CAPTION_SIZE * 26).toDp() }
            Column(modifier.testTag(SUBTITLES_TAG).widthIn(max = width).fillMaxWidth(), horizontalAlignment = Alignment.Start) {
                if (previous != null) CaptionText(previous, maxLines = 1, textAlign = TextAlign.Start)
                CaptionText(current, maxLines = 1, textAlign = TextAlign.Start)
            }
        }
    }
}

private val CAPTION_SIZE = 17.sp

@Composable
private fun CaptionText(text: String, maxLines: Int, textAlign: TextAlign, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Color.White,
        fontSize = CAPTION_SIZE,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Medium,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 1.dp),
    )
}
