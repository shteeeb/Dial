package com.music.bitchord.data.innertube

import com.metrolist.innertubex.extraction.PlayerConfig
import com.metrolist.innertubex.extraction.YtConfigParser
import com.music.bitchord.data.TrackLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Supplies the signature timestamp when InnerTubeX finds none.
 *
 * YouTube's watch page usually names the value `STS`, and InnerTubeX 0.13.2
 * looks only for `signatureTimestamp`. Without it the TVHTML5 and WEB_REMIX
 * clients answer with no streams, so a music video has no picture. The player
 * script carries the same number. All the scripts of one player ID (watch page,
 * embed page) have the same number, so it is kept by that ID.
 *
 * @param fetchScript the body of the player script at a URL, or null.
 * @param store where the number is kept between runs; null before there is one.
 */
internal class TimestampedConfigParser(
    private val delegate: YtConfigParser,
    private val fetchScript: suspend (url: String) -> String?,
    private val store: () -> InnerTubeXResolver.ConfigStore?,
) : YtConfigParser {

    private val lock = Mutex()

    /** The last player asked about, and its number; null if the script had none. */
    private var known: Pair<String, Int?>? = null

    override suspend fun fetchConfig(videoId: String, useLoginCookies: Boolean): PlayerConfig =
        complete(delegate.fetchConfig(videoId, useLoginCookies))

    override suspend fun fetchEmbeddedConfig(videoId: String, useLoginCookies: Boolean): PlayerConfig =
        complete(delegate.fetchEmbeddedConfig(videoId, useLoginCookies))

    private suspend fun complete(config: PlayerConfig): PlayerConfig {
        if (config.signatureTimestamp != null) return config
        val timestamp = timestampFor(config.playerUrl) ?: return config
        return config.copy(signatureTimestamp = timestamp)
    }

    private suspend fun timestampFor(playerUrl: String): Int? = lock.withLock {
        // Only the path is used, so the fetch can only ever go to YouTube.
        val at = playerUrl.indexOf(PLAYER_PATH)
        if (at < 0) return@withLock null
        val path = playerUrl.substring(at)
        val id = path.removePrefix(PLAYER_PATH).substringBefore('/')
        known?.let { (player, timestamp) -> if (player == id) return@withLock timestamp }
        store()?.let { kept ->
            if (kept.getString(KEY_PLAYER) == id) {
                kept.getLong(KEY_TIMESTAMP)?.toInt()?.let {
                    known = id to it
                    return@withLock it
                }
            }
        }
        val script = try {
            fetchScript("https://www.youtube.com$path")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TrackLog.w(TAG, "player script fetch failed: ${e.message}")
            null
        } ?: return@withLock null // not remembered: the next ask tries again
        val timestamp = TIMESTAMP.find(script)?.groupValues?.get(1)?.toInt()
        known = id to timestamp
        if (timestamp == null) {
            TrackLog.w(TAG, "no signature timestamp in the player script")
        } else {
            TrackLog.d(TAG, "signature timestamp $timestamp read from the player script")
            store()?.run {
                putString(KEY_PLAYER, id)
                putLong(KEY_TIMESTAMP, timestamp.toLong())
            }
        }
        timestamp
    }

    private companion object {
        const val TAG = "BitChord"
        const val PLAYER_PATH = "/s/player/"
        const val KEY_PLAYER = "sts_player"
        const val KEY_TIMESTAMP = "sts_value"
        val TIMESTAMP = Regex("""(?:signatureTimestamp|\bsts)\s*:\s*([0-9]{5})""")
    }
}
