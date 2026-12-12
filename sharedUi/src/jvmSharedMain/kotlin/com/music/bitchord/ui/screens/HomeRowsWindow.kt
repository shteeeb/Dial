package com.music.bitchord.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.layout.LocalPinnableContainer
import kotlinx.coroutines.flow.first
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

/**
 * Keeps the list row it is in made and measured, off screen, until [shown]
 * says it has been on screen; from then on the row goes by the list's
 * windows (see [HomeRowsWindow]) like any other.
 *
 * For the artists' dial before its first visit. The list makes it ahead of
 * time while Home starts, but Home's feed is still arriving then: each new
 * row resets the window, the dial is taken down and made again, and that
 * second time it is composed but not measured. Its grid sits in a
 * BoxWithConstraints and its pages in a pager, and both are made only when
 * the row is measured, so all of it was made in the first frame of the first
 * swipe up after every cold start. A row pinned to the list is measured with
 * the list itself, in whichever frame Home is building anyway, and kept.
 */
@Composable
fun HoldMadeUntilShown(shown: () -> Boolean) {
    val pinnable = LocalPinnableContainer.current ?: return
    var done by remember { mutableStateOf(false) }
    if (done) return
    DisposableEffect(pinnable) {
        val handle = pinnable.pin()
        onDispose { handle.release() }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { shown() }.first { it }
        done = true
    }
}

/**
 * Whether the list has gone past both dials: rows on screen, none of them a
 * dial, and the list not at its top. A jump to the feed (see HomeJump) can
 * pass the artists' dial without a frame that shows it, and a hold waiting to
 * see it would then keep it made for as long as Home is kept.
 */
fun LazyListLayoutInfo.pastTheDials(): Boolean =
    visibleItemsInfo.isNotEmpty() && visibleItemsInfo.first().index > 0 && visibleItemsInfo.none { isDialRow(it.key) }

/** Whether the row with [key] is on screen: in view, not only made beyond its edges. */
fun LazyListLayoutInfo.showsRow(key: Any): Boolean = visibleItemsInfo.any {
    it.key == key && it.offset < viewportEndOffset && it.offset + it.size > viewportStartOffset
}
