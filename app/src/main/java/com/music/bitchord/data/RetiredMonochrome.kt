package com.music.bitchord.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import com.music.bitchord.data.spotify.SpotifyLikesIn

/**
 * Cleans up after the Monochrome account, which Dial no longer has.
 *
 * A build that had it kept a session token in its own encrypted file, a plain
 * state file, and after a social sign-in a session cookie in the WebView jar.
 * All of them are deleted here, so no token stays where nothing can reach it.
 * The state file also held the "Sync Likes from Spotify" switch and what it had
 * seen; those are moved to [SpotifyLikesIn] first. The state file goes only
 * once they are on disk there; until then each launch tries the move again, and
 * what was chosen since in the new place wins over the old.
 *
 * The account backups under files/monochrome_backups are the listener's own
 * data and are left as they are.
 */
internal object RetiredMonochrome {

    private const val STATE = "bitchord_monochrome_state"
    private val TOKEN_FILES = listOf("bitchord_monochrome", "bitchord_monochrome_plain")
    private val SESSION_COOKIES = listOf("__Secure-better-auth.session_token", "better-auth.session_token")
    private const val AUTH_URL = "https://auth.monochrome.st"

    /** Call before [SpotifyLikesIn.init]. Does nothing once the old files are gone. */
    fun cleanUp(context: Context) {
        TOKEN_FILES.forEach { context.deleteSharedPreferences(it) }
        val old = context.getSharedPreferences(STATE, Context.MODE_PRIVATE).all
        // Also removes the empty file that reading it above can leave.
        if (saved(context, carriedOver(old))) context.deleteSharedPreferences(STATE)
        if (old["signed_in"] == true) expireCookies()
    }

    /** Whether nothing of [carried] is still only in the old file. */
    private fun saved(context: Context, carried: Map<String, Any>): Boolean {
        if (carried.isEmpty()) return true
        val destination = context.getSharedPreferences(SpotifyLikesIn.PREFS, Context.MODE_PRIVATE)
        val edit = destination.edit()
        for ((key, value) in merged(carried, destination.all)) {
            when (value) {
                is Boolean -> edit.putBoolean(key, value)
                is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        // A commit even where there is nothing new to put: its answer is for the
        // file on disk. The values in memory show even after a failed write.
        return edit.commit()
    }

    /** What of the old state file goes on, under the names [SpotifyLikesIn] reads. */
    internal fun carriedOver(old: Map<String, Any?>): Map<String, Any> = buildMap {
        (old["spotify_likes_in"] as? Boolean)?.let { put(SpotifyLikesIn.KEY_ENABLED, it) }
        (old["spotify_seen_ids"] as? Set<*>)?.let { ids ->
            put(SpotifyLikesIn.KEY_SEEN, ids.filterIsInstance<String>().filter { it.isNotBlank() }.toSet())
        }
        (old["spotify_baseline_done"] as? Boolean)?.let { put(SpotifyLikesIn.KEY_BASELINE, it) }
    }

    /**
     * What to write of [carried] where the new file holds [there]. Whatever is
     * there already was set since, and stays, false included. The switch takes
     * the baseline away when it is turned (see [SpotifyLikesIn.setEnabled]), so
     * beside a switch already there no old baseline is put back. What was seen
     * is kept from both, so nothing is copied twice.
     */
    private fun merged(carried: Map<String, Any>, there: Map<String, Any?>): Map<String, Any> = buildMap {
        if (SpotifyLikesIn.KEY_ENABLED !in there) {
            carried[SpotifyLikesIn.KEY_ENABLED]?.let { put(SpotifyLikesIn.KEY_ENABLED, it) }
            if (SpotifyLikesIn.KEY_BASELINE !in there) {
                carried[SpotifyLikesIn.KEY_BASELINE]?.let { put(SpotifyLikesIn.KEY_BASELINE, it) }
            }
        }
        (carried[SpotifyLikesIn.KEY_SEEN] as? Set<*>)?.let { before ->
            val since = (there[SpotifyLikesIn.KEY_SEEN] as? Set<*>).orEmpty()
            // Those there first: where the list is full, the newer ones are kept.
            val all = (since + before).filterIsInstance<String>().distinct()
            put(SpotifyLikesIn.KEY_SEEN, all.take(SpotifyLikesIn.MAX_SEEN).toSet())
        }
    }

    /** The cookie jar loads the WebView, so only for someone who had signed in, and not during launch. */
    private fun expireCookies() {
        Handler(Looper.getMainLooper()).post {
            runCatching {
                val cookies = CookieManager.getInstance()
                SESSION_COOKIES.forEach { cookies.setCookie(AUTH_URL, "$it=; Max-Age=0; Path=/; Secure") }
                cookies.flush()
            }
        }
    }
}
