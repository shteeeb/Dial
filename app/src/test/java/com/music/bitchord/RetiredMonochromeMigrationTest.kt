package com.music.bitchord

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.music.bitchord.data.RetiredMonochrome
import com.music.bitchord.data.spotify.SpotifyLikesIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The move of the "Sync Likes from Spotify" switch out of the old Monochrome
 * state file, over launches: what a failed save must not lose, and what a
 * later launch must not overwrite.
 */
class RetiredMonochromeMigrationTest {

    private val disk = FakeDisk()

    private val old = mapOf(
        "spotify_likes_in" to false,
        "spotify_seen_ids" to setOf("a", "b"),
        "spotify_baseline_done" to true,
        "signed_in" to false,
        "email" to "someone@example.com",
    )

    /** One launch: a new process reads the files as they are on disk. */
    private fun launch(): FakeContext = FakeContext(disk).also { RetiredMonochrome.cleanUp(it) }

    private fun FakeContext.spotify() = getSharedPreferences(SpotifyLikesIn.PREFS, Context.MODE_PRIVATE)

    private fun savedSpotify(): Map<String, Any?> = disk.files[SpotifyLikesIn.PREFS].orEmpty()

    @Test
    fun aFailedSaveKeepsTheOldData() {
        disk.files[STATE] = old
        disk.failing += SpotifyLikesIn.PREFS

        val first = launch()

        assertEquals(old, disk.files[STATE])
        assertTrue(savedSpotify().isEmpty())
        // This run still starts with the switch as it was left.
        assertFalse(first.spotify().getBoolean(SpotifyLikesIn.KEY_ENABLED, true))
    }

    @Test
    fun theNextLaunchSavesItAndThenRemovesTheOldFile() {
        disk.files[STATE] = old
        disk.failing += SpotifyLikesIn.PREFS
        launch()
        launch()
        assertEquals(old, disk.files[STATE])

        disk.failing.clear()
        val later = launch()

        assertNull(disk.files[STATE])
        assertEquals(false, savedSpotify()[SpotifyLikesIn.KEY_ENABLED])
        assertEquals(setOf("a", "b"), savedSpotify()[SpotifyLikesIn.KEY_SEEN])
        assertEquals(true, savedSpotify()[SpotifyLikesIn.KEY_BASELINE])
        assertFalse(later.spotify().getBoolean(SpotifyLikesIn.KEY_ENABLED, true))
    }

    @Test
    fun aSuccessfulMoveRemovesTheOldFileAndTheSignInFiles() {
        disk.files[STATE] = old
        disk.files["bitchord_monochrome"] = mapOf("token" to "x")
        disk.files["bitchord_monochrome_plain"] = mapOf("token" to "x")

        launch()

        assertEquals(setOf(SpotifyLikesIn.PREFS), disk.files.keys)
        assertEquals(
            mapOf(
                SpotifyLikesIn.KEY_ENABLED to false,
                SpotifyLikesIn.KEY_SEEN to setOf("a", "b"),
                SpotifyLikesIn.KEY_BASELINE to true,
            ),
            savedSpotify(),
        )
    }

    @Test
    fun theSignInFilesGoEvenWhereTheSaveFails() {
        disk.files[STATE] = old
        disk.files["bitchord_monochrome"] = mapOf("token" to "x")
        disk.failing += SpotifyLikesIn.PREFS

        launch()

        assertNull(disk.files["bitchord_monochrome"])
    }

    @Test
    fun laterLaunchesChangeNothing() {
        disk.files[STATE] = old
        launch()
        val saved = savedSpotify()

        launch()
        launch()

        assertEquals(saved, savedSpotify())
        assertNull(disk.files[STATE])
    }

    @Test
    fun aSaveWhoseCleanUpWasCutShortRunsAgain() {
        disk.files[STATE] = old
        disk.undeletable += STATE
        launch()
        assertEquals(old, disk.files[STATE])
        val saved = savedSpotify()

        disk.undeletable.clear()
        launch()

        assertEquals(saved, savedSpotify())
        assertNull(disk.files[STATE])
    }

    @Test
    fun anEmptySourceWritesNothing() {
        launch()
        assertTrue(disk.files.isEmpty())

        disk.files[STATE] = mapOf("signed_in" to false, "email" to "someone@example.com")
        launch()
        assertTrue(disk.files.isEmpty())
    }

    @Test
    fun aChoiceMadeSinceWins() {
        listOf(true to false, false to true).forEach { (before, since) ->
            disk.files[STATE] = old + ("spotify_likes_in" to before)
            disk.files[SpotifyLikesIn.PREFS] = mapOf(SpotifyLikesIn.KEY_ENABLED to since)

            val launched = launch()

            assertEquals(since, savedSpotify()[SpotifyLikesIn.KEY_ENABLED])
            assertEquals(since, launched.spotify().getBoolean(SpotifyLikesIn.KEY_ENABLED, true))
            assertNull(disk.files[STATE])
        }
    }

