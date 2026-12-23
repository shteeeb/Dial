package com.music.bitchord.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.LocalLinks
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.plex.PlexMatchScan
import com.music.bitchord.ui.screens.SegmentedControl
import com.music.bitchord.ui.theme.LocalNowPlayingTint
import kotlinx.coroutines.launch

/**
 * The Plex (or Jellyfin) songs the match scan found no YouTube Music song for
 * ([PlexMatchScan.unmatched]). A tap opens [PlexMatchPickSheet] to pick the
 * song by hand; "Check these again" scans them once more.
 */
@Composable
fun PlexUnmatchedSheet(
    onPick: (Song) -> Unit,
    /** Whose list: Plex's, or Jellyfin's ([com.music.bitchord.data.jellyfin.JellyfinMatchScan]). */
    matchScan: com.music.bitchord.data.plex.LibraryMatchScan = PlexMatchScan,
) {
    val items by matchScan.unmatched.collectAsStateWithLifecycle()
    val links by LocalLinks.links.collectAsStateWithLifecycle()
    val scan by matchScan.state.collectAsStateWithLifecycle()
    val accent = LocalNowPlayingTint.current ?: MaterialTheme.colorScheme.primary
    // Matched by hand from the song's own menu since: off the list too.
    val shown = remember(items, links) { items.filter { it.k !in links } }

    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = PAGE_GUTTER, end = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.plex_unmatched),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            // Looks up only the songs on this list again; Stop while it runs.
            if (shown.isNotEmpty() || scan.running) {
                Text(
                    text = stringResource(if (scan.running) R.string.plex_rescan_stop else R.string.plex_rescan),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = accent,
                    modifier = Modifier
                        .clickable {
                            if (scan.running) matchScan.stop() else matchScan.rescanUnmatched()
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
        Text(
            text = when {
                scan.running && scan.total > 0 ->
                    stringResource(R.string.match_files_progress, scan.checked, scan.total)
                shown.isEmpty() -> stringResource(R.string.plex_unmatched_empty)
                else -> stringResource(R.string.plex_unmatched_about)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = PAGE_GUTTER, end = PAGE_GUTTER, top = 4.dp, bottom = 12.dp),
        )
        if (shown.isNotEmpty()) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                items(shown, key = { it.k }) { entry ->
                    val song = remember(entry) { entry.song() }
                    SongRow(
                        song = song,
                        onClick = { onPick(song) },
                        showMore = false,
                        rowBackground = Color.Transparent,
                    )
                }
            }
        }
    }
}

/**
 * A YouTube Music search for a Plex song, "<title> <artist>" to begin with
 * and editable, to pick the song it is. The pick is kept as the song's match
 * ([LocalLinks.link]), and it leaves the no-match list.
 */
@Composable
fun PlexMatchPickSheet(
    song: Song,
    onDone: () -> Unit,
    matchScan: com.music.bitchord.data.plex.LibraryMatchScan = PlexMatchScan,
) {
    MatchPickSheet(song = song) { track ->
        LocalLinks.link(song, LocalLinks.withIds(track))
        LocalLinks.keyOf(song)?.let(matchScan::settled)
        onDone()
    }
}

/**
 * A YouTube Music search for [song], "<title> <artist>" to begin with and
 * editable, to pick the song it is. [onPicked] keeps the pick (a spinner
 * shows while it runs): [PlexMatchPickSheet]'s link, or the
 * "Sync likes to library" page's.
 */
