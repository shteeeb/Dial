package com.music.bitchord.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.LibrarySource
import com.music.bitchord.data.spotify.SpotifyPlaylistsStore
import com.music.bitchord.ui.components.PlaylistsFilter
import com.music.bitchord.ui.components.rememberPlaylistsFilter

/** The playlists the Playlists page shows now, for the filter picked. */
@Composable
fun rememberPlaylistsOnPage(shelves: List<HomeShelf>, device: List<ShelfItem>): List<ShelfItem> =
    when (val filter = rememberPlaylistsFilter()) {
        PlaylistsFilter.SPOTIFY -> {
            val kept by SpotifyPlaylistsStore.state.collectAsStateWithLifecycle()
            val spotify = stringResource(R.string.spotify)
            remember(kept.playlists, spotify) { kept.playlists.map { it.toShelfItem(spotify) } }
        }
        PlaylistsFilter.PLEX -> libraryPlaylistItems(LibrarySource.PLEX, emptyList(), emptyList())
        PlaylistsFilter.JELLYFIN -> libraryPlaylistItems(LibrarySource.JELLYFIN, emptyList(), emptyList())
        PlaylistsFilter.ALL, PlaylistsFilter.YOUTUBE_MUSIC, PlaylistsFilter.LOCAL ->
            rememberOwnPlaylists(shelves, device, filter)
    }

/**
 * The Playlists page's own playlists, for [filter]: All has the account's
 * (from the library's [shelves]), this device's ([device]) and the Spotify
 * ones pinned to the page; YouTube Music and Local have their own part of it.
 */
@Composable
fun rememberOwnPlaylists(shelves: List<HomeShelf>, device: List<ShelfItem>, filter: PlaylistsFilter): List<ShelfItem> {
    val pinned by AppSettings.pinnedPlaylists.collectAsStateWithLifecycle()
    val saved by AppSettings.pinnedSpotifyPlaylists.collectAsStateWithLifecycle()
    val kept by SpotifyPlaylistsStore.state.collectAsStateWithLifecycle()
    val spotify = stringResource(R.string.spotify)
    return remember(shelves, device, filter, pinned, saved, kept.playlists, spotify) {
        ownPlaylists(filter, musicPlaylists(shelves), device, pinnedSpotifyCards(pinned, saved, kept.playlists, spotify))
    }
}

/** [rememberOwnPlaylists]'s choice of lists. Pure, for the tests. */
internal fun ownPlaylists(
    filter: PlaylistsFilter,
    youTube: List<ShelfItem>,
    device: List<ShelfItem>,
    pinnedSpotify: List<ShelfItem>,
): List<ShelfItem> = when (filter) {
    PlaylistsFilter.ALL -> youTube + device + pinnedSpotify
    PlaylistsFilter.YOUTUBE_MUSIC -> youTube
    PlaylistsFilter.LOCAL -> device
    // Their lists are not the page's own.
    PlaylistsFilter.SPOTIFY, PlaylistsFilter.PLEX, PlaylistsFilter.JELLYFIN -> emptyList()
}
