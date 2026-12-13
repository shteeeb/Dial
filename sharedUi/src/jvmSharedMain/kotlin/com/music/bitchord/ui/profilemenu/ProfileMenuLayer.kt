package com.music.bitchord.ui.profilemenu

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

/** The menu's colours, as the app's theme has them. */
data class ProfileMenuLook(
    val scrim: Color,
    /** Icons, names and rows. */
    val ink: Color,
    /** The picked tab. */
    val accent: Color,
    /** The line round the menu. */
    val rim: Color,
    /** The disc behind the X. */
    val closeFill: Color,
    /** The menu's corner with a panel up. */
    val corner: Dp = 28.dp,
)

/** The menu's words. */
data class ProfileMenuLabels(
    val tab: (ProfileMenuPage) -> String,
    val settings: String,
    val close: String,
    /** The menu's name, for a screen reader. */
    val menu: String,
    val expanded: String,
)

/** Test tags of the menu's parts. */
object ProfileMenuTags {
    const val SCRIM = "profile-menu-scrim"
    const val SURFACE = "profile-menu-surface"
    const val CLOSE = "profile-menu-close"
    const val SETTINGS = "profile-menu-settings"
    fun tab(page: ProfileMenuPage) = "profile-menu-tab-${page.name}"
    fun panel(page: ProfileMenuPage) = "profile-menu-panel-${page.name}"

    /** A tab's visible name. It says nothing to a screen reader: the tab does. */
    fun name(page: ProfileMenuPage) = "profile-menu-name-${page.name}"
}

private val LEAD = 4.dp
private val ICON = 22.dp
private val NAME_GAP = 6.dp
private val NAME_ROOM = 8.dp
private val PREFERRED_WIDTH = 340.dp
private val WIDEST = 380.dp
private val SHADOW = 8.dp
private val SETTLE_TRAVEL = 14.dp
private val PANEL_TRAVEL = 12.dp
private val PANEL_DROP = 4.dp
private val PANEL_PADDING = 6.dp
private val RIM = 0.5.dp
private val BOTTOM_ROOM = 12.dp

/**
 * The profile menu over the page: a scrim, and one surface that grows out of
 * the account photo at [anchor] (window coordinates, as [pane] is) into a row
 * of icons and then, under it, the picked tab's panel. Draws nothing while
 * [ProfileMenuState.present] is false.
 *
 * Every value that moves is read in a layout, draw or layer block, so a frame
 * of the movement composes nothing.
 */
