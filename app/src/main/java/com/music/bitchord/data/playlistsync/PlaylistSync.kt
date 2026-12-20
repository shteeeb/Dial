package com.music.bitchord.data.playlistsync

import android.content.Context
import com.music.bitchord.ui.components.ToastGlyph
import com.music.bitchord.R
import com.music.bitchord.data.LocalLinks
import com.music.bitchord.data.SpotifyDeviceLinks
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.SPOTIFY_MISSING_PREFIX
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.sources.TrackMatcher
import com.music.bitchord.data.spotify.SPOTIFY_PAGE_PREFIX
import com.music.bitchord.data.spotify.SpotifyLibrary
import com.music.bitchord.data.spotify.spotifyTrackId
import com.music.bitchord.data.spotify.spotifyUriOfId
import com.music.bitchord.ui.components.DialToasts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** Copying playlists between services, and keeping the copies in step with what is done in Dial. */
object PlaylistSync {
    private const val TAG = "PlaylistSync"

    /** How many times a change is tried before it is given up. */
    private const val MAX_TRIES = 8

    /** This many songs in a row that could not be looked up, and the service is taken to be unreachable. */
    private const val MAX_FAILED_LOOKUPS = 5

    /** The window that chooses where a YouTube Music playlist is synced to. */
    data class Choosing(val browseId: String, val name: String)

    /** [service] already has a playlist called [name]: merge into it? */
    data class MergeQuestion(val service: SyncService, val name: String, val answer: CompletableDeferred<Boolean>)

    data class Progress(val service: SyncService, val name: String, val done: Int, val total: Int)

    /** The sync page of the Spotify playlist [spotifyId], or of the YouTube Music playlist [youTubeId]. */
    data class Page(val name: String, val youTubeId: String? = null, val spotifyId: String? = null) {
        fun linkIn(links: List<PlaylistLink>): PlaylistLink? =
            if (spotifyId != null) links.linkTouching(SPOTIFY_PAGE_PREFIX + spotifyId) else youTubeId?.let { links.linkOf(it) }
    }

    /** A new look for the songs of one side of a copy that have no match: how far it has got. */
    data class Searching(val youTubeId: String, val service: SyncService, val toYouTube: Boolean, val done: Int, val total: Int)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val copying = Mutex()
    private val sending = Mutex()
    private var app: Context? = null
    private var youTubeSignedIn: () -> Boolean = { false }

    val choosing = MutableStateFlow<Choosing?>(null)

    /** The sync page that is open. */
    val page = MutableStateFlow<Page?>(null)

    /** The playlist being copied, where its page can show that. */
    private val _copyingPage = MutableStateFlow<Page?>(null)
    val copyingPage: StateFlow<Page?> = _copyingPage.asStateFlow()

    private val _searching = MutableStateFlow<Searching?>(null)
    val searching: StateFlow<Searching?> = _searching.asStateFlow()

    private val _question = MutableStateFlow<MergeQuestion?>(null)
    val question: StateFlow<MergeQuestion?> = _question.asStateFlow()

    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    /** A YouTube Music playlist a copy made or added to: what its card says until YouTube Music lists it. */
    data class OnYouTube(val playlistId: String, val name: String, val songs: Int, val cover: String?)

    /** For the Playlists page to show. */
    val madeOnYouTube = MutableSharedFlow<OnYouTube>(extraBufferCapacity = 4)

    /** The sync of the playlist [name] with [service], waiting for a yes before it stops. */
    data class Stopping(val youTubeId: String, val service: SyncService, val name: String)

    val stopping = MutableStateFlow<Stopping?>(null)

    /** The delete that is waiting for its yes. */
    val deleting = MutableStateFlow<PlaylistDeletion?>(null)

    /**
     * Songs of the sync page that have no match, waiting for a yes before they
     * are taken out of the playlist that holds them: the copy's when
     * [toYouTube] (they have no match on YouTube Music), else YouTube Music's.
     */
    data class Removing(val youTubeId: String, val service: SyncService, val toYouTube: Boolean, val songs: List<Song>) {
        /** The service whose playlist holds the songs. */
        val holder: SyncService get() = if (toYouTube) service else SyncService.YOUTUBE_MUSIC
    }