    @Test
    fun switchedOffAndOnSinceAFailedMoveNoOldBaselineComesBack() {
        // What the switch leaves: the choice, and no baseline, so the next look takes a new one.
        disk.files[STATE] = old + ("spotify_likes_in" to true)
        disk.files[SpotifyLikesIn.PREFS] = mapOf(SpotifyLikesIn.KEY_ENABLED to true)

        launch()

        assertFalse(SpotifyLikesIn.KEY_BASELINE in savedSpotify())
        assertEquals(setOf("a", "b"), savedSpotify()[SpotifyLikesIn.KEY_SEEN])
    }

    @Test
    fun whatWasSeenSinceIsKeptWithWhatWasSeenBefore() {
        disk.files[STATE] = old + ("spotify_seen_ids" to setOf("a", "b", "", 7))
        disk.files[SpotifyLikesIn.PREFS] = mapOf(
            SpotifyLikesIn.KEY_SEEN to setOf("b", "c"),
            SpotifyLikesIn.KEY_BASELINE to false,
        )

        launch()

        assertEquals(setOf("a", "b", "c"), savedSpotify()[SpotifyLikesIn.KEY_SEEN])
        // Said no since: that stays.
        assertEquals(false, savedSpotify()[SpotifyLikesIn.KEY_BASELINE])
    }

    @Test
    fun aFullSeenListKeepsTheNewerOnes() {
        val newer = (1..1_999).map { "new$it" }.toSet()
        disk.files[STATE] = old + ("spotify_seen_ids" to (1..50).map { "old$it" }.toSet())
        disk.files[SpotifyLikesIn.PREFS] = mapOf(SpotifyLikesIn.KEY_SEEN to newer)

        launch()

        @Suppress("UNCHECKED_CAST")
        val seen = savedSpotify()[SpotifyLikesIn.KEY_SEEN] as Set<String>
        assertEquals(2_000, seen.size)
        assertTrue(seen.containsAll(newer))
    }

    private companion object {
        const val STATE = "bitchord_monochrome_state"
    }

    /** The preference files of one install, and which of them cannot be written or removed. */
    private class FakeDisk {
        val files = mutableMapOf<String, Map<String, Any?>>()
        val failing = mutableSetOf<String>()
        val undeletable = mutableSetOf<String>()
    }

    private class FakeContext(private val disk: FakeDisk) : ContextWrapper(null) {
        private val open = mutableMapOf<String, FakePrefs>()

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            open.getOrPut(name) { FakePrefs(disk, name) }

        override fun deleteSharedPreferences(name: String): Boolean {
            if (name in disk.undeletable) return false
            open.remove(name)
            disk.files.remove(name)
            return true
        }
    }

    /** As Android's: an edit shows in memory at once, and reaches the disk only where the write works. */
    private class FakePrefs(private val disk: FakeDisk, private val name: String) : SharedPreferences {
        private val memory = disk.files[name].orEmpty().toMutableMap()

        override fun getAll(): Map<String, *> = HashMap(memory)
        override fun getString(key: String, def: String?) = memory[key] as? String ?: def
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, def: Set<String>?) = memory[key] as? Set<String> ?: def
        override fun getInt(key: String, def: Int) = memory[key] as? Int ?: def
        override fun getLong(key: String, def: Long) = memory[key] as? Long ?: def
        override fun getFloat(key: String, def: Float) = memory[key] as? Float ?: def
        override fun getBoolean(key: String, def: Boolean) = memory[key] as? Boolean ?: def
        override fun contains(key: String) = key in memory
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val changes = mutableMapOf<String, Any?>()
            private var clear = false

            private fun change(key: String, value: Any?) = apply { changes[key] = value }
            override fun putString(key: String, value: String?) = change(key, value)
            override fun putStringSet(key: String, value: Set<String>?) = change(key, value?.toSet())
            override fun putInt(key: String, value: Int) = change(key, value)
            override fun putLong(key: String, value: Long) = change(key, value)
            override fun putFloat(key: String, value: Float) = change(key, value)
            override fun putBoolean(key: String, value: Boolean) = change(key, value)
            override fun remove(key: String) = change(key, null)
            override fun clear() = apply { clear = true }

            override fun commit(): Boolean {
                if (clear) memory.clear()
                changes.forEach { (key, value) -> if (value == null) memory.remove(key) else memory[key] = value }
                if (name in disk.failing) return false
                disk.files[name] = memory.toMap()
                return true
            }

            override fun apply() {
                commit()
            }
        }
    }
}
