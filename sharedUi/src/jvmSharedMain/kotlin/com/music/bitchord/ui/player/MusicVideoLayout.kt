package com.music.bitchord.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.clip
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.model.Song
import com.music.bitchord.sharedui.resources.*
import com.music.bitchord.ui.theme.HideSystemBars
import com.music.bitchord.ui.theme.WithTextScale
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.stringResource

/** How long the controls stay over a playing video untouched. */
private const val VIDEO_CONTROLS_IDLE_MS = 3_500L

/** How much a podcast episode's whole picture is dimmed while its controls are up. */
private const val EPISODE_CONTROLS_DIM = 0.28f

/**
 * A button that whoever holds the player draws over its top corner, there for
 * as long as the player fills the window: a tablet's way back to the pane.
 * [reach] is how far in from the window's edge it goes, and [right] says on
 * which side: it follows the app's layout direction, and the player does not.
 */
class PlayerCornerButton(val reach: Dp, val right: Boolean)

val LocalPlayerCornerButton = staticCompositionLocalOf<PlayerCornerButton?> { null }

/** What the video's controls keep clear of the window's sides, and of a [PlayerCornerButton]. */
private val VIDEO_CONTROLS_GUTTER = 24.dp
private val CORNER_BUTTON_GAP = 10.dp

/** The space between an episode's captions and the scrubber they stand on. */
private val CAPTIONS_ABOVE_SCRUBBER = 6.dp

/**
 * A music video on a phone held sideways: the picture is the whole screen,
 * letterboxed in black, with the system bars away. A tap brings the controls
 * up over it — the title, the scrubber and the transport — and they stand
 * down again a few seconds after the last touch while it plays, as in every
 * video player. [onExitFullscreen] goes back to the ordinary landscape player.
 *
 * A podcast [episode] is watched here too. It may have no picture at all (a
 * show that is sound alone), so its cover stands in until a frame lands, and
 * for good where none does; and the whole of it is dimmed a little while the
 * controls are up, as a video player dims what it plays. Its [captions], where
 * it has any, are shown at the foot of the picture once the CC button asks for
 * them, and stand above the scrubber while the controls are up.
 */
@Composable
internal fun FullscreenVideoPlayer(
    song: Song,
    isPlaying: Boolean,
    artRequest: ImageRequest,
    onRenderedChanged: (Boolean) -> Unit,
    rendered: Boolean,
    onExitFullscreen: () -> Unit,
    scrubber: @Composable () -> Unit,
    transport: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    episode: Boolean = false,
    captions: List<LyricLine>? = null,
    captionsPlayhead: LyricPlayhead? = null,
    /** Whether the playhead is moving, which it is not while a seek waits for its sound. */
    captionsMoving: Boolean = isPlaying,
) {
    HideSystemBars(true)
    val subtitles = remember(captions, episode) { captions?.takeIf { offersSubtitles(episode, it) } }
    val captionsOn by PlayerSettings.videoCaptions.collectAsStateWithLifecycle()
    var scrubberHeight by remember { mutableIntStateOf(0) }
    var controlsShown by remember { mutableStateOf(true) }
    // Told of every touch on the controls, so the idle timer starts over.
    // A channel, not a counter read here: a counter recomposed the whole
    // screen at every sample of a drag.
    val touches = remember { Channel<Unit>(Channel.CONFLATED) }
    LaunchedEffect(controlsShown, isPlaying) {
        if (controlsShown && isPlaying) {
            touches.awaitQuiet(VIDEO_CONTROLS_IDLE_MS)
            controlsShown = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { controlsShown = !controlsShown },
    ) {
        // Black with a spinner until the picture's first frame lands; an
        // episode's cover, fitted as its picture will be.
        if (!rendered) {
            if (episode) {
                AsyncImage(
                    model = artRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                VideoLoadingBackdrop(Modifier.fillMaxSize())
            }
        }
        MusicVideoSurface(
            videoId = song.videoId,
            fit = true,
            onRenderedChanged = onRenderedChanged,
            modifier = Modifier.fillMaxSize(),
        )

        AnimatedVisibility(
            visible = controlsShown,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(300)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (episode) Modifier.background(Color.Black.copy(alpha = EPISODE_CONTROLS_DIM)) else Modifier)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.62f),
                            0.30f to Color.Transparent,
                            0.55f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.78f),
                        ),
                    )
                    // Any touch on the controls starts the idle timer over.
                    // Watched, not taken: a tap on bare picture still reaches
                    // the box below and puts them away.
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial)
                                touches.trySend(Unit)
                            }
                        }
                    }
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(horizontal = VIDEO_CONTROLS_GUTTER, vertical = 16.dp),
            ) {
                val corner = LocalPlayerCornerButton.current
                val clear = corner?.let { (it.reach + CORNER_BUTTON_GAP - VIDEO_CONTROLS_GUTTER).coerceAtLeast(0.dp) } ?: 0.dp
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .absolutePadding(
                            left = if (corner?.right == false) clear else 0.dp,
                            right = if (corner?.right == true) clear else 0.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = song.title,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = song.artist,
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    VideoCornerControls(
                        fullscreen = true,
                        onToggleFullscreen = onExitFullscreen,
                        captionsOn = if (subtitles != null) captionsOn else null,
                        onCaptionsChange = PlayerSettings::setVideoCaptions,
                    )
                }
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .widthIn(max = 420.dp),
                ) {
                    transport()
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .onSizeChanged { scrubberHeight = it.height },
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    scrubber()
                }
            }
        }

        if (subtitles != null && captionsOn && captionsPlayhead != null) {
            // Up onto the scrubber as the controls come in, and back down after them.
            val raised by animateFloatAsState(
                targetValue = if (controlsShown) 1f else 0f,
                animationSpec = tween(if (controlsShown) 200 else 300),
                label = "captionsRaised",
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(horizontal = VIDEO_CONTROLS_GUTTER, vertical = 16.dp)
                    .offset { IntOffset(0, -((scrubberHeight + CAPTIONS_ABOVE_SCRUBBER.roundToPx()) * raised).toInt()) },
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(Modifier.fillMaxWidth(0.8f), contentAlignment = Alignment.BottomCenter) {
                    EpisodeSubtitles(
                        lines = subtitles,
                        trackKey = song.videoId,
                        playhead = captionsPlayhead,
                        isPlaying = captionsMoving,
                    )
                }
            }
        }
    }
}

