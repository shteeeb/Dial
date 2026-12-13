package com.music.bitchord.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.podcasts.PodcastSource
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.CustomizationSettings
import com.music.bitchord.data.settings.SpeedDialSource
import com.music.bitchord.data.settings.SpotifyDialSeeds
import com.music.bitchord.ui.screens.GlassMenuPanel
import com.music.bitchord.ui.screens.MenuHeading
import com.music.bitchord.ui.screens.SegmentedControl
import dev.chrisbanes.haze.HazeState

/**
 * What Home's "…" button opens, on the same glass as the Library's menu,
 * grown out of the top bar's right end: whether Home has dials at all, then
 * the dial's own settings — its grid,
 * the artists' dial, the die, the tile names, the pin badges, how the tiles
 * are edged — applied as they are touched.
 */
@Composable
fun HomeDialMenu(
    visible: Boolean,
    hazeState: HazeState,
    onDismiss: () -> Unit,
) {
    GlassMenuPanel(visible = visible, hazeState = hazeState, onDismiss = onDismiss) {
        HomeDialSettings(Modifier.widthIn(min = 280.dp, max = 340.dp))
    }
}

/** The Home dial's settings, for [HomeDialMenu] and the profile menu's Dials tab. */
@Composable
internal fun HomeDialSettings(modifier: Modifier = Modifier) {
    val speedDials by CustomizationSettings.speedDials.collectAsStateWithLifecycle()
    val rows by CustomizationSettings.speedDialRows.collectAsStateWithLifecycle()
    val source by CustomizationSettings.speedDialSource.collectAsStateWithLifecycle()
    // Spotify is a choice only while a Spotify account is signed in.
    val spotifyToken by AppSettings.spotifySpdcToken.collectAsStateWithLifecycle()
    val sources = SpeedDialSource.choices(spotifyToken.isNotBlank())
    val spotifySeeds by CustomizationSettings.spotifyDialSeeds.collectAsStateWithLifecycle()
    val artistDial by CustomizationSettings.artistDial.collectAsStateWithLifecycle()
    val feelingLucky by CustomizationSettings.feelingLucky.collectAsStateWithLifecycle()
    val mixesDial by CustomizationSettings.mixesDial.collectAsStateWithLifecycle()
    val pinIcon by CustomizationSettings.dialPinIcon.collectAsStateWithLifecycle()
    val labels by CustomizationSettings.dialLabels.collectAsStateWithLifecycle()
    val tileStyle by CustomizationSettings.dialTileStyle.collectAsStateWithLifecycle()
    Column(modifier) {
        DialSwitch(stringResource(R.string.speed_dials_setting), speedDials, CustomizationSettings::setSpeedDials)
        // The rest only means anything while there are dials to set up.
        AnimatedVisibility(
            visible = speedDials,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column {
                MenuHeading(stringResource(R.string.speed_dial_source))
                SegmentedControl(
                    options = speedDialSourceLabels(sources),
                    selectedIndex = sources.indexOf(source.effective(spotifyToken.isNotBlank())),
                    onSelect = { CustomizationSettings.setSpeedDialSource(sources[it]) },
                    glass = true,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                )
                // Only the Spotify dial has seeds to choose.
                AnimatedVisibility(
                    visible = source.effective(spotifyToken.isNotBlank()) == SpeedDialSource.SPOTIFY,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Column {
                        MenuHeading(stringResource(R.string.spotify_dial_seeds))
                        SegmentedControl(
                            options = spotifyDialSeedLabels(),
                            selectedIndex = spotifySeeds.ordinal,
                            onSelect = { CustomizationSettings.setSpotifyDialSeeds(SpotifyDialSeeds.entries[it]) },
                            glass = true,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                        )
                    }
                }
                MenuHeading(stringResource(R.string.speed_dial_grid))
                // On glass of its own, so the track reads as frosted over the panel.
                SegmentedControl(
                    options = listOf("3 × 3", "3 × 4"),
                    selectedIndex = rows - 3,
                    onSelect = { CustomizationSettings.setSpeedDialRows(it + 3) },
                    glass = true,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                )
                DialSwitch(stringResource(R.string.artist_dial), artistDial, CustomizationSettings::setArtistDial)
                DialSwitch(stringResource(R.string.mixes_dial), mixesDial, CustomizationSettings::setMixesDial)
                DialSwitch(stringResource(R.string.feeling_lucky_setting), feelingLucky, CustomizationSettings::setFeelingLucky)
                if (feelingLucky) {
                    MenuHeading(stringResource(R.string.lucky_die_style))
                    com.music.bitchord.ui.screens.LuckyDieStyleChoice(
                        glass = true,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                    )
                }
                DialSwitch(stringResource(R.string.dial_labels_default), labels, CustomizationSettings::setDialLabels)
                DialSwitch(stringResource(R.string.dial_pin_icon), pinIcon, CustomizationSettings::setDialPinIcon)
                MenuHeading(stringResource(R.string.dial_tile_style))
                // A Quick Theme decides the tiles' border: greyed until Custom.
                com.music.bitchord.ui.screens.QuickThemeLock(com.music.bitchord.ui.screens.activeQuickTheme() != null) {
                    SegmentedControl(
                        options = listOf(
                            stringResource(R.string.dial_tile_style_none),
                            stringResource(R.string.dial_tile_style_edge),
                            stringResource(R.string.dial_tile_style_glass),
                        ),
                        selectedIndex = tileStyle.ordinal,
                        onSelect = { CustomizationSettings.setDialTileStyle(DialTileStyle.entries[it]) },
                        glass = true,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                    )
                }
            }
        }
    }
}

