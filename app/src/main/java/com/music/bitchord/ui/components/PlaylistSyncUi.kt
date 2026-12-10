package com.music.bitchord.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.playlistsync.linkTouching
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.spotify.SPOTIFY_PAGE_PREFIX
import com.music.bitchord.data.playlistsync.PlaylistLinks
import com.music.bitchord.data.playlistsync.PlaylistSync
import com.music.bitchord.data.playlistsync.SyncService
import com.music.bitchord.data.playlistsync.linkOf
import dev.chrisbanes.haze.HazeState

/** The sync row of a playlist's menu: its words, and what it does. */
class SyncMenuRow(val label: String, val onClick: () -> Unit)

/**
 * The sync row for the playlist [browseId]: one of YouTube Music's is synced to
 * other services, one of Spotify's to YouTube Music. Null where neither can be.
 * [onDone] puts the menu away.
 */
@Composable
fun syncMenuRow(browseId: String?, title: String, youTubeSignedIn: Boolean, onDone: () -> Unit): SyncMenuRow? {
    val links by PlaylistLinks.links.collectAsStateWithLifecycle()
    val spotifyToken by AppSettings.spotifySpdcToken.collectAsStateWithLifecycle()
    if (browseId == null) return null
    if (browseId.startsWith(SPOTIFY_PAGE_PREFIX)) {
        if (spotifyToken.isBlank()) return null
        val link = links.linkTouching(browseId)
        if (link != null) {
            return SyncMenuRow(stringResource(R.string.sync_stop)) {
                onDone()
                PlaylistSync.stop(link.youTubeId, SyncService.SPOTIFY)
            }
        }
        if (!youTubeSignedIn) return null
        return SyncMenuRow(stringResource(R.string.sync_to_youtube)) {
            onDone()
            PlaylistSync.copyFromSpotify(browseId.removePrefix(SPOTIFY_PAGE_PREFIX), title)
        }
    }
    if (!youTubeSignedIn || !canSyncFromYouTube(browseId)) return null
    return SyncMenuRow(stringResource(R.string.sync_playlist)) {
        onDone()
        PlaylistSync.choosing.value = PlaylistSync.Choosing(browseId, title)
    }
}

/** A playlist of YouTube Music's with a settled list of songs: not Liked Music, and not an endless mix. */
fun canSyncFromYouTube(browseId: String): Boolean =
    browseId.startsWith("VL") && browseId != "VLLM" && !browseId.startsWith("VLRD")

/** The windows of playlist sync: where to sync to, whether to merge, and how far a copy has got. */
@Composable
fun PlaylistSyncHost(hazeState: HazeState) {
    val choosing by PlaylistSync.choosing.collectAsStateWithLifecycle()
    val question by PlaylistSync.question.collectAsStateWithLifecycle()
    val progress by PlaylistSync.progress.collectAsStateWithLifecycle()

    choosing?.let { SyncDestinationsSheet(it, onDismiss = { PlaylistSync.choosing.value = null }) }

    // Put away, the copy carries on; the next one shows itself again.
    var hidden by remember { mutableStateOf(false) }
    LaunchedEffect(progress == null) { if (progress == null) hidden = false }
    val running = progress
    if (running != null && !hidden && question == null) {
        BackHandler { hidden = true }
        SyncProgressAlert(hazeState, running, onHide = { hidden = true })
    }

    question?.let { asked ->
        key(asked) {
            BackHandler { asked.answer.complete(false) }
            ConfirmationAlert(
                hazeState = hazeState,
                title = stringResource(R.string.sync_merge_title),
                description = stringResource(R.string.sync_merge_text, asked.service.label, asked.name),
                confirmLabel = stringResource(R.string.yes),
                dismissLabel = stringResource(R.string.no),
                onConfirm = { asked.answer.complete(true) },
                onDismiss = { asked.answer.complete(false) },
            )
        }
    }
}

@Composable
private fun SyncProgressAlert(hazeState: HazeState, running: PlaylistSync.Progress, onHide: () -> Unit) {
    AlertScaffold(hazeState = hazeState, onDismiss = onHide) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 19.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = running.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.sync_progress, running.service.label, running.done, running.total),
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            val share by animateFloatAsState(running.done.toFloat() / running.total.coerceAtLeast(1), label = "sync")
            LinearProgressIndicator(progress = { share }, modifier = Modifier.fillMaxWidth())
        }
        AlertRule()
        val close = LocalAlertClose.current
        AlertAction(label = stringResource(R.string.done), emphasised = true, onClick = { close(onHide) })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SyncDestinationsSheet(choosing: PlaylistSync.Choosing, onDismiss: () -> Unit) {
    val links by PlaylistLinks.links.collectAsStateWithLifecycle()
    val synced = links.linkOf(choosing.browseId)?.copies?.mapTo(HashSet()) { it.service }.orEmpty()
    val destinations = remember(synced) {
        listOf(SyncService.SPOTIFY, SyncService.PLEX, SyncService.JELLYFIN)
            .filter { it in synced || PlaylistSync.target(it).connected }
    }
    var ticked by remember { mutableStateOf<Set<SyncService>>(synced) }

    SlideDownBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().animateContentSize()) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                Text(
                    text = stringResource(R.string.sync_playlist),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = choosing.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = stringResource(if (destinations.isEmpty()) R.string.sync_no_destinations else R.string.sync_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            destinations.forEach { service ->
                val on = service in ticked
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = on, role = Role.Checkbox) { ticked = if (it) ticked + service else ticked - service }
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = service.label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        if (service in synced) {
                            Text(
                                text = stringResource(R.string.sync_on),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        imageVector = if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            if (destinations.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        (synced - ticked).forEach { PlaylistSync.stop(choosing.browseId, it) }
                        PlaylistSync.copyFromYouTube(
                            choosing.browseId,
                            choosing.name,
                            destinations.filter { it in ticked && it !in synced },
                        )
                        onDismiss()
                    },
                    enabled = ticked != synced,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                ) {
                    // Only unticking is saving a change; a new tick starts a copy.
                    Text(stringResource(if ((ticked - synced).isEmpty() && synced.isNotEmpty()) R.string.save else R.string.sync_playlist))
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
