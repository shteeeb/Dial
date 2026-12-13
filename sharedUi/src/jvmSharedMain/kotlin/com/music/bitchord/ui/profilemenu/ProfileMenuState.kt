package com.music.bitchord.ui.profilemenu

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** A tab of the profile menu that has a panel. Settings and the X are not tabs. */
enum class ProfileMenuPage { DOWNLOADS, DIALS, LIBRARY, VIEW, PODCASTS, PROFILE }

/**
 * What the profile menu is doing: closed, a row of icons, or the row with one
 * tab's panel under it. It may open straight onto a panel.
 *
 * [isOpen] and [selected] are what has been decided. [open], [panel] and each
 * tab's [weight] are what is on screen on the way there: [runMotion] moves them
 * from wherever they are, so a new tap turns the movement round without a jump.
 * A back swipe drives them by hand between [beginBack] and [cancelBack] or
 * [commitBack].
 */
@Stable
class ProfileMenuState {
    /** The menu is open or opening. */
    var isOpen by mutableStateOf(false)
        private set

    /** The tab whose panel is open; null for the row of icons alone. */
    var selected by mutableStateOf<ProfileMenuPage?>(null)
        private set

    /** Whether anything is drawn: true until a close has finished. */
    var present by mutableStateOf(false)
        private set

    /** The tabs of this opening, in order from the leading end. */
    var pages by mutableStateOf<List<ProfileMenuPage>>(emptyList())
        private set

    /** The page the menu was opened on. */
    var owner: Any? = null
        private set

    /** Keyboard focus was moved into the menu, so the closed button takes it back. */
    var tookFocus = false

    /** A back swipe is under the finger. */
    var backActive by mutableStateOf(false)
        private set

    /** Raised by every decision, so the movement is aimed again. */
    var revision by mutableIntStateOf(0)
        private set

    /** 0 the closed photo, 1 the whole row. */
    var open by mutableStateOf(Animatable(0f))
        private set

    /** 0 the row alone, 1 the panel under it. */
    var panel by mutableStateOf(Animatable(0f))
        private set

    private val weights = HashMap<ProfileMenuPage, Animatable<Float, AnimationVector1D>>()
    private val scrolls = HashMap<ProfileMenuPage, ScrollState>()
    private var settling = false
    private var backFromOpen = 0f
    private var backFromPanel = 0f

    /** How much of the selection [page] holds. */
    fun weight(page: ProfileMenuPage): Animatable<Float, AnimationVector1D> = weights.getOrPut(page) { Animatable(0f) }

    /** Where [page]'s panel was scrolled to, for this opening. */
    fun scroll(page: ProfileMenuPage): ScrollState = scrolls.getOrPut(page) { ScrollState(0) }

    /** Each tab's share of the selection, adding up to 1; [selected] alone before any has weight. */
    fun shares(): FloatArray {
        val list = pages
        val raw = FloatArray(list.size) { weight(list[it]).value.coerceAtLeast(0f) }
        val sum = raw.sum()
        if (sum <= 0.0001f) return FloatArray(list.size) { if (list[it] == selected) 1f else 0f }
        for (i in raw.indices) raw[i] /= sum
        return raw
    }

    /**
     * The menu, from [owner]'s page, with [pages] as its tabs and [picked]'s
     * panel up; null for the row of icons alone.
     */
    fun openMenu(owner: Any?, pages: List<ProfileMenuPage>, picked: ProfileMenuPage? = null) {
        if (!present) {
            open = Animatable(0f)
            panel = Animatable(0f)
            weights.clear()
            scrolls.clear()
        }
        this.owner = owner
        this.pages = pages
        pages.forEach { weight(it) }
        selected = picked?.takeIf { it in pages }
        backActive = false
        settling = false
        present = true
        isOpen = true
        revision++
    }

    /** A tap on [page]'s tab: its panel, or back to the row if it was up. */
    fun tap(page: ProfileMenuPage) {
        if (!isOpen || page !in pages) return
        selected = if (selected == page) null else page
        backActive = false
        revision++
    }

