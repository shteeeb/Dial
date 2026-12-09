package com.music.bitchord.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.spotify.SpotifyPlaylistsStore
import com.music.bitchord.ui.components.PlaylistsSpotify
import com.music.bitchord.ui.components.spotifySignedIn

/**
 * The playlists the Playlists page shows now: Spotify's while its Spotify
 * button is on, otherwise the account's (from the library's [shelves]) and
 * this device's ([device]).
 */
@Composable
fun rememberPlaylistsOnPage(shelves: List<HomeShelf>, device: List<ShelfItem>): List<ShelfItem> {
    if (PlaylistsSpotify.chosen && spotifySignedIn()) {
        val kept by SpotifyPlaylistsStore.state.collectAsStateWithLifecycle()
        val spotify = stringResource(R.string.spotify)
        return remember(kept.playlists, spotify) { kept.playlists.map { it.toShelfItem(spotify) } }
    }
    return remember(shelves, device) { musicPlaylists(shelves) + device }
}