@Composable
fun ProfileMenuLayer(
    state: ProfileMenuState,
    anchor: () -> Rect?,
    pane: () -> Rect?,
    insets: WindowInsets,
    look: ProfileMenuLook,
    labels: ProfileMenuLabels,
    reduceMotion: Boolean,
    /** The surface's material, sized to the whole menu; the window it shows through is cut here. */
    surface: @Composable (CornerBasedShape) -> Modifier,
    /** The account photo as the closed button has it. */
    face: @Composable () -> Unit,
    /** A tab's glyph; its colour is laid over it by [tint]. */
    tabIcon: @Composable (ProfileMenuPage) -> Unit,
    onTab: (ProfileMenuPage) -> Unit,
    onSettings: () -> Unit,
    panel: @Composable (ProfileMenuPage) -> Unit,
    modifier: Modifier = Modifier,
    /** More on a tab's target: what the onboarding tour points at. */
    tabModifier: (ProfileMenuPage) -> Modifier = { Modifier },
    /** A tab's colour, [selected] of the way to being the picked one. */
    tint: (ProfileMenuPage, Float) -> Color = { _, selected -> androidx.compose.ui.graphics.lerp(look.ink, look.accent, selected) },
) {
    if (!state.present) return
    LaunchedEffect(state.revision, reduceMotion) { state.runMotion(reduceMotion) }
    val from = anchor() ?: return

    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val window = LocalWindowInfo.current.containerSize
    val within = pane() ?: Rect(0f, 0f, window.width.toFloat(), window.height.toFloat())
    val measurer = rememberTextMeasurer()
    val nameStyle = MaterialTheme.typography.labelLarge
    val names = state.pages.map { labels.tab(it) }
    val nameRoom = remember(names, nameStyle, density) {
        val widest = names.maxOfOrNull { measurer.measure(it, nameStyle, maxLines = 1, softWrap = false).size.width } ?: 0
        with(density) { widest + (NAME_GAP + NAME_ROOM).toPx() }
    }
    val target = from.height
    // The same room from the pane's far edge as the photo has from its own.
    val side = (if (rtl) from.left - within.left else within.right - from.right).coerceAtLeast(0f)
    val widths = with(density) {
        profileMenuWidths(
            tabs = state.pages.size,
            target = target,
            lead = LEAD.toPx(),
            label = nameRoom,
            preferred = PREFERRED_WIDTH.toPx(),
            widest = WIDEST.toPx(),
            available = (within.width - side * 2).coerceAtLeast(target),
        )
    }
    val heights = remember { mutableStateMapOf<ProfileMenuPage, Int>() }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val closeFocus = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current
    LaunchedEffect(Unit) {
        // A keyboard or switch user goes into the menu; a finger leaves focus (and the keyboard) where it was.
        if (inputMode.inputMode == InputMode.Keyboard) {
            runCatching { closeFocus.requestFocus() }.onSuccess { state.tookFocus = true }
        }
    }

    Layout(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { offset = it.positionInWindow() }
            .onKeyEvent {
                if (it.key == Key.Escape && it.type == KeyEventType.KeyUp) state.close() else false
            },
        content = {
            Scrim(state, look.scrim)
            Surface(
                state = state,
                widths = widths,
                anchorWidth = from.width,
                target = target,
                heights = heights,
                rtl = rtl,
                look = look,
                labels = labels,
                surface = surface,
                face = face,
                tabIcon = tabIcon,
                tint = tint,
                tabModifier = tabModifier,
                onTab = onTab,
                onSettings = onSettings,
                closeFocus = closeFocus,
                panel = panel,
            )
        },
    ) { measurables, constraints ->
        val top = (from.top - offset.y).roundToInt()
        val full = widths.full.roundToInt()
        val bottom = constraints.maxHeight - insets.getBottom(this) - BOTTOM_ROOM.roundToPx()
        val scrim = measurables[0].measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
        val menu = measurables[1].measure(
            Constraints(
                minWidth = full,
                maxWidth = full,
                maxHeight = (bottom - top).coerceAtLeast(target.roundToInt()),
            ),
        )
        layout(constraints.maxWidth, constraints.maxHeight) {
            scrim.place(0, 0)
            // Its trailing edge on the photo's: the edge that never moves.
            val x = if (rtl) from.left - offset.x else from.right - offset.x - full
            menu.place(x.roundToInt(), top)
        }
    }
}

/** The dim behind the menu. It takes every touch outside, closing included, and closes on a tap. */
@Composable
private fun Scrim(state: ProfileMenuState, color: Color) {
    Box(
        Modifier
            .fillMaxSize()
            .testTag(ProfileMenuTags.SCRIM)
            .graphicsLayer {
                val open = state.open.value
                // Lighter behind the row alone than behind a panel.
                alpha = (open * (0.6f + 0.4f * state.panel.value)).coerceIn(0f, 1f)
            }
            .background(color)
            .pointerInput(state) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).consume()
                    val up = waitForUpOrCancellation()
                    if (up != null) {
                        up.consume()
                        state.close()
                    }
                }
            },
    )
}

/** The window a rounded rect of the surface shows through. */
private data class MenuWindow(val rect: Rect, val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(rect, CornerRadius(radius)))
}

