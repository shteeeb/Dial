package com.music.bitchord.ui.profilemenu

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.music.bitchord.ui.profilemenu.ProfileMenuPage.DIALS
import com.music.bitchord.ui.profilemenu.ProfileMenuPage.PROFILE
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val PAGE = "page"
private val NAMES = mapOf(DIALS to "Dials", PROFILE to "Profile")

/** The photo, near the trailing top of a 400 wide pane. */
private val PHOTO = Rect(340f, 10f, 388f, 58f)
private val PHOTO_RTL = Rect(12f, 10f, 60f, 58f)

/**
 * The profile menu on a controlled clock: what each state shows, what stays
 * where it is, what takes a touch, and what a back swipe does.
 */
@OptIn(ExperimentalTestApi::class)
class ProfileMenuTest {

    private class Seen {
        var page = 0
        var settings = 0
    }

    private fun ComposeUiTest.show(
        state: ProfileMenuState,
        seen: Seen = Seen(),
        photo: Rect = PHOTO,
        pane: Rect = Rect(0f, 0f, 400f, 700f),
        direction: LayoutDirection = LayoutDirection.Ltr,
        fontScale: Float = 1f,
        reduceMotion: Boolean = false,
    ): Seen {
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f, fontScale),
                LocalLayoutDirection provides direction,
            ) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().testTag(PAGE).clickable { seen.page++ })
                        ProfileMenuLayer(
                            state = state,
                            anchor = { photo },
                            pane = { pane },
                            insets = WindowInsets(0.dp),
                            look = ProfileMenuLook(
                                scrim = Color.Black.copy(alpha = 0.3f),
                                ink = Color.White,
                                accent = Color.Red,
                                rim = Color.Gray,
                                closeFill = Color.DarkGray,
                            ),
                            labels = ProfileMenuLabels(
                                tab = { NAMES.getValue(it) },
                                settings = "Settings",
                                close = "Close menu",
                                menu = "Menu",
                                expanded = "Expanded",
                            ),
                            reduceMotion = reduceMotion,
                            surface = { Modifier.background(Color.Green) },
                            face = { Box(Modifier.size(28.dp)) },
                            tabIcon = { Box(Modifier.size(22.dp)) },
                            onTab = { state.tap(it) },
                            onSettings = { if (state.close()) seen.settings++ },
                            panel = { page ->
                                Box(Modifier.fillMaxWidth().height(if (page == DIALS) 240.dp else 180.dp)) {
                                    Text("body of ${page.name}")
                                }
                            },
                        )
                    }
                }
            }
        }
        return seen
    }

    private fun ComposeUiTest.settle() {
        mainClock.advanceTimeBy(1_500)
        waitForIdle()
    }

    private fun ComposeUiTest.open(state: ProfileMenuState) {
        runOnIdle { state.openRow("home", listOf(DIALS, PROFILE)) }
        settle()
    }

    private fun ComposeUiTest.tapTab(page: ProfileMenuPage) {
        onNodeWithTag(ProfileMenuTags.tab(page)).performClick()
    }

    private fun ComposeUiTest.bounds(tag: String): Rect =
        onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    /** What shows of the menu: the box round the surface's colour, which is cut to the window. */
    private fun ComposeUiTest.window(): Rect {
        val pixels = onRoot().captureToImage().toPixelMap()
        var left = pixels.width
        var top = pixels.height
        var right = 0
        var bottom = 0
        for (y in 0 until pixels.height) {
            for (x in 0 until minOf(pixels.width, 400)) {
                val colour = pixels[x, y]
                if (colour.green > 0.6f && colour.red < 0.4f && colour.blue < 0.4f) {
                    left = minOf(left, x)
                    top = minOf(top, y)
                    right = maxOf(right, x + 1)
                    bottom = maxOf(bottom, y + 1)
                }
            }
        }
        return Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
    }

    private fun ComposeUiTest.there(tag: String): Boolean =
        onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    /** The tabs whose names are drawn. */
    private fun ComposeUiTest.named(): List<ProfileMenuPage> = NAMES.keys.filter { page ->
        onAllNodesWithTag(ProfileMenuTags.name(page), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .any { it.layoutInfo.isPlaced }
    }

    @Test
    fun theRowAloneNamesNothingAndOpensNoPanel() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state)
        assertFalse(there(ProfileMenuTags.SURFACE))

        open(state)

        assertEquals(emptyList<ProfileMenuPage>(), named())
        assertEquals(null, state.selected)
        assertFalse(there(ProfileMenuTags.panel(DIALS)))
        assertFalse(there(ProfileMenuTags.panel(PROFILE)))
        // Two tabs, Settings and the X, each a whole target, the last where the photo was.
        assertEquals(4 * 48f + 4f, window().width, 2f)
        assertEquals(48f, window().height, 2f)
        assertEquals(PHOTO.center.x, bounds(ProfileMenuTags.CLOSE).center.x, 1f)
        assertEquals(PHOTO.right, window().right, 2f)
    }

    @Test
    fun aPickedTabAloneIsNamedAndASecondTapFoldsItAway() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state)
        open(state)

        tapTab(DIALS)
        settle()
        assertEquals(listOf(DIALS), named())
        onNodeWithTag(ProfileMenuTags.tab(DIALS)).assertIsSelected()
        assertTrue(there(ProfileMenuTags.panel(DIALS)))
        assertEquals(340f, window().width, 2f)
        assertEquals(48f + 240f + 12f, window().height, 2f)

        tapTab(PROFILE)
        settle()
        assertEquals(listOf(PROFILE), named())
        assertFalse(there(ProfileMenuTags.panel(DIALS)))
        assertEquals(48f + 180f + 12f, window().height, 2f)

        tapTab(PROFILE)
        settle()
        assertEquals(emptyList<ProfileMenuPage>(), named())
        assertFalse(there(ProfileMenuTags.panel(PROFILE)))
        assertEquals(48f, window().height, 2f)
        assertEquals(4 * 48f + 4f, window().width, 2f)

        runOnIdle { state.close() }
        settle()
        open(state)
        assertEquals(emptyList<ProfileMenuPage>(), named())
    }

    @Test
    fun eachTabHasOneNameForAScreenReaderInEveryState() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state)
        open(state)
        fun check() {
            NAMES.values.forEach { name ->
                assertEquals(name, 1, onAllNodesWithContentDescription(name).fetchSemanticsNodes().size)
                assertEquals(name, 0, onAllNodesWithText(name).fetchSemanticsNodes().size)
            }
        }
        check()
        tapTab(DIALS)
        settle()
        check()
    }

    @Test
    fun theXStaysPutAndTheRowNeverPulsesWhileTabsChange() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state)
        open(state)
        tapTab(DIALS)
        settle()

        val x = bounds(ProfileMenuTags.CLOSE)
        val gear = bounds(ProfileMenuTags.SETTINGS)
        val width = window().width
        tapTab(PROFILE)
        repeat(8) { frame ->
            mainClock.advanceTimeBy(32)
            assertEquals("X at $frame", x, bounds(ProfileMenuTags.CLOSE))
            assertEquals("gear at $frame", gear, bounds(ProfileMenuTags.SETTINGS))
            assertEquals("width at $frame", width, window().width, 2f)
            // Never two readable names.
            assertTrue(state.shares().count { it > 0.5f } <= 1)
            // No gap and no overlap between the tabs.
            assertEquals(
                bounds(ProfileMenuTags.tab(DIALS)).right,
                bounds(ProfileMenuTags.tab(PROFILE)).left,
                0.01f,
            )
        }
    }

    @Test
    fun aTapMidwayTurnsTheMovementRoundFromWhereItIs() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state)
        open(state)
        tapTab(DIALS)
        settle()

        tapTab(PROFILE)
        mainClock.advanceTimeBy(64)
        val before = runOnIdle { Triple(state.open.value, state.panel.value, state.shares().toList()) }
        runOnIdle { state.tap(DIALS) }
        mainClock.advanceTimeByFrame()
        val after = runOnIdle { Triple(state.open.value, state.panel.value, state.shares().toList()) }
        assertEquals(before.first, after.first, 0.05f)
        assertEquals(before.second, after.second, 0.05f)
        assertEquals(before.third[0], after.third[0], 0.2f)

        settle()
        assertEquals(listOf(DIALS), named())
    }

    @Test
    fun anOutsideTapClosesAndNothingBehindEverHearsIt() = runComposeUiTest {
        val state = ProfileMenuState()
        val seen = show(state)
        open(state)
        tapTab(DIALS)
        settle()

        onRoot().performTouchInput { down(Offset(40f, 600f)); up() }
        assertFalse(state.isOpen)
        mainClock.advanceTimeBy(48)

        // Still closing: a touch outside and a touch on a tab both do nothing.
        onRoot().performTouchInput { down(Offset(40f, 600f)); up() }
        onRoot().performTouchInput { down(Offset(PHOTO.center.x - 150f, PHOTO.center.y)); up() }
        assertEquals(0, seen.page)
        assertEquals(null, state.selected)

        settle()
        assertFalse(there(ProfileMenuTags.SURFACE))
        onRoot().performTouchInput { down(Offset(40f, 600f)); up() }
        mainClock.advanceTimeByFrame()
        assertEquals(1, seen.page)
    }

    @Test
    fun besideTheRowIsOutsideIt() = runComposeUiTest {
        val state = ProfileMenuState()
        val seen = show(state)
        open(state)
        // Where the panel's width will be, level with the row, with no panel up.
        onRoot().performTouchInput { down(Offset(80f, PHOTO.center.y)); up() }
        assertFalse(state.isOpen)
        assertEquals(0, seen.page)
    }

    @Test
    fun aDragThatStartsInThePanelIsNotAnOutsideTap() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state)
        open(state)
        tapTab(DIALS)
        settle()

        onRoot().performTouchInput {
            down(Offset(200f, 150f))
            moveTo(Offset(100f, 500f))
            moveTo(Offset(40f, 650f))
            up()
        }
        assertTrue(state.isOpen)
        assertEquals(DIALS, state.selected)
    }

    @Test
    fun theXAndEscapeCloseTheWholeMenu() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state)
        open(state)
        onNodeWithTag(ProfileMenuTags.CLOSE).performClick()
        settle()
        assertFalse(state.present)

        open(state)
        tapTab(DIALS)
        settle()
        onNodeWithTag(ProfileMenuTags.CLOSE).performKeyInput { pressKey(Key.Escape) }
        settle()
        assertFalse(state.present)
    }

    @Test
    fun anActionRunsOnce() = runComposeUiTest {
        val state = ProfileMenuState()
        val seen = show(state)
        open(state)
        onNodeWithTag(ProfileMenuTags.SETTINGS).performClick()
        mainClock.advanceTimeByFrame()
        onNodeWithTag(ProfileMenuTags.SETTINGS).performClick()
        settle()
        assertEquals(1, seen.settings)
        assertFalse(state.close())
        assertFalse(state.commitBack())
    }

    @Test
    fun aBackSwipeFoldsWithTheFingerAndCanBeGivenUp() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state)
        open(state)
        tapTab(DIALS)
        settle()
        val full = window()

        runOnIdle { state.beginBack() }
        var last = full.width + 1f
        for (p in listOf(0f, 0.25f, 0.5f, 1f)) {
            runOnIdle { runBlocking { state.backProgress(p) } }
            mainClock.advanceTimeByFrame()
            assertEquals(1f - ProfileMenuState.BACK_ROW_FOLD * p, state.open.value, 0.001f)
            assertEquals(1f - ProfileMenuState.BACK_PANEL_FOLD * p, state.panel.value, 0.001f)
            val now = window()
            assertTrue("narrows at $p", p == 0f || now.width < last)
            assertEquals("trailing edge at $p", full.right, now.right, 2f)
            assertEquals("top at $p", full.top, now.top, 2f)
            last = now.width
        }
        // The finger comes back: the same menu comes back with it.
        runOnIdle { runBlocking { state.backProgress(0.25f) } }
        mainClock.advanceTimeByFrame()
        assertEquals(1f - ProfileMenuState.BACK_ROW_FOLD * 0.25f, state.open.value, 0.001f)

        runOnIdle { state.cancelBack() }
        settle()
        assertTrue(state.isOpen)
        assertEquals(DIALS, state.selected)
        assertEquals(1f, state.open.value, 0.001f)
        assertEquals(1f, state.panel.value, 0.001f)
        assertEquals(listOf(DIALS), named())
        assertEquals(full, window())
    }

    @Test
    fun aBackSwipeOnTheRowAloneCanBeGivenUpToo() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state)
        open(state)

        runOnIdle { state.beginBack() }
        runOnIdle { runBlocking { state.backProgress(1f) } }
        mainClock.advanceTimeByFrame()
        assertEquals(0f, state.panel.value, 0.001f)
        runOnIdle { state.cancelBack() }
        settle()

        assertTrue(state.isOpen)
        assertEquals(null, state.selected)
        assertEquals(1f, state.open.value, 0.001f)
        assertEquals(emptyList<ProfileMenuPage>(), named())
    }

    @Test
    fun aBackSwipeThatGoesThroughClosesOnceFromWhereItIs() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state)
        open(state)
        tapTab(DIALS)
        settle()

        runOnIdle { state.beginBack() }
        runOnIdle { runBlocking { state.backProgress(0.5f) } }
        val at = state.open.value
        assertTrue(runOnIdle { state.commitBack() })
        mainClock.advanceTimeByFrame()
        assertTrue("goes on from $at", state.open.value <= at + 0.001f)
        assertFalse(runOnIdle { state.commitBack() })
        settle()
        assertFalse(state.present)
    }

    @Test
    fun backWithNoProgressClosesTheMenu() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state)
        open(state)
        assertTrue(runOnIdle { state.commitBack() })
        settle()
        assertFalse(state.present)
    }

    @Test
    fun aPageThatGoesTakesItsMenuWithItAtOnce() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state)
        open(state)
        tapTab(DIALS)
        settle()

        runOnIdle { state.discard() }
        mainClock.advanceTimeByFrame()
        assertFalse(there(ProfileMenuTags.SURFACE))
        assertFalse(there(ProfileMenuTags.SCRIM))
        // A back that was under way does not bring it back.
        runOnIdle { state.cancelBack() }
        settle()
        assertFalse(there(ProfileMenuTags.SURFACE))
    }

    @Test
    fun reducedMotionIsThereAtOnce() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state, reduceMotion = true)
        runOnIdle { state.openRow("home", listOf(DIALS, PROFILE)) }
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        assertEquals(1f, state.open.value, 0f)
        tapTab(DIALS)
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        assertEquals(1f, state.panel.value, 0f)
        runOnIdle { state.close() }
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        assertFalse(state.present)
    }

    @Test
    fun rightToLeftIsTheMirrorOfIt() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state, photo = PHOTO_RTL, direction = LayoutDirection.Rtl)
        open(state)
        assertEquals(PHOTO_RTL.center.x, bounds(ProfileMenuTags.CLOSE).center.x, 1f)
        assertEquals(PHOTO_RTL.left, window().left, 2f)
        tapTab(DIALS)
        settle()
        assertEquals(PHOTO_RTL.center.x, bounds(ProfileMenuTags.CLOSE).center.x, 1f)
        assertTrue(bounds(ProfileMenuTags.tab(DIALS)).left > bounds(ProfileMenuTags.tab(PROFILE)).right - 1f)
        assertEquals(listOf(DIALS), named())
    }

    @Test
    fun aRowWithNoRoomForANameKeepsItsIconsAndTheirNames() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state, pane = Rect(188f, 0f, 400f, 700f))
        open(state)
        tapTab(DIALS)
        settle()
        assertEquals(emptyList<ProfileMenuPage>(), named())
        assertTrue(there(ProfileMenuTags.panel(DIALS)))
        assertEquals(1, onAllNodesWithContentDescription("Dials").fetchSemanticsNodes().size)
        assertEquals(48f, bounds(ProfileMenuTags.tab(DIALS)).width, 1f)
    }

    @Test
    fun largeTextStillLeavesEveryTargetWholeAndTheXInPlace() = runComposeUiTest {
        val state = ProfileMenuState()
        show(state, fontScale = 2f)
        open(state)
        tapTab(PROFILE)
        settle()
        assertEquals(PHOTO.center.x, bounds(ProfileMenuTags.CLOSE).center.x, 1f)
        listOf(ProfileMenuTags.tab(DIALS), ProfileMenuTags.tab(PROFILE), ProfileMenuTags.SETTINGS).forEach {
            assertTrue(it, bounds(it).width >= 47f)
        }
        assertTrue(window().left >= 0f)
    }

    @Test
    fun theWidthsAddUp() {
        val widths = profileMenuWidths(3, 48f, 4f, 80f, 340f, 380f, 376f)
        assertEquals(244f, widths.compact, 0.01f)
        assertEquals(340f, widths.full, 0.01f)
        for (panel in listOf(0f, 0.3f, 1f)) {
            val (x, w) = profileMenuTabs(widths, 48f, panel, floatArrayOf(0f, 1f, 0f))
            val row = widths.compact + (widths.full - widths.compact) * panel
            // Trailing aligned in the menu's whole width: the tabs end where Settings begins.
            assertEquals(widths.full - 2 * 48f, x.last() + w.last(), 0.01f)
            assertEquals(widths.full - row + 4f, x.first(), 0.01f)
            for (i in 1 until x.size) assertEquals(x[i - 1] + w[i - 1], x[i], 0.01f)
            assertTrue(w.all { it >= 48f - 0.01f })
        }
    }
}
