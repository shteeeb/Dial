package com.music.bitchord.ui.player

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Puts the player back beside the pages, while a tablet's split window has it
 * grown to the whole window; null everywhere else.
 */
val LocalLeavePlayerFullWindow = staticCompositionLocalOf<(() -> Unit)?> { null }

/** What the exit button of the full-screen video does. */
internal enum class VideoExit {
    /** Turns the screen upright, where the player has its own shape. */
    TURN,

    /** Puts the player back in its pane beside the pages. */
    PANE,

    /** Goes to the sideways player's own layout, in the same window. */
    LAYOUT,
}

/**
 * A phone turns. A tablet or an open foldable does not: Android lets a large
 * screen ignore what an app asks of its orientation, so there the video is
 * left without turning. [grown] says that the player fills a split window.
 */
internal fun videoExit(screenTurns: Boolean, grown: Boolean): VideoExit = when {
    screenTurns -> VideoExit.TURN
    grown -> VideoExit.PANE
    else -> VideoExit.LAYOUT
}
