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
 * seen; those are moved to [SpotifyLikesIn] first.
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
        if (old.isNotEmpty()) {
            val moved = carriedOver(old)
            if (moved.isNotEmpty()) {
                context.getSharedPreferences(SpotifyLikesIn.PREFS, Context.MODE_PRIVATE).edit().apply {
                    for ((key, value) in moved) {
                        when (value) {
                            is Boolean -> putBoolean(key, value)
                            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                        }
                    }
                }.commit()
            }
        }
        // Also removes the empty file that reading it above can leave.
        context.deleteSharedPreferences(STATE)
        if (old["signed_in"] == true) expireCookies()
    }

    /** What of the old state file goes on, under the names [SpotifyLikesIn] reads. */
    internal fun carriedOver(old: Map<String, Any?>): Map<String, Any> = buildMap {
        (old["spotify_likes_in"] as? Boolean)?.let { put(SpotifyLikesIn.KEY_ENABLED, it) }
        (old["spotify_seen_ids"] as? Set<*>)?.let { put(SpotifyLikesIn.KEY_SEEN, it) }
        (old["spotify_baseline_done"] as? Boolean)?.let { put(SpotifyLikesIn.KEY_BASELINE, it) }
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
