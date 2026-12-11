package com.music.bitchord.connect

import android.os.SystemClock

/**
 * A short list of link events in memory, for the debug command. It holds event names and
 * short device ids only, never keys, songs or addresses of other people, and it is never written to disk.
 */
object ConnectLog {
    private val lines = ArrayDeque<String>()

    fun add(text: String) {
        synchronized(lines) {
            if (lines.size >= MAX) lines.removeFirst()
            lines.addLast("${(SystemClock.elapsedRealtime() / 1000) % 100000}s $text")
        }
    }

    fun dump(): String = synchronized(lines) { lines.joinToString("\n") }

    private const val MAX = 80
}
