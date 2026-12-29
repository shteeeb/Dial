package com.music.bitchord.ui.tablet

import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowMetricsCalculator

/**
 * Whether the display the app is on is a tablet's, or an open foldable's:
 * [LARGE_DISPLAY_MIN_WIDTH] or more both ways. Asked of the display and not of
 * the window, so a tablet shared top and bottom still counts, and a phone on
 * its side doesn't, however wide it is.
 */
@Composable
fun rememberLargeDisplay(): Boolean {
    val context = LocalContext.current
    // Asked again on a fold, a turn or a move to another display.
    val configuration = LocalConfiguration.current
    return remember(context, configuration) {
        val bounds = WindowMetricsCalculator.getOrCreate().computeMaximumWindowMetrics(context).bounds
        val smallest = minOf(bounds.width(), bounds.height()) / context.resources.displayMetrics.density
        smallest >= LARGE_DISPLAY_MIN_WIDTH.value
    }
}

/**
 * The hinge of a foldable opened out, where it runs top to bottom and splits
 * the window in two ([FoldingFeature.isSeparating]), in dp from the window's
 * left; null on anything else (a tablet, a phone, a foldable folded or held
 * as a laptop with the hinge across). Follows the device as it is folded and
 * turned.
 */
@Composable
fun rememberSeparatingHinge(): HingeSpan? {
    val context = LocalContext.current
    val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>()
        .firstOrNull() ?: return null
    val density = LocalDensity.current
    val hinge by produceState<HingeSpan?>(initialValue = null, activity, density) {
        WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { info ->
            value = info.displayFeatures
                .filterIsInstance<FoldingFeature>()
                .firstOrNull { it.isSeparating && it.orientation == FoldingFeature.Orientation.VERTICAL }
                ?.let { fold ->
                    with(density) { HingeSpan(start = fold.bounds.left.toDp(), end = fold.bounds.right.toDp()) }
                }
        }
    }
    return hinge
}
