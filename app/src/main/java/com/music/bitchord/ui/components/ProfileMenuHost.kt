package com.music.bitchord.ui.components

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.auth.GoogleAccountSession
import com.music.bitchord.data.TourTarget
import com.music.bitchord.data.model.Account
import com.music.bitchord.data.settings.CustomizationSettings
import com.music.bitchord.data.settings.NavPage
import com.music.bitchord.data.settings.rememberPlaylistsGridSize
import com.music.bitchord.download.DownloadSession
import com.music.bitchord.ui.MainViewModel
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics
import com.music.bitchord.ui.icons.BitChordIcons
import com.music.bitchord.ui.player.tonalInk
import com.music.bitchord.ui.profilemenu.ProfileMenuLabels
import com.music.bitchord.ui.profilemenu.ProfileMenuLayer
import com.music.bitchord.ui.profilemenu.ProfileMenuLook
import com.music.bitchord.ui.profilemenu.ProfileMenuPage
import com.music.bitchord.ui.profilemenu.ProfileMenuState
import com.music.bitchord.ui.screens.LibraryMenuRows
import com.music.bitchord.ui.screens.OnboardingCue
import com.music.bitchord.ui.screens.PlaylistsFilterRows
import dev.chrisbanes.haze.HazeState
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The main pages' one menu: the account photo at the top right opens a row of
 * icons (the page's own tab, the profile, Settings and an X), and a tab opens
 * its panel under the row. The surface and its movement are
 * [ProfileMenuLayer]; here are the app's pages, settings and actions in it.
 */
internal object ProfileMenu {
    val state = ProfileMenuState()

    /** The closed photo's target, in the window. */
    var anchor by mutableStateOf<Rect?>(null)

    /** The top bar's bounds: the pane the menu belongs to. */
    var pane by mutableStateOf<Rect?>(null)

    /** The menu on main page [page] (a [NavPage] id), out of the photo, on the page's own panel. */
    fun open(page: Int) {
        // The press on the photo was recorded for a popup to grow from; this is not one.
        MenuAnchor.consume()
        val pages = profileMenuPages(page, downloads = DownloadSession.state.value.visible)
        state.openMenu(page, pages, picked = profileMenuFirstPanel(pages))
    }
}

/**
 * The tabs on main page [page], from the leading end: a batch of downloads
 * while there is one to report, the page's own tab where it has one, then the
 * profile. Pure.
 */
internal fun profileMenuPages(page: Int, downloads: Boolean): List<ProfileMenuPage> = listOfNotNull(
    ProfileMenuPage.DOWNLOADS.takeIf { downloads },
    when (page) {
        NavPage.HOME.id -> ProfileMenuPage.DIALS
        NavPage.LIBRARY.id -> ProfileMenuPage.LIBRARY
        NavPage.PLAYLISTS.id -> ProfileMenuPage.VIEW
        NavPage.PODCASTS.id -> ProfileMenuPage.PODCASTS
        else -> null
    },
    ProfileMenuPage.PROFILE,
)

/**
 * The panel the menu opens on: the page's own, what its "…" button showed.
 * None where the page had no such button; the row stands alone there. Pure.
 */
internal fun profileMenuFirstPanel(pages: List<ProfileMenuPage>): ProfileMenuPage? =
    pages.firstOrNull { it != ProfileMenuPage.DOWNLOADS && it != ProfileMenuPage.PROFILE }

/** Marks the top bar: the menu keeps inside its width. */
internal fun Modifier.profileMenuPane(): Modifier = onGloballyPositioned { ProfileMenu.pane = it.boundsInWindow() }

/**
 * What the closed photo does on main page [page]: it says where it is, takes
 * the focus back from a menu that had it, wears the downloads' ring, and takes
 * the menu with it when the page goes.
 */
@Composable
internal fun Modifier.profileMenuAnchor(page: Int): Modifier {
    val state = ProfileMenu.state
    // A menu already closing (an action that left the page) is left to finish.
    DisposableEffect(page) { onDispose { if (state.isOpen && state.owner == page) state.discard() } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(state.present) {
        if (!state.present && state.tookFocus) {
            state.tookFocus = false
            runCatching { focus.requestFocus() }
        }
    }
    return this
        .focusRequester(focus)
        .onGloballyPositioned { ProfileMenu.anchor = it.boundsInWindow() }
        .downloadRing()
}

/** What a screen reader is told of the closed photo: whether the menu is open, and the downloads. */
@Composable
internal fun profileMenuAnchorState(): String {
    val expanded = stringResource(
        if (ProfileMenu.state.isOpen) R.string.profile_menu_expanded else R.string.profile_menu_collapsed,
    )
    // In steps of ten, so a batch in flight does not recompose the button for every percent.
    val downloads by remember {
        DownloadSession.state
            .map { if (it.visible) Triple(it.busy, (it.fraction * 10).toInt() * 10, it.failed > 0) else null }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(null)
    val batch = downloads ?: return expanded
    val (busy, percent, failed) = batch
    val spoken = when {
        busy -> stringResource(R.string.downloads_progress, percent)
        failed -> stringResource(R.string.downloads)
        else -> stringResource(R.string.downloads_finished)
    }
    return "$expanded, $spoken"
}

/** The batch's progress, or how it ended, as a thin ring round the photo. */
@Composable
private fun Modifier.downloadRing(): Modifier {
    var session by remember { mutableStateOf(DownloadSession.state.value) }
    // Read only while drawing: a batch in flight redraws the ring and recomposes nothing.
    LaunchedEffect(Unit) { DownloadSession.state.collect { session = it } }
    val shown = remember { Animatable(DownloadSession.state.value.fraction.coerceIn(0f, 1f)) }
    LaunchedEffect(Unit) {
        snapshotFlow { session.fraction.coerceIn(0f, 1f) }.collectLatest { reading ->
            if (progressSnaps(shown.value, reading)) {
                shown.snapTo(reading)
            } else {
                shown.animateTo(reading, tween(PROGRESS_GLIDE_MS, easing = LinearEasing))
            }
        }
    }
    val primary = MaterialTheme.colorScheme.primary
    val error = MaterialTheme.colorScheme.error
    return drawWithContent {
        drawContent()
        val batch = session
        if (!batch.visible) return@drawWithContent
        val tint = if (batch.failed > 0) error else primary
        val width = RING_STROKE.toPx()
        val radius = (RING.toPx() - width) / 2
        if (batch.busy) {
            drawCircle(tint.copy(alpha = 0.22f), radius, style = Stroke(width))
            drawArc(
                color = tint,
                startAngle = -90f,
                // Never quite nothing: a ring at zero reads as stalled.
                sweepAngle = 360f * shown.value.coerceAtLeast(0.02f),
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(width, cap = StrokeCap.Round),
            )
        } else {
            drawCircle(tint, radius, style = Stroke(width))
        }
    }
}

/** Round the 28dp photo, with a hair's gap. */
private val RING = 34.dp
private val RING_STROKE = 2.dp

/**
 * The open menu, over the page. Composed with the other overlays, and draws
 * and collects nothing while the menu is closed.
 */
@Composable
internal fun ProfileMenuHost(
    viewModel: MainViewModel,
    hazeState: HazeState,
    account: Account?,
    accounts: List<GoogleAccountSession>,
    activeAccountId: String?,
    activeProfileId: String?,
    signedIn: Boolean,
    onOpenSettings: () -> Unit,
    onAddAccount: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenHistory: () -> Unit,
) {
    val state = ProfileMenu.state
    DisposableEffect(Unit) { onDispose { state.discard() } }
    if (!state.present) return

    val context = LocalContext.current
    val haptics = rememberHaptics()
    val reduceMotion = menuReduceMotion()

    // Back folds the menu as the swipe goes; a tour has its own back.
    val answersBack = state.isOpen && !OnboardingCue.active
    if (reduceMotion) {
        BackHandler(enabled = answersBack) { state.commitBack() }
    } else {
        PredictiveBackHandler(enabled = answersBack) { events ->
            state.beginBack()
            try {
                events.collect { state.backProgress(it.progress) }
                state.commitBack()
            } catch (cancelled: CancellationException) {
                state.cancelBack()
                throw cancelled
            }
        }
    }

    // The closed button fades away under the menu, as a pill does under a popup.
    LaunchedEffect(Unit) {
        var published: Rect? = null
        try {
            snapshotFlow { ProfileMenu.anchor to state.open.value }.collect { (anchor, open) ->
                if (anchor != null) {
                    MenuMorph.publish(anchor, open)
                    published = anchor
                }
            }
        } finally {
            MenuMorph.clear(published)
        }
    }

    // The same material, ink and grouped rows as the popup menus.
    val accentFill = menuFill()
    val ink = if (accentFill != null) tonalInk(accentFill) else popupContentColor()
    val accent = if (accentFill != null) ink else pageAccent()
    val error = MaterialTheme.colorScheme.error
    val scrim = menuScrimColor()
    val downloads = DownloadSession.state.collectAsStateWithLifecycle()
    val filtered = rememberPlaylistsFilter() != PlaylistsFilter.ALL
    val pageTint = pageAccent()

    val names = mapOf(
        ProfileMenuPage.DOWNLOADS to stringResource(R.string.downloads),
        ProfileMenuPage.DIALS to stringResource(R.string.profile_menu_dials),
        ProfileMenuPage.LIBRARY to stringResource(R.string.library),
        ProfileMenuPage.VIEW to stringResource(R.string.library_view_heading),
        ProfileMenuPage.PODCASTS to stringResource(R.string.podcasts),
        ProfileMenuPage.PROFILE to stringResource(R.string.profile_menu_profile),
    )
    val labels = ProfileMenuLabels(
        tab = { names.getValue(it) },
        settings = stringResource(R.string.settings),
        close = stringResource(R.string.profile_menu_close),
        menu = stringResource(R.string.profile_menu_title),
        expanded = stringResource(R.string.profile_menu_expanded),
    )

    CompositionLocalProvider(LocalGlassUnderlay provides scrim) {
        ProfileMenuLayer(
            state = state,
            anchor = { ProfileMenu.anchor },
            pane = { ProfileMenu.pane },
            insets = WindowInsets.safeDrawing,
            look = ProfileMenuLook(
                scrim = scrim,
                ink = ink,
                accent = accent,
                closeFill = ink.copy(alpha = 0.12f),
            ),
            labels = labels,
            reduceMotion = reduceMotion,
            surface = { shape ->
                if (accentFill != null) Modifier.clip(shape).background(accentFill) else Modifier.popupSurface(shape, hazeState)
            },
            face = { AccountPhoto(account, null) },
            tabIcon = { page ->
                val icon = when (page) {
                    ProfileMenuPage.DOWNLOADS -> when {
                        downloads.value.failed > 0 -> Icons.Rounded.ErrorOutline
                        downloads.value.busy -> Icons.Rounded.ArrowDownward
                        else -> Icons.Rounded.DownloadDone
                    }
                    ProfileMenuPage.DIALS, ProfileMenuPage.PODCASTS -> Icons.Rounded.Apps
                    ProfileMenuPage.LIBRARY -> BitChordIcons.Library
                    ProfileMenuPage.VIEW -> Icons.Rounded.FilterList
                    ProfileMenuPage.PROFILE -> Icons.Rounded.Person
                }
                Icon(icon, contentDescription = null)
            },
            tabModifier = { page ->
                when (page) {
                    ProfileMenuPage.DIALS -> Modifier.tourAnchor(TourTarget.DIAL_MENU)
                    ProfileMenuPage.LIBRARY -> Modifier.tourAnchor(TourTarget.LIBRARY_MENU)
                    else -> Modifier
                }
            },
            // A failed batch is red, and a filtered Playlists page shows it on its tab.
            tint = { page, selected ->
                when {
                    page == ProfileMenuPage.DOWNLOADS && downloads.value.failed > 0 -> error
                    page == ProfileMenuPage.VIEW && filtered -> pageTint
                    else -> lerp(ink, accent, selected)
                }
            },
            onTab = { page ->
                haptics.play(Haptic.Select)
                // Signed out there is no profile to switch: sign in is in Settings.
                if (page == ProfileMenuPage.PROFILE && !signedIn && !viewModel.placeholderOffered()) {
                    if (state.close()) onOpenSettings()
                } else {
                    state.tap(page)
                    if (state.selected == ProfileMenuPage.PROFILE) viewModel.loadChannels()
                }
            },
            onSettings = {
                haptics.play(Haptic.Select)
                if (state.close()) onOpenSettings()
            },
            panel = { page ->
                val segments = segmentedMenuGroups(solid = accentFill != null)
                val content: @Composable () -> Unit = {
                    Column(Modifier.fillMaxWidth().segmentPanel(segments)) {
                        when (page) {
                            ProfileMenuPage.DOWNLOADS -> {
                                // Leaving the list is what marks the batch seen, as closing its card did.
                                DisposableEffect(Unit) { onDispose { DownloadSession.markSeen() } }
                                DownloadList(onDismiss = { state.close() }, modifier = Modifier.fillMaxWidth())
                            }
                            ProfileMenuPage.DIALS -> HomeDialSettings(Modifier.fillMaxWidth())
                            ProfileMenuPage.LIBRARY -> {
                                val source by CustomizationSettings.librarySource.collectAsStateWithLifecycle()
                                LibraryMenuRows(
                                    selected = source,
                                    signedIn = signedIn,
                                    accent = accent,
                                    onSelect = { picked ->
                                        CustomizationSettings.setLibrarySource(picked)
                                        state.close()
                                    },
                                    onOpenHistory = { if (state.close()) onOpenHistory() },
                                    fillWidth = true,
                                )
                            }
                            ProfileMenuPage.VIEW -> {
                                PlaylistsFilterRows(signedIn, fillWidth = true) { picked ->
                                    PlaylistsSource.chosen = picked
                                    state.close()
                                }
                                PlaylistsGridRow()
                            }
                            ProfileMenuPage.PODCASTS -> {
                                PodcastsDialSettings(Modifier.fillMaxWidth())
                                if (signedIn) {
                                    val subscriptions = stringResource(R.string.subscriptions)
                                    SelectorAction(Icons.Rounded.Subscriptions, subscriptions) {
                                        if (state.close()) {
                                            viewModel.openDetail(
                                                browseId = PODCAST_SUBSCRIPTIONS_ID,
                                                title = context.getString(R.string.subscriptions),
                                                subtitle = "",
                                                thumbnailUrl = null,
                                            )
                                        }
                                    }
                                }
                            }
                            ProfileMenuPage.PROFILE -> {
                                var managing by remember { mutableStateOf(false) }
                                AccountProfileRows(
                                    accounts = accounts,
                                    activeAccountId = activeAccountId,
                                    activeProfileId = activeProfileId,
                                    managing = managing,
                                    onToggleManaging = { managing = !managing },
                                    onSelect = { picked, profile ->
                                        if (state.close()) viewModel.selectProfile(picked.accountId, profile.profileId)
                                    },
                                    onAddAccount = { if (state.close()) onAddAccount() },
                                    onRemoveAccount = { picked ->
                                        if (state.close()) viewModel.removeAccount(picked.accountId)
                                    },
                                    onOpenStats = { if (state.close()) onOpenStats() },
                                )
                            }
                        }
                    }
                }
                CompositionLocalProvider(LocalSegmentGroups provides segments) {
                    if (accentFill != null) AccentMenuTheme(accentFill, content) else content()
                }
            },
        )
    }
}

/** The Playlists grid's thumbnail size, which the bar's second button switched. */
@Composable
private fun PlaylistsGridRow() {
    val haptics = rememberHaptics()
    val next = rememberPlaylistsGridSize().other
    val large = next == com.music.bitchord.data.settings.GridSize.LARGE
    SelectorAction(
        // The layout a tap gives.
        if (large) BitChordIcons.GridView else Icons.Rounded.Apps,
        stringResource(if (large) R.string.grid_show_large else R.string.grid_show_small),
    ) {
        haptics.play(Haptic.Select)
        CustomizationSettings.setPlaylistsGridColumns(next.columns)
    }
}
