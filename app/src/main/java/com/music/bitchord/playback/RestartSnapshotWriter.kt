package com.music.bitchord.playback

import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The one thread that writes the restart snapshot: [LastPlayed] and
 * [BoundedContextPersistence], their saves and their clears, in the order the
 * service asked for them.
 *
 * Before, a radio start cleared and wrote both stores with `commit()` on the
 * main thread: four or more waits for the disk while the station came in.
 * Now the main thread reads the player, makes plain data of what it read, and
 * gives that data to this thread. One thread for both stores keeps the order
 * between them too: a clear of the old context cannot land after the new
 * station is written, so a restart cannot bring the old station back.
 *
 * What must be on disk before the app says a station started (the commit
 * after [LastPlayed.saveQueueImmediately]) waits on the future that
 * [submit] gives back, not on the main thread.
 */
object RestartSnapshotWriter {

    @Volatile
    private var executor: Executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "restart-snapshot-writer").apply { isDaemon = true }
    }

    /** Test-only: run each write at once on the caller's thread. */
    internal fun runDirectlyForTesting() {
        executor = Executor { it.run() }
    }

    /** Test-only: run the writes on [testExecutor], for example one the test steps by hand. */
    internal fun useExecutorForTesting(testExecutor: Executor) {
        executor = testExecutor
    }

    /**
     * Runs [write] after every write submitted before it. The future ends with
     * what [write] gives back (false when a `commit()` failed), or with its error.
     */
    fun submit(write: () -> Boolean): ListenableFuture<Boolean> {
        val done = SettableFuture.create<Boolean>()
        try {
            executor.execute {
                try {
                    done.set(write())
                } catch (t: Throwable) {
                    done.setException(t)
                }
            }
        } catch (t: Throwable) {
            done.setException(t)
        }
        return done
    }

    /** For writes nobody waits on. */
    fun execute(write: () -> Unit) {
        submit { write(); true }
    }

    /**
     * Waits (at most [timeoutMs]) until every write submitted so far is done.
     * For a read of the stores: a service started again in the same process
     * must not read a snapshot that an earlier write is still replacing. In a
     * new process nothing is queued and this returns at once.
     */
    fun awaitIdle(timeoutMs: Long = 1_000L): Boolean {
        val latch = CountDownLatch(1)
        submit { latch.countDown(); true }
        return latch.await(timeoutMs, TimeUnit.MILLISECONDS)
    }
}