@Composable
private fun Surface(
    state: ProfileMenuState,
    widths: ProfileMenuWidths,
    anchorWidth: Float,
    target: Float,
    heights: MutableMap<ProfileMenuPage, Int>,
    rtl: Boolean,
    look: ProfileMenuLook,
    labels: ProfileMenuLabels,
    surface: @Composable (CornerBasedShape) -> Modifier,
    face: @Composable () -> Unit,
    tabIcon: @Composable (ProfileMenuPage) -> Unit,
    tint: (ProfileMenuPage, Float) -> Color,
    tabModifier: (ProfileMenuPage) -> Modifier,
    onTab: (ProfileMenuPage) -> Unit,
    onSettings: () -> Unit,
    closeFocus: FocusRequester,
    panel: @Composable (ProfileMenuPage) -> Unit,
) {
    val density = LocalDensity.current
    val corner = with(density) { look.corner.toPx() }

    fun windowOf(size: Size): MenuWindow {
        val open = state.open.value.coerceIn(0f, 1f)
        val up = state.panel.value.coerceIn(0f, 1f)
        val shares = state.shares()
        var content = 0f
        state.pages.forEachIndexed { index, page -> content += shares[index] * (heights[page] ?: 0) }
        val width = profileMenuShownWidth(widths, anchorWidth, open, up).coerceAtMost(size.width)
        val height = (target + content * up * open).coerceAtMost(size.height)
        val left = if (rtl) 0f else size.width - width
        val radius = lerp(target / 2f, corner, up * open).coerceAtMost(minOf(width, height) / 2f)
        return MenuWindow(Rect(left, 0f, left + width, height), radius)
    }

    Layout(
        modifier = Modifier
            .testTag(ProfileMenuTags.SURFACE)
            .graphicsLayer {
                val open = state.open.value
                shape = windowOf(size)
                clip = true
                // Over the closed button as that fades under it: see the app's use of MenuMorph.
                alpha = (open / 0.3f).coerceIn(0f, 1f)
                shadowElevation = SHADOW.toPx() * open.coerceIn(0f, 1f)
                ambientShadowColor = Color.Black.copy(alpha = 0.3f)
                spotShadowColor = Color.Black.copy(alpha = 0.3f)
            }
            .then(surface(RoundedCornerShape(look.corner)))
            .drawWithContent {
                drawContent()
                val window = windowOf(size)
                val stroke = RIM.toPx()
                drawRoundRect(
                    color = look.rim,
                    topLeft = window.rect.topLeft + Offset(stroke / 2, stroke / 2),
                    size = Size(window.rect.width - stroke, window.rect.height - stroke),
                    cornerRadius = CornerRadius(window.radius),
                    style = Stroke(stroke),
                )
            }
            // While it closes it still takes the touches, and does nothing with them.
            .pointerInput(state) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (!state.isOpen) event.changes.forEach { it.consume() }
                    }
                }
            }
            .semantics {
                paneTitle = labels.menu
                isTraversalGroup = true
            },
        content = {
            Rail(state, widths, target, look, labels, face, tabIcon, tint, tabModifier, onTab, onSettings, closeFocus)
            Panels(state, widths, heights, rtl, look, panel)
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val row = target.roundToInt()
        val rail = measurables[0].measure(Constraints.fixed(width, row))
        val panels = measurables[1].measure(
            Constraints(minWidth = width, maxWidth = width, maxHeight = (constraints.maxHeight - row).coerceAtLeast(0)),
        )
        layout(width, row + panels.height) {
            rail.place(0, 0)
            panels.place(0, row)
        }
    }
}

