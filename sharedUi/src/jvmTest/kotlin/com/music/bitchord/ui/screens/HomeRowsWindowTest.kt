package com.music.bitchord.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What Home's list keeps made as it is swiped between its two dials: see
 * [HomeRowsWindow]. Rows are counted as they are made and taken down; the
 * dials' grids sit in a BoxWithConstraints, as the real ones do, so a grid
 * is made only when its row is measured.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalFoundationApi::class)
class HomeRowsWindowTest {
    private class Counts {
        val made = HashMap<Any, Int>()
        val gone = HashMap<Any, Int>()
        fun made(key: Any) = made[key] ?: 0
        fun gone(key: Any) = gone[key] ?: 0
    }

    private val dial = SPEED_DIAL_PAGE_KEYS.first { it != "skeleton:speed-dial" }
    private val artists = ARTIST_DIAL_PAGE_KEY

    /** A list like Home's: the logo's room, the two dials a screen each, then the feed. */
    private fun swipe(window: (Density) -> LazyLayoutCacheWindow, steps: List<Float>): Counts {
        val counts = Counts()
        val result = Counts()
        runComposeUiTest {
            lateinit var state: LazyListState
            lateinit var scope: CoroutineScope
            setContent {
                val cache = remember { window(Density(1f)) }
                state = rememberLazyListState(cacheWindow = cache)
                SideEffect { (cache as? HomeRowsWindow)?.list = state }
                scope = rememberCoroutineScope()
                // One pixel to the dp, so the steps below are in the rows' own units.
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    LazyColumn(state = state, modifier = Modifier.size(400.dp, SCREEN.dp)) {
                        item(key = "home-logo-space") { Spacer(Modifier.height(100.dp)) }
                        item(key = dial) { Row(dial, SCREEN.dp, counts) }
                        item(key = artists) { Row(artists, SCREEN.dp, counts) }
                        items(12, key = { "feed:$it" }) { Row("feed:$it", 300.dp, counts) }
                    }
                }
            }
            waitForIdle()
            for (step in steps) {
                // In parts, as a swipe goes: the list is told each part.
                runOnIdle { scope.launch { repeat(PARTS) { state.scrollBy(step / PARTS) } } }
                waitForIdle()
            }
            // Before the test takes the whole list down.
            result.made += counts.made
            result.gone += counts.gone
        }
        return result
    }

    @Composable
    private fun Row(key: Any, height: Dp, counts: Counts) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(height)) {
            DisposableEffect(key) {
                counts.made[key] = counts.made(key) + 1
                onDispose { counts.gone[key] = counts.gone(key) + 1 }
            }
        }
    }

    @Test
    fun theArtistsDialStaysMadeWhenSwipedBackToTheSpeedDial() {
        // Up to the artists' dial, back down to the speed dial, up again.
        val counts = swipe({ HomeRowsWindow(keep = false) }, listOf(DIAL_STEP, -DIAL_STEP, DIAL_STEP))
        assertEquals("the artists' dial is made once", 1, counts.made(artists))
        assertEquals("and never taken down", 0, counts.gone(artists))
    }

    @Test
    fun theSpeedDialStaysMadeWhenSwipedToTheArtistsDial() {
        val counts = swipe({ HomeRowsWindow(keep = false) }, listOf(DIAL_STEP, -DIAL_STEP, DIAL_STEP, -DIAL_STEP))
        assertEquals(1, counts.made(dial))
        assertEquals(0, counts.gone(dial))
    }

    @Test
    fun pastTheDialsTheyAreTakenDownAsBefore() {
        // Well down the feed, with Home not kept: nothing is held behind.
        val counts = swipe({ HomeRowsWindow(keep = false) }, listOf(DIAL_STEP, DIAL_STEP, 1200f, 1200f))
        assertEquals(1, counts.gone(dial))
        assertEquals(1, counts.gone(artists))
    }

    @Test
    fun homeKeptHoldsAScreenBehindAsBefore() {
        // Kept: a whole screen behind, wherever the list is.
        val counts = swipe({ HomeRowsWindow(keep = true) }, listOf(DIAL_STEP, -DIAL_STEP, DIAL_STEP))
        assertEquals(0, counts.gone(artists))
        assertEquals(0, counts.gone(dial))
    }

    /**
     * A held row ([HoldMadeUntilShown]) far behind the windows, then let go.
     * [shown] stands in for "has been on screen". Gives the counts while held
     * and after it is let go.
     */
    private fun holdThenLetGo(): Pair<Counts, Counts> {
        val counts = Counts()
        val held = Counts()
        val letGo = Counts()
        runComposeUiTest {
            lateinit var state: LazyListState
            lateinit var scope: CoroutineScope
            var shown by mutableStateOf(false)
            setContent {
                val cache = remember { HomeRowsWindow(keep = false) }
                state = rememberLazyListState(cacheWindow = cache)
                SideEffect { cache.list = state }
                scope = rememberCoroutineScope()
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    LazyColumn(state = state, modifier = Modifier.size(400.dp, SCREEN.dp)) {
                        item(key = "home-logo-space") { Spacer(Modifier.height(100.dp)) }
                        item(key = dial) { Row(dial, SCREEN.dp, counts) }
                        item(key = artists) {
                            HoldMadeUntilShown { shown }
                            Row(artists, SCREEN.dp, counts)
                        }
                        items(12, key = { "feed:$it" }) { Row("feed:$it", 300.dp, counts) }
                    }
                }
            }
            waitForIdle()
            fun scroll(px: Float) {
                runOnIdle { scope.launch { repeat(PARTS) { state.scrollBy(px / PARTS) } } }
                waitForIdle()
            }
            // To the artists' dial, then far down the feed.
            listOf(DIAL_STEP, DIAL_STEP, 900f, 900f).forEach(::scroll)
            runOnIdle {
                held.made += counts.made
                held.gone += counts.gone
                assertEquals("held: not on screen", false, state.layoutInfo.showsRow(artists))
            }
            runOnIdle { shown = true }
            waitForIdle()
            scroll(10f)
            letGo.made += counts.made
            letGo.gone += counts.gone
        }
        return held to letGo
    }

    @Test
    fun aHeldRowStaysMadeOffScreenUntilLetGo() {
        val (held, letGo) = holdThenLetGo()
        assertEquals("made once", 1, held.made(artists))
        assertEquals("kept while held, far past the windows", 0, held.gone(artists))
        // The speed dial, not held, is taken down as before.
        assertEquals(1, held.gone(dial))
        assertEquals("let go: it goes by the windows again", 1, letGo.gone(artists))
    }

    @Test
    fun showsRowCountsOnlyRowsInView() {
        var info: androidx.compose.foundation.lazy.LazyListLayoutInfo? = null
        runComposeUiTest {
            lateinit var state: LazyListState
            setContent {
                state = rememberLazyListState()
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    LazyColumn(state = state, modifier = Modifier.size(400.dp, SCREEN.dp)) {
                        item(key = dial) { Spacer(Modifier.height(SCREEN.dp)) }
                        item(key = artists) { Spacer(Modifier.height(SCREEN.dp)) }
                    }
                }
            }
            waitForIdle()
            runOnIdle { info = state.layoutInfo }
        }
        val layout = requireNotNull(info)
        assertTrue(layout.showsRow(dial))
        assertEquals(false, layout.showsRow(artists))
    }

    /** Layouts of a list like Home's at its top, on the artists' dial, and in the feed. */
    private fun layoutsAt(vararg firstItems: Int): List<androidx.compose.foundation.lazy.LazyListLayoutInfo> {
        val infos = mutableListOf<androidx.compose.foundation.lazy.LazyListLayoutInfo>()
        runComposeUiTest {
            lateinit var state: LazyListState
            lateinit var scope: CoroutineScope
            setContent {
                state = rememberLazyListState()
                scope = rememberCoroutineScope()
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    LazyColumn(state = state, modifier = Modifier.size(400.dp, SCREEN.dp)) {
                        item(key = "home-logo-space") { Spacer(Modifier.height(100.dp)) }
                        item(key = dial) { Spacer(Modifier.height(SCREEN.dp)) }
                        item(key = artists) { Spacer(Modifier.height(SCREEN.dp)) }
                        items(12, key = { "feed:$it" }) { Spacer(Modifier.height(300.dp)) }
                    }
                }
            }
            for (first in firstItems) {
                runOnIdle { scope.launch { state.scrollToItem(first) } }
                waitForIdle()
                runOnIdle { infos += state.layoutInfo }
            }
        }
        return infos
    }

    @Test
    fun aJumpToTheFeedCountsAsPastTheDials() {
        // At the top, on the artists' dial, and jumped straight into the feed.
        val (top, onArtists, feed) = layoutsAt(0, 2, 5)
        assertEquals(false, top.pastTheDials())
        assertEquals(false, onArtists.pastTheDials())
        assertTrue(onArtists.showsRow(artists))
        assertTrue("a hold is let go here, though the dial was never shown", feed.pastTheDials())
        assertEquals(false, feed.showsRow(artists))
    }

    @Test
    fun theWindowBehindGoesByWhatIsOnScreen() {
        assertEquals(400, homeRowsBehind(800, keep = false, dialsInView = true))
        assertEquals(0, homeRowsBehind(800, keep = false, dialsInView = false))
        assertEquals(800, homeRowsBehind(800, keep = true, dialsInView = false))
        assertEquals(800, homeRowsBehind(800, keep = true, dialsInView = true))
        assertTrue(isDialRow(ARTIST_DIAL_PAGE_KEY))
        assertTrue(SPEED_DIAL_PAGE_KEYS.all { isDialRow(it) })
        assertEquals(false, isDialRow("feed:0"))
        assertEquals(false, isDialRow(null))
    }

    private companion object {
        const val SCREEN = 800
        const val PARTS = 8

        /** From one dial to the other: a screen. */
        const val DIAL_STEP = SCREEN.toFloat()
    }
}
