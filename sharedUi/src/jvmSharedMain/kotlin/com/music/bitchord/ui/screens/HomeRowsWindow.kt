package com.music.bitchord.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.Density

/**
 * How far around the screen Home's list keeps its rows made: see the phone's
 * rememberHomeListState for why there is a window at all.
 *
 * Ahead and behind go by the way the list last moved, not by up and down.
 * Back down from the artists' dial to the speed dial is a move toward the
 * top, so the artists' dial, under the speed dial, is then behind. With no
 * window behind it was taken down as the swipe ended, and the next swipe up
 * made it again (its grid and every tile in it) in the swipe's first frame.
 * So while either dial is on screen there is a window behind, of the same
 * half screen as ahead: both dials stay made as they are swiped between.
 * Past the dials the window behind is the one [keep] gives.
 *
 * [list] is set once the list is made; until then the window behind is
 * [keep]'s alone.
 */
@OptIn(ExperimentalFoundationApi::class)
class HomeRowsWindow(private val keep: Boolean) : LazyLayoutCacheWindow {
    /** The list this window is for, once it is made. */
    var list: LazyListState? = null

    override fun Density.calculateAheadWindow(viewport: Int): Int = (viewport * HOME_ROWS_AHEAD).toInt()

    override fun Density.calculateBehindWindow(viewport: Int): Int {
        // Asked inside the list's own layout: read without being observed,
        // or the layout would be done again for each change it makes itself.
        val dials = list?.let { state ->
            Snapshot.withoutReadObservation {
                state.layoutInfo.visibleItemsInfo.any { isDialRow(it.key) }
            }
        } == true
        return homeRowsBehind(viewport, keep, dials)
    }
}

/** Of the list's height: the window ahead, and behind while a dial is on screen. */
const val HOME_ROWS_AHEAD = 0.5f

/** Of the list's height: the window behind with Home kept. */
const val HOME_ROWS_BEHIND = 1f

/**
 * How far behind the screen Home's list keeps its rows, in pixels of a
 * [viewport] that high. With Home kept ([keep]), [HOME_ROWS_BEHIND].
 * Otherwise [HOME_ROWS_AHEAD] while a dial is on screen ([dialsInView]),
 * and nothing once the list is past the dials.
 */
internal fun homeRowsBehind(viewport: Int, keep: Boolean, dialsInView: Boolean): Int = when {
    keep -> (viewport * HOME_ROWS_BEHIND).toInt()
    dialsInView -> (viewport * HOME_ROWS_AHEAD).toInt()
    else -> 0
}

/** Whether the row of Home's list with this [key] is the speed dial or the artists' dial. */
internal fun isDialRow(key: Any?): Boolean = key in SPEED_DIAL_PAGE_KEYS || key == ARTIST_DIAL_PAGE_KEY
