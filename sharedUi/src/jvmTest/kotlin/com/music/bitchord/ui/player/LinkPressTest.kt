package com.music.bitchord.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A linked name's press is rounded, and must not take the corner off the name's
 * own first letter, which a pixel face starts flush with the line.
 */
@OptIn(ExperimentalTestApi::class)
class LinkPressTest {
    @Test
    fun theRoundedPressCutsNoLetterAndTakesNoRoom() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.testTag("page").size(80.dp, 40.dp).background(Color.Black)) {
                    // A name whose ink fills its line out to the very corners.
                    Box(Modifier.offset(20.dp, 10.dp).testTag("line")) {
                        Box(Modifier.linkPress {}) {
                            Box(Modifier.size(40.dp, 16.dp).background(Color.White))
                        }
                    }
                }
            }
        }

        assertEquals(IntSize(40, 16), onNodeWithTag("line").fetchSemanticsNode().size)
        val pixels = onNodeWithTag("page").captureToImage().toPixelMap()
        listOf(20 to 10, 59 to 10, 20 to 25, 59 to 25).forEach { (x, y) ->
            assertEquals("corner $x,$y", Color.White, pixels[x, y])
        }
    }
}
