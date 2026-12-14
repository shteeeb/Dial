package com.music.bitchord

import android.content.SharedPreferences
import com.music.bitchord.data.settings.AppFont
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.CustomThemeValues
import com.music.bitchord.data.settings.CustomizationSettings
import com.music.bitchord.data.settings.PixelBodyFont
import com.music.bitchord.data.settings.QuickTheme
import com.music.bitchord.data.settings.QuickThemes
import com.music.bitchord.data.settings.shown
import com.music.bitchord.data.sync.SyncPolicy
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The Pixelated Fonts switch: off, Pixel and Dial are put away, not thrown away. */
class PixelatedFontsTest {

    private companion object {
        const val SWITCH = "custom_pixelated_fonts"
        const val FONT = "custom_app_font"
    }

    /** The preferences file, kept across the "restarts" of a test. */
    private val stored = mutableMapOf<String, Any?>()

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
        QuickThemes.applyCustom(lookBefore)
        CustomizationSettings.init(prefs(mutableMapOf()))
        appPrefs.set(null, null)
    }

    private fun restart() = CustomizationSettings.init(prefs(stored))

    private fun pickDialOver(plain: AppFont) {
        CustomizationSettings.setAppFont(plain)
        CustomizationSettings.setAppFont(AppFont.DIAL)
        CustomizationSettings.setPixelBodyFont(PixelBodyFont.PIXELBASEL)
    }

    @Test
    fun offOnlyAPixelChoiceGivesWayToTheFontUnderIt() {
        for (base in listOf(AppFont.CLASSIC, AppFont.ALLO)) {
            for (picked in AppFont.entries) {
                val expected = if (picked == AppFont.PIXEL || picked == AppFont.DIAL) base else picked
                assertEquals("$picked over $base", expected, picked.shown(base, pixelated = false))
                assertEquals("$picked over $base", picked, picked.shown(base, pixelated = true))
            }
        }
    }

    @Test
    fun itStartsOffAlsoWhereAPixelFontWasAlreadyPicked() {
        stored[FONT] = "DIAL"
        stored["custom_pixel_base_font"] = "CLASSIC"

        restart()

        assertFalse(CustomizationSettings.pixelatedFonts.value)
        assertEquals(AppFont.CLASSIC, CustomizationSettings.shownFont())
        assertEquals(AppFont.DIAL, CustomizationSettings.appFont.value)
    }

    @Test
    fun theSwitchIsStoredAndGoingOffAndOnKeepsTheChoice() {
        CustomizationSettings.setPixelatedFonts(true)
        pickDialOver(AppFont.ALLO)

        CustomizationSettings.setPixelatedFonts(false)
        assertEquals(false, stored[SWITCH])
        assertEquals(AppFont.ALLO, CustomizationSettings.shownFont())
        assertEquals("DIAL", stored[FONT])
        assertEquals("PIXELBASEL", stored["custom_pixel_body_font"])

        CustomizationSettings.setPixelatedFonts(true)
        restart()
        assertTrue(CustomizationSettings.pixelatedFonts.value)
        assertEquals(AppFont.DIAL, CustomizationSettings.shownFont())
        assertEquals(PixelBodyFont.PIXELBASEL, CustomizationSettings.pixelBodyFont.value)
    }

    @Test
    fun aFontPickedWhileOffGoesUnderThePutAwayChoice() {
        pickDialOver(AppFont.ALLO)

        CustomizationSettings.chooseFont(AppFont.CLASSIC)

        assertEquals(AppFont.CLASSIC, CustomizationSettings.shownFont())
        assertEquals(AppFont.DIAL, CustomizationSettings.appFont.value)
        CustomizationSettings.setPixelatedFonts(true)
        assertEquals(AppFont.DIAL, CustomizationSettings.shownFont())
        assertEquals(AppFont.CLASSIC, CustomizationSettings.pixelBaseFont.value)
    }

    @Test
    fun aFontPickedOtherwiseIsTheFont() {
        CustomizationSettings.chooseFont(AppFont.CLASSIC)
        assertEquals(AppFont.CLASSIC, CustomizationSettings.appFont.value)

        CustomizationSettings.setPixelatedFonts(true)
        pickDialOver(AppFont.ALLO)
        CustomizationSettings.chooseFont(AppFont.CLASSIC)
        assertEquals(AppFont.CLASSIC, CustomizationSettings.appFont.value)
    }

    @Test
    fun presetsAreMatchedByTheFontDrawn() {
        QuickThemes.apply(QuickTheme.DEFAULT)
        CustomizationSettings.setAppFont(AppFont.DIAL)

        assertEquals(QuickTheme.DEFAULT, QuickThemes.matching(QuickThemes.current()))
        CustomizationSettings.setPixelatedFonts(true)
        assertEquals(null, QuickThemes.matching(QuickThemes.current()))
    }

    @Test
    fun aCustomThemeSavedWhileOffKeepsThePixelChoice() {
        pickDialOver(AppFont.CLASSIC)
        QuickThemes.saveAsCustom()
        QuickThemes.select(QuickTheme.APPLE)

        QuickThemes.selectCustom()

        assertEquals(AppFont.DIAL, CustomizationSettings.appFont.value)
        assertEquals(AppFont.CLASSIC, CustomizationSettings.shownFont())
        assertEquals(PixelBodyFont.PIXELBASEL, CustomizationSettings.pixelBodyFont.value)
    }

    @Test
    fun theSwitchIsSynced() {
        assertTrue(SyncPolicy.isSynced("bitchord_settings", SWITCH))
    }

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
