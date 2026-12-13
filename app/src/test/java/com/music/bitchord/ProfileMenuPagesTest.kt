package com.music.bitchord

import com.music.bitchord.data.settings.NavPage
import com.music.bitchord.ui.components.profileMenuFirstPanel
import com.music.bitchord.ui.components.profileMenuPages
import com.music.bitchord.ui.profilemenu.ProfileMenuPage.DIALS
import com.music.bitchord.ui.profilemenu.ProfileMenuPage.DOWNLOADS
import com.music.bitchord.ui.profilemenu.ProfileMenuPage.LIBRARY
import com.music.bitchord.ui.profilemenu.ProfileMenuPage.PODCASTS
import com.music.bitchord.ui.profilemenu.ProfileMenuPage.PROFILE
import com.music.bitchord.ui.profilemenu.ProfileMenuPage.VIEW
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which tabs the profile menu has on each main page. */
class ProfileMenuPagesTest {

    @Test
    fun eachMainPageHasItsOwnTabBeforeTheProfile() {
        assertEquals(listOf(DIALS, PROFILE), profileMenuPages(NavPage.HOME.id, downloads = false))
        assertEquals(listOf(LIBRARY, PROFILE), profileMenuPages(NavPage.LIBRARY.id, downloads = false))
        assertEquals(listOf(VIEW, PROFILE), profileMenuPages(NavPage.PLAYLISTS.id, downloads = false))
        assertEquals(listOf(PODCASTS, PROFILE), profileMenuPages(NavPage.PODCASTS.id, downloads = false))
    }

    /** Explore and Search have no page settings. */
    @Test
    fun aPageWithoutSettingsHasTheProfileAlone() {
        assertEquals(listOf(PROFILE), profileMenuPages(NavPage.EXPLORE.id, downloads = false))
        assertEquals(listOf(PROFILE), profileMenuPages(NavPage.SEARCH.id, downloads = false))
    }

    @Test
    fun theMenuOpensOnThePagesOwnPanel() {
        fun first(page: NavPage, downloads: Boolean = false) =
            profileMenuFirstPanel(profileMenuPages(page.id, downloads))

        assertEquals(DIALS, first(NavPage.HOME))
        assertEquals(LIBRARY, first(NavPage.LIBRARY))
        assertEquals(VIEW, first(NavPage.PLAYLISTS))
        assertEquals(PODCASTS, first(NavPage.PODCASTS))
        // No settings of their own: the row alone, the profile not opened unasked.
        assertNull(first(NavPage.EXPLORE))
        assertNull(first(NavPage.SEARCH))
        // A batch of downloads leads the row and does not take the panel.
        assertEquals(DIALS, first(NavPage.HOME, downloads = true))
        assertNull(first(NavPage.SEARCH, downloads = true))
    }

    @Test
    fun aBatchOfDownloadsLeads() {
        assertEquals(listOf(DOWNLOADS, DIALS, PROFILE), profileMenuPages(NavPage.HOME.id, downloads = true))
        assertEquals(listOf(DOWNLOADS, PROFILE), profileMenuPages(NavPage.SEARCH.id, downloads = true))
    }
}
