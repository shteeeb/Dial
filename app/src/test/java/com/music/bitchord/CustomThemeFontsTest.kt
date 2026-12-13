package com.music.bitchord

import android.content.SharedPreferences
import com.music.bitchord.data.settings.AlloFontSettings
import com.music.bitchord.data.settings.AppFont
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.CustomThemeValues
import com.music.bitchord.data.settings.CustomizationSettings
import com.music.bitchord.data.settings.PixelBodyFont
import com.music.bitchord.data.settings.QuickTheme
import com.music.bitchord.data.settings.QuickThemes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * The saved Custom theme and the two settings under Pixel and Dial: the font
 * the rest of the text stays in, and the pixel body font.
 */
class CustomThemeFontsTest {

    private companion object {
        const val SAVED_THEME = "custom_quick_theme_custom"
    }

    /** The preferences file, kept across the "restarts" of a test. */
    private val stored = mutableMapOf<String, Any?>()

    private val headerFonts = listOf(AppFont.PIXEL, AppFont.DIAL)
    private val plainFonts = listOf(AppFont.CLASSIC, AppFont.ALLO)

    /** [AppSettings]'s file, which only the app's own start-up sets; a preset writes to it. */
    private val appPrefs = AppSettings::class.java.getDeclaredField("prefs").apply { isAccessible = true }
    private lateinit var lookBefore: CustomThemeValues

    @Before
    fun start() {
        appPrefs.set(null, prefs(mutableMapOf()))
        restart()
        lookBefore = QuickThemes.currentCustom()
    }

    @After
    fun reset() {
        // The presets changed settings other tests read as they start out.
        QuickThemes.applyCustom(lookBefore)
        CustomizationSettings.init(prefs(mutableMapOf()))
        appPrefs.set(null, null)
    }

    /** What a new process, or a reload after a sync or a restore, reads. */
    private fun restart() = CustomizationSettings.init(prefs(stored))

    private val font get() = CustomizationSettings.appFont.value
    private val base get() = CustomizationSettings.pixelBaseFont.value
    private val body get() = CustomizationSettings.pixelBodyFont.value

    /** Picks [plain], then [header] over it, as the Font setting is used. */
    private fun choose(plain: AppFont, header: AppFont, bodyFont: PixelBodyFont) {
        CustomizationSettings.setAppFont(plain)
        CustomizationSettings.setAppFont(header)
        CustomizationSettings.setPixelBodyFont(bodyFont)
    }

    private fun assertFonts(header: AppFont, plain: AppFont, bodyFont: PixelBodyFont) {
        val at = "$header over $plain with $bodyFont"
        assertEquals(at, header, font)
        assertEquals(at, plain, base)
        assertEquals(at, bodyFont, body)
    }

    @Test
    fun pixelOverClassicComesBackFromGoogle() {
        choose(AppFont.CLASSIC, AppFont.PIXEL, PixelBodyFont.OFF)
        QuickThemes.saveAsCustom()
        QuickThemes.select(QuickTheme.GOOGLE)

        QuickThemes.selectCustom()

        assertFonts(AppFont.PIXEL, AppFont.CLASSIC, PixelBodyFont.OFF)
    }

    @Test
    fun dialOverAlloComesBackFromApple() {
        choose(AppFont.ALLO, AppFont.DIAL, PixelBodyFont.OFF)
        QuickThemes.saveAsCustom()
        QuickThemes.select(QuickTheme.APPLE)

        QuickThemes.selectCustom()

        assertFonts(AppFont.DIAL, AppFont.ALLO, PixelBodyFont.OFF)
    }

    @Test
    fun everyHeaderBaseAndBodyComesBackAfterBothWereChanged() {
        headerFonts.forEach { header ->
            plainFonts.forEach { plain ->
                PixelBodyFont.entries.forEach { bodyFont ->
                    choose(plain, header, bodyFont)
                    QuickThemes.saveAsCustom()

                    val otherPlain = plainFonts.first { it != plain }
                    val otherBody = PixelBodyFont.entries.first { it != bodyFont }
                    choose(otherPlain, header, otherBody)
                    QuickThemes.selectCustom()
                    assertFonts(header, plain, bodyFont)

                    listOf(QuickTheme.DEFAULT, QuickTheme.APPLE, QuickTheme.GOOGLE).forEach { preset ->
                        CustomizationSettings.setPixelBodyFont(otherBody)
                        QuickThemes.select(preset)
                        QuickThemes.selectCustom()
                        assertFonts(header, plain, bodyFont)
                    }
                }
            }
        }
    }

    @Test
    fun aCustomThemeWithoutAHeaderFontKeepsWhatIsUnderItsHiddenChoices() {
        choose(AppFont.CLASSIC, AppFont.PIXEL, PixelBodyFont.SILKSCREEN)
        CustomizationSettings.setAppFont(AppFont.ALLO)
        QuickThemes.saveAsCustom()
        choose(AppFont.ALLO, AppFont.DIAL, PixelBodyFont.DOGICA)

        QuickThemes.selectCustom()

        assertFonts(AppFont.ALLO, AppFont.CLASSIC, PixelBodyFont.SILKSCREEN)
    }

    @Test
    fun goingBetweenPixelAndDialKeepsTheFontUnderThem() {
        plainFonts.forEach { plain ->
            choose(plain, AppFont.PIXEL, PixelBodyFont.OFF)
            CustomizationSettings.setAppFont(AppFont.DIAL)
            assertFonts(AppFont.DIAL, plain, PixelBodyFont.OFF)
            CustomizationSettings.setAppFont(AppFont.PIXEL)
            assertFonts(AppFont.PIXEL, plain, PixelBodyFont.OFF)
        }
    }

