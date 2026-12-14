package com.music.bitchord.playback

import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the radio's restart snapshot commit is sent again (DIAL-001 second review, finding 2). */
class RadioCommitRetryTest {
    private fun answers(vararg codes: Int): Pair<MutableList<Int>, suspend () -> Int> {
        val sent = mutableListOf<Int>()
        var next = 0
        return sent to { codes[next++].also { sent += it } }
    }

    @Test
    fun `success first time is sent once`() = runBlocking {
        val (sent, send) = answers(SessionResult.RESULT_SUCCESS)
        assertTrue(commitWithRetry(2, { true }, send))
        assertEquals(1, sent.size)
    }

    @Test
    fun `an IO error is tried again`() = runBlocking {
        val (sent, send) = answers(SessionError.ERROR_IO, SessionResult.RESULT_SUCCESS)
        assertTrue(commitWithRetry(2, { true }, send))
        assertEquals(2, sent.size)
    }

    @Test
    fun `two IO errors give up after the tries`() = runBlocking {
        val (sent, send) = answers(SessionError.ERROR_IO, SessionError.ERROR_IO)
        assertFalse(commitWithRetry(2, { true }, send))
        assertEquals(2, sent.size)
    }

    @Test
    fun `other errors are not tried again`() = runBlocking {
        for (code in listOf(SessionError.ERROR_SESSION_DISCONNECTED, SessionError.ERROR_NOT_SUPPORTED, SessionError.ERROR_UNKNOWN)) {
            val (sent, send) = answers(code, SessionResult.RESULT_SUCCESS)
            assertFalse(commitWithRetry(2, { true }, send))
            assertEquals(1, sent.size)
        }
    }

    @Test
    fun `a newer play request during the retry stops it`() = runBlocking {
        var current = true
        val sent = mutableListOf<Int>()
        val send: suspend () -> Int = {
            sent += 1
            // The newer request arrives while the first write is on its way.
            current = false
            SessionError.ERROR_IO
        }
        assertFalse(commitWithRetry(2, { current }, send))
        assertEquals("the older queue is not written again", 1, sent.size)
    }
}
