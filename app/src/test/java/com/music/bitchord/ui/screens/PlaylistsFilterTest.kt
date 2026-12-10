package com.music.bitchord.ui.screens

import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.ui.components.PlaylistsFilter
import com.music.bitchord.ui.components.effectivePlaylistsFilter
import com.music.bitchord.ui.components.playlistsFilterChoices
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Playlists page's filter: what it offers and what each choice shows. */
class PlaylistsFilterTest {
    private fun card(name: String) = ShelfItem(name, "", null, null, name)

    @Test
    fun aServiceIsOfferedOnlyOnceItIsThere() {
        assertEquals(
            listOf(PlaylistsFilter.ALL, PlaylistsFilter.YOUTUBE_MUSIC, PlaylistsFilter.LOCAL),
            playlistsFilterChoices(spotify = false, plex = false, jellyfin = false),
        )
        assertEquals(PlaylistsFilter.entries.toList(), playlistsFilterChoices(spotify = true, plex = true, jellyfin = true))
        assertEquals(
            listOf(PlaylistsFilter.ALL, PlaylistsFilter.YOUTUBE_MUSIC, PlaylistsFilter.PLEX, PlaylistsFilter.LOCAL),
            playlistsFilterChoices(spotify = false, plex = true, jellyfin = false),
        )
    }

    @Test
    fun aServiceThatSignedOutGivesAllAgain() {
        val without = playlistsFilterChoices(spotify = false, plex = false, jellyfin = false)
        assertEquals(PlaylistsFilter.ALL, effectivePlaylistsFilter(PlaylistsFilter.SPOTIFY, without))
        assertEquals(PlaylistsFilter.LOCAL, effectivePlaylistsFilter(PlaylistsFilter.LOCAL, without))
    }

    @Test
    fun allHasEveryListOfThePageAndAFilterOnlyItsOwn() {
        val youTube = listOf(card("yt"))
        val device = listOf(card("device"))
        val pinned = listOf(card("pinned"))
        fun shown(filter: PlaylistsFilter) = ownPlaylists(filter, youTube, device, pinned).map { it.title }
        assertEquals(listOf("yt", "device", "pinned"), shown(PlaylistsFilter.ALL))
        assertEquals(listOf("yt"), shown(PlaylistsFilter.YOUTUBE_MUSIC))
        assertEquals(listOf("device"), shown(PlaylistsFilter.LOCAL))
    }
}
