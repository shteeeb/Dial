package com.music.bitchord.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The one-row player's buttons for an episode with captions: captions, comments, the capsule and the queue. */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class EpisodeActionRowTest {
    /** A host with only what the row reads; anything else asked of it fails with its name. */
    private inline fun <reified T> stub(crossinline answer: (Method) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> answer(method) } as T

    @Before
    fun host() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val settings = stub<PlayerSettingsSource> { method ->
            when (method.name) {
                "getOutputIcons" -> MutableStateFlow(emptyMap<String, String>())
                "getShowListenTogetherButton" -> MutableStateFlow(true)
                "getReduceAnimation" -> MutableStateFlow(true)
                else -> error("not stubbed: ${method.name}")
            }
        }
        PlayerPlatform.install(
            stub<PlayerHost> { method ->
                when (method.name) {
                    "getSettings" -> settings
                    "getParty" -> MutableStateFlow(PartyUi())
                    "rememberAudioOutputs" -> emptyList<AudioOutputDevice>()
                    else -> error("not stubbed: ${method.name}")
                }
            },
        )
    }

    @After
    fun letGoOfMain() = Dispatchers.resetMain()

    private val tapped = mutableListOf<String>()

    private fun ComposeUiTest.row(widthDp: Int, captions: Boolean) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(2f)) {
            Box(Modifier.testTag("row").width(widthDp.dp).background(Color(0xFF402030))) {
                PlayerActionRow(
                    lyricsOpen = false,
                    queueOpen = false,
                    shuffleEnabled = false,
                    repeatMode = 0,
                    autoplayEnabled = false,
                    onToggleLyrics = { tapped += "first" },
                    onToggleQueue = { tapped += "queue" },
                    onToggleShuffle = {},
                    onCycleRepeat = {},
                    onToggleAutoplay = {},
                    onOpenOutput = {},
                    onListenTogether = {},
                    onOpenListenTogetherMembers = {},
                    comments = !captions,
                    captions = captions,
                    onOpenComments = if (captions) ({ tapped += "comments" }) else null,
                )
            }
        }
    }

    private fun ComposeUiTest.middle(name: String): Float =
        onNodeWithContentDescription(name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center.x / 2f

    private fun ComposeUiTest.picture(name: String) {
        val bitmap = onNodeWithTag("row").captureToImage().asSkiaBitmap()
        val file = File("build/captions-row/$name.png").apply { parentFile.mkdirs() }
        file.writeBytes(Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }

    @Test
    fun `captions and comments are two buttons, and the capsule stays in the middle`() = runComposeUiTest {
        row(360, captions = true)
        val captions = middle("Captions")
        val comments = middle("Comments")
        val shuffle = middle("Shuffle off")
        val queue = middle("Up next")
        assertTrue("$captions $comments $shuffle $queue", captions + 40 < comments && comments + 80 < shuffle && shuffle < queue)
        assertTrue("capsule at $shuffle", abs(shuffle - 180f) < 1f)
        assertTrue("outer glyphs at $captions and $queue", abs(captions - (360f - queue)) < 1f)
        picture("captions-360")
        onNodeWithContentDescription("Captions", useUnmergedTree = true).performClick()
        onNodeWithContentDescription("Comments", useUnmergedTree = true).performClick()
        assertEquals(listOf("first", "comments"), tapped)
    }

    @Test
    fun `in a narrow row all four are still there and none lies over another`() = runComposeUiTest {
        row(300, captions = true)
        val at = listOf("Captions", "Comments", "Shuffle off", "Up next").map { middle(it) }
        assertTrue("$at", at[1] - at[0] >= 43.5f && at[2] - at[1] >= 22 + 78 && at[3] - at[2] >= 78 + 22)
        picture("captions-300")
    }

    @Test
    fun `with no captions the comments have the first button, alone`() = runComposeUiTest {
        row(360, captions = false)
        assertTrue(middle("Comments") < 60f)
        assertTrue(abs(middle("Shuffle off") - 180f) < 1f)
        picture("comments-360")
        onNodeWithContentDescription("Comments", useUnmergedTree = true).performClick()
        assertEquals(listOf("first"), tapped)
    }
}
