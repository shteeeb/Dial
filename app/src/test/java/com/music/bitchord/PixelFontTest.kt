package com.music.bitchord

import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.music.bitchord.data.settings.AlloFontSettings
import com.music.bitchord.data.settings.AppFont
import com.music.bitchord.data.settings.CustomizationSettings
import com.music.bitchord.data.settings.PixelBodyFont
import com.music.bitchord.ui.theme.PixelFace
import com.music.bitchord.ui.theme.appTypography
import com.music.bitchord.ui.theme.baseFontResource
import com.music.bitchord.ui.theme.face
import com.music.bitchord.ui.theme.fontChain
import com.music.bitchord.ui.theme.forLanguage
import com.music.bitchord.ui.theme.headerFace
import com.music.bitchord.ui.theme.pixelHeaderSize
import com.music.bitchord.ui.theme.pixelHeaderTracking
import com.music.bitchord.ui.theme.pixelTextScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

class PixelFontTest {
    private val allo = AlloFontSettings.DEFAULT
    private val bases = listOf(AppFont.ALLO, AppFont.CLASSIC)

    @Test
    fun pixelWithNoBodyFontChangesOnlyTheHeaders() {
        bases.forEach { base ->
            val normal = appTypography(base, allo)
            val pixel = appTypography(AppFont.PIXEL, allo, pixelBase = base)

            assertNotEquals(normal.headlineMedium.fontFamily, pixel.headlineMedium.fontFamily)
            assertEquals(pixel.displayLarge.fontFamily, pixel.titleLarge.fontFamily)
            assertEquals(normal.titleMedium, pixel.titleMedium)
            assertEquals(normal.bodyLarge, pixel.bodyLarge)
            assertEquals(normal.labelSmall, pixel.labelSmall)
            assertEquals(normal.displayLarge.fontSize, pixel.displayLarge.fontSize)
        }
    }

    @Test
    fun dialSetsTheHeadersInTheLogosFaceAndLeavesTheRest() {
        bases.forEach { base ->
            val normal = appTypography(base, allo)
            val pixel = appTypography(AppFont.PIXEL, allo, pixelBase = base)
            val dial = appTypography(AppFont.DIAL, allo, pixelBase = base)

            assertNotEquals(pixel.headlineLarge.fontFamily, dial.headlineLarge.fontFamily)
            assertNotEquals(normal.headlineLarge.fontFamily, dial.headlineLarge.fontFamily)
            assertEquals(normal.titleMedium, dial.titleMedium)
            assertEquals(normal.bodyLarge, dial.bodyLarge)
            // Set larger, as the logo sets "DIAL": Tiny5's capitals are low in the em.
            assertEquals(normal.headlineLarge.fontSize.value * 1.24f, dial.headlineLarge.fontSize.value, 0.01f)
            // A little closer than the face puts them; the dot matrix is left as it is.
            assertEquals((-0.025f).em, dial.headlineLarge.letterSpacing)
            assertEquals((-0.025f).em, dial.titleLarge.letterSpacing)
            assertEquals(0.sp, pixel.headlineLarge.letterSpacing)
        }
        assertEquals(PixelFace.HEADER, AppFont.PIXEL.headerFace)
        assertEquals(PixelFace.DIAL, AppFont.DIAL.headerFace)
        assertEquals(R.font.tiny5_lcd_caps, PixelFace.DIAL.resource(800))
        assertNull(AppFont.ALLO.headerFace)
        assertNull(AppFont.CLASSIC.headerFace)
    }

    @Test
    fun eachBodyFontChangesTheRestAndLeavesTheHeaders() {
        listOf(AppFont.PIXEL, AppFont.DIAL).forEach { font ->
            val off = appTypography(font, allo)
            PixelBodyFont.entries.filter { it != PixelBodyFont.OFF }.forEach { body ->
                val pixel = appTypography(font, allo, pixelBody = body)
                val scale = body.face!!.textScale

                assertEquals(off.headlineLarge.fontFamily, pixel.headlineLarge.fontFamily)
                assertNotEquals(off.bodyLarge.fontFamily, pixel.bodyLarge.fontFamily)
                assertEquals(pixel.bodyLarge.fontFamily, pixel.titleMedium.fontFamily)
                assertEquals(pixel.bodyLarge.fontFamily, pixel.labelSmall.fontFamily)
                // The body's scale is taken back out, so a header stays its size.
                assertEquals(off.headlineLarge.fontSize.value / scale, pixel.headlineLarge.fontSize.value, 0.01f)
            }
        }
        assertNull(PixelBodyFont.OFF.face)
    }