    /** Closes the menu. False if it was closed already, so an action runs once. */
    fun close(): Boolean {
        backActive = false
        if (!isOpen) return false
        isOpen = false
        selected = null
        revision++
        return true
    }

    /** Takes the menu away at once: the page it belongs to is gone. */
    fun discard() {
        backActive = false
        isOpen = false
        selected = null
        present = false
        revision++
    }

    /** A back swipe has begun: what is on screen is where it starts from. */
    fun beginBack() {
        if (!isOpen) return
        backFromOpen = open.value
        backFromPanel = panel.value
        backActive = true
        revision++
    }

    /** The swipe is [progress] of the way. */
    suspend fun backProgress(progress: Float) {
        if (!backActive) return
        val p = progress.coerceIn(0f, 1f)
        open.snapTo(backFromOpen * (1f - BACK_ROW_FOLD * p))
        panel.snapTo(backFromPanel * (1f - BACK_PANEL_FOLD * p))
    }

    /** The swipe was given up: back to where the menu was. */
    fun cancelBack() {
        if (!backActive) return
        backActive = false
        settling = true
        revision++
    }

    /** The swipe went through, or back came with none: the menu closes. */
    fun commitBack(): Boolean = close()

    /** Moves what is on screen to what has been decided. Run again after every [revision]. */
    suspend fun runMotion(reduceMotion: Boolean) {
        if (!present || backActive) return
        val opening = isOpen
        val picked = selected
        val settle = settling
        settling = false
        if (reduceMotion) {
            open.snapTo(if (opening) 1f else 0f)
            panel.snapTo(if (picked != null) 1f else 0f)
            pages.forEach { weight(it).snapTo(if (it == picked) 1f else 0f) }
        } else {
            // Straight out of the photo, the row and its panel arrive together.
            val fromPhoto = open.value <= 0.001f
            // Out of the compact row there is no name to hand over.
            if (picked != null && panel.value <= 0.001f) {
                pages.forEach { weight(it).snapTo(if (it == picked) 1f else 0f) }
            }
            coroutineScope {
                launch {
                    val time = if (settle) SETTLE_MS else if (opening) OPEN_MS else CLOSE_MS
                    open.animateTo(if (opening) 1f else 0f, tween(time, easing = EaseOutCubic))
                }
                launch {
                    val time = when {
                        settle -> SETTLE_MS
                        picked != null -> if (fromPhoto) OPEN_MS else PANEL_OPEN_MS
                        opening -> PANEL_FOLD_MS
                        else -> CLOSE_MS
                    }
                    panel.animateTo(if (picked != null) 1f else 0f, tween(time, easing = EaseOutCubic))
                }
                // A fold keeps the weights, so the name leaves with the panel.
                if (picked != null) {
                    pages.forEach { page ->
                        launch {
                            weight(page).animateTo(
                                if (page == picked) 1f else 0f,
                                spring(dampingRatio = TAB_DAMPING, stiffness = TAB_STIFFNESS),
                            )
                        }
                    }
                }
            }
        }
        if (!opening) {
            present = false
        } else if (picked == null) {
            pages.forEach { weight(it).snapTo(0f) }
        }
    }

    companion object {
        const val OPEN_MS = 280
        const val CLOSE_MS = 210
        const val PANEL_OPEN_MS = 210
        const val PANEL_FOLD_MS = 170
        const val SETTLE_MS = 190

        /** How far the row and the panel fold by the end of a back swipe. */
        const val BACK_ROW_FOLD = 0.75f
        const val BACK_PANEL_FOLD = 0.85f

        /** The Library folder tabs' spring. */
        const val TAB_DAMPING = 0.82f
        const val TAB_STIFFNESS = 480f

        val EaseOutCubic = Easing { t -> 1f - (1f - t) * (1f - t) * (1f - t) }
    }
}
