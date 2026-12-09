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
import com.music.bitchord.data.spotify.SpotifyPlaylistsStore
import com.music.bitchord.ui.components.PlaylistsSpotify
import com.music.bitchord.ui.components.spotifySignedIn

/**
 * The playlists the Playlists page shows now: Spotify's while its Spotify
 * button is on, otherwise its own ([rememberOwnPlaylists]).
 */
@Composable
fun rememberPlaylistsOnPage(shelves: List<HomeShelf>, device: List<ShelfItem>): List<ShelfItem> {
    if (PlaylistsSpotify.chosen && spotifySignedIn()) {
        val kept by SpotifyPlaylistsStore.state.collectAsStateWithLifecycle()
        val spotify = stringResource(R.string.spotify)
        return remember(kept.playlists, spotify) { kept.playlists.map { it.toShelfItem(spotify) } }
    }
    return rememberOwnPlaylists(shelves, device)
}

/**
 * The Playlists page's own playlists: the account's (from the library's
 * [shelves]), this device's ([device]), and the Spotify ones pinned to the
 * page.
 */
@Composable
fun rememberOwnPlaylists(shelves: List<HomeShelf>, device: List<ShelfItem>): List<ShelfItem> {
    val pinned by AppSettings.pinnedPlaylists.collectAsStateWithLifecycle()
    val saved by AppSettings.pinnedSpotifyPlaylists.collectAsStateWithLifecycle()
    val kept by SpotifyPlaylistsStore.state.collectAsStateWithLifecycle()
    val spotify = stringResource(R.string.spotify)
    return remember(shelves, device, pinned, saved, kept.playlists, spotify) {
        musicPlaylists(shelves) + device + pinnedSpotifyCards(pinned, saved, kept.playlists, spotify)
    }
}