    @Test
    fun dialEnlargesNoHeaderThatTheNormalFontDraws() {
        listOf("en", "de", "ru", "uk").forEach { assertEquals(it, 1.24f, pixelHeaderSize(PixelFace.DIAL, it), 0f) }
        listOf("he", "iw", "hi", "ja", "ko", "th", "zh").forEach {
            assertEquals(it, 1f, pixelHeaderSize(PixelFace.DIAL, it), 0f)
        }
        assertEquals(1f, pixelHeaderSize(PixelFace.HEADER, "en"), 0f)
        assertEquals(1f, pixelHeaderSize(null, "en"), 0f)
        // Russian and Ukrainian keep the size only because Tiny5 has their letters.
        "Яжїє".forEach { assertTrue("Tiny5 lacks $it", it.code in characters("tiny5_lcd_caps.ttf")) }
    }

    @Test
    fun theDialHeadersShowEveryLetterAsItsCapital() {
        val typed = Sfnt("tiny5_lcd_regular.ttf").cmap()
        CAPS_FILES.forEach { file ->
            val caps = Sfnt(file).cmap()
            fun shows(small: Char, capital: Char) =
                assertEquals("$file: $small should show $capital", typed.getValue(capital.code), caps[small.code])

            assertEquals(typed.keys, caps.keys)
            "abcdefghjklmnopqrstuvwxyzäéñöüçşğàđơưạặễệốờỳабвгдежзяєіїґёαβγδωά".forEach { shows(it, it.uppercaseChar()) }
            shows('ß', 'ẞ')
            shows('ς', 'Σ')
            shows('ı', 'I')
            // Anything that is not a small letter is drawn as before.
            typed.keys.filter { !Character.isLowerCase(it) }.forEach { assertEquals(typed[it], caps[it]) }
            // The micro sign is a unit, not a small letter of the alphabet.
            assertEquals(typed['µ'.code], caps['µ'.code])
        }
    }

    @Test
    fun theTurkishDialHeadersKeepTheDotOnI() {
        val typed = Sfnt("tiny5_lcd_regular.ttf").cmap()
        assertEquals(typed['I'.code], Sfnt("tiny5_lcd_caps.ttf").cmap()['i'.code])
        assertEquals(typed['İ'.code], Sfnt("tiny5_lcd_caps_tr.ttf").cmap()['i'.code])
        assertEquals(PixelFace.DIAL_TURKISH, PixelFace.DIAL.forLanguage("tr"))
        assertEquals(PixelFace.DIAL, PixelFace.DIAL.forLanguage("en"))
        assertEquals(PixelFace.HEADER, PixelFace.HEADER.forLanguage("tr"))
        assertEquals(PixelFace.DIAL.headerSize, PixelFace.DIAL_TURKISH.headerSize, 0f)
    }

    @Test
    fun theBodyFontsAreNumberedInThisOrder() {
        // The picker shows each one's place as its name, so a new face goes at the end.
        assertEquals(
            listOf("OFF", "DOGICA", "SILKSCREEN", "PIXEL_ARIAL", "PIXELBASEL"),
            PixelBodyFont.entries.map { it.name },
        )
        assertEquals(R.font.pixelbasel, PixelBodyFont.PIXELBASEL.face!!.resource(700))
    }

    @Test
    fun theFourthBodyFontIsTwoSpLargerThanItWas() {
        // 14 sp body text was drawn at 1.2 times its size.
        assertEquals(14f * 1.2f + 2f, 14f * PixelFace.PIXELBASEL.textScale, 0.001f)
    }

    @Test
    fun onlyLettersTheDialFontDrawsAreSetCloser() {
        listOf("en", "de", "tr", "ru", "uk").forEach {
            assertEquals(it, -0.025f, pixelHeaderTracking(PixelFace.DIAL, it), 0f)
        }
        listOf("ja", "ko", "zh", "hi", "he", "iw", "th").forEach {
            assertEquals(it, 0f, pixelHeaderTracking(PixelFace.DIAL, it), 0f)
        }
        assertEquals(PixelFace.DIAL.headerTracking, PixelFace.DIAL_TURKISH.headerTracking, 0f)
        assertEquals(0f, pixelHeaderTracking(PixelFace.HEADER, "en"), 0f)
        assertEquals(0f, pixelHeaderTracking(null, "en"), 0f)
    }