    @Test
    fun aSaveWithoutTheTwoKeysKeepsTheStoredOnesAndNotThePresets() {
        // A Custom theme saved before this: the font alone.
        choose(AppFont.CLASSIC, AppFont.PIXEL, PixelBodyFont.PIXEL_ARIAL)
        CustomizationSettings.setCustomTheme("theme=SYSTEM;font=PIXEL;style=GLASS")
        QuickThemes.select(QuickTheme.GOOGLE)

        QuickThemes.selectCustom()

        assertFonts(AppFont.PIXEL, AppFont.CLASSIC, PixelBodyFont.PIXEL_ARIAL)
    }

    @Test
    fun unknownOrImpossibleValuesAreTakenAsMissing() {
        choose(AppFont.CLASSIC, AppFont.DIAL, PixelBodyFont.PIXELBASEL)
        listOf("PIXEL", "DIAL", "COMIC", "").forEach { bad ->
            CustomizationSettings.setCustomTheme("font=DIAL;pixelBase=$bad;pixelBody=NINE")
            QuickThemes.select(QuickTheme.GOOGLE)

            QuickThemes.selectCustom()

            assertFonts(AppFont.DIAL, AppFont.CLASSIC, PixelBodyFont.PIXELBASEL)
        }
    }

    @Test
    fun itComesBackAfterARestart() {
        choose(AppFont.CLASSIC, AppFont.PIXEL, PixelBodyFont.PIXELBASEL)
        QuickThemes.saveAsCustom()
        QuickThemes.select(QuickTheme.GOOGLE)

        restart()
        QuickThemes.selectCustom()
        assertFonts(AppFont.PIXEL, AppFont.CLASSIC, PixelBodyFont.PIXELBASEL)

        restart()
        assertFonts(AppFont.PIXEL, AppFont.CLASSIC, PixelBodyFont.PIXELBASEL)
    }

    @Test
    fun aThemeFromAnotherDeviceRestoresItsOwnChoices() {
        // As a sync or a backup leaves the file: the saved theme from elsewhere,
        // and this device's own choices beside it. Then the reload.
        choose(AppFont.CLASSIC, AppFont.PIXEL, PixelBodyFont.DOGICA)
        QuickThemes.saveAsCustom()
        val theirs = stored.getValue(SAVED_THEME)
        choose(AppFont.ALLO, AppFont.DIAL, PixelBodyFont.OFF)
        CustomizationSettings.setAlloFont(AlloFontSettings(weight = 100))
        QuickThemes.select(QuickTheme.GOOGLE)
        stored[SAVED_THEME] = theirs

        restart()
        QuickThemes.selectCustom()

        assertFonts(AppFont.PIXEL, AppFont.CLASSIC, PixelBodyFont.DOGICA)
    }

    @Test
    fun aBackupOfTheSettingsRestoresTheSavedThemesChoices() {
        // The app keeps both in one file, which is what a backup or a sync carries.
        appPrefs.set(null, prefs(stored))
        choose(AppFont.CLASSIC, AppFont.DIAL, PixelBodyFont.SILKSCREEN)
        QuickThemes.saveAsCustom()
        val backup = AppSettings.exportPrefs()
        choose(AppFont.ALLO, AppFont.PIXEL, PixelBodyFont.OFF)
        QuickThemes.saveAsCustom()

        // It writes the file and reloads the look, then goes on to the encrypted
        // store, which a unit test has none of.
        val rest = runCatching { AppSettings.importPrefs(backup) }.exceptionOrNull()
        assertTrue("$rest", rest == null || rest is UninitializedPropertyAccessException)
        assertFonts(AppFont.DIAL, AppFont.CLASSIC, PixelBodyFont.SILKSCREEN)
        QuickThemes.select(QuickTheme.GOOGLE)
        QuickThemes.selectCustom()

        assertFonts(AppFont.DIAL, AppFont.CLASSIC, PixelBodyFont.SILKSCREEN)
    }

    @Test
    fun aHeaderFontCannotBeTheOneUnderneath() {
        choose(AppFont.CLASSIC, AppFont.PIXEL, PixelBodyFont.OFF)

        headerFonts.forEach(CustomizationSettings::setPixelBaseFont)

        assertFonts(AppFont.PIXEL, AppFont.CLASSIC, PixelBodyFont.OFF)
    }

    /** Preferences kept in [data]; every write lands there at once. */
    private fun prefs(data: MutableMap<String, Any?>): SharedPreferences {
        val editor = Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putInt", "putString", "putBoolean", "putLong", "putFloat", "putStringSet" -> {
                    data[args[0] as String] = args[1]
                    proxy
                }
                "remove" -> { data.remove(args[0] as String); proxy }
                "clear" -> { data.clear(); proxy }
                "commit" -> true
                else -> null
            }
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getInt" -> (data[args[0]] as? Number)?.toInt() ?: args[1]
                "getLong" -> (data[args[0]] as? Number)?.toLong() ?: args[1]
                "getFloat" -> (data[args[0]] as? Number)?.toFloat() ?: args[1]
                "getBoolean" -> data[args[0]] as? Boolean ?: args[1]
                "getString" -> data[args[0]] as? String ?: args[1]
                "getStringSet" -> data[args[0]] ?: args[1]
                "contains" -> data.containsKey(args[0])
                "getAll" -> HashMap(data)
                "edit" -> editor
                else -> null
            }
        } as SharedPreferences
    }
}
