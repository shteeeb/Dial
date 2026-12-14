package com.music.bitchord.connect

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectRulesTest {

    // Table 6.1: the look.
    @Test fun lookIsHiddenWhenOffOrWithoutDevices() {
        assertEquals(ConnectLook.HIDDEN, ConnectRules.look(false, 2, true, false, false))
        assertEquals(ConnectLook.HIDDEN, ConnectRules.look(true, 0, true, false, false))
    }
    @Test fun lookIsHiddenWhenNothingIsFound() = assertEquals(ConnectLook.HIDDEN, ConnectRules.look(true, 1, false, false, false))
    @Test fun attachedStaysEvenIfNothingIsFound() = assertEquals(ConnectLook.ATTACHED, ConnectRules.look(true, 1, false, false, true))
    @Test fun aFoundDeviceIsHeldForFiveSeconds() {
        assertTrue(ConnectRules.heldFound(1_000L, 1_000L + 4_900L))
        assertTrue(ConnectRules.heldFound(1_000L, 1_000L + ConnectRules.FOUND_HOLD_MS))
        assertFalse(ConnectRules.heldFound(1_000L, 1_000L + ConnectRules.FOUND_HOLD_MS + 1))
        assertFalse(ConnectRules.heldFound(null, 5_000L))
        assertFalse(ConnectRules.heldFound(9_000L, 1_000L)) // a clock that went back holds nothing
    }
    @Test fun takeOverKeepsPlayableSongsAndTheCurrentOne() {
        val plan = ConnectRules.takeOver(listOf(true, false, true, true), current = 2, positionMs = 12_345, hostPlaying = true)!!
        assertEquals(listOf(0, 2, 3), plan.keep)
        assertEquals(1, plan.startIndex)
        assertEquals(12_345L, plan.positionMs)
        assertTrue(plan.play)
    }
    @Test fun takeOverFromAPausedHostIsPaused() {
        val plan = ConnectRules.takeOver(listOf(true, true), current = 0, positionMs = -5, hostPlaying = false)!!
        assertFalse(plan.play)
        assertEquals(0L, plan.positionMs)
    }
    @Test fun takeOverIsNullWhenTheCurrentSongOnlyPlaysOnTheHost() {
        assertNull(ConnectRules.takeOver(listOf(true, false), current = 1, positionMs = 0, hostPlaying = true))
        assertNull(ConnectRules.takeOver(listOf(true), current = 3, positionMs = 0, hostPlaying = true))
        assertNull(ConnectRules.takeOver(emptyList(), current = 0, positionMs = 0, hostPlaying = true))
    }
    @Test fun lookIsIdleWhenADeviceIsFound() = assertEquals(ConnectLook.IDLE, ConnectRules.look(true, 1, true, false, false))
    @Test fun lookIsConnectingWithASpinner() = assertEquals(ConnectLook.CONNECTING, ConnectRules.look(true, 1, true, true, false))
    @Test fun lookIsAttached() = assertEquals(ConnectLook.ATTACHED, ConnectRules.look(true, 1, true, false, true))

    // Table 6.1: the tap.
    @Test fun oneDeviceNotFoundGivesAToast() = assertEquals(ConnectTap.TOAST_NOT_FOUND, ConnectRules.tap(1, false, false, false))
    @Test fun oneDeviceFoundAttaches() = assertEquals(ConnectTap.ATTACH, ConnectRules.tap(1, true, false, false))
    @Test fun oneDeviceAttachedDetaches() = assertEquals(ConnectTap.DETACH, ConnectRules.tap(1, true, false, true))
    @Test fun twoOrMoreOpenTheChooser() {
        assertEquals(ConnectTap.OPEN_CHOOSER, ConnectRules.tap(2, false, false, false))
        assertEquals(ConnectTap.OPEN_CHOOSER, ConnectRules.tap(3, true, false, true))
    }
    @Test fun connectingTapDoesNothingWithOneDevice() = assertEquals(ConnectTap.NOTHING, ConnectRules.tap(1, true, true, false))

    // Table 6.2: auto-attach.
    private fun auto(
        show: Boolean = true, screen: Boolean = true, ready: Boolean = false, cast: Boolean = false, party: Boolean = false,
        hosts: List<ConnectRules.HostView> = listOf(ConnectRules.HostView("a", true, true)),
        recent: Boolean = false,
    ) = ConnectRules.autoAttach(show, screen, ready, cast, party, hosts) { recent }

    @Test fun autoAttachesToTheOnePlayingHost() = assertEquals("a", auto())
    @Test fun noAutoAttachWhenSettingIsOff() = assertNull(auto(show = false))
    @Test fun noAutoAttachOffScreen() = assertNull(auto(screen = false))
    @Test fun noAutoAttachWhileThisDevicePlays() = assertNull(auto(ready = true))
    @Test fun noAutoAttachWhileCasting() = assertNull(auto(cast = true))
    @Test fun noAutoAttachInAParty() = assertNull(auto(party = true))
    @Test fun noAutoAttachToAPausedHost() = assertNull(auto(hosts = listOf(ConnectRules.HostView("a", true, false))))
    @Test fun noAutoAttachWhenTwoHostsPlay() =
        assertNull(auto(hosts = listOf(ConnectRules.HostView("a", true, true), ConnectRules.HostView("b", true, true))))
    @Test fun anAbsentHostDoesNotCount() = assertNull(auto(hosts = listOf(ConnectRules.HostView("a", false, true))))
    @Test fun noAutoAttachAfterTheUserSaidNo() = assertNull(auto(recent = true))

    @Test fun localAddressCheck() {
        fun ok(text: String) = ConnectRules.isLocalAddress(InetAddress.getByName(text))
        assertTrue(ok("10.1.2.3"))
        assertTrue(ok("172.16.0.1"))
        assertTrue(ok("172.31.255.1"))
        assertFalse(ok("172.32.0.1"))
        assertFalse(ok("172.15.0.1"))
        assertTrue(ok("192.168.50.222"))
        assertFalse(ok("192.169.0.1"))
        assertTrue(ok("169.254.3.4"))
        assertFalse(ok("8.8.8.8"))
        assertFalse(ok("127.0.0.1"))
        assertTrue(ok("fe80::1"))
        assertTrue(ok("fd12:3456::1"))
        assertTrue(ok("fc00::1"))
        assertFalse(ok("2001:db8::1"))
        assertFalse(ok("::1"))
    }

    @Test fun positionStandsStillWhilePaused() =
        assertEquals(5_000L, ConnectRules.positionAt(5_000, 1_000, 9_000, 1f, false, 200_000))
    @Test fun positionMovesWhilePlaying() =
        assertEquals(7_000L, ConnectRules.positionAt(5_000, 1_000, 3_000, 1f, true, 200_000))
    @Test fun positionFollowsSpeed() =
        assertEquals(7_500L, ConnectRules.positionAt(5_000, 1_000, 3_000, 1.25f, true, 200_000))
    @Test fun positionDoesNotGoBackWhenTheClockJumps() =
        assertEquals(5_000L, ConnectRules.positionAt(5_000, 10_000, 3_000, 1f, true, 200_000))
    @Test fun positionStopsAtTheEnd() =
        assertEquals(200_000L, ConnectRules.positionAt(199_000, 0, 60_000, 1f, true, 200_000))

    @Test fun deviceStatus() {
        assertEquals(ConnectRules.DeviceStatus.NOT_FOUND, ConnectRules.deviceStatus(false, false, false))
        assertEquals(ConnectRules.DeviceStatus.CONNECTING, ConnectRules.deviceStatus(true, false, false))
        assertEquals(ConnectRules.DeviceStatus.PLAYING, ConnectRules.deviceStatus(true, true, true))
        assertEquals(ConnectRules.DeviceStatus.PAUSED, ConnectRules.deviceStatus(true, true, false))
    }

    @Test fun unreachableDeviceSaysSo() {
        assertEquals(ConnectRules.DeviceStatus.UNREACHABLE, ConnectRules.deviceStatus(true, false, false, unreachable = true))
        assertEquals(ConnectRules.DeviceStatus.NOT_FOUND, ConnectRules.deviceStatus(false, false, false, unreachable = true))
        assertEquals(ConnectRules.DeviceStatus.PAUSED, ConnectRules.deviceStatus(true, true, false, unreachable = true))
    }

    private val all = List(6) { true }

    @Test fun aPlayingDeviceMovesItsQueueOnAManualAttach() {
        val plan = ConnectRules.attachPlan(true, true, false, false, all, current = 2)
        assertEquals(ConnectRules.AttachKind.MOVE, plan.kind)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), plan.keep)
        assertEquals(2, plan.startIndex)
    }

    @Test fun aPausedDeviceShowsTheHostQueue() =
        assertEquals(ConnectRules.AttachKind.MIRROR, ConnectRules.attachPlan(true, false, false, false, all, 2).kind)

    @Test fun autoAttachNeverMovesTheQueue() =
        assertEquals(ConnectRules.AttachKind.MIRROR, ConnectRules.attachPlan(false, true, false, false, all, 2).kind)

    @Test fun castingOrAPartyKeepsTheQueue() {
        assertEquals(ConnectRules.AttachKind.MIRROR, ConnectRules.attachPlan(true, true, true, false, all, 2).kind)
        assertEquals(ConnectRules.AttachKind.MIRROR, ConnectRules.attachPlan(true, true, false, true, all, 2).kind)
    }

    @Test fun anEmptyQueueOrABadIndexMovesNothing() {
        assertEquals(ConnectRules.AttachKind.MIRROR, ConnectRules.attachPlan(true, true, false, false, emptyList(), 0).kind)
        assertEquals(ConnectRules.AttachKind.MIRROR, ConnectRules.attachPlan(true, true, false, false, all, 9).kind)
    }

    @Test fun aCurrentSongOnlyOnThisDeviceDoesNotMove() =
        assertEquals(ConnectRules.AttachKind.DEVICE_ONLY, ConnectRules.attachPlan(true, true, false, false, listOf(true, false, true), 1).kind)

    @Test fun deviceOnlySongsAreLeftOutAndTheStartIndexFollows() {
        val plan = ConnectRules.attachPlan(true, true, false, false, listOf(false, true, false, true, true), current = 3)
        assertEquals(listOf(1, 3, 4), plan.keep)
        assertEquals(1, plan.startIndex)
    }

    @Test fun onlyAWindowAroundTheCurrentSongIsSent() {
        val plan = ConnectRules.attachPlan(true, true, false, false, List(1000) { true }, current = 500, before = 10, after = 20)
        assertEquals(31, plan.keep.size)
        assertEquals(490, plan.keep.first())
        assertEquals(520, plan.keep.last())
        assertEquals(10, plan.startIndex)
    }
}
