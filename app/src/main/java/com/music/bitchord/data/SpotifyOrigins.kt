package com.music.bitchord.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Which Spotify track each song that a Spotify page played stands for: the
 * song the page found for the track, by its id. The player's song fix uses
 * this to change the match of the Spotify track, not only of the song.
 *
 * Kept on the device: a song restored into the player after a restart is
 * still known as its Spotify track.
 */
object SpotifyOrigins {
    private const val LIMIT = 4_000

    private val byVideo = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean = size > LIMIT
    }

    private const val PREF_NAME = "spotify_origins"
    private const val KEY = "origins"

    /** The notes are written together: a page makes hundreds of them at once. */
    private const val WRITE_DELAY_MS = 2_000L

    private var prefs: SharedPreferences? = null
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writePending = AtomicBoolean(false)

    fun init(context: Context) {
        val p = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs = p
        restore(p.getString(KEY, null))
    }

    /** The notes as they are kept, oldest use first. */
    @Synchronized
    internal fun encode(): String = Json.encodeToString<Map<String, String>>(LinkedHashMap(byVideo))

    /** Takes back the notes kept in [raw]; a note made since it was written stays. */
    @Synchronized
    internal fun restore(raw: String?) {
        if (raw.isNullOrBlank()) return
        val kept = runCatching { Json.decodeFromString<LinkedHashMap<String, String>>(raw) }.getOrNull() ?: return
        kept.forEach { (videoId, trackId) -> if (videoId !in byVideo) byVideo[videoId] = trackId }
    }

    private fun persist() {
        val p = prefs ?: return
        if (!writePending.compareAndSet(false, true)) return
        writeScope.launch {
            delay(WRITE_DELAY_MS)
            writePending.set(false)
            p.edit().putString(KEY, encode()).apply()
        }
    }

    /** Notes that the song [videoId] stands for the Spotify track [trackId]. The latest page to find it wins. */
    @Synchronized
    fun note(videoId: String, trackId: String) {
        if (videoId.isNotBlank() && trackId.isNotBlank() && byVideo.put(videoId, trackId) != trackId) persist()
    }

    /** The song that was last found for each of the Spotify tracks [trackIds], where one is noted. */
    @Synchronized
    fun videosOf(trackIds: Set<String>): Map<String, String> = buildMap {
        // Oldest use first, so the latest one stands.
        byVideo.entries.forEach { (videoId, trackId) -> if (trackId in trackIds) put(trackId, videoId) }
    }

    /** The Spotify track the song [videoId] stands for, or null. */
    @Synchronized
    fun trackOf(videoId: String): String? = byVideo[videoId]
}