    @Test
    fun theBodyFontDoesNothingWithoutPixel() {
        bases.forEach {
            assertEquals(appTypography(it, allo), appTypography(it, allo, pixelBody = PixelBodyFont.SILKSCREEN))
        }
    }

    @Test
    fun wordsInLettersNoPixelFaceHasAreNotShrunk() {
        listOf("en", "de", "pl", "tr", "vi").forEach {
            assertEquals(PixelFace.PIXEL_ARIAL.textScale, pixelTextScale(PixelFace.PIXEL_ARIAL, it), 0f)
        }
        listOf("ru", "uk", "ja", "ko", "zh", "hi", "he", "iw", "th").forEach {
            assertEquals(1f, pixelTextScale(PixelFace.PIXEL_ARIAL, it), 0f)
        }
        assertEquals(1f, pixelTextScale(null, "en"), 0f)
    }

    @Test
    fun thePixelFileComesFirstAndTheNormalFontNext() {
        PixelFace.entries.forEach { face ->
            bases.forEach { base ->
                assertEquals(listOf(face.resource(400), baseFontResource(base, 400)), fontChain(face, base, 400))
            }
        }
        assertEquals(R.font.allo_variable, baseFontResource(AppFont.ALLO, 800))
        assertEquals(R.font.sf_pro_display_bold, baseFontResource(AppFont.CLASSIC, 700))
    }

    @Test
    fun boldTextTakesTheRealBoldFile() {
        assertEquals(R.font.silkscreen_regular, PixelFace.SILKSCREEN.resource(400))
        assertEquals(R.font.silkscreen_bold, PixelFace.SILKSCREEN.resource(700))
        assertEquals(R.font.pixel_arial_regular, PixelFace.PIXEL_ARIAL.resource(500))
        assertEquals(R.font.pixel_arial_bold, PixelFace.PIXEL_ARIAL.resource(600))
    }

    @Test
    fun theHeaderFontLacksPunctuationThatTheNormalFontsHave() {
        val header = characters("pixel_header.ttf")
        "\"#&'*,.=@\\`{|}~".forEach { assertTrue("header has '$it'", it.code !in header) }
        NORMAL_FILES.forEach { file ->
            val normal = characters(file)
            (32..126).forEach { assertTrue("$file lacks ${it.toChar()}", it in normal) }
        }
    }

    @Test
    fun noPixelFontClaimsCyrillicOrCjk() {
        PIXEL_FILES.forEach { file ->
            val covered = characters(file)
            "Яж中あ한".forEach { assertTrue("$file claims $it", it.code !in covered) }
        }
        assertTrue('ß'.code !in characters("pixel_header.ttf"))
        assertTrue('é'.code !in characters("silkscreen_regular.ttf"))
        // Tiny5 has Cyrillic of its own; the rest of these come from the normal font.
        "中あ한א".forEach { assertTrue("Tiny5 claims $it", it.code !in characters("tiny5_lcd_caps.ttf")) }
    }

    @Test
    fun pixelArialOffersAsciiOnly() {
        // Above ASCII the original file's map points at the wrong shapes (é and … among them).
        listOf("pixel_arial_regular.ttf", "pixel_arial_bold.ttf").forEach { file ->
            assertEquals((0x20..0x7E).toSet(), characters(file))
        }
    }

    @Test
    fun noPixelFontDrawsAVisibleCharacterAsNothing() {
        // A character a font lists with no outline is never looked for further on.
        (PIXEL_FILES + CAPS_FILES).forEach { file ->
            val font = Sfnt(file)
            val blank = font.cmap().filter { (code, glyph) ->
                !Character.isSpaceChar(code) && code > 0x20 && code != 0x7F && code != 0xAD && font.isEmpty(glyph)
            }.keys
            assertTrue("$file draws nothing for $blank", blank.isEmpty())
        }
    }