@Composable
fun MatchPickSheet(
    song: Song,
    /** The service searched where it is not YouTube Music, by name, and how to search it. */
    service: String? = null,
    search: (suspend (String) -> Result<List<Song>>)? = null,
    /** A search for videos, where one can stand in for the song: puts a Songs or Videos choice under the box. */
    videoSearch: (suspend (String) -> Result<List<Song>>)? = null,
    /**
     * A search of the files of this device (the music folder set in Settings), for the song's own copy:
     * puts a Device files choice under the box. A pick of it is a song with a [Song.localUri].
     */
    deviceSearch: (suspend (String) -> Result<List<Song>>)? = null,
    /** The sheet's title, where it is not "Find <song> on <service>". */
    title: String? = null,
    onPicked: suspend (Song) -> Unit,
) {
    val accent = LocalNowPlayingTint.current ?: MaterialTheme.colorScheme.primary
    val scope = rememberCoroutineScope()
    val first = remember(song.videoId) { listOf(song.title, song.artist).filter { it.isNotBlank() }.joinToString(" ") }
    var query by remember(song.videoId) { mutableStateOf(first) }
    var asked by remember(song.videoId) { mutableStateOf(first) }
    // Null while the search runs.
    var found by remember(song.videoId) { mutableStateOf<Result<List<Song>>?>(null) }
    var saving by remember { mutableStateOf(false) }
    // What the box searches: the service's songs, then its videos and this device's files where they are offered.
    val modes = remember(videoSearch != null, deviceSearch != null) {
        buildList {
            add(PickMode.SONGS)
            if (videoSearch != null) add(PickMode.VIDEOS)
            if (deviceSearch != null) add(PickMode.DEVICE)
        }
    }
    var modeIndex by remember(song.videoId) { mutableStateOf(0) }
    val mode = modes.getOrElse(modeIndex) { PickMode.SONGS }
    LaunchedEffect(asked, mode) {
        found = null
        found = when {
            mode == PickMode.VIDEOS && videoSearch != null -> videoSearch(asked)
            mode == PickMode.DEVICE && deviceSearch != null -> deviceSearch(asked)
            else -> search?.invoke(asked) ?: YtMusicRepository.search(asked, SearchFilter.SONGS).map { rows -> rows.tracks() }
        }
    }

    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Text(
            text = title ?: if (service == null) stringResource(R.string.plex_pick_title) else stringResource(R.string.sync_pick_title, service),
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = PAGE_GUTTER),
        )
        Text(
            text = listOfNotNull(song.title, song.artist, song.albumName, song.durationText).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = PAGE_GUTTER, end = PAGE_GUTTER, top = 4.dp, bottom = 10.dp),
        )
        PillTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = when {
                mode == PickMode.DEVICE -> stringResource(R.string.sync_device_hint)
                service == null -> stringResource(R.string.plex_search_hint)
                else -> stringResource(R.string.sync_search_hint, service)
            },
            modifier = Modifier.padding(horizontal = PAGE_GUTTER).padding(bottom = 8.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) asked = query.trim() }),
        )
        if (modes.size > 1) {
            SegmentedControl(
                options = modes.map {
                    stringResource(
                        when (it) {
                            PickMode.SONGS -> R.string.songs
                            PickMode.VIDEOS -> R.string.sync_videos
                            PickMode.DEVICE -> R.string.sync_device_files
                        },
                    )
                },
                selectedIndex = modeIndex,
                onSelect = {
                    // Words typed and not yet searched for are searched for now.
                    if (query.isNotBlank()) asked = query.trim()
                    modeIndex = it
                },
                modifier = Modifier.padding(horizontal = PAGE_GUTTER).padding(bottom = 8.dp),
                enabled = !saving,
            )
        }
        val result = found
        // One height for the spinner, a message and the list, so the window
        // does not shrink and grow while a search runs.
        Box(Modifier.fillMaxWidth().height(PICK_RESULTS_HEIGHT), contentAlignment = Alignment.Center) {
            when {
                result == null || saving -> MatchSpinner(accent)
                result.isFailure || result.getOrNull().isNullOrEmpty() -> Text(
                    text = if (mode == PickMode.DEVICE) {
                        stringResource(R.string.sync_device_none)
                    } else if (service == null) {
                        stringResource(if (result.isFailure) R.string.link_to_youtube_music_failed else R.string.plex_search_none)
                    } else {
                        stringResource(if (result.isFailure) R.string.sync_search_failed else R.string.sync_search_none, service)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                )
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(result.getOrThrow(), key = { it.videoId }) { track ->
                        SongRow(
                            song = track,
                            onClick = {
                                saving = true
                                scope.launch { onPicked(track) }
                            },
                            activeTint = accent,
                            showMore = false,
                            rowBackground = Color.Transparent,
                        )
                    }
                }
            }
        }
    }
}

/**
 * A search's wait: Material 3's contained loading indicator in the Google
 * theme, in its second accent as the queue's has it, else the plain ring.
 */
@Composable
internal fun MatchSpinner(accent: Color) {
    val second = googleSecondAccent()
    if (second != null) {
        // Near white as the queue's is, or darker where the accent is too pale for that.
        val shape = com.music.bitchord.ui.player.readableOn(lerp(second, Color.White, 0.85f), second, 3f)
        ContainedLoadingIndicator(container = second, indicator = shape)
    } else {
        CircularProgressIndicator(color = accent, modifier = Modifier.size(28.dp))
    }
}

/** What [MatchPickSheet]'s box searches. */
private enum class PickMode { SONGS, VIDEOS, DEVICE }

/** The room [MatchPickSheet] keeps for its results; less where the screen has less. */
private val PICK_RESULTS_HEIGHT = 480.dp

private fun List<SearchResult>.tracks(): List<Song> = mapNotNull {
    when (it) {
        is SearchResult.Track -> it.song
        is SearchResult.TopTrack -> it.song
        is SearchResult.Browse -> null
    }
}.distinctBy { it.videoId }
