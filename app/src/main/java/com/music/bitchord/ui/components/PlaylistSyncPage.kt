package com.music.bitchord.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.DeviceFileIndex
import com.music.bitchord.data.SpotifyDeviceLinks
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.playlistsync.PlaylistCopy
import com.music.bitchord.data.playlistsync.PlaylistLink
import com.music.bitchord.data.playlistsync.PlaylistLinks
import com.music.bitchord.data.playlistsync.PlaylistSync
import com.music.bitchord.data.playlistsync.SyncService
import com.music.bitchord.data.playlistsync.SyncSides
import com.music.bitchord.data.playlistsync.syncSides
import com.music.bitchord.data.spotify.spotifyTrackId
import com.music.bitchord.data.spotify.spotifyUriOfId
import com.music.bitchord.ui.theme.LocalNowPlayingTint
import kotlinx.coroutines.CancellationException

/** A song with no match, being picked by hand: [toYouTube] is the side that lacks it. */
private data class Picking(
    val youTubeId: String,
    val service: SyncService,
    val toYouTube: Boolean,
    val song: Song,
    /** A song the sync has matched, or tied to a file, for another match: the sheet is "Fix song match". */
    val fix: Boolean = false,
)

/** What [PlaylistSync.read] gave: the YouTube Music songs, and the copy's. */
private typealias Read = Result<Pair<List<Song>, List<Song>>>

/**
 * The sync page of a playlist, over whatever is open: how far a copy has got,
 * then for each service the songs that are synced and those with no match,
 * which can be looked for again or picked by hand.
 */
