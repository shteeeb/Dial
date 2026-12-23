package com.music.bitchord

import com.music.bitchord.auth.GoogleAccountSession
import com.music.bitchord.auth.YouTubeProfile
import com.music.bitchord.auth.keptAccount
import com.music.bitchord.auth.savedAccount
import com.music.bitchord.data.model.Account
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The account photo that stays when YouTube does not answer (issue 236). */
class KeptAccountTest {
    private val profile = YouTubeProfile(profileId = "p1", name = "Sam", handle = "sam@example.com", avatar = "https://a/1")
    private val session = GoogleAccountSession(accountId = "a", cookie = "c", profiles = listOf(profile))
    private val kept = Account("Sam", "sam@example.com", "https://a/1")

    @Test
    fun `the stored profile stands for the account`() {
        assertEquals(kept, savedAccount(session, "p1"))
        assertNull(savedAccount(session, "p2"))
        assertNull(savedAccount(null, "p1"))
        val unknown = session.copy(profiles = listOf(profile.copy(name = "", avatar = null)))
        assertNull(savedAccount(unknown, "p1"))
    }

    @Test
    fun `a failed read keeps what is known`() {
        assertEquals(kept, keptAccount(null, kept))
        assertNull(keptAccount(null, null))
    }

    @Test
    fun `an answer with no photo keeps the known photo`() {
        val fresh = Account("Sam S", "sam@example.com", null)
        assertEquals(fresh.copy(thumbnailUrl = "https://a/1"), keptAccount(fresh, kept))
        assertEquals(fresh, keptAccount(fresh, null))
    }

    @Test
    fun `a new photo replaces the old one`() {
        val fresh = kept.copy(thumbnailUrl = "https://a/2")
        assertEquals(fresh, keptAccount(fresh, kept))
    }
}