/** The row: the tabs, Settings and the X, with the picked tab's highlight behind them. */
@Composable
private fun Rail(
    state: ProfileMenuState,
    widths: ProfileMenuWidths,
    target: Float,
    look: ProfileMenuLook,
    labels: ProfileMenuLabels,
    face: @Composable () -> Unit,
    tabIcon: @Composable (ProfileMenuPage) -> Unit,
    tint: (ProfileMenuPage, Float) -> Color,
    tabModifier: (ProfileMenuPage) -> Modifier,
    onTab: (ProfileMenuPage) -> Unit,
    onSettings: () -> Unit,
    closeFocus: FocusRequester,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The actions come in from the trailing side and settle.
    val actions = Modifier.graphicsLayer {
        val open = state.open.value
        alpha = profileMenuFade(open, 0.4f, 0.96f)
        translationX = SETTLE_TRAVEL.toPx() * (1f - open.coerceIn(0f, 1f)) * if (rtl) -1f else 1f
    }
    Layout(
        modifier = Modifier.drawBehind {
            val up = state.panel.value.coerceIn(0f, 1f)
            val open = state.open.value.coerceIn(0f, 1f)
            if (up <= 0f || state.pages.isEmpty()) return@drawBehind
            val shares = state.shares()
            val (x, w) = profileMenuTabs(widths, target, up, shares)
            var left = 0f
            var width = 0f
            for (i in shares.indices) {
                left += shares[i] * x[i]
                width += shares[i] * w[i]
            }
            val inset = 4.dp.toPx()
            val high = size.height - inset * 2
            drawRoundRect(
                color = look.accent.copy(alpha = 0.2f * up * open),
                topLeft = Offset(if (rtl) size.width - left - width else left, inset),
                size = Size(width, high),
                cornerRadius = CornerRadius(high / 2f),
            )
            // The line between the row and what it opened.
            val edge = 16.dp.toPx()
            val line = RIM.toPx()
            drawRect(
                color = look.ink.copy(alpha = 0.14f * up * open),
                topLeft = Offset(edge, size.height - line),
                size = Size((size.width - edge * 2).coerceAtLeast(0f), line),
            )
        },
        content = {
            state.pages.forEachIndexed { index, page ->
                key(page) {
                    Tab(state, page, index, widths, labels.tab(page), tabIcon, tint, onTab, actions.then(tabModifier(page)))
                }
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = actions
                    .testTag(ProfileMenuTags.SETTINGS)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { if (state.isOpen) onSettings() }
                    .semantics { contentDescription = labels.settings },
            ) {
                Icon(Icons.Rounded.Settings, contentDescription = null, tint = look.ink, modifier = Modifier.size(ICON))
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .testTag(ProfileMenuTags.CLOSE)
                    .focusRequester(closeFocus)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { state.close() }
                    .semantics {
                        contentDescription = labels.close
                        stateDescription = labels.expanded
                    },
            ) {
                Box(
                    Modifier
                        .graphicsLayer {
                            val open = state.open.value
                            alpha = 1f - profileMenuFade(open, 0.05f, 0.53f)
                            val scale = 1f - 0.2f * open.coerceIn(0f, 1f)
                            scaleX = scale
                            scaleY = scale
                        }
                        .clearAndSetSemantics {},
                    contentAlignment = Alignment.Center,
                ) { face() }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .graphicsLayer {
                            val open = state.open.value
                            alpha = profileMenuFade(open, 0.28f, 0.83f)
                            rotationZ = -36f * (1f - open.coerceIn(0f, 1f))
                        }
                        .background(look.closeFill, CircleShape),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, tint = look.ink, modifier = Modifier.size(ICON))
                }
            }
        },
    ) { measurables, constraints ->
        val high = constraints.maxHeight
        val one = target.roundToInt()
        val count = measurables.size - 2
        val shares = state.shares()
        val (x, w) = profileMenuTabs(widths, target, state.panel.value, shares)
        val tabs = List(count) { i ->
            // Whole edges, so neighbours meet with no gap between them.
            val left = x[i].roundToInt()
            val right = (x[i] + w[i]).roundToInt()
            left to measurables[i].measure(Constraints.fixed((right - left).coerceAtLeast(0), high))
        }
        val gear = measurables[count].measure(Constraints.fixed(one, high))
        val close = measurables[count + 1].measure(Constraints.fixed(one, high))
        layout(constraints.maxWidth, high) {
            tabs.forEach { (left, tab) -> tab.placeRelative(left, 0) }
            gear.placeRelative(constraints.maxWidth - one * 2, 0)
            close.placeRelative(constraints.maxWidth - one, 0)
        }
    }
}