@Composable
internal fun PlaylistSyncPage(open: PlaylistSync.Page?) {
    // Kept for the way out, after the page has been closed.
    var last by remember { mutableStateOf<PlaylistSync.Page?>(null) }
    SideEffect { if (open != null) last = open }
    BackHandler(enabled = open != null) { PlaylistSync.page.value = null }
    AnimatedVisibility(
        visible = open != null,
        enter = fadeIn() + slideInVertically { it / 12 },
        exit = fadeOut(),
    ) {
        val page = open ?: last ?: return@AnimatedVisibility
        key(page) { SyncPageBody(page) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SyncPageBody(page: PlaylistSync.Page) {
    val links by PlaylistLinks.links.collectAsStateWithLifecycle()
    val copyingPage by PlaylistSync.copyingPage.collectAsStateWithLifecycle()
    val progress by PlaylistSync.progress.collectAsStateWithLifecycle()
    val searching by PlaylistSync.searching.collectAsStateWithLifecycle()
    val link = page.linkIn(links)
    val copying = copyingPage == page
    // The Spotify songs tied to a file of this device, as the copy's rows name them.
    val deviceLinks by SpotifyDeviceLinks.links.collectAsStateWithLifecycle()
    val onDevice = remember(deviceLinks) { deviceLinks.keys.mapTo(HashSet()) { spotifyUriOfId(it) } }

    // A copy that made nothing, or a sync that was stopped, leaves nothing to show.
    LaunchedEffect(link == null, copying) {
        if (page.linkIn(PlaylistLinks.links.value) == null && PlaylistSync.copyingPage.value != page &&
            PlaylistSync.page.value == page
        ) {
            PlaylistSync.page.value = null
        }
    }

    val reads = remember { mutableStateMapOf<SyncService, Read>() }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(link?.copies?.map { it.service }, copying, attempt) {
        if (copying) return@LaunchedEffect
        val current = page.linkIn(PlaylistLinks.links.value) ?: return@LaunchedEffect
        current.copies.forEach { copy ->
            if (reads[copy.service]?.isSuccess != true) reads.remove(copy.service)
            reads[copy.service] = try {
                Result.success(PlaylistSync.read(current, copy))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    // A removal is over: the playlists are read again, without the songs that went.
    LaunchedEffect(Unit) { PlaylistSync.removedMissing.collect { attempt++ } }

    var picking by remember { mutableStateOf<Picking?>(null) }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // Nothing reaches the page underneath.
            .pointerInput(Unit) {},
    ) {
        LazyColumn(
            // Rows scroll away below the status bar, not under its clock.
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().widthIn(max = 720.dp).fillMaxHeight().fillMaxWidth(),
            contentPadding = PaddingValues(
                top = 4.dp,
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp,
            ),
        ) {
            item(key = "title") {
                IconButton(onClick = { PlaylistSync.page.value = null }, modifier = Modifier.padding(start = 8.dp)) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Column(Modifier.padding(horizontal = PAGE_GUTTER, vertical = 4.dp)) {
                    Text(
                        text = stringResource(R.string.sync_page_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = page.name,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (copying) {
                item(key = "progress") {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = PAGE_GUTTER, vertical = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val running = progress
                        Text(
                            text = if (running == null) {
                                stringResource(R.string.sync_started)
                            } else {
                                stringResource(R.string.sync_progress, running.service.label, running.done, running.total)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        if (running == null) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(
                                progress = { running.done.toFloat() / running.total.coerceAtLeast(1) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            } else if (link != null) {
                link.copies.forEach { copy ->
                    val read = reads[copy.service]
                    val sides = read?.getOrNull()
                        ?.let { syncSides(copy.tracks, it.first, it.second, onDevice) }
                        // A song on this device shows as its file does.
                        ?.let { found -> found.copy(onDevice = found.onDevice.map { row -> asItsFile(row, deviceLinks) }) }
                    copySection(
                        link = link,
                        copy = copy,
                        name = page.name,
                        loading = read == null,
                        sides = sides,
                        searching = searching,
                        onReload = { attempt++ },
                        onPick = { picking = it },
                        onRemove = { removal -> PlaylistSync.removing.value = removal },
                    )
                }
                // Where a YouTube Music playlist is synced to is chosen from here once it is synced.
                if (page.youTubeId != null) {
                    item(key = "services") {
                        TextButton(
                            onClick = { PlaylistSync.choosing.value = PlaylistSync.Choosing("VL${link.youTubeId}", page.name) },
                            modifier = Modifier.padding(start = PAGE_GUTTER - 12.dp, top = 12.dp),
                        ) {
                            Text(stringResource(R.string.sync_change_services))
                        }
                    }
                }
            }
        }
    }

    picking?.let { asked ->
        val side = if (asked.toYouTube) SyncService.YOUTUBE_MUSIC else asked.service
        val target = remember(asked) { PlaylistSync.target(side) }
        // A YouTube video can stand in for a song YouTube Music does not have.
        val videoSearch: (suspend (String) -> Result<List<Song>>)? =
            if (asked.toYouTube) YtMusicRepository::searchVideos else null
        // A Spotify song YouTube Music lacks can be the file of the listener's own: searched for in their music folder.
        val context = LocalContext.current
        val deviceIndex = remember { DeviceFileIndex(context.applicationContext) }
        val deviceSearch: (suspend (String) -> Result<List<Song>>)? =
            if (asked.toYouTube && asked.service == SyncService.SPOTIFY) deviceIndex::search else null
        SlideDownBottomSheet(
            onDismissRequest = { picking = null },
            sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            MatchPickSheet(
                song = asked.song,
                service = side.label,
                videoSearch = videoSearch,
                deviceSearch = deviceSearch,
                title = if (asked.fix) stringResource(R.string.song_fix_find_song) else null,
                search = { query ->
                    try {
                        Result.success(target.search(query))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                },
            ) { picked ->
                when {
                    // A file of this device: it cannot be in the YouTube Music playlist.
                    picked.localUri != null -> PlaylistSync.pickFile(asked.youTubeId, asked.service, asked.song, picked)
                    asked.fix -> PlaylistSync.rematch(asked.youTubeId, asked.service, asked.song, picked)
                    else -> PlaylistSync.pick(asked.youTubeId, asked.service, target, asked.song, picked)
                }
                picking = null
            }
        }
    }
}

/** One service's part of the page: its totals, the songs with no match on either side, then the synced ones. */
private fun LazyListScope.copySection(
    link: PlaylistLink,
    copy: PlaylistCopy,
    name: String,
    loading: Boolean,
    sides: SyncSides?,
    searching: PlaylistSync.Searching?,
    onReload: () -> Unit,
    onPick: (Picking) -> Unit,
    onRemove: (PlaylistSync.Removing) -> Unit,
) {
    val service = copy.service
    item(key = "$service-head") {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = PAGE_GUTTER, end = 8.dp, top = 20.dp),
        ) {
            val missing = sides?.let { it.notOnYouTube.size + it.notOnCopy.size + it.localFiles.size } ?: 0
            Text(
                text = when {
                    sides == null -> service.label
                    missing > 0 -> stringResource(R.string.sync_done_missing, service.label, sides.synced.size, missing)
                    else -> stringResource(R.string.sync_done, service.label, sides.synced.size)
                },
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { PlaylistSync.stopping.value = PlaylistSync.Stopping(link.youTubeId, service, name) }) {
                Text(stringResource(R.string.sync_stop))
            }
        }
    }
    if (sides == null) {
        item(key = "$service-wait") {
            if (loading) {
                Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                    MatchSpinner(LocalNowPlayingTint.current ?: MaterialTheme.colorScheme.primary)
                }
            } else {
                Column(Modifier.padding(horizontal = PAGE_GUTTER, vertical = 12.dp)) {
                    Text(
                        text = stringResource(R.string.sync_read_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onReload) { Text(stringResource(R.string.try_again)) }
                }
            }
        }
        return
    }
    listOf(true to sides.notOnYouTube, false to sides.notOnCopy).forEach { (toYouTube, songs) ->
        if (songs.isEmpty()) return@forEach
        val side = if (toYouTube) SyncService.YOUTUBE_MUSIC else service
        item(key = "$service-$toYouTube-missing") {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(start = PAGE_GUTTER, end = 8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.sync_not_found_on, side.label, songs.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                    )
                    val here = searching?.takeIf {
                        it.youTubeId == link.youTubeId && it.service == service && it.toYouTube == toYouTube
                    }
                    TextButton(
                        enabled = searching == null,
                        onClick = { PlaylistSync.searchAgain(link.youTubeId, service, toYouTube, songs) },
                    ) {
                        Text(
                            if (here == null) {
                                stringResource(R.string.sync_search_again)
                            } else {
                                stringResource(R.string.sync_searching, (here.done + 1).coerceAtMost(here.total), here.total)
                            },
                        )
                    }
                    TextButton(onClick = { onRemove(PlaylistSync.Removing(link.youTubeId, service, toYouTube, songs)) }) {
                        Text(stringResource(R.string.sync_remove_all))
                    }
                }
                Text(
                    text = stringResource(R.string.sync_missing_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = PAGE_GUTTER).padding(bottom = 4.dp),
                )
            }
        }
        items(songs, key = { "$service-$toYouTube-${it.videoId}" }) { song ->
            SyncSongRow(
                song = song,
                onClick = { onPick(Picking(link.youTubeId, service, toYouTube, song)) },
                onMore = { onRemove(PlaylistSync.Removing(link.youTubeId, service, toYouTube, listOf(song))) },
            )
        }
    }
    // Spotify's local files: a tap looks for the song on YouTube Music or in the listener's music folder.
    if (sides.localFiles.isNotEmpty()) {
        item(key = "$service-local-files") {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(
                    text = stringResource(R.string.sync_local_files, sides.localFiles.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = PAGE_GUTTER),
                )
                Text(
                    text = stringResource(R.string.sync_local_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = PAGE_GUTTER).padding(bottom = 4.dp),
                )
            }
        }
        items(sides.localFiles, key = { "$service-local-${it.videoId}" }) { song ->
            SyncSongRow(
                song = song,
                onClick = { onPick(Picking(link.youTubeId, service, true, song)) },
                onMore = { onRemove(PlaylistSync.Removing(link.youTubeId, service, true, listOf(song))) },
            )
        }
    }
    // Songs tied to a file of this device: matched, and kept out of the YouTube Music playlist.
    if (sides.onDevice.isNotEmpty()) {
        item(key = "$service-on-device") {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(
                    text = stringResource(R.string.sync_on_device, sides.onDevice.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = PAGE_GUTTER),
                )
                Text(
                    text = stringResource(R.string.sync_on_device_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = PAGE_GUTTER).padding(bottom = 4.dp),
                )
            }
        }
        items(sides.onDevice, key = { "$service-device-${it.videoId}" }) { song ->
            SyncSongRow(song, onClick = { onPick(Picking(link.youTubeId, service, true, song, fix = true)) })
        }
    }
    if (sides.synced.isEmpty()) return
    item(key = "$service-synced") {
        Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
            Text(
                text = stringResource(R.string.sync_synced_count, sides.synced.size),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = PAGE_GUTTER),
            )
            // Only a Spotify copy has a match to fix by hand.
            if (service == SyncService.SPOTIFY) {
                Text(
                    text = stringResource(R.string.sync_synced_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = PAGE_GUTTER).padding(bottom = 4.dp),
                )
            }
        }
    }
    items(sides.synced, key = { "$service-synced-${it.videoId}" }) { song ->
        SyncSongRow(
            song = song,
            onClick = {
                if (service == SyncService.SPOTIFY) onPick(Picking(link.youTubeId, service, true, song, fix = true))
            },
        )
    }
}

/** The copy's row [row] with the title, artist, length and cover of the file tied to it; its id stays. */
private fun asItsFile(row: Song, files: Map<String, SpotifyDeviceLinks.Entry>): Song {
    val file = files[spotifyTrackId(row.videoId)] ?: return row
    return row.copy(title = file.title, artist = file.artist, durationText = file.duration, thumbnailUrl = file.art)
}

/** A row of the page. With [onMore], its ⋮ and a hold open what can be done to a song that has no match. */
@Composable
private fun SyncSongRow(song: Song, onClick: () -> Unit, onMore: (() -> Unit)? = null) {
    SongRow(
        song = song,
        onClick = onClick,
        onLongPress = onMore,
        onMore = onMore,
        showMore = onMore != null,
        showLiked = false,
        downloadedTint = null,
        rowBackground = Color.Transparent,
    )
}
