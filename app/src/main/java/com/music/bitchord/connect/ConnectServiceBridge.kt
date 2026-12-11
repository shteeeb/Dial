package com.music.bitchord.connect

import androidx.media3.common.Player

/**
 * What [DialConnect] needs from the playback service. The service gives it in
 * `onCreate` and takes it back in `onDestroy`; all logic stays in this package.
 * Every call is on the main thread.
 */
interface ConnectServiceBridge {
    /** The local session player (the one that plays), or null before the session exists. */
    fun localPlayer(): Player?

    /** Puts [mirror] in the media session, or the local session player back when it is null. */
    fun setSessionPlayer(mirror: Player?)

    /** Pauses the local player, so a controller makes no sound of its own. */
    fun pauseLocal()

    /** The shuffle button's action, as the service does it for a local tap. */
    fun toggleShuffle()

    fun shuffleEnabled(): Boolean

    /** A Listen Together party holds the controls for its host. */
    fun controlsLocked(): Boolean

    fun isCasting(): Boolean

    fun inParty(): Boolean

    /** Plays [songs] from [startIndex] (stage 6), as a local start from a list does. */
    fun playSongs(songs: List<com.music.bitchord.data.model.Song>, startIndex: Int, positionMs: Long, play: Boolean = true)

    /** Adds [songs] to the local queue at [index] (a controller's "add to queue"). */
    fun insertSongs(index: Int, songs: List<com.music.bitchord.data.model.Song>)
}
