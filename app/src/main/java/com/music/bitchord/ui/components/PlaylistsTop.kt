package com.music.bitchord.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.CustomizationSettings
import com.music.bitchord.data.settings.GridSize
import com.music.bitchord.data.settings.rememberPlaylistsGridSize
import com.music.bitchord.data.spotify.SpotifyPlaylistsStore
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.spotify_logo
import com.music.bitchord.ui.icons.BitChordIcons
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The Playlists page's top right, where the ⋯ goes on the other pages: the
 * grid's thumbnail size, one tap switching between small (three across on a
 * phone) and large (two across); the glyph shows the layout a tap gives. With
 * Spotify signed in, the Spotify button is here too: it shows the Spotify
 * account's playlists on this same page, and a second tap goes back.
 */

private val SPOTIFY_GREEN = Color(0xFF1DB954)

/** Whether Spotify is signed in: its web player cookie is there. */
@Composable
fun spotifySignedIn(): Boolean = AppSettings.spotifySpdcToken.collectAsStateWithLifecycle().value.isNotBlank()

/**
 * Whether the Playlists page shows Spotify's playlists in place of its own.
 * Held for the session only: the app starts on its own playlists.
 */
object PlaylistsSpotify {
    var chosen by mutableStateOf(false)

    /** Chosen, and Spotify still signed in. */
    val isShowing: Boolean get() = chosen && AppSettings.spotifySpdcToken.value.isNotBlank()

    /** The drag of a pull-down on the Spotify view; the page's heading shows it. */
    @OptIn(ExperimentalMaterial3Api::class)
    val pull = PullToRefreshState()

    /** How far the Spotify view is pulled down; 0 when it is not up. */
    @OptIn(ExperimentalMaterial3Api::class)
    fun pullFraction(): Float = if (isShowing) pull.distanceFraction else 0f
}

/** Whether a pull-down refresh of the Spotify view is running. */
@Composable
fun playlistsSpotifyRefreshing(): Boolean {
    val pulled by remember { SpotifyPlaylistsStore.state.map { it.pulled }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(false)
    return pulled && PlaylistsSpotify.chosen && spotifySignedIn()
}

/** The Playlists page's heading: [label], or "Spotify" while Spotify's playlists are up. */
@Composable
fun playlistsHeading(label: String): String =
    if (PlaylistsSpotify.chosen && spotifySignedIn()) stringResource(R.string.spotify) else label

/** The Playlists page's body: its own playlists or Spotify's, one fading into the other. */
@Composable
fun PlaylistsPageSwitch(spotify: @Composable () -> Unit, own: @Composable () -> Unit) {
    val showSpotify = PlaylistsSpotify.chosen && spotifySignedIn()
    Crossfade(targetState = showSpotify, label = "playlistsSource") { if (it) spotify() else own() }
}

/** The buttons themselves: Spotify (signed in only) left of the columns toggle. */
@Composable
fun PlaylistsTopActions() {
    val ink = MaterialTheme.colorScheme.onSurface
    val haptics = com.music.bitchord.ui.haptics.rememberHaptics()
    if (spotifySignedIn()) {
        IconToggleButton(
            checked = PlaylistsSpotify.chosen,
            onCheckedChange = {
                haptics.play(com.music.bitchord.ui.haptics.Haptic.Select)
                PlaylistsSpotify.chosen = it
            },
        ) {
            Icon(
                painter = org.jetbrains.compose.resources.painterResource(Res.drawable.spotify_logo),
                contentDescription = stringResource(R.string.spotify),
                // Spotify's green while its playlists are the ones on screen.
                tint = if (PlaylistsSpotify.chosen) SPOTIFY_GREEN else ink,
                modifier = Modifier.size(22.dp),
            )
        }
    }
    val next = rememberPlaylistsGridSize().other
    IconButton(onClick = {
        haptics.play(com.music.bitchord.ui.haptics.Haptic.Select)
        CustomizationSettings.setPlaylistsGridColumns(next.columns)
    }) {
        // The layout a tap gives: four big squares for large, nine small ones for small.
        Crossfade(targetState = next, label = "gridSize") { target ->
            Icon(
                if (target == GridSize.LARGE) BitChordIcons.GridView else androidx.compose.material.icons.Icons.Rounded.Apps,
                contentDescription = stringResource(
                    if (target == GridSize.LARGE) R.string.grid_show_large else R.string.grid_show_small,
                ),
                tint = ink,
            )
        }
    }
}
