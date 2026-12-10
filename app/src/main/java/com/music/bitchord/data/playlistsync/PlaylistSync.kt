package com.music.bitchord.data.playlistsync

import android.content.Context
import com.music.bitchord.ui.components.ToastGlyph
import com.music.bitchord.R
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.sources.TrackMatcher
import com.music.bitchord.data.spotify.SpotifyLibrary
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val copying = Mutex()
    private val sending = Mutex()
    private var app: Context? = null
    private var youTubeSignedIn: () -> Boolean = { false }

    val choosing = MutableStateFlow<Choosing?>(null)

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
        say(R.string.sync_started, glyph = ToastGlyph.SYNC)
        val songs = YtMusicRepository.allSongs(browseId).getOrElse {
            TrackLog.w(TAG, "could not read \"$name\": ${it.message}")
            say(R.string.sync_failed, services.first().label, error = true)
            return@oneAtATime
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

    /** Copies a Spotify playlist to YouTube Music; what is then done to it there goes back to Spotify. */
    fun copyFromSpotify(spotifyId: String, name: String) = oneAtATime {
        val service = SyncService.YOUTUBE_MUSIC
        say(R.string.sync_started, glyph = ToastGlyph.SYNC)
        guarded(service) {
            val tracks = SpotifyLibrary.tracks(spotifyId)
            val songs = tracks.map {
                SyncSong(
                    videoId = "spotify:track:${it.id}",
                    title = it.title,
                    artist = it.artist,
                    album = it.album,
                    durationSec = (it.durationMs / 1000).takeIf { seconds -> seconds > 0 },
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
            val cover = tracks.firstOrNull { "spotify:track:${it.id}" in made.found }?.imageUrl
            madeOnYouTube.tryEmit(OnYouTube(made.playlistId, name, made.found.values.distinct().size, cover))
            report(service, made.found.size, songs.size)
        }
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
