package com.music.bitchord.data.spotify

import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.music.bitchord.data.DebugLog as Log
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.SpotifyMatchStore
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.innertube.Innertube
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.sources.TrackMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * "Sync Likes from Spotify": a song liked on Spotify is liked on YouTube
 * Music. Looked for at app start, on resume and every [POLL_MS] in the
 * foreground.
 *
 * The first look records what is liked already and copies nothing. A like
 * made here goes through [YtMusicRepository.rate], not the app's own like
 * path, so it is not sent back to Spotify. A like Dial itself sent to Spotify
 * is remembered for a while ([onDialLike]), so it does not come back as a new
 * one.
 */
internal object SpotifyLikesIn {

    private const val TAG = "SpotifyLikesIn"
    private const val POLL_MS = 15 * 60 * 1000L
    private const val SEARCH_GAP_MS = 250L
    /** More new likes than this in one look is not taken as the listener's doing. */
    private const val MAX_NEW_PER_POLL = 25
    const val MAX_SEEN = 2_000
    private const val ECHO_MS = 6 * 60 * 60 * 1000L

    const val PREFS = "bitchord_spotify_likes_in"
    const val KEY_ENABLED = "enabled"
    const val KEY_SEEN = "seen_ids"
    const val KEY_BASELINE = "baseline_done"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val polling = Mutex()
    private var pollLoop: Job? = null
    private var prefs: SharedPreferences? = null

    /** "title|artist" of songs Dial sent to Spotify, and when. */
    private val echoes = ConcurrentHashMap<String, Long>()

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val stored = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = stored
        _enabled.value = stored.getBoolean(KEY_ENABLED, true)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                pollLoop?.cancel()
                pollLoop = scope.launch {
                    // A moment for the session and settings to settle after a cold start.
                    delay(5_000)
                    while (isActive) {
                        poll()
                        delay(POLL_MS)
                    }
                }
            }

            override fun onStop(owner: LifecycleOwner) {
                pollLoop?.cancel()
                pollLoop = null
            }
        })
    }

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        // Turned on again later, it starts from what is liked then.
        prefs?.edit()?.putBoolean(KEY_ENABLED, on)?.remove(KEY_BASELINE)?.apply()
    }

    /** A like or unlike made in Dial, which Spotify may soon show as its own. */
    fun onDialLike(title: String?, artist: String?) {
        if (!title.isNullOrBlank() && !artist.isNullOrBlank()) remember(title, artist)
    }

    private suspend fun poll() {
        val stored = prefs ?: return
        if (!_enabled.value || AppSettings.spotifySpdcToken.value.isBlank() || Innertube.cookie == null) return
        if (!polling.tryLock()) return
        try {
            carryOver(stored)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "Spotify like poll failed: ${e.message}")
        } finally {
            polling.unlock()
        }
    }

    private suspend fun carryOver(stored: SharedPreferences) {
        val recent = SpotifyLibrary.recentLiked()
        if (recent.isEmpty()) return
        val ids = recent.map { it.id }
        if (!stored.getBoolean(KEY_BASELINE, false)) {
            stored.edit().putStringSet(KEY_SEEN, HashSet(ids)).putBoolean(KEY_BASELINE, true).apply()
            Log.d(TAG, "baseline of ${ids.size} Spotify likes recorded")
            return
        }
        val seen = stored.getStringSet(KEY_SEEN, emptySet()).orEmpty().toSet()
        val added = recent.filter { it.id !in seen }
        // The seen set keeps what scrolled off the newest page too, up to a limit.
        val kept = (ids + seen.filter { it !in ids }).take(MAX_SEEN)
        stored.edit().putStringSet(KEY_SEEN, HashSet(kept)).putBoolean(KEY_BASELINE, true).apply()
        if (added.isEmpty()) return
        if (added.size > MAX_NEW_PER_POLL) {
            Log.w(TAG, "${added.size} new Spotify likes at once; recorded, not copied")
            return
        }
        for (track in added) {
            if (seenRecently(track.title, track.artist)) continue
            try {
                val match = findOnYouTube(
                    TrackMatcher.Target(
                        title = track.title,
                        artist = track.artist,
                        durationSec = track.durationMs.takeIf { it > 0 }?.div(1000),
                        album = track.album,
                    ),
                )
                if (match != null) SpotifyMatchStore.app?.note(track.id, match)
                val videoId = match?.videoId
                if (videoId == null) {
                    Log.d(TAG, "no YouTube Music match for Spotify like '${track.title}'")
                } else if (LikeState.overrides.value[videoId] != LikeStatus.LIKE) {
                    YtMusicRepository.rate(videoId, LikeStatus.LIKE).getOrThrow()
                    LikeState.set(videoId, LikeStatus.LIKE)
                }
                remember(track.title, track.artist)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "Spotify like '${track.title}' not carried over: ${e.message}")
            }
        }
    }

    /** The YouTube Music song that is [target], or null. Only a real match counts: a like is not guessed. */
    private suspend fun findOnYouTube(target: TrackMatcher.Target): Song? {
        for (query in TrackMatcher.queries(target).take(2)) {
            delay(SEARCH_GAP_MS)
            val candidates = YtMusicRepository.search(query, SearchFilter.SONGS).getOrNull()
                ?.filterIsInstance<SearchResult.Track>()?.map { it.song }.orEmpty()
            TrackMatcher.best(candidates, target)?.let { return it }
        }
        return null
    }

    /** "title|lead artist", with brackets, dash suffixes and punctuation taken off. */
    internal fun echoKey(title: String, artist: String): String {
        val core = title.replace(BRACKETED, " ").replace(DASH_SUFFIX, "")
        val lead = artist.split(ARTIST_SPLIT).firstOrNull().orEmpty()
        return "${simple(core)}|${simple(lead)}"
    }

    private fun simple(text: String) =
        text.lowercase(Locale.ROOT).replace(NOT_WORD, " ").trim().replace(SPACES, " ")

    private val BRACKETED = Regex("""\s*[(\[][^)\]]*[)\]]""")
    private val DASH_SUFFIX = Regex("""\s+[-–—]\s+.*$""")
    private val ARTIST_SPLIT = Regex("""\s*(,|&|\bfeat\.?|\bft\.?|\bx\b|\band\b)\s*""", RegexOption.IGNORE_CASE)
    private val NOT_WORD = Regex("""[^\p{L}\p{N}]+""")
    private val SPACES = Regex("""\s+""")

    private fun remember(title: String, artist: String) {
        val cutoff = System.currentTimeMillis() - ECHO_MS
        echoes.entries.removeIf { it.value < cutoff }
        echoes[echoKey(title, artist)] = System.currentTimeMillis()
    }

    private fun seenRecently(title: String, artist: String): Boolean =
        (echoes[echoKey(title, artist)] ?: 0L) > System.currentTimeMillis() - ECHO_MS
}
