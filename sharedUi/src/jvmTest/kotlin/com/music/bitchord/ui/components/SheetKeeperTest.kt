package com.music.bitchord.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalMaterial3Api::class)
class SheetKeeperTest {
    @get:Rule
    val rule = createComposeRule()

    private var tall = 300
    private lateinit var room: Remeasurement
    private var closed = 0
    private lateinit var state: SheetState
    private lateinit var scope: CoroutineScope

    private fun show(kept: Boolean) {
        rule.setContent {
            scope = rememberCoroutineScope()
            state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val keeper = if (kept) rememberSheetKeeper(state) { closed++ } else null
            ModalBottomSheet(
                onDismissRequest = { closed++ },
                sheetState = state,
                dragHandle = null,
                contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
                modifier = Modifier
                    .then(object : RemeasurementModifier {
                        override fun onRemeasurementAvailable(remeasurement: Remeasurement) {
                            room = remeasurement
                        }
                    })
                    .layout { measurable, constraints ->
                        val placed = measurable.measure(constraints.copy(minHeight = 0, maxHeight = minOf(tall, constraints.maxHeight)))
                        layout(placed.width, placed.height) { placed.place(0, 0) }
                    }
                    .onSizeChanged { keeper?.sized(it.height) },
            ) { Box(Modifier.fillMaxWidth().height(200.dp)) }
        }
        rule.waitForIdle()
        assertTrue(state.isVisible)
    }

    /** No room, and room again, in two layouts of one frame: as a window that turns has them. */
    private fun squeeze() {
        rule.runOnIdle {
            tall = 0
            room.forceRemeasure()
            tall = 300
            room.forceRemeasure()
        }
        rule.waitForIdle()
    }

    /** What M3 does by itself, which is why the keeper is there. */
    @Test
    fun aSheetWithNoRoomIsPutAwayInSilence() {
        show(kept = false)
        squeeze()
        assertFalse(state.isVisible)
        assertEquals(0, closed)
    }

    @Test
    fun aSheetThatHadNoRoomComesBack() {
        show(kept = true)
        repeat(3) {
            squeeze()
            assertTrue(state.isVisible)
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        assertTrue(state.isVisible)
        assertEquals(0, closed)
    }

    @Test
    fun aSheetLeftBehindIsClosed() {
        show(kept = true)
        rule.runOnIdle { scope.launch { state.hide() } }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertFalse(state.isVisible)
        assertEquals(1, closed)
    }

    @Test
    fun aSheetPutAwayAfterItCameBackIsClosed() {
        show(kept = true)
        squeeze()
        rule.runOnIdle { scope.launch { state.hide() } }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertFalse(state.isVisible)
        assertEquals(1, closed)
    }
}
