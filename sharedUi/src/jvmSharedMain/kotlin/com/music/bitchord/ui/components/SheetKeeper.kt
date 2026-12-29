package com.music.bitchord.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Keeps a bottom sheet from being hidden while its window is still up.
 *
 * M3 puts a sheet away with no word to its caller when the sheet has no height
 * for as much as one layout: turning a phone with the keyboard open leaves no
 * room at all while the keyboard is still as tall as it was the other way up.
 * What was left was a window nobody could see, that took every touch and every
 * back swipe. So: a sheet that lost its place for want of room comes back when
 * there is room, and one that is away for any other reason, with the caller
 * still showing it, is closed.
 */
@OptIn(ExperimentalMaterial3Api::class)
class SheetKeeper internal constructor(private val state: SheetState) {
    /** The sheet has been up. */
    var opened by mutableStateOf(false)
        private set
    private var height by mutableIntStateOf(-1)
    private var squeezed = false

    /** The sheet's height, from its own layout. */
    fun sized(height: Int) {
        if (height == 0 && opened) squeezed = true
        this.height = height
    }

    internal suspend fun keep(close: () -> Unit) = coroutineScope {
        snapshotFlow { Triple(state.targetValue, state.currentValue, height) }.collectLatest { (target, current, height) ->
            if (height <= 0) return@collectLatest
            if (target != SheetValue.Hidden) {
                opened = true
                if (current == target) squeezed = false
            } else if (current == SheetValue.Hidden && opened) {
                if (squeezed) {
                    // Not in here: the move it starts is itself news, which would stop it.
                    launch { state.show() }
                } else {
                    // Its caller takes it down by itself, a moment after it is away.
                    delay(LEFT_BEHIND_MS)
                    close()
                }
            }
        }
    }
}

/** A [SheetKeeper] for the sheet of [state]: give it the sheet's height with [SheetKeeper.sized]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberSheetKeeper(state: SheetState, onDismissRequest: () -> Unit): SheetKeeper {
    val keeper = remember(state) { SheetKeeper(state) }
    val close by rememberUpdatedState(onDismissRequest)
    LaunchedEffect(keeper) { keeper.keep { close() } }
    return keeper
}

/** How long a sheet that is away may still be shown by its caller. */
private const val LEFT_BEHIND_MS = 400L
