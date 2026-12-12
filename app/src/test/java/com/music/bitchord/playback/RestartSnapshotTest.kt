package com.music.bitchord.playback

import android.content.SharedPreferences
import com.music.bitchord.data.model.Song
import java.util.ArrayDeque
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The restart snapshot after the radio start moved its writes off the main
 * thread: the order of saves and clears, the futures the session commands
 * answer with, failed writes, and the window that is kept.
 */
class RestartSnapshotTest {

    /** Runs the queued writes only when the test says so, as a busy writer thread would. */
    private class SteppedExecutor : Executor {
        val queue = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { queue.add(command) }
        fun runAll() { while (queue.isNotEmpty()) queue.poll()!!.run() }
    }

    private lateinit var queuePrefs: FakePrefs
    private lateinit var progressPrefs: FakePrefs
    private val stepped = SteppedExecutor()

    @Before
    fun setUp() {
        queuePrefs = FakePrefs()
        progressPrefs = FakePrefs()
        LastPlayed.initForTesting(queuePrefs, progressPrefs)
        RestartSnapshotWriter.useExecutorForTesting(stepped)
    }

    @After
    fun tearDown() {
        RestartSnapshotWriter.runDirectlyForTesting()
    }

    private fun songs(n: Int, prefix: String = "s") = List(n) { Song("$prefix$it", "Title $it", "Artist", null) }

    @Test
    fun `an immediate save is on disk only when its future ends`() {
        val future = LastPlayed.saveQueueImmediately(songs(10), index = 3, positionMs = 1_500L)
        assertFalse(future.isDone)
        assertFalse(queuePrefs.contains("queue"))
        stepped.runAll()
        assertTrue(future.get())
        RestartSnapshotWriter.runDirectlyForTesting()
        val loaded = LastPlayed.load()!!
        assertEquals((0 until 10).map { "s$it" }, loaded.songs.map { it.videoId })
        assertEquals(3, loaded.index)
        assertEquals(1_500L, loaded.positionMs)
    }

    @Test
    fun `a clear asked for before a station is written cannot remove the station`() {
        LastPlayed.saveQueue(songs(5, "old"), index = 1)
        val cleared = LastPlayed.clearImmediately()
        val saved = LastPlayed.saveQueueImmediately(songs(4, "new"), index = 0, positionMs = 0L)
        LastPlayed.savePlaybackState(index = 2, positionMs = 9_000L)
        stepped.runAll()
        assertTrue(cleared.get())
        assertTrue(saved.get())
        RestartSnapshotWriter.runDirectlyForTesting()
        val loaded = LastPlayed.load()!!
        assertEquals(listOf("new0", "new1", "new2", "new3"), loaded.songs.map { it.videoId })
        assertEquals(2, loaded.index)
        assertEquals(9_000L, loaded.positionMs)
    }

    @Test
    fun `a station after a clear, then a late clear - the last one asked for wins`() {
        LastPlayed.saveQueueImmediately(songs(4, "new"), index = 0, positionMs = 0L)
        LastPlayed.clearImmediately()
        stepped.runAll()
        RestartSnapshotWriter.runDirectlyForTesting()
        assertNull(LastPlayed.load())
    }

    @Test
    fun `a failed commit ends the future with false`() {
        queuePrefs.failCommits = true
        val future = LastPlayed.saveQueueImmediately(songs(3), index = 0, positionMs = 0L)
        stepped.runAll()
        assertFalse(future.get())
        val cleared = LastPlayed.clearImmediately()
        stepped.runAll()
        assertFalse(cleared.get())
    }

    @Test
    fun `the service's window keeps 25 before and 50 after, and the index counts from its start`() {
        // As PlaybackService.saveQueueSnapshotImmediately now does: convert only the window.
        for ((size, current) in listOf(1 to 0, 50 to 0, 50 to 49, 500 to 0, 500 to 250, 1_000 to 999, 1_000 to 26)) {
            val range = LastPlayed.window(size, current)
            val all = songs(size)
            RestartSnapshotWriter.runDirectlyForTesting()
            LastPlayed.saveQueueImmediately(range.map { all[it] }, current - range.first, 0L)
            val loaded = LastPlayed.load()!!
            assertEquals("size $size at $current", all.subList(range.first, range.last + 1).map { it.videoId }, loaded.songs.map { it.videoId })
            assertEquals("size $size at $current", "s$current", loaded.songs[loaded.index].videoId)
            assertTrue(loaded.songs.size <= 76)
        }
    }

    @Test
    fun `an empty queue clears`() {
        RestartSnapshotWriter.runDirectlyForTesting()
        LastPlayed.saveQueue(songs(3), index = 0)
        assertNotNull(LastPlayed.load())
        assertTrue(LastPlayed.saveQueueImmediately(emptyList(), 0, 0L).get())
        assertNull(LastPlayed.load())
    }

