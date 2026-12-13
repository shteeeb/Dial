package com.music.bitchord.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.ui.components.BAR_GUTTER
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.ui.components.TopBarContentGap
import com.music.bitchord.ui.components.TopBarContentHeight
import com.music.bitchord.ui.components.topBarHeight
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull

/**
 * A Settings page's name as it scrolls up into the top bar: it leaves its
 * place at the head of the page, rises and shrinks into the bar beside the
 * back button, and holds there; scrolled back down, it goes back the same
 * way. The scroll only starts the move, either way: see [followDock]. One copy of the name throughout: the page's own stands still until it
 * starts, and from then the app draws it ([Overlay]), over the bar's blur,
 * which would otherwise go over it with the rows.
 */
object SettingsTitleDock : PageTitleDock(besideBack = true)

/**
 * The Explore page's big name, docking the same way into the bar's left
 * (there is no back button on a main tab to sit beside).
 */
object ExploreTitleDock : PageTitleDock(besideBack = false)

/** The Stats page's "Your Stats", docking beside its back button. */
object StatsTitleDock : PageTitleDock(besideBack = true)

/** A page's big name docking into the top bar as the page scrolls: see [SettingsTitleDock]. */
open class PageTitleDock(private val besideBack: Boolean) {
    /** The page's name while a Settings page is open, null otherwise. */
    var title by mutableStateOf<String?>(null)

    /** Where the name rests at the head of the page with it scrolled to its top, in the window, px. */
    var restLeft by mutableFloatStateOf(0f)
    var restTop by mutableFloatStateOf(0f)

    /** How far the page is scrolled, px. Read when drawing. */
    var scroll: () -> Float = { 0f }

    /** How far the page scrolls before the name goes to the bar, px; set by [Overlay]. */
    var startScroll by mutableFloatStateOf(Float.MAX_VALUE)

    private val motion = Animatable(0f)

    /** The page [motion] is for: the last page's place says nothing about the next one's. */
    private var movedFor by mutableStateOf<String?>(null)

    /** 0 with the name in its place, 1 once it is in the bar. */
    fun progress(): Float = if (movedFor != null && movedFor == title) motion.value else 0f

    /**
     * The name in the bar, drawn by the app over the bar's blur: from its
     * place in the page (scrolled), shrinking and rising, to beside the back
     * button. Nothing while no Settings page is open or the name is at rest.
     */
    @Composable
    fun Overlay() {
        val shown = title ?: return
        val density = LocalDensity.current
        val style = MaterialTheme.typography.displayLarge
        // The bar's own place, not one worked back from the page's name: the page
        // bounces when it hits an end, and the docked name went up with it.
        val barCentre = with(density) { (topBarHeight() - TopBarContentHeight / 2).toPx() }
        val dockLeft = with(density) {
            (if (besideBack) BAR_GUTTER + SETTINGS_DOCK_BACK_WIDTH + SETTINGS_DOCK_GAP else BAR_GUTTER + SETTINGS_DOCK_GAP).toPx()
        }
        val bigPx = with(density) { (if (style.fontSize.isSp) style.fontSize else 45.sp).toPx() }
        val smallPx = with(density) { SETTINGS_DOCKED_SIZE.toPx() }
        val endScale = (smallPx / bigPx).coerceIn(0.1f, 1f)
        // Goes once the name's top reaches the bar's foot: the page starts
        // TopBarContentGap below the bar, and the name a little into the page.
        startScroll = with(density) { (TopBarContentGap + TITLE_TOP_PADDING).toPx() }
        LaunchedEffect(shown) {
            val past = { pastDockStart(scroll(), startScroll) }
            motion.snapTo(if (past()) 1f else 0f)
            movedFor = shown
            motion.followDock(past)
        }
        Text(
            text = shown,
            style = style,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            modifier = Modifier.graphicsLayer {
                val p = progress()
                if (p <= 0f) {
                    alpha = 0f
                    return@graphicsLayer
                }
                alpha = 1f
                transformOrigin = TransformOrigin(0f, 0f)
                val s = 1f + (endScale - 1f) * p
                scaleX = s
                scaleY = s
                // From where the page has it now to beside the back button, its
                // middle on the bar's.
                val naturalTop = restTop - scroll()
                val dockTop = barCentre - size.height * endScale / 2f
                translationX = restLeft + (dockLeft - restLeft) * p
                translationY = dockedNameTop(naturalTop, dockTop, p)
            },
        )
    }
}