/**
 * What stands in for a music video until its first frame lands: black, with a
 * spinner, rather than the still artwork. Shared by the portrait card and the
 * fullscreen landscape player.
 */
@Composable
internal fun VideoLoadingBackdrop(modifier: Modifier = Modifier) {
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            color = Color.White,
            strokeWidth = 3.dp,
            modifier = Modifier.size(36.dp),
        )
    }
}

/**
 * The glass boxes in a music video's top-right corner: the quality box —
 * the web player's VideoQuality, which reads the rendition on screen and opens
 * the heights this video offers — and the full-screen button beside it. Between
 * them the captions button, where [captionsOn] says there are captions to show.
 */
@Composable
internal fun VideoCornerControls(
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
    captionsOn: Boolean? = null,
    onCaptionsChange: (Boolean) -> Unit = {},
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VideoQualityBox()
        if (captionsOn != null) CaptionsBox(captionsOn, onCaptionsChange)
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.38f))
                .clickable(onClick = onToggleFullscreen),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** The CC button. Underlined while the captions are on, as YouTube's is. */
@Composable
private fun CaptionsBox(on: Boolean, onChange: (Boolean) -> Unit) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.38f))
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.ClosedCaption,
            contentDescription = stringResource(Res.string.captions),
            tint = Color.White.copy(alpha = if (on) 1f else 0.7f),
            modifier = Modifier.size(20.dp),
        )
        if (on) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 3.dp)
                    .width(16.dp)
                    .height(2.dp)
                    .background(Color.White, RoundedCornerShape(1.dp)),
            )
        }
    }
}

/**
 * The playing video's quality: 360p, 480p, HD, FullHD, 2K, 4K — what is on
 * screen, which is not always what was picked (4K held, then a video shot in
 * 1080p). Nothing until the renditions are known and there is a choice to make.
 */
@Composable
private fun VideoQualityBox() {
    val quality by PlayerPlatform.host.musicVideoQuality.collectAsStateWithLifecycle()
    if (quality.heights.size < 2) return
    var open by remember { mutableStateOf(false) }
    val held = quality.held
    val selected = if (held == null || held !in quality.heights) quality.activeHeight else held
    val label = selected?.let(::videoQualityLabel) ?: "Auto"
    Box {
        Box(
            modifier = Modifier
                .height(30.dp)
                .widthIn(min = 44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.38f))
                .clickable { open = true }
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = label,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) },
                label = "videoQualityLabel",
            ) { text ->
                Text(
                    text = text,
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                )
            }
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(14.dp),
            containerColor = Color(0xFF2A2A2C),
        ) {
            WithTextScale {
                QualityRow(
                    name = "Auto",
                    detail = if (held == null) selected?.let(::videoQualityLabel) else null,
                    checked = held == null,
                ) {
                    open = false
                    PlayerPlatform.host.setMusicVideoQuality(null)
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                quality.heights.forEach { height ->
                    QualityRow(
                        name = videoQualityLabel(height),
                        detail = "${height}p",
                        checked = held != null && selected == height,
                    ) {
                        open = false
                        PlayerPlatform.host.setMusicVideoQuality(height)
                    }
                }
            }
        }
    }
}

/**
 * Returns once nothing has been sent for [idleMs]: each touch sent starts the
 * wait again. What a `delay` in an effect keyed on a touch counter did, without
 * a recomposition for each touch.
 */
internal suspend fun Channel<Unit>.awaitQuiet(idleMs: Long) {
    while (withTimeoutOrNull(idleMs) { receive() } != null) {
        // Touched: wait again from here.
    }
}

@Composable
private fun QualityRow(name: String, detail: String?, checked: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(name, color = Color.White, fontSize = 15.sp) },
        leadingIcon = {
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                if (checked) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        },
        trailingIcon = detail?.let {
            { Text(it, color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp) }
        },
        onClick = onClick,
    )
}