/**
 * What the Podcasts page's "…" button opens, on the same glass as Home's:
 * the settings of its dial that it shares with Home's dials (the grid, the
 * tile names and the pin badges), and its own: whose recommended shows fill
 * it (offered while a Spotify account is signed in) and the "Episodes for
 * later" tile. Applied as they are touched.
 */
@Composable
fun PodcastsDialMenu(
    visible: Boolean,
    hazeState: HazeState,
    onDismiss: () -> Unit,
) {
    GlassMenuPanel(visible = visible, hazeState = hazeState, onDismiss = onDismiss) {
        PodcastsDialSettings(Modifier.widthIn(min = 280.dp, max = 340.dp))
    }
}

/** The Podcasts dial's settings, for [PodcastsDialMenu] and the profile menu's Podcasts tab. */
@Composable
internal fun PodcastsDialSettings(modifier: Modifier = Modifier) {
    val rows by CustomizationSettings.speedDialRows.collectAsStateWithLifecycle()
    val pinIcon by CustomizationSettings.dialPinIcon.collectAsStateWithLifecycle()
    val labels by CustomizationSettings.dialLabels.collectAsStateWithLifecycle()
    val episodesForLater by CustomizationSettings.podcastEpisodesForLater.collectAsStateWithLifecycle()
    val source by CustomizationSettings.podcastSource.collectAsStateWithLifecycle()
    // Spotify is a choice only while a Spotify account is signed in.
    val spotifyToken by AppSettings.spotifySpdcToken.collectAsStateWithLifecycle()
    val sources = PodcastSource.choices(spotifyToken.isNotBlank())
    Column(modifier) {
        if (sources.size > 1) {
            MenuHeading(stringResource(R.string.podcast_source))
            SegmentedControl(
                options = sources.map { choice ->
                    stringResource(
                        when (choice) {
                            PodcastSource.YOUTUBE -> R.string.speed_dial_source_youtube
                            PodcastSource.SPOTIFY -> R.string.spotify
                            PodcastSource.BOTH -> R.string.podcast_source_both
                        },
                    )
                },
                selectedIndex = sources.indexOf(source.effective(spotifyToken.isNotBlank())),
                onSelect = { CustomizationSettings.setPodcastSource(sources[it]) },
                glass = true,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
            )
        }
        MenuHeading(stringResource(R.string.speed_dial_grid))
        SegmentedControl(
            options = listOf("3 × 3", "3 × 4"),
            selectedIndex = rows - 3,
            onSelect = { CustomizationSettings.setSpeedDialRows(it + 3) },
            glass = true,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        )
        DialSwitch(
            stringResource(R.string.episodes_for_later),
            episodesForLater,
            CustomizationSettings::setPodcastEpisodesForLater,
        )
        DialSwitch(stringResource(R.string.dial_labels_default), labels, CustomizationSettings::setDialLabels)
        DialSwitch(stringResource(R.string.dial_pin_icon), pinIcon, CustomizationSettings::setDialPinIcon)
    }
}

/** The speed dial source picker's labels for [sources]. */
@Composable
fun speedDialSourceLabels(sources: List<SpeedDialSource>): List<String> = sources.map { source ->
    stringResource(
        when (source) {
            SpeedDialSource.HISTORY -> R.string.speed_dial_source_history
            SpeedDialSource.YOUTUBE -> R.string.speed_dial_source_youtube
            SpeedDialSource.SPOTIFY -> R.string.spotify
        },
    )
}

/** The Spotify dial seed picker's labels, in [SpotifyDialSeeds] order. */
@Composable
fun spotifyDialSeedLabels(): List<String> = SpotifyDialSeeds.entries.map { seeds ->
    stringResource(
        when (seeds) {
            SpotifyDialSeeds.PLAYS -> R.string.spotify_dial_seeds_plays
            SpotifyDialSeeds.TOP -> R.string.spotify_dial_seeds_top
        },
    )
}

@Composable
private fun DialSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .groupedRow()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Switch) { onChange(!checked) }
            .padding(start = 20.dp, end = 16.dp, top = 2.dp, bottom = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = LocalContentColor.current,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        IosSwitch(
            checked = checked,
            onCheckedChange = onChange,
        )
    }
}