/**
 * A name's way into the bar, as one animation of its own. The page's scroll
 * says only whether the name belongs there ([docked]; null while the page
 * cannot say), and from there it goes the whole way, there or back, however
 * little the page has left to scroll: a short page used to stop with the name
 * half way. The first answer is taken as it stands, so a page come back to
 * already scrolled is not seen docking again.
 */
internal suspend fun Animatable<Float, AnimationVector1D>.followDock(docked: () -> Boolean?) {
    var first = true
    snapshotFlow(docked).filterNotNull().collectLatest { up ->
        val to = if (up) 1f else 0f
        if (first || AppSettings.reduceAnimation.value) {
            first = false
            snapTo(to)
        } else {
            animateTo(to, tween(DOCK_MS, easing = FastOutSlowInEasing))
        }
    }
}

/** Whether a page scrolled [scroll] px has its name go to the bar. Pure, for the tests. */
internal fun pastDockStart(scroll: Float, startScroll: Float): Boolean = scroll > startScroll

/**
 * Where a name's top is, [progress] of the way from [natural], where the page
 * has it now, to [docked], its place in the bar. A page scrolled on while the
 * name is on its way never carries it above the bar. Pure, for the tests.
 */
internal fun dockedNameTop(natural: Float, docked: Float, progress: Float): Float {
    val from = natural.coerceAtLeast(docked)
    return from + (docked - from) * progress
}

/** How long a name takes into the bar, or back. */
private const val DOCK_MS = 260

/** The air above a page's name inside the page. */
private val TITLE_TOP_PADDING = 8.dp

/** The back button's width, and the air between it and the docked name. */
private val SETTINGS_DOCK_BACK_WIDTH = 44.dp
private val SETTINGS_DOCK_GAP = 12.dp

/** The name's size once docked. */
private val SETTINGS_DOCKED_SIZE = 22.sp

/**
 * The Explore heading's side of [ExploreTitleDock]: where it rests, how far
 * the page is scrolled (past the heading, the whole way), and its own copy
 * hidden once the docking one has taken over.
 */
@Composable
fun exploreTitleDocking(list: androidx.compose.foundation.lazy.LazyListState): Modifier =
    pageTitleDocking(ExploreTitleDock, list, androidx.compose.ui.res.stringResource(com.music.bitchord.R.string.explore))

/**
 * A page heading's side of its [dock]: where it rests, how far [list] is
 * scrolled (past the heading, the whole way), and its own copy hidden once
 * the docking one has taken over. The heading must be the list's first row.
 */
@Composable
fun pageTitleDocking(
    dock: PageTitleDock,
    list: androidx.compose.foundation.lazy.LazyListState,
    title: String,
): Modifier {
    androidx.compose.runtime.SideEffect {
        dock.title = title
        dock.scroll = { if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toFloat() else PAST_THE_HEADING }
    }
    androidx.compose.runtime.DisposableEffect(title) {
        onDispose { if (dock.title == title) dock.title = null }
    }
    return Modifier
        .then(
            Modifier.onGloballyPositioned { at ->
                // Only while the heading is the list's first row in view: past it the
                // list no longer says how far it has gone, and its last place holds.
                if (list.firstVisibleItemIndex == 0) {
                    val p = at.positionInRoot()
                    dock.restLeft = p.x
                    dock.restTop = p.y + list.firstVisibleItemScrollOffset
                }
            },
        )
        .graphicsLayer { alpha = if (dock.progress() > 0f) 0f else 1f }
}

/** The scroll reported once the heading is out of the list: well past any docking. */
private const val PAST_THE_HEADING = 100_000f