    val removing = MutableStateFlow<Removing?>(null)

    /** The playlists changed under a sync page (songs removed, a match changed): it reads them again. */
    val removedMissing = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    /** A song of a Spotify page with no match on YouTube Music, waiting for a yes before Spotify's playlist loses it. */
    data class RemovingRow(val spotifyId: String, val song: Song)

    val removingRow = MutableStateFlow<RemovingRow?>(null)

    /** The page [first] and its row [second] (a video id) that a removal took out, for an open page to drop. */
    val rowRemoved = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 4)

    /** Each playlist a delete took away, for the pages to stop showing it. */
    val deleted = MutableSharedFlow<ServicePlaylist>(extraBufferCapacity = 8)

    /** The signed-in Spotify account's name by its sign-in, once Spotify has said. */
    private val _spotifyName = MutableStateFlow<Pair<String, String>?>(null)
    val spotifyName: StateFlow<Pair<String, String>?> = _spotifyName.asStateFlow()

    fun init(context: Context, signedInToYouTube: () -> Boolean) {
        app = context.applicationContext
        youTubeSignedIn = signedInToYouTube
        PlaylistLinks.init(context)
        send()
    }

    fun target(service: SyncService): SyncTarget = when (service) {
        SyncService.YOUTUBE_MUSIC -> YouTubeTarget(youTubeSignedIn)
        SyncService.SPOTIFY -> SpotifyTarget()
        SyncService.PLEX -> PlexTarget()
        SyncService.JELLYFIN -> JellyfinTarget()
    }

    private fun say(id: Int, vararg args: Any, error: Boolean = false, glyph: ToastGlyph = ToastGlyph.NONE) {
        val context = app ?: return
        DialToasts.show(context.getString(id, *args), error = error, glyph = glyph)
    }

    // ---- Making a copy ---------------------------------------------------

    /** Copies the YouTube Music playlist at [browseId] to each of [services] and keeps the copies in step. */
    fun copyFromYouTube(browseId: String, name: String, services: List<SyncService>) = oneAtATime {
        if (services.isEmpty()) return@oneAtATime
        withPage(Page(name, youTubeId = youTubeKey(browseId))) {
            say(R.string.sync_started, glyph = ToastGlyph.SYNC)
            val songs = YtMusicRepository.allSongs(browseId).getOrElse {
                TrackLog.w(TAG, "could not read \"$name\": ${it.message}")
                say(R.string.sync_failed, services.first().label, error = true)
                return@withPage
            }.map { it.toSyncSong() }
            for (service in services) {
                guarded(service) {
                    val target = target(service)
                    val made = copyTo(target, name, songs) ?: return@guarded
                    PlaylistLinks.update {
                        it.withCopy(browseId, name, PlaylistCopy(service, made.playlistId, target.server, made.found))
                    }
                    report(service, made.found.size, songs.size)
                }
            }
        }
    }

    /** Runs [work], a copy, with its sync page open to show how far it has got. */
    private suspend fun withPage(of: Page, work: suspend () -> Unit) {
        _copyingPage.value = of
        page.value = of
        try {
            work()
        } finally {
            _copyingPage.value = null
        }
    }

    /** Copies a Spotify playlist to YouTube Music; what is then done to it there goes back to Spotify. */
    fun copyFromSpotify(spotifyId: String, name: String) = oneAtATime {
        // Liked Songs is copied and not synced, so it has no page to come back to.
        if (spotifyId == SpotifyLibrary.LIKED_ID) {
            copySpotify(spotifyId, name)
        } else {
            withPage(Page(name, spotifyId = spotifyId)) { copySpotify(spotifyId, name) }
        }
    }

    private suspend fun copySpotify(spotifyId: String, name: String) {
        val service = SyncService.YOUTUBE_MUSIC
        say(R.string.sync_started, glyph = ToastGlyph.SYNC)
        guarded(service) {
            val tracks = SpotifyLibrary.tracks(spotifyId)
            // A song tied to a file of this device stays out: a file cannot be in a playlist on the server.
            val songs = tracks.filterNot { SpotifyDeviceLinks.has(it.id) }.map {
                SyncSong(
                    videoId = spotifyUriOfId(it.id),
                    title = it.title,
                    artist = it.artist,
                    album = it.album,
                    durationSec = (if (it.isLocalFile) (it.durationMs + 500) / 1000 else it.durationMs / 1000).takeIf { seconds -> seconds > 0 },
                )
            }
            val made = copyTo(target(service), name, songs) ?: return@guarded
            // Liked Songs is not a playlist that can be written to, so it is copied and not synced.
            if (spotifyId != SpotifyLibrary.LIKED_ID) {
                // A playlist merged into may be synced elsewhere already: its new songs go there too.
                val added = songs.mapNotNull { song ->
                    made.found[song.videoId]?.takeIf { it in made.added }?.let { song.copy(videoId = it) }
                }
                queue(made.playlistId, added = added)
                val matched = made.found.entries.associate { (spotify, videoId) -> videoId to spotify }
                PlaylistLinks.update { it.withCopy(made.playlistId, name, PlaylistCopy(SyncService.SPOTIFY, spotifyId, tracks = matched)) }
                send()
            }
            val cover = tracks.firstOrNull { spotifyUriOfId(it.id) in made.found }?.imageUrl
            madeOnYouTube.tryEmit(OnYouTube(made.playlistId, name, made.found.values.distinct().size, cover))
            report(service, made.found.size, songs.size)
        }
    }

    // ---- The sync page ---------------------------------------------------

    /** The songs of [link] and of its [copy], sorted by whether the sync matched them. Throws when they cannot be read. */
    suspend fun read(link: PlaylistLink, copy: PlaylistCopy): Pair<List<Song>, List<Song>> {
        val youTube = YtMusicRepository.allSongs("VL${link.youTubeId}")
        // Only Spotify's copies are read: Dial never copies a playlist from Plex or Jellyfin.
        if (copy.service != SyncService.SPOTIFY) return youTube.getOrThrow() to emptyList()
        val remote = SpotifyLibrary.tracks(copy.playlistId).filter { it.id.isNotBlank() }.map { it.asSyncRow() }
        return youTube.getOrDefault(emptyList()) to remote
    }

    /**
     * The listener picked [picked] on [to] for [song], which had no match there:
     * puts it in that playlist and ties the two together. [service] names the
     * copy; [to] is the side that lacked the song, the copy or YouTube Music.
     */
    fun pick(youTubeId: String, service: SyncService, to: SyncTarget, song: Song, picked: Song) {
        scope.launch {
            try {
                val toYouTube = to.service == SyncService.YOUTUBE_MUSIC
                val match = if (toYouTube) {
                    val full = runCatching { LocalLinks.withIds(picked) }.getOrDefault(picked)
                    // A video is named as its uploader chose: the other copies look for the song by its own names.
                    val named = if (picked.isVideo) song.toSyncSong().copy(videoId = full.videoId) else full.toSyncSong()
                    named to song.videoId
                } else {
                    song.toSyncSong() to (to.idOf(picked) ?: throw IOException("No id for the picked song"))
                }
                if (link(youTubeId, service, toYouTube, listOf(match)) == 0) {
                    say(R.string.sync_already_linked, glyph = ToastGlyph.INFO)
                    return@launch
                }
                // A Spotify page then plays the picked song for it too.
                if (toYouTube && service == SyncService.SPOTIFY) {
                    LocalLinks.linkSpotify(spotifyTrackId(song.videoId), picked)
                }
                say(R.string.sync_linked, glyph = ToastGlyph.DONE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TrackLog.w(TAG, "link to ${to.service.label} failed: ${e.message}")
                say(R.string.sync_link_failed, error = true)
            }
        }
    }

    /**
     * The listener picked [file], a file of this device, for the Spotify song
     * [song] of the copy [service] of [youTubeId]. A Spotify page plays the
     * file for it from now on. The file cannot be in the YouTube Music
     * playlist, so a YouTube Music song the sync had matched to [song] is
     * taken out of that playlist, and the song is listed as on this device.
     */
    fun pickFile(youTubeId: String, service: SyncService, song: Song, file: Song) {
        scope.launch {
            try {
                // The song as the copy names it: the sync page's row may be the YouTube Music side's.
                val remoteId = untie(youTubeId, service, song.videoId, picked = null)
                if (remoteId == null || !LocalLinks.linkSpotifyFile(spotifyTrackId(remoteId), file)) {
                    say(R.string.sync_link_failed, error = true)
                    return@launch
                }
                removedMissing.tryEmit(Unit)
                say(R.string.sync_file_linked, glyph = ToastGlyph.DONE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TrackLog.w(TAG, "link to a file failed: ${e.message}")
                say(R.string.sync_link_failed, error = true)
            }
        }
    }

    /**
     * Another YouTube Music song for a song the sync matched already: [picked]
     * takes the place of the one tied to [song] in the playlist and in the
     * copy's list of matches, and a Spotify page plays it from now on. The old
     * song leaves the YouTube Music playlist. [song] is the row of the sync
     * page, as either side names it.
     */
    fun rematch(youTubeId: String, service: SyncService, song: Song, picked: Song) {
        scope.launch {
            try {
                val full = runCatching { LocalLinks.withIds(picked) }.getOrDefault(picked)
                val remoteId = untie(youTubeId, service, song.videoId, picked = full)
                if (remoteId == null) {
                    say(R.string.sync_already_linked, glyph = ToastGlyph.INFO)
                    return@launch
                }
                LocalLinks.linkSpotify(spotifyTrackId(remoteId), full)
                removedMissing.tryEmit(Unit)
                say(R.string.sync_linked, glyph = ToastGlyph.DONE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TrackLog.w(TAG, "new match failed: ${e.message}")
                say(R.string.sync_link_failed, error = true)
            }
        }
    }

    /**
     * A Spotify song was given another match from the player's song fix: the
     * copies of that song in synced playlists follow it. [picked] is the new
     * YouTube Music song, or null where the match is now a file of the device.
     */
    fun followPick(trackId: String, picked: Song?) {
        val uri = spotifyUriOfId(trackId)
        scope.launch {
            try {
                val full = picked?.let { runCatching { LocalLinks.withIds(it) }.getOrDefault(it) }
                for (link in PlaylistLinks.links.value) {
                    val copy = link.copies.firstOrNull { it.service == SyncService.SPOTIFY && uri in it.tracks.values } ?: continue
                    untie(link.youTubeId, copy.service, uri, picked = full)
                }
                removedMissing.tryEmit(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TrackLog.w(TAG, "a new match did not reach the synced playlist: ${e.message}")
            }
        }
    }

    /**
     * Takes the match of the row [rowId] out of the link of [youTubeId]: the
     * YouTube Music song tied to it leaves the playlist and the list of
     * matches. With [picked], that song is tied and put in the playlist in
     * its place. Returns the copy's id of the song, or null where nothing
     * could be done ([picked] is tied to another song already).
     */
    private suspend fun untie(youTubeId: String, service: SyncService, rowId: String, picked: Song?): String? {
        var remote: String? = null
        sending.withLock {
            val link = PlaylistLinks.links.value.linkOf(youTubeId)
            val copy = link?.copies?.firstOrNull { it.service == service }
            val pair = copy?.let { pairOf(it.tracks, rowId) }
            // A song with no match yet has nothing to take out; its id is the row's.
            val remoteId = pair?.second ?: rowId
            remote = remoteId
            if (link == null || copy == null) return@withLock
            val tracks = rematched(copy.tracks, remoteId, picked?.videoId)
            if (tracks == null) {
                remote = null
                return@withLock
            }
            val youTube = target(SyncService.YOUTUBE_MUSIC)
            val oldVideo = pair?.first
            if (picked != null) {
                val fresh = idsToAdd(listOf(picked.videoId), youTube.entries(link.youTubeId).map { it.trackId })
                if (fresh.isNotEmpty()) youTube.add(link.youTubeId, fresh)
            }
            // The old song goes unless it is the picked one.
            if (oldVideo != null && oldVideo != picked?.videoId) removeSongs(youTube, link.youTubeId, listOf(oldVideo))
            if (tracks != copy.tracks) {
                PlaylistLinks.update { links ->
                    val now = links.linkOf(youTubeId)?.copies?.firstOrNull { it.service == service } ?: return@update links
                    links.withCopy(link.youTubeId, link.name, now.copy(tracks = rematched(now.tracks, remoteId, picked?.videoId) ?: now.tracks))
                }
            }
        }
        return remote
    }

    /**
     * Looks again for [songs], which have no match on the side [toYouTube] names,
     * with more ways of asking than the first copy used. Only a sure match is
     * linked; the rest stay, to be picked by hand.
     */
    fun searchAgain(youTubeId: String, service: SyncService, toYouTube: Boolean, songs: List<Song>) {
        if (songs.isEmpty()) return
        if (!_searching.compareAndSet(null, Searching(youTubeId, service, toYouTube, 0, songs.size))) return
        val side = if (toYouTube) SyncService.YOUTUBE_MUSIC else service
        scope.launch {
            try {
                val target = target(side)
                val found = ArrayList<Pair<SyncSong, String>>()
                var failed = 0
                for ((index, song) in songs.withIndex()) {
                    _searching.value = Searching(youTubeId, service, toYouTube, index, songs.size)
                    try {
                        val match = findAgain(target, song)
                        if (match != null) {
                            if (toYouTube) {
                                found += match.toSyncSong() to song.videoId
                            } else {
                                target.idOf(match)?.let { found += song.toSyncSong() to it }
                            }
                        }
                        failed = 0
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (++failed >= MAX_FAILED_LOOKUPS) throw e
                    }
                }
                val linked = if (found.isEmpty()) 0 else link(youTubeId, service, toYouTube, found)
                if (linked > 0) {
                    say(R.string.sync_found_again, linked, glyph = ToastGlyph.DONE)
                } else {
                    say(R.string.sync_found_none, glyph = ToastGlyph.INFO)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TrackLog.w(TAG, "search again on ${side.label} failed: ${e.message}")
                say(R.string.sync_failed, side.label, error = true)
            } finally {
                _searching.value = null
            }
        }
    }

    /**
     * Takes [songs], which have no match on the other side, out of the
     * playlist that holds them (see [Removing]). Only songs the sync never
     * matched go: the matched ones are kept, whatever is asked.
     */
    fun removeMissing(removal: Removing) {
        if (removal.songs.isEmpty()) return
        scope.launch {
            val holder = removal.holder
            try {
                // Not while a waiting change is being sent to the same playlist.
                sending.withLock {
                    val link = PlaylistLinks.links.value.linkOf(removal.youTubeId) ?: return@withLock
                    val copy = link.copies.firstOrNull { it.service == removal.service } ?: return@withLock
                    val side = target(holder)
                    if (!side.connected || (holder != SyncService.YOUTUBE_MUSIC && copy.server.isNotEmpty() && copy.server != side.server)) {
                        throw IOException("Not signed in to ${holder.label}")
                    }
                    val playlist = if (removal.toYouTube) copy.playlistId else link.youTubeId
                    // The ids the sync tied together are on the other side of this one.
                    val matched = if (removal.toYouTube) copy.tracks.values else copy.tracks.keys
                    removeSongs(side, playlist, removal.songs.map { it.videoId }, matched)
                    Unit
                }
                say(R.string.sync_removed, holder.label, glyph = ToastGlyph.REMOVED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TrackLog.w(TAG, "remove from ${holder.label} failed: ${e.message}")
                say(R.string.sync_remove_failed, error = true)
            } finally {
                removedMissing.tryEmit(Unit)
            }
        }
    }

    /** Asks whether to take [song], a row of the Spotify page [spotifyId] with no match on YouTube Music, out of that playlist. */
    fun askToRemoveRow(spotifyId: String, song: Song, stillMatching: Boolean) {
        if (spotifyId == SpotifyLibrary.LIKED_ID) return
        // The page swaps each row for its match by place: a row gone now would shift the rest.
        if (stillMatching) return say(R.string.spotify_matching_wait, glyph = ToastGlyph.INFO)
        removingRow.value = RemovingRow(spotifyId, song)
    }

    /** Takes the song of [asked] out of its Spotify playlist, and has the open page drop the row. */
    fun removeRow(asked: RemovingRow) {
        scope.launch {
            try {
                val id = spotifyUriOfId(asked.song.videoId.removePrefix(SPOTIFY_MISSING_PREFIX))
                sending.withLock {
                    val side = target(SyncService.SPOTIFY)
                    if (!side.connected) throw IOException("Not signed in to Spotify")
                    removeSongs(side, asked.spotifyId, listOf(id))
                    Unit
                }
                rowRemoved.tryEmit((SPOTIFY_PAGE_PREFIX + asked.spotifyId) to asked.song.videoId)
                say(R.string.sync_removed, SyncService.SPOTIFY.label, glyph = ToastGlyph.REMOVED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TrackLog.w(TAG, "remove from Spotify failed: ${e.message}")
                say(R.string.sync_remove_failed, error = true)
            }
        }
    }

    /** The song on [target] that is surely [song], or null. */
    private suspend fun findAgain(target: SyncTarget, song: Song): Song? {
        // A song picked by hand before stays the answer.
        if (target.service == SyncService.YOUTUBE_MUSIC && isSpotifyRowId(song.videoId)) {
            LocalLinks.spotifyLink(spotifyTrackId(song.videoId))?.let { return song.copy(videoId = it.videoId) }
        }
        val wanted = TrackMatcher.targetOf(song)
        val plain = listOf(song.title, song.artist).filter { it.isNotBlank() }.joinToString(" ")
        // A Spotify local file is taken only for a surely identical song, as the first copy does.
        val local = target.service == SyncService.YOUTUBE_MUSIC && isSpotifyLocalRow(song.videoId)
        for (query in (listOf(plain) + TrackMatcher.queries(wanted)).distinct()) {
            if (local) {
                sureLocalMatch(song.toSyncSong(), target.search(query))?.let { return it }
                continue
            }
            val best = TrackMatcher.best(target.search(query), wanted) ?: continue
            if (!TrackMatcher.matchedOnVideoDrift(best, wanted)) return best
        }
        return null
    }

    /**
     * Ties each YouTube Music song to its id on [service] in the copy of
     * [youTubeId], and puts it in the playlist that lacked it. How many were
     * tied: a song matched to something else already is left alone.
     */
    private suspend fun link(youTubeId: String, service: SyncService, toYouTube: Boolean, matches: List<Pair<SyncSong, String>>): Int {
        val taken = ArrayList<Pair<SyncSong, String>>()
        // Not while a waiting change is being sent to the same playlist.
        sending.withLock {
            val link = PlaylistLinks.links.value.linkOf(youTubeId) ?: return 0
            val copy = link.copies.firstOrNull { it.service == service } ?: return 0
            var tracks = copy.tracks
            matches.forEach { match ->
                withMatch(tracks, match.first.videoId, match.second)?.let {
                    tracks = it
                    taken += match
                }
            }
            if (taken.isEmpty()) return 0
            val side = target(if (toYouTube) SyncService.YOUTUBE_MUSIC else service)
            if (!side.connected || (!toYouTube && copy.server.isNotEmpty() && copy.server != side.server)) {
                throw IOException("Not signed in to ${side.service.label}")
            }
            val playlist = if (toYouTube) link.youTubeId else copy.playlistId
            val ids = taken.map { if (toYouTube) it.first.videoId else it.second }
            val fresh = idsToAdd(ids, side.entries(playlist).map { it.trackId })
            if (fresh.isNotEmpty()) side.add(playlist, fresh)
            PlaylistLinks.update { links ->
                // Stopped while the songs were being added: it stays stopped.
                val now = links.linkOf(youTubeId)?.copies?.firstOrNull { it.service == service } ?: return@update links
                val added = taken.associate { it.first.videoId to it.second }
                links.withCopy(link.youTubeId, link.name, now.copy(tracks = now.tracks + added))
            }
            // A song new to the YouTube Music playlist goes to its other copies too.
            if (toYouTube) {
                val others = link.copies.filterNot { it.service == service }
                PlaylistLinks.updateQueue { queue ->
                    queue + others.map { PlaylistChange(link.youTubeId, it.service, added = taken.map { match -> match.first }) }
                }
            }
        }
        send()
        return taken.size
    }

    /** What [copyTo] did: the playlist, each source id matched to its id there, and the ids newly put in. */
    private data class Made(val playlistId: String, val found: Map<String, String>, val added: Set<String>)

    /** Null where nothing was made: the listener said no to merging, or none of the songs is there. */
    private suspend fun copyTo(target: SyncTarget, name: String, songs: List<SyncSong>): Made? {
        val existing = target.playlistNamed(name)
        if (existing != null && !ask(target.service, name)) return null
        val found = LinkedHashMap<String, String>()
        var failed = 0
        try {
            songs.forEachIndexed { index, song ->
                _progress.value = Progress(target.service, name, index, songs.size)
                try {
                    target.find(song)?.let { found[song.videoId] = it }
                    failed = 0
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (++failed >= MAX_FAILED_LOOKUPS) throw e
                }
            }
            if (found.isEmpty()) {
                say(R.string.sync_nothing_found, target.service.label, error = true)
                return null
            }
            _progress.value = Progress(target.service, name, songs.size, songs.size)
            val ids = found.values.distinct()
            return if (existing == null) {
                Made(target.create(name, ids), found, ids.toSet())
            } else {
                val fresh = idsToAdd(ids, target.entries(existing).map { it.trackId })
                if (fresh.isNotEmpty()) target.add(existing, fresh)
                Made(existing, found, fresh.toSet())
            }
        } finally {
            _progress.value = null
        }
    }

    private suspend fun ask(service: SyncService, name: String): Boolean {
        val answer = CompletableDeferred<Boolean>()
        _question.value = MergeQuestion(service, name, answer)
        return try {
            answer.await()
        } finally {
            _question.value = null
        }
    }

    private fun report(service: SyncService, copied: Int, total: Int) {
        val missing = total - copied
        if (missing > 0) {
            say(R.string.sync_done_missing, service.label, copied, missing, glyph = ToastGlyph.WARNING)
        } else {
            say(R.string.sync_done, service.label, copied, glyph = ToastGlyph.DONE)
        }
    }

    private fun oneAtATime(work: suspend () -> Unit) {
        scope.launch {
            if (!copying.tryLock()) return@launch say(R.string.sync_busy, glyph = ToastGlyph.SYNC)
            try {
                work()
            } finally {
                copying.unlock()
            }
        }
    }

    private suspend fun guarded(service: SyncService, work: suspend () -> Unit) {
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TrackLog.w(TAG, "copy to ${service.label} failed: ${e.message}")
            say(R.string.sync_failed, service.label, error = true)
        }
    }

    // ---- Deleting ---------------------------------------------------------

    /** Opens the window that confirms deleting [playlist] and offers those synced with it. */
    fun askToDelete(playlist: ServicePlaylist) {
        deleting.value = PlaylistDeletion(playlist, PlaylistLinks.links.value.syncedWith(playlist))
    }

    /** Deletes [chosen] from their services; the first is the one that was asked for. */
    fun delete(chosen: List<ServicePlaylist>) {
        scope.launch {
            // No waiting change is sent to a playlist while it is being deleted.
            sending.withLock {
                val result = deleteInTurn(chosen, ::deleteOne)
                PlaylistLinks.update { it.withoutDeleted(result.gone) }
                result.gone.forEach { deleted.emit(it) }
                result.failed.forEach { say(R.string.delete_failed_on, it.service.label, error = true) }
                if (result.failed.isEmpty()) say(R.string.delete_done, glyph = ToastGlyph.REMOVED)
            }
        }
    }

    private suspend fun deleteOne(playlist: ServicePlaylist): Boolean = try {
        val target = target(playlist.service)
        // Signed out, or on another server than the copy is on.
        if (!target.connected || (playlist.server.isNotEmpty() && playlist.server != target.server)) {
            false
        } else {
            target.delete(playlist.id)
            true
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        TrackLog.w(TAG, "delete on ${playlist.service.label} failed: ${e.message}")
        false
    }

    /** Asks Spotify for the account's name, once for each sign-in. */
    fun readSpotifyName() {
        val signIn = AppSettings.spotifySpdcToken.value
        if (signIn.isBlank() || _spotifyName.value?.first == signIn) return
        scope.launch {
            runCatching { SpotifyTarget().accountName() }.getOrNull()?.let { _spotifyName.value = signIn to it }
        }
    }

    // ---- Keeping copies in step ------------------------------------------

    /** Stops syncing the playlist with [service]. The copy stays as it is. */
    fun stop(browseId: String, service: SyncService) {
        val key = youTubeKey(browseId)
        PlaylistLinks.update { it.withoutCopy(key, service) }
        PlaylistLinks.updateQueue { queue -> queue.filterNot { it.youTubeId == key && it.service == service } }
        say(R.string.sync_stopped, glyph = ToastGlyph.STOPPED)
    }

    /** The playlist was deleted in Dial: its copies are left alone. */
    fun forget(browseId: String) {
        val key = youTubeKey(browseId)
        PlaylistLinks.update { links -> links.filterNot { it.youTubeId == key } }
        PlaylistLinks.updateQueue { queue -> queue.filterNot { it.youTubeId == key } }
    }

    /**
     * The playlist at [browseId] was changed in Dial: songs [added], videos
     * [removed] from it, or its [order] (every video id) set. Sent to each copy,
     * now or when it can be.
     */
    fun changed(
        browseId: String,
        added: List<Song> = emptyList(),
        removed: List<String> = emptyList(),
        order: List<String> = emptyList(),
    ) {
        queue(browseId, added.map { it.toSyncSong() }, removed, order)
        send()
    }

    private fun queue(
        browseId: String,
        added: List<SyncSong> = emptyList(),
        removed: List<String> = emptyList(),
        order: List<String> = emptyList(),
    ) {
        if (added.isEmpty() && removed.isEmpty() && order.isEmpty()) return
        val link = PlaylistLinks.links.value.linkOf(browseId) ?: return
        PlaylistLinks.updateQueue { queue ->
            queue + link.copies.map { PlaylistChange(link.youTubeId, it.service, added, removed, order) }
        }
    }

    /** Sends the changes waiting, oldest first. One that fails holds back the later ones for the same copy. */
    fun send() {
        scope.launch { sending.withLock { sendWaiting() } }
    }

    private suspend fun sendWaiting() {
        val held = HashSet<Pair<String, SyncService>>()
        for (change in PlaylistLinks.queue()) {
            val which = change.youTubeId to change.service
            if (which in held) continue
            val copy = PlaylistLinks.links.value.linkOf(change.youTubeId)?.copies?.firstOrNull { it.service == change.service }
            if (copy == null) {
                PlaylistLinks.updateQueue { it - change }
                continue
            }
            val target = target(change.service)
            // Signed out, or on another server: it waits.
            if (!target.connected || (copy.server.isNotEmpty() && copy.server != target.server)) {
                held += which
                continue
            }
            try {
                val after = applyChange(target, copy, change)
                PlaylistLinks.update { links ->
                    val link = links.linkOf(change.youTubeId) ?: return@update links
                    links.withCopy(link.youTubeId, link.name, after)
                }
                PlaylistLinks.updateQueue { it - change }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TrackLog.w(TAG, "update of the ${change.service.label} copy failed: ${e.message}")
                held += which
                val giveUp = change.tries + 1 >= MAX_TRIES
                PlaylistLinks.updateQueue { queue ->
                    queue.mapNotNull {
                        when {
                            it != change -> it
                            giveUp -> null
                            else -> it.copy(tries = it.tries + 1)
                        }
                    }
                }
                if (giveUp) {
                    say(R.string.sync_update_dropped, change.service.label, error = true)
                } else if (change.tries == 0) {
                    say(R.string.sync_update_failed, change.service.label, error = true)
                }
            }
        }
    }
}

fun Song.toSyncSong() = SyncSong(
    videoId = videoId,
    title = title,
    artist = artist,
    album = albumName,
    durationSec = TrackMatcher.secondsOf(durationText),
)
