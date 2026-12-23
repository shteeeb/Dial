package com.music.bitchord.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Asks the player for the playing episode's comments, from its "…" menu. An
 * episode with captions has them on the player's own button, where the
 * comments of one without captions are.
 */
object EpisodeComments {
    private val _asked = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val asked: SharedFlow<Unit> = _asked.asSharedFlow()

    fun open() {
        _asked.tryEmit(Unit)
    }
}
