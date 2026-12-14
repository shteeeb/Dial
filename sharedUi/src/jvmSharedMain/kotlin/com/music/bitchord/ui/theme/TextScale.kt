package com.music.bitchord.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * How much of its sp size the app's text is drawn at, for a face that is too big
 * or too small at its own size. 1 for every face but some of the pixel ones.
 */
val LocalTextScale = staticCompositionLocalOf { 1f }

/** How much larger than its own size a header is set, for the header face in use. */
val LocalHeaderSize = staticCompositionLocalOf { 1f }

/** The device's own font scale, noted before [LocalTextScale] was applied to it. */
private val LocalDeviceFontScale = staticCompositionLocalOf<Float?> { null }

/**
 * [content] with [LocalTextScale] applied to every sp size in it. A dialog, a
 * sheet or a menu is a window of its own, where Android sets the density again,
 * so each of those needs this inside it. Safe to nest: the scale is applied to
 * the device's font scale, never twice.
 */
@Composable
fun WithTextScale(content: @Composable () -> Unit) {
    val scale = LocalTextScale.current
    val density = LocalDensity.current
    val device = LocalDeviceFontScale.current ?: density.fontScale
    val scaled = remember(density, device, scale) {
        if (scale == 1f) density else Density(density.density, device * scale)
    }
    CompositionLocalProvider(
        LocalDensity provides scaled,
        LocalDeviceFontScale provides device,
        content = content,
    )
}

/** A header of [size] sp: at [LocalHeaderSize], and the same on screen whatever [LocalTextScale] is. */
@Composable
fun headerSp(size: Int): TextUnit = (size * LocalHeaderSize.current / LocalTextScale.current).sp