    @Test
    fun `allWritten is false when either store fails, and true only when both are written`() {
        fun done(v: Boolean) = com.google.common.util.concurrent.Futures.immediateFuture(v)
        val failed = com.google.common.util.concurrent.Futures.immediateFailedFuture<Boolean>(java.io.IOException("disk"))
        assertTrue(RestartSnapshotWriter.allWritten(done(true), done(true)).get())
        assertFalse(RestartSnapshotWriter.allWritten(done(false), done(true)).get())
        assertFalse(RestartSnapshotWriter.allWritten(done(true), done(false)).get())
        assertFalse(RestartSnapshotWriter.allWritten(done(true), failed).get())
    }

    @Test
    fun `a radio clear reports failure when only the bounded store fails`() {
        // As beginRadioQueue does now: both clears, both results.
        val bounded = FakePrefs().apply { failCommits = true }
        BoundedContextPersistence.initForTesting(bounded)
        RestartSnapshotWriter.useExecutorForTesting(stepped)
        val result = RestartSnapshotWriter.allWritten(
            BoundedContextPersistence.clearImmediately(),
            LastPlayed.clearImmediately(),
        )
        stepped.runAll()
        assertFalse(result.get())
        // And the other way round.
        bounded.failCommits = false
        queuePrefs.failCommits = true
        val second = RestartSnapshotWriter.allWritten(
            BoundedContextPersistence.clearImmediately(),
            LastPlayed.clearImmediately(),
        )
        stepped.runAll()
        assertFalse(second.get())
    }

    @Test
    fun `load does not wait for a slow writer and gives the newest queue and progress`() {
        LastPlayed.saveQueueImmediately(songs(5, "new"), index = 2, positionMs = 1_000L)
        LastPlayed.savePlaybackState(index = 3, positionMs = 7_000L)
        // The writer has not run: nothing on disk, and load answers at once.
        assertFalse(queuePrefs.contains("queue"))
        val loaded = LastPlayed.load()!!
        assertEquals("new3", loaded.songs[loaded.index].videoId)
        assertEquals(7_000L, loaded.positionMs)
        LastPlayed.clearImmediately()
        assertNull(LastPlayed.load())
        // A queue after the clear has no position until one is sampled.
        LastPlayed.saveQueue(songs(3, "after"), index = 1)
        assertEquals(0L, LastPlayed.load()!!.positionMs)
        stepped.runAll()
        // A restart (a new process) reads the same from the files.
        LastPlayed.forgetMemoryForTesting()
        RestartSnapshotWriter.runDirectlyForTesting()
        val restarted = LastPlayed.load()!!
        assertEquals(listOf("after0", "after1", "after2"), restarted.songs.map { it.videoId })
        assertEquals(1, restarted.index)
        assertEquals(0L, restarted.positionMs)
    }

    @Test
    fun `a newer station during a slow clear is what a restart finds`() {
        // Request 1 clears (slow); request 2 clears and commits its station; request 1
        // then stops (MainActivity checks the request number after the clear).
        val clear1 = LastPlayed.clearImmediately()
        val clear2 = LastPlayed.clearImmediately()
        val commit2 = LastPlayed.saveQueueImmediately(songs(4, "two"), index = 0, positionMs = 0L)
        assertFalse(clear1.isDone)
        stepped.runAll()
        assertTrue(clear1.get() && clear2.get() && commit2.get())
        LastPlayed.forgetMemoryForTesting()
        RestartSnapshotWriter.runDirectlyForTesting()
        assertEquals("two0", LastPlayed.load()!!.songs.first().videoId)
    }

    internal class FakePrefs : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()
        var failCommits = false

        override fun getAll(): Map<String, *> = HashMap(data)
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: Set<String>?): Set<String>? = data[key] as? Set<String> ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Number)?.toInt() ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Number)?.toLong() ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Number)?.toFloat() ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = Editor(this)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        private class Editor(private val prefs: FakePrefs) : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private val removed = mutableSetOf<String>()
            private var clearAll = false
            override fun putString(key: String?, value: String?): SharedPreferences.Editor { if (key != null) pending[key] = value; return this }
            override fun putStringSet(key: String?, values: Set<String>?): SharedPreferences.Editor { if (key != null) pending[key] = values; return this }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor { if (key != null) pending[key] = value; return this }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor { if (key != null) pending[key] = value; return this }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor { if (key != null) pending[key] = value; return this }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor { if (key != null) pending[key] = value; return this }
            override fun remove(key: String?): SharedPreferences.Editor { if (key != null) removed += key; return this }
            override fun clear(): SharedPreferences.Editor { clearAll = true; return this }
            override fun commit(): Boolean { if (prefs.failCommits) return false; apply(); return true }
            override fun apply() {
                if (clearAll) prefs.data.clear()
                removed.forEach(prefs.data::remove)
                pending.forEach { (key, value) -> if (value == null) prefs.data.remove(key) else prefs.data[key] = value }
            }
        }
    }
}
