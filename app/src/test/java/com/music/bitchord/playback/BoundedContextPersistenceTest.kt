package com.music.bitchord.playback

import android.content.SharedPreferences
import com.music.bitchord.data.model.ArtistRef
import com.music.bitchord.data.model.PlaybackSourceType
import com.music.bitchord.data.model.QueueTier
import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BoundedContextPersistenceTest {

    private lateinit var prefs: FakeSharedPreferences

    @Before
    fun setUp() {
        prefs = FakeSharedPreferences()
        BoundedContextPersistence.initForTesting(prefs)
    }

    @Test
    fun `round trip preserves song metadata source continuation and planned window`() {
        val source = QueueSource("Release", PlaybackSourceType.BROWSE, "release-1")
        val canonical = List(4) { index ->
            song("track-$index").copy(
                queueTier = QueueTier.CONTEXT,
                artistId = "artist-id",
                artists = listOf(ArtistRef("Artist", "artist-id")),
                albumId = "album-id",
                albumName = "Album",
                isVideo = index == 3,
                isVideoOrigin = index == 3,
                setVideoId = "set-$index",
                radioName = "Station",
                localUri = "content://$index",
                downloadFormat = "FLAC",
                localPath = "/music/$index",
                localDateAddedSeconds = 10L,
                localDateModifiedSeconds = 20L,
                sourceQuality = "LOSSLESS",
                isExplicit = true,
                playbackSource = source.title,
                playbackSourceType = source.type,
                playbackSourceId = source.id,
            )
        }
        val window = QueueWindow(4, shuffleSeed = 1234L).startAt(2, shuffle = true)
        window.upcoming(25, repeatAll = true) // materialise a planned cycle
        val active = window.snapshot()
        val entries = listOf(
            BoundedContextPersistence.Entry(canonical[2].copy(queueEntryId = "current"), 2, 0L),
            BoundedContextPersistence.Entry(canonical[3].copy(queueEntryId = "context-next"), 3, 0L),
            BoundedContextPersistence.Entry(
                song("user").copy(queueTier = QueueTier.USER_QUEUE, queueEntryId = "user"),
            ),
        )
        val state = BoundedContextPersistence.State(
            context = context(canonical, source, ContinuationState.IN_FLIGHT, "page-2"),
            source = source,
            window = active,
            entries = entries,
            currentIndex = 0,
            positionMs = 8_765L,
        )

        val raw = requireNotNull(BoundedContextPersistence.encode(state))
        val restored = requireNotNull(BoundedContextPersistence.decode(raw))
        assertEquals(state.source, restored.source)
        assertEquals(state.window, restored.window)
        assertEquals(state.context.copy(version = 0L), restored.context)
        assertEquals(state.entries, restored.entries)
        assertEquals(8_765L, restored.positionMs)
    }

    @Test
    fun `round trip preserves every continuation state and token shape`() {
        val source = QueueSource("Release", PlaybackSourceType.BROWSE, "release-1")
        val canonical = List(2) { song("track-$it") }
        val window = QueueWindow(2).startAt(0).snapshot()
        listOf(
            ContinuationState.AVAILABLE to "available-token",
            ContinuationState.IN_FLIGHT to "in-flight-token",
            ContinuationState.EXHAUSTED to null,
            ContinuationState.BLOCKED to "blocked-token",
        ).forEach { (continuationState, token) ->
            val restored = BoundedContextPersistence.decode(
                requireNotNull(
                    BoundedContextPersistence.encode(
                        state(
                            canonical,
                            source,
                            window,
                            entries = listOf(entry("current", QueueTier.CONTEXT, 0, 0L)),
                            currentIndex = 0,
                            sourceSnapshot = context(canonical, source, continuationState, token),
                        ),
                    ),
                ),
            )
            assertEquals(continuationState, restored?.context?.continuationState)
            assertEquals(token, restored?.context?.continuationToken)
        }
    }

    @Test
    fun `projection keeps bounded history ids and arranges all tails by tier`() {
        val source = QueueSource("Release", PlaybackSourceType.BROWSE, "release-1")
        val canonical = List(8) { song("track-$it") }
        val window = QueueWindow(8).startAt(3, shuffle = false)
        val upcoming = window.upcoming(25)
        val history = listOf(
            entry("old-1", QueueTier.CONTEXT, 0, 0L),
            entry("old-2", QueueTier.CONTEXT, 1, 0L),
            entry("old-3", QueueTier.CONTEXT, 2, 0L),
        )
        val state = state(
            canonical = canonical,
            source = source,
            window = window.snapshot(),
            entries = history + listOf(
                entry("current", QueueTier.CONTEXT, 3, 0L),
                entry("user-1", QueueTier.USER_QUEUE),
                entry("context-4", QueueTier.CONTEXT, 4, 0L),
                entry("auto-1", QueueTier.AUTOPLAY),
                entry("user-2", QueueTier.USER_QUEUE),
                entry("auto-2", QueueTier.AUTOPLAY),
            ),
            currentIndex = history.size,
            sourceSnapshot = context(canonical, source),
        )

        val projected = requireNotNull(BoundedContextPersistence.restoreProjection(state))
        assertEquals(listOf("track-0", "track-1", "track-2", "track-3", "user-1-song", "user-2-song", "track-4", "track-5", "track-6", "track-7", "auto-1-song", "auto-2-song"), projected.entries.map { it.song.videoId })
        assertEquals(listOf("old-1", "old-2", "old-3"), projected.entries.take(3).map { it.song.queueEntryId })
        assertEquals("context-4", projected.entries[6].song.queueEntryId)
        assertEquals(history.size, projected.currentIndex)
        assertEquals(upcoming.map { it.canonicalIndex }, projected.entries.drop(6).take(4).map { it.canonicalIndex })
    }

    @Test
    fun `repeat-all restore does not expose next cycle before active cycle ends`() {
        val source = QueueSource("Release", PlaybackSourceType.BROWSE, "release-1")
        val canonical = List(4) { song("track-$it") }
        val window = QueueWindow(4).startAt(1)
        val state = state(
            canonical = canonical,
            source = source,
            window = window.snapshot(),
            entries = listOf(
                entry("current", QueueTier.CONTEXT, 1, 0L),
                entry("context-2", QueueTier.CONTEXT, 2, 0L),
            ),
            currentIndex = 0,
            sourceSnapshot = context(canonical, source),
        )

        val projected = requireNotNull(
            BoundedContextPersistence.restoreProjection(state, repeatAll = true),
        )

        assertTrue(
            projected.entries.drop(1).all {
                it.canonicalIndex == null || it.cycleId == 0L
            },
        )
    }

    @Test
    fun `unrelated context history without anchors is retained but never mapped`() {
        val source = QueueSource("Release", PlaybackSourceType.BROWSE, "release-1")
        val canonical = List(3) { song("track-$it") }
        val window = QueueWindow(3).startAt(1)
        val state = state(
            canonical,
            source,
            window.snapshot(),
            entries = listOf(
                BoundedContextPersistence.Entry(song("from-old-queue").copy(queueTier = QueueTier.CONTEXT, queueEntryId = "old")),
                entry("current", QueueTier.CONTEXT, 1, 0L),
            ),
            currentIndex = 1,
            sourceSnapshot = context(canonical, source),
        )

        val projected = requireNotNull(BoundedContextPersistence.restoreProjection(state))
        assertEquals("from-old-queue", projected.entries.first().song.videoId)
        assertNull(projected.entries.first().canonicalIndex)
        assertNull(projected.entries.first().cycleId)
    }

    @Test
    fun `user and autoplay current rows do not break context cursor validation`() {
        val source = QueueSource("Release", PlaybackSourceType.BROWSE, "release-1")
        val canonical = List(5) { song("track-$it") }
        val window = QueueWindow(5).startAt(1)
        val entries = listOf(
            entry("history", QueueTier.CONTEXT, 1, 0L),
            entry("current-user", QueueTier.USER_QUEUE),
            entry("context-tail", QueueTier.CONTEXT, 2, 0L),
            entry("current-auto-tail", QueueTier.AUTOPLAY),
        )
        val userCurrent = state(
            canonical = canonical,
            source = source,
            window = window.snapshot(),
            entries = entries,
            currentIndex = 1,
            sourceSnapshot = context(canonical, source),
        )
        val userPlan = requireNotNull(BoundedContextPersistence.restoreProjection(userCurrent))
        assertEquals(listOf("track-1", "current-user-song", "track-2", "track-3", "track-4", "current-auto-tail-song"), userPlan.entries.map { it.song.videoId })

        val autoCurrent = userCurrent.copy(currentIndex = 3)
        val autoPlan = requireNotNull(BoundedContextPersistence.restoreProjection(autoCurrent))
        assertEquals(3, autoPlan.currentIndex)
        assertEquals("current-auto-tail", autoPlan.entries[autoPlan.currentIndex].song.queueEntryId)
    }

    @Test
    fun `history from a completed logical cycle remains restorable`() {
        val source = QueueSource("Release", PlaybackSourceType.BROWSE, "release-1")
        val canonical = List(3) { song("track-$it") }
        val window = QueueWindow(3).startAt(0)
        window.advanceAutomatically(repeatAll = true)
        window.advanceAutomatically(repeatAll = true)
        val current = requireNotNull(window.advanceAutomatically(repeatAll = true))
        assertEquals(1L, current.cycleId)

        val state = state(
            canonical = canonical,
            source = source,
            window = window.snapshot(),
            entries = listOf(
                entry("previous-1", QueueTier.CONTEXT, 1, 0L),
                entry("previous-2", QueueTier.CONTEXT, 2, 0L),
                entry("current", QueueTier.CONTEXT, current.canonicalIndex, current.cycleId),
            ),
            currentIndex = 2,
            sourceSnapshot = context(canonical, source),
        )

        assertNotNull(BoundedContextPersistence.encode(state))
        assertNotNull(BoundedContextPersistence.restoreProjection(state))
    }

    @Test
    fun `invalid anchors duplicate ids schema and malformed json are rejected`() {
        val source = QueueSource("Release", PlaybackSourceType.BROWSE, "release-1")
        val canonical = List(3) { song("track-$it") }
        val window = QueueWindow(3).startAt(1)
        val valid = state(
            canonical,
            source,
            window.snapshot(),
            entries = listOf(entry("current", QueueTier.CONTEXT, 1, 0L)),
            currentIndex = 0,
            sourceSnapshot = context(canonical, source),
        )
        assertNull(BoundedContextPersistence.encode(valid.copy(entries = listOf(
            entry("current", QueueTier.CONTEXT, 2, 0L),
        ))))
        assertNull(BoundedContextPersistence.encode(valid.copy(entries = listOf(
            entry("current", QueueTier.CONTEXT, 1, 0L),
            entry("current", QueueTier.USER_QUEUE),
        ))))
        assertNull(BoundedContextPersistence.decode("{\"schemaVersion\":999}"))
        assertNull(BoundedContextPersistence.decode("{\"schemaVersion\":1"))
    }

    @Test
    fun `progress sampling only updates matching persisted entry and clear removes scalars`() {
        val source = QueueSource("Release", PlaybackSourceType.BROWSE, "release-1")
        val canonical = List(2) { song("track-$it") }
        val window = QueueWindow(2).startAt(0)
        val state = state(
            canonical,
            source,
            window.snapshot(),
            entries = listOf(entry("current", QueueTier.CONTEXT, 0, 0L)),
            currentIndex = 0,
            positionMs = 1_000L,
            sourceSnapshot = context(canonical, source),
        )

        BoundedContextPersistence.saveImmediately(state)
        BoundedContextPersistence.savePlaybackState("stale", 99_000L)
        assertEquals(1_000L, requireNotNull(BoundedContextPersistence.load()).positionMs)
        BoundedContextPersistence.savePlaybackState("current", 2_000L)
        assertEquals(2_000L, requireNotNull(BoundedContextPersistence.load()).positionMs)
        // A sample never touches the snapshot's own keys: rewriting those is
        // what put the whole context back on disk at every sample.
        assertEquals(1_000L, prefs.getLong("position", -1L))
        // A later snapshot carries a newer position than any earlier sample.
        BoundedContextPersistence.saveImmediately(state.copy(positionMs = 3_000L))
        assertEquals(3_000L, requireNotNull(BoundedContextPersistence.load()).positionMs)
        BoundedContextPersistence.savePlaybackState("current", 4_000L)
        BoundedContextPersistence.clearImmediately()
        assertTrue(prefs.getAll().isEmpty())
        assertNull(BoundedContextPersistence.load())
    }

    // ── Writer order (DIAL-001 review, finding 1 and 3) ─────────────────────

    /** Runs the queued writes only when the test says so, as a busy writer thread would. */
    private class SteppedExecutor : java.util.concurrent.Executor {
        val queue = java.util.ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { queue.add(command) }
        fun runAll() { while (queue.isNotEmpty()) queue.poll()!!.run() }
    }

    private fun simpleState(positionMs: Long): BoundedContextPersistence.State {
        val source = QueueSource("Release", PlaybackSourceType.BROWSE, "release-1")
        val canonical = List(2) { song("track-$it") }
        return state(
            canonical,
            source,
            QueueWindow(2).startAt(0).snapshot(),
            entries = listOf(entry("current", QueueTier.CONTEXT, 0, 0L)),
            currentIndex = 0,
            positionMs = positionMs,
            sourceSnapshot = context(canonical, source),
        )
    }

    /** What a new process reads: the files only. */
    private fun loadAfterRestart(): BoundedContextPersistence.State? {
        BoundedContextPersistence.forgetMemoryForTesting()
        return BoundedContextPersistence.load()
    }

    @Test
    fun `save, clear, save - the newest save is on disk after the writer runs`() {
        val stepped = SteppedExecutor()
        RestartSnapshotWriter.useExecutorForTesting(stepped)
        try {
            BoundedContextPersistence.save(simpleState(1_000L)) // A
            BoundedContextPersistence.clear()
            BoundedContextPersistence.save(simpleState(2_000L)) // B
            stepped.runAll()
            assertEquals(2_000L, requireNotNull(loadAfterRestart()).positionMs)
        } finally {
            RestartSnapshotWriter.runDirectlyForTesting()
        }
    }

    @Test
    fun `save, immediate save, save - the newest save is on disk after the writer runs`() {
        val stepped = SteppedExecutor()
        RestartSnapshotWriter.useExecutorForTesting(stepped)
        try {
            BoundedContextPersistence.save(simpleState(1_000L)) // A
            val immediate = BoundedContextPersistence.saveImmediately(simpleState(3_000L)) // C
            BoundedContextPersistence.save(simpleState(2_000L)) // B
            stepped.runAll()
            assertTrue(immediate.get())
            assertEquals(2_000L, requireNotNull(loadAfterRestart()).positionMs)
        } finally {
            RestartSnapshotWriter.runDirectlyForTesting()
        }
    }

    // ── Progress order (DIAL-001 second review, finding 1) ──────────────────

    /** Supplied by Codex: a sample between two saves that share one write. */
    @Test
    fun reviewCoalescedPosition() {
        val stepped = SteppedExecutor()
        RestartSnapshotWriter.useExecutorForTesting(stepped)
        try {
            BoundedContextPersistence.save(simpleState(1000L))
            BoundedContextPersistence.savePlaybackState("current", 2000L)
            BoundedContextPersistence.save(simpleState(9000L))
            stepped.runAll()
            assertEquals(9000L, requireNotNull(BoundedContextPersistence.load()).positionMs)
            assertEquals(9000L, requireNotNull(loadAfterRestart()).positionMs)
        } finally {
            RestartSnapshotWriter.runDirectlyForTesting()
        }
    }

    @Test
    fun `a sample asked for after the coalesced save still wins`() {
        val stepped = SteppedExecutor()
        RestartSnapshotWriter.useExecutorForTesting(stepped)
        try {
            BoundedContextPersistence.save(simpleState(1_000L))
            BoundedContextPersistence.savePlaybackState("current", 2_000L)
            BoundedContextPersistence.save(simpleState(9_000L))
            BoundedContextPersistence.savePlaybackState("current", 9_500L)
            stepped.runAll()
            assertEquals(9_500L, requireNotNull(BoundedContextPersistence.load()).positionMs)
            assertEquals(9_500L, requireNotNull(loadAfterRestart()).positionMs)
        } finally {
            RestartSnapshotWriter.runDirectlyForTesting()
        }
    }

    @Test
    fun `a seek back is newer than the larger position before it`() {
        val stepped = SteppedExecutor()
        RestartSnapshotWriter.useExecutorForTesting(stepped)
        try {
            BoundedContextPersistence.save(simpleState(1_000L))
            BoundedContextPersistence.savePlaybackState("current", 60_000L)
            BoundedContextPersistence.savePlaybackState("current", 4_000L) // seek back
            stepped.runAll()
            assertEquals(4_000L, requireNotNull(BoundedContextPersistence.load()).positionMs)
            assertEquals(4_000L, requireNotNull(loadAfterRestart()).positionMs)
        } finally {
            RestartSnapshotWriter.runDirectlyForTesting()
        }
    }

    @Test
    fun `a seek back after the coalesced save wins over the snapshot position`() {
        val stepped = SteppedExecutor()
        RestartSnapshotWriter.useExecutorForTesting(stepped)
        try {
            BoundedContextPersistence.save(simpleState(1_000L))
            BoundedContextPersistence.savePlaybackState("current", 70_000L)
            BoundedContextPersistence.save(simpleState(80_000L))
            BoundedContextPersistence.savePlaybackState("current", 3_000L) // seek back
            stepped.runAll()
            assertEquals(3_000L, requireNotNull(loadAfterRestart()).positionMs)
        } finally {
            RestartSnapshotWriter.runDirectlyForTesting()
        }
    }

    @Test
    fun `samples in a new process are written against the snapshot in the files`() {
        // Written by an earlier process; this process has nothing in memory.
        BoundedContextPersistence.saveImmediately(simpleState(1_000L)).get()
        BoundedContextPersistence.initForTesting(prefs)
        assertEquals(1_000L, requireNotNull(BoundedContextPersistence.load()).positionMs)
        val stepped = SteppedExecutor()
        RestartSnapshotWriter.useExecutorForTesting(stepped)
        try {
            BoundedContextPersistence.savePlaybackState("current", 6_000L)
            BoundedContextPersistence.savePlaybackState("current", 5_000L)
            stepped.runAll()
            assertEquals(5_000L, requireNotNull(loadAfterRestart()).positionMs)
        } finally {
            RestartSnapshotWriter.runDirectlyForTesting()
        }
    }

    // ── Radio commit (DIAL-001 second review, finding 2) ────────────────────

    @Test
    fun `a failed bounded clear before a radio commit cannot bring the older queue back`() {
        // The queue before the radio: a bounded context on disk.
        val bounded = RestartSnapshotTest.FakePrefs()
        BoundedContextPersistence.initForTesting(bounded)
        LastPlayed.initForTesting(RestartSnapshotTest.FakePrefs(), RestartSnapshotTest.FakePrefs())
        assertTrue(BoundedContextPersistence.saveImmediately(simpleState(1_000L)).get())
        // beginRadioQueue: the bounded clear fails and the file keeps the old
        // queue; the LastPlayed clear works.
        bounded.failCommits = true
        assertFalse(
            RestartSnapshotWriter.allWritten(
                BoundedContextPersistence.clearImmediately(),
                LastPlayed.clearImmediately(),
            ).get(),
        )
        // The station's commit has no bounded snapshot of its own. A LastPlayed
        // write that works is not enough: the old bounded queue is still there.
        val station = List(3) { Song("radio$it", "Radio $it", "Artist", null) }
        assertFalse(RestartSnapshotWriter.queueWritten(LastPlayed.saveQueueImmediately(station, 0, 0L), null).get())
        // A restart now would still find the old queue first, so the failure is reported.
        BoundedContextPersistence.forgetMemoryForTesting()
        assertNotNull(BoundedContextPersistence.load())
        // The commit's second try, with the disk working again.
        bounded.failCommits = false
        assertTrue(RestartSnapshotWriter.queueWritten(LastPlayed.saveQueueImmediately(station, 0, 0L), null).get())
        // A fresh process: the bounded store is empty, so LastPlayed's station is restored.
        BoundedContextPersistence.forgetMemoryForTesting()
        LastPlayed.forgetMemoryForTesting()
        assertNull(BoundedContextPersistence.load())
        assertEquals("radio0", requireNotNull(LastPlayed.load()).songs.first().videoId)
    }

    @Test
    fun `a queue with its own bounded snapshot is written with it`() {
        LastPlayed.initForTesting(RestartSnapshotTest.FakePrefs(), RestartSnapshotTest.FakePrefs())
        val station = List(2) { Song("q$it", "Q $it", "Artist", null) }
        val written = RestartSnapshotWriter.queueWritten(
            LastPlayed.saveQueueImmediately(station, 0, 0L),
            BoundedContextPersistence.saveImmediately(simpleState(2_000L)),
        )
        assertTrue(written.get())
        assertEquals(2_000L, requireNotNull(loadAfterRestart()).positionMs)
    }

    @Test
    fun `load answers from memory while the writer is behind, with the newest sample`() {
        val stepped = SteppedExecutor()
        RestartSnapshotWriter.useExecutorForTesting(stepped)
        try {
            BoundedContextPersistence.saveImmediately(simpleState(1_000L))
            BoundedContextPersistence.savePlaybackState("current", 5_000L)
            // Nothing is on disk yet, and load does not wait for it.
            assertNull(prefs.getString("state", null))
            assertEquals(5_000L, requireNotNull(BoundedContextPersistence.load()).positionMs)
            BoundedContextPersistence.clearImmediately()
            assertNull(BoundedContextPersistence.load())
            stepped.runAll()
            assertNull(loadAfterRestart())
        } finally {
            RestartSnapshotWriter.runDirectlyForTesting()
        }
    }

    @Test
    fun `a slow commit on the writer does not hold the caller of save or a progress sample`() {
        val release = java.util.concurrent.CountDownLatch(1)
        val blocking = BlockingPrefs(release)
        BoundedContextPersistence.initForTesting(blocking)
        val writer = java.util.concurrent.Executors.newSingleThreadExecutor()
        RestartSnapshotWriter.useExecutorForTesting(writer)
        try {
            val first = BoundedContextPersistence.saveImmediately(simpleState(1_000L)) // blocks in commit
            Thread.sleep(50)
            val caller = java.util.concurrent.Executors.newSingleThreadExecutor()
            val calls = caller.submit {
                BoundedContextPersistence.save(simpleState(2_000L))
                BoundedContextPersistence.savePlaybackState("current", 3_000L)
                BoundedContextPersistence.load()
            }
            // Before, savePlaybackState waited on the lock that the commit held.
            calls.get(1, java.util.concurrent.TimeUnit.SECONDS)
            release.countDown()
            assertTrue(first.get(1, java.util.concurrent.TimeUnit.SECONDS))
            caller.shutdown()
        } finally {
            release.countDown()
            writer.shutdown()
            RestartSnapshotWriter.runDirectlyForTesting()
        }
    }

    /** Files whose commit waits until [release]; reads and apply do not. */
    private class BlockingPrefs(private val release: java.util.concurrent.CountDownLatch) : SharedPreferences {
        private val inner = FakeSharedPreferences()
        override fun getAll(): Map<String, *> = inner.all
        override fun getString(key: String?, defValue: String?) = inner.getString(key, defValue)
        override fun getStringSet(key: String?, defValues: Set<String>?) = inner.getStringSet(key, defValues)
        override fun getInt(key: String?, defValue: Int) = inner.getInt(key, defValue)
        override fun getLong(key: String?, defValue: Long) = inner.getLong(key, defValue)
        override fun getFloat(key: String?, defValue: Float) = inner.getFloat(key, defValue)
        override fun getBoolean(key: String?, defValue: Boolean) = inner.getBoolean(key, defValue)
        override fun contains(key: String?) = inner.contains(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor {
            val e = inner.edit()
            return object : SharedPreferences.Editor by e {
                override fun putString(key: String?, value: String?) = also { e.putString(key, value) }
                override fun putLong(key: String?, value: Long) = also { e.putLong(key, value) }
                override fun remove(key: String?) = also { e.remove(key) }
                override fun clear() = also { e.clear() }
                override fun commit(): Boolean {
                    release.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    return e.commit()
                }
            }
        }
    }

    @Test
    fun `projection remains bounded for large canonical contexts`() {
        listOf(100, 1_000, 10_000).forEach { size ->
            val source = QueueSource("Large", PlaybackSourceType.BROWSE, "large")
            val canonical = List(size) { song("track-$it") }
            val window = QueueWindow(size, shuffleSeed = 55L).startAt(size / 2, shuffle = true)
            val logical = window.upcoming(25)
            val state = state(
                canonical,
                source,
                window.snapshot(),
                entries = listOf(entry("current", QueueTier.CONTEXT, size / 2, 0L)) +
                    logical.mapIndexed { index, item ->
                        entry("context-$index", QueueTier.CONTEXT, item.canonicalIndex, item.cycleId)
                    } + listOf(
                    entry("user", QueueTier.USER_QUEUE),
                    entry("auto", QueueTier.AUTOPLAY),
                ),
                currentIndex = 0,
                sourceSnapshot = context(canonical, source),
            )
            val projected = requireNotNull(BoundedContextPersistence.restoreProjection(state))
            assertTrue(projected.entries.size <= 1 + 25 + 2)
            assertEquals("current", projected.entries.first().song.queueEntryId)
            assertEquals(size / 2, projected.entries.first().canonicalIndex)
            assertEquals(logical.map { it.canonicalIndex }, projected.entries.drop(2).take(25).map { it.canonicalIndex })
        }
    }

    private fun context(
        songs: List<Song>,
        source: QueueSource,
        continuationState: ContinuationState = ContinuationState.EXHAUSTED,
        token: String? = null,
    ) = ContextSnapshot(
        contextToken = "context-token",
        sourceKey = "${source.type.name}:${source.id.orEmpty()}",
        browseId = source.id,
        songs = songs,
        version = 8L,
        continuationToken = token,
        continuationState = continuationState,
        diagnostic = if (continuationState == ContinuationState.BLOCKED) {
            ContinuationDiagnostic.NO_PROGRESS
        } else {
            null
        },
    )

    private fun state(
        canonical: List<Song>,
        source: QueueSource,
        window: QueueWindowSnapshot,
        entries: List<BoundedContextPersistence.Entry>,
        currentIndex: Int,
        positionMs: Long = 0L,
        sourceSnapshot: ContextSnapshot,
    ) = BoundedContextPersistence.State(
        context = sourceSnapshot,
        source = source,
        window = window,
        entries = entries,
        currentIndex = currentIndex,
        positionMs = positionMs,
    )

    private fun entry(
        id: String,
        tier: QueueTier,
        canonicalIndex: Int? = null,
        cycleId: Long? = null,
    ) = BoundedContextPersistence.Entry(
        song(canonicalIndex?.let { "track-$it" } ?: "$id-song")
            .copy(queueTier = tier, queueEntryId = id),
        canonicalIndex,
        cycleId,
    )

    private fun song(id: String) = Song(
        videoId = id,
        title = "Title $id",
        artist = "Artist",
        thumbnailUrl = "https://img/$id",
        durationText = "3:21",
    )

    private class FakeSharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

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

        private class Editor(private val prefs: FakeSharedPreferences) : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private val removed = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }
            override fun putStringSet(key: String?, values: Set<String>?): SharedPreferences.Editor {
                if (key != null) pending[key] = values
                return this
            }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor { if (key != null) pending[key] = value; return this }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor { if (key != null) pending[key] = value; return this }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor { if (key != null) pending[key] = value; return this }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor { if (key != null) pending[key] = value; return this }
            override fun remove(key: String?): SharedPreferences.Editor { if (key != null) removed += key; return this }
            override fun clear(): SharedPreferences.Editor { clearAll = true; return this }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) prefs.data.clear()
                removed.forEach(prefs.data::remove)
                pending.forEach { (key, value) ->
                    if (value == null) prefs.data.remove(key) else prefs.data[key] = value
                }
            }
        }
    }
}
