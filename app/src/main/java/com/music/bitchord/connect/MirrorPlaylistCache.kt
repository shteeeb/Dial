package com.music.bitchord.connect

/**
 * Keeps the last playlist [RemoteMirrorPlayer] made, and makes a new one only
 * when one of its inputs changed: the list of songs of the queue message (the
 * same list object for as long as the queue message is the same, so a new
 * message, with new songs, metadata or offset, is a new key), the current item,
 * and the current item's duration.
 */
internal class MirrorPlaylistCache<T> {
    private var songs: List<*>? = null
    private var current = -1
    private var durationMs = Long.MIN_VALUE
    private var playlist: List<T> = emptyList()

    /** How many times [get] made a playlist; for tests. */
    var builds = 0
        private set

    fun get(songs: List<*>, current: Int, currentDurationMs: Long, build: () -> List<T>): List<T> {
        if (songs === this.songs && current == this.current && currentDurationMs == durationMs) return playlist
        val made = build()
        this.songs = songs
        this.current = current
        this.durationMs = currentDurationMs
        playlist = made
        builds++
        return made
    }
}
