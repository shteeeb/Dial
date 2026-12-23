package com.music.bitchord.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.provider.Settings
import android.view.OrientationEventListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

private class ActivityOrientation(private val activity: Activity) : ScreenOrientation {
    /** What the activity asked for before the first nudge, given back at the end. */
    private var original: Int? = null
    private var listener: OrientationEventListener? = null

    // Read when asked, as a foldable opens and closes.
    override val turns: Boolean
        get() = activity.resources.configuration.smallestScreenWidthDp < LARGE_SCREEN_DP

    override fun landscape() = request(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, landscape = true)

    override fun portrait() = request(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, landscape = false)

    private fun request(orientation: Int, landscape: Boolean) {
        if (original == null) original = activity.requestedOrientation
        activity.requestedOrientation = orientation
        listener?.disable()
        // With auto-rotate off the sensor would only turn it straight back:
        // the request then holds until this is let go of.
        if (!autoRotate()) return
        listener = object : OrientationEventListener(activity) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees == ORIENTATION_UNKNOWN) return
                val held = if (landscape) {
                    degrees in 60..120 || degrees in 240..300
                } else {
                    degrees <= 25 || degrees >= 335
                }
                // Held the way it was turned: the sensor has it from here.
                if (held) {
                    disable()
                    listener = null
                    original?.let { activity.requestedOrientation = it }
                }
            }
        }.also { if (it.canDetectOrientation()) it.enable() else listener = null }
    }

    private fun autoRotate(): Boolean = runCatching {
        Settings.System.getInt(activity.contentResolver, Settings.System.ACCELEROMETER_ROTATION) == 1
    }.getOrDefault(true)

    fun release() {
        listener?.disable()
        listener = null
        original?.let { activity.requestedOrientation = it }
        original = null
    }
}

/** From this smallest width on, in dp, a screen is large: Android's own line, and the one MainActivity locks by. */
private const val LARGE_SCREEN_DP = 600

private object NoOrientation : ScreenOrientation {
    override val turns: Boolean get() = false
    override fun landscape() = Unit
    override fun portrait() = Unit
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
actual fun rememberScreenOrientation(): ScreenOrientation {
    val activity = LocalContext.current.findActivity() ?: return NoOrientation
    val orientation = remember(activity) { ActivityOrientation(activity) }
    DisposableEffect(orientation) { onDispose { orientation.release() } }
    return orientation
}
