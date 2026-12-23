package com.music.bitchord.ui.components

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/*
 * The Google quick theme's flat surfaces, as Material 3 draws them: no rims or
 * hairlines, each control a fill a step off the page ("surface container
 * high"), the top bar's buttons a split button, the Library's tabs a
 * connected button group.
 */

/** Whether the Google quick theme is the app's (one flow, kept by QuickThemeWatcher: cheap to ask anywhere). */
@Composable
fun googleTheme(): Boolean =
    com.music.bitchord.data.settings.DialSettings.googleTheme.collectAsStateWithLifecycle().value

/**
 * [fill], a page's or a song's colour, as the Google theme paints it under
 * words of its own: dark enough that their ink is light (see
 * [com.music.bitchord.ui.player.lightInkFill]). The other themes get [fill]
 * as it is.
 */
@Composable
fun googleInkFill(fill: Color): Color {
    val google = googleTheme()
    return remember(fill, google) { if (google) com.music.bitchord.ui.player.lightInkFill(fill) else fill }
}

/**
 * A filled button's colour on a panel that is itself coloured (a menu's page,
 * a window in the song's colour), in the Google theme: [fill] toned for light
 * words, and a step darker than the panel, as its grouped rows are. Pure.
 */
fun googleWordButtonFill(fill: Color): Color =
    segmentContainerTone(com.music.bitchord.ui.player.lightInkFill(fill))

/**
 * The colours of such a button with a word on it: in the Google theme
 * [googleWordButtonFill] with light words, elsewhere Material's own.
 */
@Composable
fun wordButtonColors(): androidx.compose.material3.ButtonColors {
    if (!googleTheme()) return androidx.compose.material3.ButtonDefaults.buttonColors()
    val fill = googleWordButtonFill(MaterialTheme.colorScheme.primary)
    return androidx.compose.material3.ButtonDefaults.buttonColors(
        containerColor = fill,
        contentColor = com.music.bitchord.ui.player.tonalInk(fill),
    )
}

/**
 * The Google theme's second accent as its selected things wear it: the
 * playing song's (toned for white words, as the mini player and the selected
 * tab have it), else the theme accent's second colour; eased over the page
 * colours' 750 ms. Null in the other themes. Shared by the selectors' thumb
 * and the item a held menu lifts.
 */
@Composable
fun googleSecondAccent(): Color? {
    if (!googleTheme()) return null
    val song = com.music.bitchord.ui.player.googleSongColors()
    val accent = (com.music.bitchord.ui.theme.LocalNowPlayingTint.current ?: MaterialTheme.colorScheme.primary).copy(alpha = 1f)
    // Its words are always light, so it is toned for them with room to spare.
    val target = remember(song, accent) {
        com.music.bitchord.ui.player.lightInkFill(
            song?.let { com.music.bitchord.ui.player.secondaryToneForWhite(it) }
                ?: com.music.bitchord.ui.player.squiggleSecondary(accent, emptyList()),
        )
    }
    return androidx.compose.animation.animateColorAsState(
        target,
        androidx.compose.animation.core.tween(GOOGLE_SECOND_ACCENT_EASE_MS),
        label = "googleSecondAccent",
    ).value
}

private const val GOOGLE_SECOND_ACCENT_EASE_MS = 750

/** Whether the Apple quick theme is the app's: see [com.music.bitchord.data.settings.DialSettings.appleTheme]. */
@Composable
fun appleTheme(): Boolean =
    com.music.bitchord.data.settings.DialSettings.appleTheme.collectAsStateWithLifecycle().value

/**
 * Material 3's "surface container high" for a page of [background]: the page
 * lifted [GOOGLE_SURFACE_LIFT] toward white (toward black on a light page), so
 * a control stands out from it without a rim.
 */
fun googleSurfaceTone(background: Color): Color =
    if (background.luminance() < 0.5f) {
        lerp(background, Color.White, GOOGLE_SURFACE_LIFT)
    } else {
        lerp(background, Color.Black, GOOGLE_SURFACE_LIFT * 0.75f)
    }

/** How far a Google theme control's fill is lifted off the page. */
const val GOOGLE_SURFACE_LIFT = 0.08f

/** The Google theme's control fill for the page as it is, or null in any other theme. */
@Composable
fun googleSurfaceHigh(): Color? {
    if (!googleTheme()) return null
    // In a bar over a page in its own colours (Solid): that colour, as the bar has it.
    LocalPageChromeFill.current?.let { return it }
    val page = MaterialTheme.colorScheme.background
    return remember(page) { googleSurfaceTone(page) }
}

/** The gap between a split button's or a button group's segments, and their inner corners. */
val SPLIT_GAP: Dp = 2.dp
val SPLIT_INNER_CORNER: Dp = 4.dp

/**
 * A segment of a split button or a connected group: its outer ends (the
 * first's start, the last's end) fully round, its inner corners [inner].
 */
fun splitSegmentShape(first: Boolean, last: Boolean, inner: Dp = SPLIT_INNER_CORNER): RoundedCornerShape {
    val full = CornerSize(50)
    val small = CornerSize(inner)
    return RoundedCornerShape(
        topStart = if (first) full else small,
        bottomStart = if (first) full else small,
        topEnd = if (last) full else small,
        bottomEnd = if (last) full else small,
    )
}

/**
 * The top bar's buttons as Material 3's split button: laid in a row with
 * [SPLIT_GAP] between them, each on its own [fill] (the outer ends round,
 * the inner corners small). The buttons are whatever [content] emits; ones
 * with no width (on their way in or out) take no segment.
 */
@Composable
fun SplitButtonRow(fill: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val segments = remember { SplitSegments() }
    val path = remember { Path() }
    Layout(
        content = content,
        modifier = modifier.drawBehind {
            val gap = SPLIT_GAP.toPx()
            val inner = SPLIT_INNER_CORNER.toPx()
            val shown = segments.list.filter { it.second > 0.5f }
            shown.forEachIndexed { i, (x, w) ->
                val h = size.height
                val full = h / 2f
                val start = if (i == 0) full else inner
                val end = if (i == shown.lastIndex) full else inner
                path.reset()
                path.addRoundRect(
                    RoundRect(
                        left = x, top = 0f, right = x + w, bottom = h,
                        topLeftCornerRadius = CornerRadius(start),
                        bottomLeftCornerRadius = CornerRadius(start),
                        topRightCornerRadius = CornerRadius(end),
                        bottomRightCornerRadius = CornerRadius(end),
                    ),
                )
                drawPath(path, fill)
            }
        },
    ) { measurables, constraints ->
        val gap = SPLIT_GAP.roundToPx()
        val loose = constraints.copy(minWidth = 0)
        val placeables = measurables.map { it.measure(loose) }
        val visible = placeables.count { it.width > 0 }
        val width = placeables.sumOf { it.width } + gap * (visible - 1).coerceAtLeast(0)
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(width.coerceIn(constraints.minWidth, constraints.maxWidth), height) {
            var x = 0
            val list = ArrayList<Pair<Float, Float>>(placeables.size)
            placeables.forEach { p ->
                p.place(x, (height - p.height) / 2)
                list += x.toFloat() to p.width.toFloat()
                if (p.width > 0) x += p.width + gap
            }
            segments.list = list
        }
    }
}

/** Where each segment was laid out this frame (x, width), for the drawing after. */
private class SplitSegments {
    var list: List<Pair<Float, Float>> = emptyList()
}