/** One tab: its glyph, and its name opening out from the glyph as it is picked. */
@Composable
private fun Tab(
    state: ProfileMenuState,
    page: ProfileMenuPage,
    index: Int,
    widths: ProfileMenuWidths,
    name: String,
    tabIcon: @Composable (ProfileMenuPage) -> Unit,
    tint: (ProfileMenuPage, Float) -> Color,
    onTab: (ProfileMenuPage) -> Unit,
    modifier: Modifier,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    fun picked(): Float {
        val shares = state.shares()
        return if (index < shares.size) shares[index] * state.panel.value.coerceIn(0f, 1f) else 0f
    }
    Box(
        modifier = modifier
            .testTag(ProfileMenuTags.tab(page))
            .clip(CircleShape)
            .selectable(selected = state.selected == page, role = Role.Tab) { if (state.isOpen) onTab(page) }
            .semantics { contentDescription = name },
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Layout(
                modifier = Modifier
                    .fillMaxSize()
                    // The colour is laid over both while drawing, so it follows the movement with no recomposition.
                    .drawWithContent {
                        val paint = Paint().apply { colorFilter = ColorFilter.tint(tint(page, picked()), BlendMode.SrcIn) }
                        drawIntoCanvas { canvas ->
                            canvas.saveLayer(Rect(Offset.Zero, size), paint)
                            drawContent()
                            canvas.restore()
                        }
                    },
                content = {
                    Box(Modifier.size(ICON), contentAlignment = Alignment.Center) { tabIcon(page) }
                    // The tab is named once, by its own description.
                    Text(
                        name,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.clearAndSetSemantics { testTag = ProfileMenuTags.name(page) },
                    )
                },
            ) { measurables, constraints ->
                val glyph = measurables[0].measure(Constraints())
                val text = measurables[1].measure(Constraints())
                val share = if (widths.extra > 0f) picked() else 0f
                val gap = NAME_GAP.roundToPx()
                val all = glyph.width + (gap + text.width) * share
                val start = ((constraints.maxWidth - all) / 2f).roundToInt()
                layout(constraints.maxWidth, constraints.maxHeight) {
                    glyph.placeRelative(start, (constraints.maxHeight - glyph.height) / 2)
                    if (share > 0f) {
                        val at = start + glyph.width + (gap * share).roundToInt()
                        val x = if (rtl) constraints.maxWidth - at - text.width else at
                        text.placeWithLayer(x, (constraints.maxHeight - text.height) / 2) {
                            val shown = text.width * share
                            val left = if (rtl) text.width - shown else 0f
                            shape = MenuWindow(Rect(left, 0f, left + shown, text.height.toFloat()), 0f)
                            clip = true
                            alpha = profileMenuFade(share, 0.5f, 0.94f)
                        }
                    }
                }
            }
        }
    }
}

/** The panels under the row. Only the picked one and one still on its way out are composed. */
@Composable
private fun Panels(
    state: ProfileMenuState,
    widths: ProfileMenuWidths,
    heights: MutableMap<ProfileMenuPage, Int>,
    rtl: Boolean,
    look: ProfileMenuLook,
    panel: @Composable (ProfileMenuPage) -> Unit,
) {
    val shown by remember(state) {
        derivedStateOf {
            val up = state.panel.value > 0.001f
            state.pages.filter { it == state.selected || (up && state.weight(it).value > 0.001f) }
        }
    }
    CompositionLocalProvider(LocalContentColor provides look.ink) {
        Box {
            shown.forEach { page ->
                key(page) {
                    val picked = state.selected == page
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .testTag(ProfileMenuTags.panel(page))
                            .graphicsLayer {
                                val index = state.pages.indexOf(page)
                                val shares = state.shares()
                                if (index !in shares.indices) return@graphicsLayer
                                var centre = 0f
                                for (i in shares.indices) centre += shares[i] * i
                                val extent = state.panel.value * state.open.value
                                // Two panels are never readable at once: each waits for more than half.
                                alpha = profileMenuFade(extent, 0.32f, 0.95f) * profileMenuFade(shares[index], 0.5f, 0.95f)
                                translationX = PANEL_TRAVEL.toPx() * (index - centre).coerceIn(-1f, 1f) * if (rtl) -1f else 1f
                                translationY = -PANEL_DROP.toPx() * (1f - extent.coerceIn(0f, 1f))
                            }
                            .onSizeChanged { heights[page] = it.height }
                            .then(if (picked) Modifier else Modifier.untouchable().clearAndSetSemantics {})
                            .verticalScroll(state.scroll(page))
                            .padding(vertical = PANEL_PADDING),
                    ) {
                        panel(page)
                    }
                }
            }
        }
    }
}

/** Takes every touch before what is inside can, for a panel on its way out. */
private fun Modifier.untouchable(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}
