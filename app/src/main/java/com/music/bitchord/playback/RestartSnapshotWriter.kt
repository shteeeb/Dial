package com.music.bitchord.playback

import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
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

    /**
     * True when every one of [writes] reached the disk; false when one of them
     * failed or threw. Each store is checked: that one write ends after another
     * only says that it ran later, not that the other one worked.
     */
    fun allWritten(vararg writes: ListenableFuture<Boolean>): ListenableFuture<Boolean> {
        val done = SettableFuture.create<Boolean>()
        Futures.whenAllComplete(*writes).call({
            done.set(writes.all { runCatching { Futures.getDone(it) }.getOrDefault(false) == true })
        }, MoreExecutors.directExecutor())
        return done
    }

    /**
     * A queue's restart snapshot: [lastPlayed] with the bounded store in step.
     * That is the queue's own [bounded] snapshot or, when the queue has none,
     * the bounded store emptied. A restart reads the bounded store first, so
     * an older queue that a failed clear left there would come back over a
     * LastPlayed write that worked. True only when both are on disk.
     */
    fun queueWritten(lastPlayed: ListenableFuture<Boolean>, bounded: ListenableFuture<Boolean>?): ListenableFuture<Boolean> =
        allWritten(lastPlayed, bounded ?: BoundedContextPersistence.clearImmediately())

    /** Calls [onFailed] (on the writer or the caller's thread) when [write] did not reach the disk. */
    fun onFailure(write: ListenableFuture<Boolean>, onFailed: () -> Unit) {
        Futures.addCallback(write, object : FutureCallback<Boolean> {
            override fun onSuccess(result: Boolean?) { if (result != true) onFailed() }
            override fun onFailure(t: Throwable) = onFailed()
        }, MoreExecutors.directExecutor())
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