    @Test
    fun pickingPixelRemembersTheFontUnderIt() {
        val before = CustomizationSettings.appFont.value
        try {
            CustomizationSettings.setAppFont(AppFont.CLASSIC)
            CustomizationSettings.setAppFont(AppFont.PIXEL)
            CustomizationSettings.setAppFont(AppFont.PIXEL)
            assertEquals(AppFont.CLASSIC, CustomizationSettings.pixelBaseFont.value)

            CustomizationSettings.setAppFont(AppFont.ALLO)
            CustomizationSettings.setAppFont(AppFont.PIXEL)
            assertEquals(AppFont.ALLO, CustomizationSettings.pixelBaseFont.value)

            // Dial is the same kind of choice: it keeps what is under it, from Pixel too.
            CustomizationSettings.setAppFont(AppFont.CLASSIC)
            CustomizationSettings.setAppFont(AppFont.DIAL)
            CustomizationSettings.setAppFont(AppFont.PIXEL)
            CustomizationSettings.setAppFont(AppFont.DIAL)
            assertEquals(AppFont.CLASSIC, CustomizationSettings.pixelBaseFont.value)
        } finally {
            CustomizationSettings.setAppFont(before)
        }
    }

    private fun characters(file: String): Set<Int> = Sfnt(file).cmap().keys

    /** Just enough of a font file: which characters it lists, and which of them have an outline. */
    private class Sfnt(name: String) {
        private val data = ByteBuffer.wrap(fontFile(name).readBytes())
        private val tables = (0 until u16(4)).associate { i ->
            val at = 12 + 16 * i
            String(ByteArray(4) { data.get(at + it) }) to data.getInt(at + 8)
        }

        private fun u16(at: Int) = data.getShort(at).toInt() and 0xFFFF

        fun cmap(): Map<Int, Int> {
            val start = tables.getValue("cmap")
            val out = HashMap<Int, Int>()
            (0 until u16(start + 2)).forEach { i ->
                val record = start + 4 + 8 * i
                if (u16(record) != 3) return@forEach
                val table = start + data.getInt(record + 4)
                when (u16(table)) {
                    4 -> {
                        val segments = u16(table + 6) / 2
                        val ends = table + 14
                        val starts = ends + 2 * segments + 2
                        val deltas = starts + 2 * segments
                        val offsets = deltas + 2 * segments
                        (0 until segments).forEach { k ->
                            val offset = u16(offsets + 2 * k)
                            (u16(starts + 2 * k)..u16(ends + 2 * k)).filter { it != 0xFFFF }.forEach { code ->
                                var glyph = if (offset == 0) {
                                    code
                                } else {
                                    u16(offsets + 2 * k + offset + 2 * (code - u16(starts + 2 * k)))
                                }
                                if (offset == 0 || glyph != 0) glyph = (glyph + u16(deltas + 2 * k)) and 0xFFFF
                                if (glyph != 0) out[code] = glyph
                            }
                        }
                    }
                    12 -> (0 until data.getInt(table + 12)).forEach { k ->
                        val group = table + 16 + 12 * k
                        val first = data.getInt(group)
                        (first..data.getInt(group + 4)).forEach { out[it] = data.getInt(group + 8) + it - first }
                    }
                }
            }
            return out
        }

        fun isEmpty(glyph: Int): Boolean {
            val long = u16(tables.getValue("head") + 50) == 1
            val loca = tables.getValue("loca")
            return if (long) {
                data.getInt(loca + 4 * glyph) == data.getInt(loca + 4 * glyph + 4)
            } else {
                u16(loca + 2 * glyph) == u16(loca + 2 * glyph + 2)
            }
        }
    }

    private companion object {
        val PIXEL_FILES = listOf(
            "pixel_header.ttf", "pixel_body.ttf", "silkscreen_regular.ttf", "silkscreen_bold.ttf",
            "pixel_arial_regular.ttf", "pixel_arial_bold.ttf", "pixelbasel.ttf",
        )
        val CAPS_FILES = listOf("tiny5_lcd_caps.ttf", "tiny5_lcd_caps_tr.ttf")
        val NORMAL_FILES = listOf("allo_variable.ttf", "sf_pro_display_regular.otf", "sf_pro_display_bold.otf")

        fun fontFile(name: String): File {
            val root = File(".").canonicalFile
            return File(root, "src/main/res/font/$name").takeIf { it.exists() }
                ?: File(root, "app/src/main/res/font/$name")
        }
    }
}
