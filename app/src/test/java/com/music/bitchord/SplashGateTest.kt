package com.music.bitchord

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the system splash may go: see [splashGateReady] (DIAL-003). */
class SplashGateTest {
    @Test
    fun homeWaitsForTheFeedAndTheDialArt() {
        assertFalse(splashGateReady(homeStart = true, timedOut = false, homeLoaded = false, dialArtReady = false))
        assertFalse(splashGateReady(homeStart = true, timedOut = false, homeLoaded = true, dialArtReady = false))
        assertFalse(splashGateReady(homeStart = true, timedOut = false, homeLoaded = false, dialArtReady = true))
        assertTrue(splashGateReady(homeStart = true, timedOut = false, homeLoaded = true, dialArtReady = true))
    }

    @Test
    fun aFeedOrArtThatNeverArrivesStillLetsTheSplashGoAtTheTimeout() {
        // Offline with nothing cached, or art that never loads: the timeout opens it.
        assertTrue(splashGateReady(homeStart = true, timedOut = true, homeLoaded = false, dialArtReady = false))
        assertTrue(splashGateReady(homeStart = true, timedOut = true, homeLoaded = true, dialArtReady = false))
    }

    @Test
    fun anotherStartPageDoesNotWaitForHome() {
        assertTrue(splashGateReady(homeStart = false, timedOut = false, homeLoaded = false, dialArtReady = false))
    }

    @Test
    fun theTimerChangesNothingOnceTheGateIsReady() {
        // What the derived read relies on: the write at five seconds, after
        // Home is ready, gives the same answer, so nothing is composed again.
        val before = splashGateReady(homeStart = true, timedOut = false, homeLoaded = true, dialArtReady = true)
        val after = splashGateReady(homeStart = true, timedOut = true, homeLoaded = true, dialArtReady = true)
        assertTrue(before && after)
    }
}
