package com.music.bitchord.ui.components

import androidx.compose.ui.graphics.Color
import com.music.bitchord.ui.PlaylistAddNotice
import com.music.bitchord.ui.playlistAddGlyph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The marks toasts lead with: the green check for done, red for stopped, removed and failed. */
class ToastGlyphTest {
    @Test
    fun greenAndRedEachInTheShadeForTheirGround() {
        assertEquals(Color(0xFF34C759), toastGlyphColor(ToastGlyph.DONE, lightContainer = true))
        assertEquals(Color(0xFF30D158), toastGlyphColor(ToastGlyph.DONE, lightContainer = false))
        for (red in listOf(ToastGlyph.REMOVED, ToastGlyph.STOPPED, ToastGlyph.ERROR, ToastGlyph.BLOCKED)) {
            assertEquals(Color(0xFFFF3B30), toastGlyphColor(red, lightContainer = true))
            assertEquals(Color(0xFFFF453A), toastGlyphColor(red, lightContainer = false))
        }
    }

    @Test
    fun theOtherMarksTakeTheColourOfTheWords() {
        for (plain in listOf(ToastGlyph.DOWNLOAD, ToastGlyph.SYNC, ToastGlyph.SHUFFLE, ToastGlyph.SKIPPED)) {
            assertEquals(Color.Unspecified, toastGlyphColor(plain, lightContainer = true))
            assertEquals(Color.Unspecified, toastGlyphColor(plain, lightContainer = false))
        }
    }

    @Test
    fun theCheckOnlyWhereSomethingWentIn() {
        assertEquals(ToastGlyph.DONE, playlistAddGlyph(PlaylistAddNotice.ADDED_ONE))
        assertEquals(ToastGlyph.DONE, playlistAddGlyph(PlaylistAddNotice.ADDED_MANY))
        assertEquals(ToastGlyph.NONE, playlistAddGlyph(PlaylistAddNotice.ALREADY_THERE))
        assertEquals(ToastGlyph.NONE, playlistAddGlyph(PlaylistAddNotice.FAILED))
    }

    @Test
    fun aToastHasNoMarkUnlessGivenOne() {
        assertEquals(ToastGlyph.NONE, replaceToast(null, 1, "Added to queue", ToastKind.CONFIRMATION, null, null, false).glyph)
    }

    @Test
    fun theErrorMarkMakesAnErrorToast() {
        val toast = replaceToast(null, 1, "Failed", ToastKind.CONFIRMATION, null, null, false, glyph = ToastGlyph.ERROR)
        assertTrue(toast.error)
        assertEquals(ToastGlyph.ERROR, toast.glyph)
    }
}
