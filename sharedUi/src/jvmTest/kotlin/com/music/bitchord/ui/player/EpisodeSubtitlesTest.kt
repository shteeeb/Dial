package com.music.bitchord.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import coil3.PlatformContext
import coil3.request.ImageRequest
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.model.Song
import com.music.bitchord.playback.PlaybackPosition
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** An episode's captions over its full-screen picture: which one is up, and where it stands. */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class EpisodeSubtitlesTest {
    private val lines = listOf(
        LyricLine(0, ""),
        LyricLine(12_000, "one", sungUntilMs = 14_000),
        LyricLine(14_000, "two", sungUntilMs = 15_900),
        LyricLine(16_000, "three", sungUntilMs = 18_000),
        LyricLine(25_000, "four", sungUntilMs = 27_000),
    )

    private fun alone(positionMs: Long) = subtitleAt(lines, positionMs, rolling = false)?.let { lines[it.current].text }

    @Test
    fun `the caption for the position, and none in a pause or after the end`() {
        assertNull(alone(0))
        assertNull(alone(11_999))
        assertEquals("one", alone(12_000))
        assertEquals("one", alone(13_999))
        assertEquals("two", alone(14_000))
        // A tenth of a second to the next one is no pause.
        assertEquals("two", alone(15_950))
        assertEquals("three", alone(16_000))
        assertNull(alone(18_000))
        assertNull(alone(24_999))
        assertEquals("four", alone(25_000))
        assertNull(alone(27_000))
        assertNull(alone(9_000_000))
        // Back again, as a seek goes.
        assertEquals("one", alone(12_500))
        assertNull(subtitleAt(emptyList(), 5_000, rolling = false))
    }

    @Test
    fun `an automatic caption keeps the one before it above, but not across a pause`() {
        fun rolled(positionMs: Long) = subtitleAt(lines, positionMs, rolling = true)
        assertEquals(Subtitle(-1, 1), rolled(12_000))
        assertEquals(Subtitle(1, 2), rolled(14_000))
        assertEquals(Subtitle(2, 3), rolled(16_000))
        assertNull(rolled(18_000))
        assertEquals(Subtitle(-1, 4), rolled(25_000))
        val long = listOf(LyricLine(0, "a", sungUntilMs = 1_000), LyricLine(1_000, "b".repeat(60), sungUntilMs = 2_000))
        assertEquals(Subtitle(-1, 1), subtitleAt(long, 1_500, rolling = true))
    }

    @Test
    fun `a caption with no end of its own goes with the next, or after some seconds`() {
        val file = listOf(LyricLine(1_000, "one"), LyricLine(3_000, "two"))
        assertEquals(0, subtitleAt(file, 2_999, rolling = false)?.current)
        assertEquals(1, subtitleAt(file, 9_999, rolling = false)?.current)
        assertNull(subtitleAt(file, 10_000, rolling = false))
    }

    @Test
    fun `the clock rests until exactly the next change`() {
        val captions = List(6_000) { LyricLine(it * 2_000L, "line $it", sungUntilMs = it * 2_000L + if (it % 3 == 0) 1_000 else 2_000) }
        var at = 0L
        var changes = 0
        while (true) {
            val next = nextSubtitleChangeMs(captions, at)
            if (next == Long.MAX_VALUE) break
            assertTrue("$at -> $next", next > at)
            assertEquals(subtitleAt(captions, at, true), subtitleAt(captions, next - 1, true))
            assertFalse(subtitleAt(captions, at, true) == subtitleAt(captions, next, true))
            at = next
            changes += 1
        }
        assertEquals(8_000, changes)
    }

    @Test
    fun `only an episode with captions offers them`() {
        assertTrue(offersSubtitles(episode = true, lines))
        assertFalse(offersSubtitles(episode = false, lines))
        assertFalse(offersSubtitles(episode = true, null))
        assertFalse(offersSubtitles(episode = true, emptyList()))
        assertFalse(offersSubtitles(episode = true, listOf(LyricLine(0, ""))))
    }

    private inline fun <reified T> stub(crossinline answer: (Method, Array<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            answer(method, args ?: emptyArray())
        } as T

    private val on = MutableStateFlow(false)
    private var heights = emptyList<Int>()
    private val zero = MutableStateFlow(0)

    @Before
    fun host() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val settings = stub<PlayerSettingsSource> { method, args ->
            when (method.name) {
                "getVideoCaptions" -> on
                "setVideoCaptions" -> on.value = args[0] as Boolean
                else -> error("not stubbed: ${method.name}")
            }
        }
        PlayerPlatform.install(
            stub<PlayerHost> { method, _ ->
                when (method.name) {
                    "getSettings" -> settings
                    "getMusicVideoQuality" -> MutableStateFlow(MusicVideoQualityUi(heights = heights, activeHeight = heights.firstOrNull()))
                    "MusicVideo" -> Unit
                    else -> error("not stubbed: ${method.name}")
                }
            },
        )
    }

    @After
    fun letGoOfMain() = Dispatchers.resetMain()

    private val position = PlaybackPosition()

    /** The player on a small phone held sideways, 640 by 360 dp, paused so that the controls stay. */
    private fun ComposeUiTest.player(
        captions: List<LyricLine>?,
        automatic: Boolean = false,
        fontScale: Float = 1f,
        title: String = "Episode",
        corner: PlayerCornerButton? = null,
    ) {
        val playhead = LyricPlayhead(position, mutableIntStateOf(0).also { it.intValue = zero.value })
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1.5f, fontScale),
                LocalLyricsAutomatic provides automatic,
                LocalPlayerCornerButton provides corner,
            ) {
                Box(Modifier.testTag("player").size(640.dp, 360.dp)) {
                    FullscreenVideoPlayer(
                        song = Song(videoId = "episode", title = title, artist = "Show", thumbnailUrl = null),
                        isPlaying = false,
                        artRequest = ImageRequest.Builder(PlatformContext.INSTANCE).data(null).build(),
                        onRenderedChanged = {},
                        rendered = true,
                        onExitFullscreen = {},
                        scrubber = { Box(Modifier.testTag("scrubber").fillMaxWidth().height(56.dp).background(Color.Gray)) },
                        transport = { Box(Modifier.testTag("transport").size(300.dp, 76.dp).background(Color.DarkGray)) },
                        episode = true,
                        captions = captions,
                        captionsPlayhead = playhead,
                    )
                }
            }
        }
    }

    private fun ComposeUiTest.bounds(tag: String): Rect = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.shown(text: String) = onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeUiTest.picture(name: String) {
        val bitmap = onNodeWithTag("player").captureToImage().asSkiaBitmap()
        val file = File("build/captions-video/$name.png").apply { parentFile.mkdirs() }
        file.writeBytes(Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }

    private val button = "Captions"

    @Test
    fun `the button is there with captions, turns them on, and a seek moves them`() = runComposeUiTest {
        position.report(12_500)
        player(lines)
        onNodeWithContentDescription(button).assertIsOff()
        assertFalse(shown("one"))
        picture("off")
        onNodeWithContentDescription(button).performClick()
        waitForIdle()
        onNodeWithContentDescription(button).assertIsOn()
        assertTrue(on.value && shown("one"))
        picture("on")
        position.report(25_100)
        waitForIdle()
        assertTrue(shown("four") && !shown("one"))
        position.report(20_000)
        waitForIdle()
        assertEquals(0, onAllNodesWithTag(SUBTITLES_TAG).fetchSemanticsNodes().size)
    }

    @Test
    fun `with no captions there is no button`() = runComposeUiTest {
        on.value = true
        position.report(12_500)
        player(null)
        assertEquals(0, onAllNodesWithContentDescription(button).fetchSemanticsNodes().size)
    }

    @Test
    fun `they stand clear of the controls, take no touches, and go down when the controls go`() = runComposeUiTest {
        on.value = true
        val two = "A caption a person wrote, long enough to need the second of the two rows that it may have here"
        position.report(1_000)
        player(listOf(LyricLine(0, two, sungUntilMs = 5_000)), fontScale = 2f)
        waitForIdle()
        val up = bounds(SUBTITLES_TAG)
        assertTrue("$up ${bounds("scrubber")}", up.bottom <= bounds("scrubber").top)
        assertTrue("$up ${bounds("transport")}", up.top >= bounds("transport").bottom)
        assertTrue("$up", up.width <= 640 * 1.5f * 0.8f && kotlin.math.abs(up.center.x - 480f) < 2f)
        picture("two-rows-controls")
        // A tap on the caption itself is a tap on the video.
        onNodeWithTag("player").performTouchInput { click(Offset(up.center.x, up.center.y)) }
        waitForIdle()
        assertEquals(0, onAllNodesWithTag("scrubber").fetchSemanticsNodes().size)
        val down = bounds(SUBTITLES_TAG)
        assertTrue("$down", down.top > up.top && down.bottom <= 360 * 1.5f && down.bottom > 330 * 1.5f)
        picture("two-rows-alone")
        onNodeWithTag("player").performTouchInput { click(Offset(down.center.x, down.center.y)) }
        waitForIdle()
        assertEquals(up, bounds(SUBTITLES_TAG))
    }

    private val longTitle = "An episode with a title that is much too long for one row, ".repeat(4)

    private fun ComposeUiTest.titleAt(): Rect = onNodeWithText(longTitle, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    @Test
    fun `a long title ends before the buttons, and keeps clear of a tablet's button in the corner`() = runComposeUiTest {
        heights = listOf(1080, 720)
        player(lines, title = longTitle, corner = PlayerCornerButton(52.dp, right = false))
        val quality = onNodeWithText("FullHD", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val at = titleAt()
        assertTrue("$at", at.left >= 60 * 1.5f)
        assertTrue("$at $quality", at.right + 16 * 1.5f <= quality.left)
        assertTrue(quality.right < onNodeWithContentDescription(button).fetchSemanticsNode().boundsInRoot.left)
        picture("title-corner")
    }

    @Test
    fun `with that button on the right it is the video's own buttons that keep clear`() = runComposeUiTest {
        player(lines, title = longTitle, corner = PlayerCornerButton(52.dp, right = true))
        assertEquals(24 * 1.5f, titleAt().left, 1f)
        val captions = onNodeWithContentDescription(button).fetchSemanticsNode().boundsInRoot
        // The exit button, 30 dp wide, stands 6 dp to the right of this one.
        assertTrue("$captions", captions.right + 36 * 1.5f <= (640 - 60) * 1.5f)
    }

    @Test
    fun `on a phone the title stands where it did`() = runComposeUiTest {
        player(lines, title = longTitle)
        assertEquals(24 * 1.5f, titleAt().left, 1f)
    }

    @Test
    fun `automatic captions are two rows, clear of the controls`() = runComposeUiTest {
        on.value = true
        val spoken = listOf(
            LyricLine(0, "so the thing that I wanted to say about", sungUntilMs = 2_000),
            LyricLine(2_000, "that is it was never really about the money", sungUntilMs = 4_000),
        )
        position.report(3_000)
        player(spoken, automatic = true, fontScale = 2f)
        waitForIdle()
        assertTrue(spoken.all { shown(it.text) })
        val at = bounds(SUBTITLES_TAG)
        assertTrue("$at", at.bottom <= bounds("scrubber").top && at.top >= bounds("transport").bottom)
        picture("automatic")
    }
}
