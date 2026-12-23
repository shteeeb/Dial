package com.music.bitchord.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Asks the player for the playing episode's comments, from its "…" menu. The
 * player has a button for them as well.
 */
object EpisodeComments {
    private val _asked = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val asked: SharedFlow<Unit> = _asked.asSharedFlow()

    fun open() {
        _asked.tryEmit(Unit)
    }
}
