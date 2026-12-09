package com.music.bitchord.ui.screens

import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.PODCAST_SHOW_PREFIX
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.isPodcast

/** The library shelf that holds the shows the account follows. */
private const val PODCASTS_SHELF = "Podcasts"

/**
 * The account's playlists for the Playlists page, from the library's
 * [shelves], without the podcast ones: YouTube Music's own "New episodes" and
 * "Episodes for later" lists, a show or an episode ([isPodcast]), and a
 * playlist that is one of the shows the account follows (the show "MPSPPL…"
 * is also the playlist "VLPL…"). The Podcasts page is their place. Pure.
 */
fun musicPlaylists(shelves: List<HomeShelf>): List<ShelfItem> {
    val followedShows = shelves.firstOrNull { it.title == PODCASTS_SHELF }?.items.orEmpty()
        .mapNotNull { show -> show.browseId?.takeIf { it.startsWith(PODCAST_SHOW_PREFIX) } }
        .mapTo(HashSet()) { "VL" + it.removePrefix(PODCAST_SHOW_PREFIX) }
    return shelves.firstOrNull { it.title == YtMusicRepository.PLAYLISTS_SHELF }?.items.orEmpty()
        .filterNot { it.isPodcast || it.browseId in followedShows }
}
