package com.music.bitchord.connect

import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectHostClientTest {

    private val hostId = "22222222-aaaa-bbbb-cccc-000000000002"
    private val hostKey = SoftwareConnectKey.generate()

    private class FakePlayer : HostPlayer {
        @Volatile var sink: HostSink? = null
        @Volatile var state = WireState(rev = 1, playing = true, positionMs = 5_000, durationMs = 200_000, index = 0, entryId = "e0")
        @Volatile var queue = WireQueue(queueRev = 1, total = 1, songs = listOf(WireSong(videoId = "v0", title = "One", queueEntryId = "e0")))
        val commands = CopyOnWriteArrayList<WireCommand>()
        @Volatile var answer: (WireCommand) -> WireResult = { WireResult(it.id, true) }
        override fun attach(sink: HostSink) { this.sink = sink }
        override fun detach() { sink = null }
        override fun currentState() = state
        override fun currentQueue() = queue
        override fun execute(command: WireCommand, reply: (WireResult) -> Unit) {
            commands += command
            reply(answer(command))
        }
    }

    private val player = FakePlayer()
    private val hosts = mutableListOf<ConnectHost>()
    private val clients = mutableListOf<ConnectClient>()

    @After fun cleanUp() {
        clients.forEach { it.close() }
        hosts.forEach { it.stop() }
    }

    private class Peer(val id: String, val key: SoftwareConnectKey)

    private fun newPeer(n: Int) = Peer("%08d-aaaa-bbbb-cccc-0000000000%02d".format(n, n), SoftwareConnectKey.generate())

    private fun startHost(
        trusted: List<Peer>,
        busy: () -> Boolean = { false },
        maxControllers: Int = 4,
        handshakeMs: Long = 3_000,
    ): ConnectHost {
        val byId = trusted.associate { it.id to it.key.publicKey }
        val host = ConnectHost(
            myId = hostId, myKey = hostKey, keyOf = { byId[it] }, player = player,
            welcome = { WireWelcome(name = "Tablet", appVersion = "test", caps = listOf("transport")) },
            addressOk = { true }, busy = busy, handshakeMs = handshakeMs, maxControllers = maxControllers,
        )
        host.start(0)
        hosts += host
        return host
    }

    private fun client(host: ConnectHost, me: Peer, lostMs: Int = 20_000, pingMs: Long = 6_000): ConnectClient {
        val c = ConnectClient(
            peerId = hostId, host = "127.0.0.1", port = host.port, myId = me.id, myKey = me.key,
            keyOf = { if (it == hostId) hostKey.publicKey else null }, lostMs = lostMs, pingMs = pingMs,
        )
        clients += c
        c.start()
        return c
    }

    private fun await(what: String, ms: Long = 5_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (check()) return
            Thread.sleep(20)
        }
        throw AssertionError("Timed out waiting for $what")
    }

    @Test fun theStateAndQueueArrive() {
        val me = newPeer(1)
        val c = client(startHost(listOf(me)), me)
        await("state") { c.snapshot.value.state != null && c.snapshot.value.queue != null }
        assertEquals(ClientStatus.Ready, c.status.value)
        assertEquals("Tablet", c.snapshot.value.welcome?.name)
        assertEquals(5_000L, c.snapshot.value.state!!.positionMs)
        assertEquals("One", c.snapshot.value.queue!!.songs.single().title)
    }

    @Test fun aChangeOnTheHostArrivesWithinASecond() {
        val me = newPeer(1)
        val host = startHost(listOf(me))
        val c = client(host, me)
        await("state") { c.snapshot.value.state != null }
        player.state = player.state.copy(rev = 2, playing = false)
        player.sink!!.stateChanged()
        await("new state", 1_000) { c.snapshot.value.state?.playing == false }
    }

    @Test fun eachCommandReachesTheHostAndIsAnswered() {
        val me = newPeer(1)
        val c = client(startHost(listOf(me)), me)
        await("ready") { c.status.value == ClientStatus.Ready }
        val result = c.send(WireCommand(name = ConnectCommands.SEEK, positionMs = 42_000)).get()
        assertTrue(result.ok)
        assertEquals(ConnectCommands.SEEK, player.commands.single().name)
        assertEquals(42_000L, player.commands.single().positionMs)
    }

    @Test fun aStaleEntryIsRefusedAndAFreshQueueFollows() {
        val me = newPeer(1)
        val c = client(startHost(listOf(me)), me)
        await("queue") { c.snapshot.value.queue != null }
        player.queue = WireQueue(queueRev = 2, total = 1, songs = listOf(WireSong(videoId = "v9", title = "New", queueEntryId = "e9")))
        player.answer = { WireResult(it.id, false, "stale") }
        val result = c.send(WireCommand(name = ConnectCommands.JUMP, index = 0, entryId = "e0")).get()
        assertFalse(result.ok)
        assertEquals("stale", result.reason)
        await("fresh queue") { c.snapshot.value.queue?.queueRev == 2L }
    }

    @Test fun aLockedHostRefuses() {
        val me = newPeer(1)
        val c = client(startHost(listOf(me)), me)
        await("ready") { c.status.value == ClientStatus.Ready }
        player.answer = { WireResult(it.id, false, "locked") }
        assertEquals("locked", c.send(WireCommand(name = ConnectCommands.PAUSE)).get().reason)
    }

    @Test fun theFifthControllerIsRefused() {
        val peers = (1..5).map(::newPeer)
        val host = startHost(peers, maxControllers = 4)
        val ok = peers.take(4).map { client(host, it) }
        ok.forEach { c -> await("ready") { c.status.value == ClientStatus.Ready } }
        await("4 sessions") { host.controllerCount == 4 }
        val fifth = client(host, peers[4])
        await("closed") { fifth.status.value is ClientStatus.Closed }
        assertEquals(4, host.controllerCount)
    }

    @Test fun byeOnSwitchOff() {
        val me = newPeer(1)
        val host = startHost(listOf(me))
        val c = client(host, me)
        await("ready") { c.status.value == ClientStatus.Ready }
        host.stop("off")
        await("bye") { c.status.value is ClientStatus.Closed }
        assertEquals(ClientStatus.Closed("off"), c.status.value)
    }

    @Test fun aBusyHostSaysBusy() {
        val me = newPeer(1)
        val c = client(startHost(listOf(me), busy = { true }), me)
        await("closed") { c.status.value is ClientStatus.Closed }
        assertEquals(ClientStatus.Closed("busy"), c.status.value)
    }

    @Test fun anUntrustedDeviceGetsNothing() {
        val trusted = newPeer(1)
        val stranger = newPeer(2)
        val host = startHost(listOf(trusted))
        val c = client(host, stranger)
        await("closed") { c.status.value is ClientStatus.Closed }
        assertNull(c.snapshot.value.state)
        assertEquals(0, host.controllerCount)
    }

    @Test fun aLostLinkIsFoundAfterSilence() {
        val me = newPeer(1)
        val host = startHost(listOf(me))
        // A client that waits only 600 ms and never pings: the host's next heartbeat is seconds away.
        val c = client(host, me, lostMs = 600, pingMs = 60_000)
        await("ready") { c.status.value == ClientStatus.Ready }
        await("lost", 3_000) { c.status.value is ClientStatus.Closed }
        assertEquals(ClientStatus.Closed("lost"), c.status.value)
    }

    @Test fun aDeviceSwitchedOffIsDropped() {
        val me = newPeer(1)
        val host = startHost(listOf(me))
        val c = client(host, me)
        await("ready") { c.status.value == ClientStatus.Ready }
        host.drop(me.id)
        await("closed") { c.status.value is ClientStatus.Closed }
    }

    @Test fun fiveFailedHandshakesBanTheAddress() {
        val trusted = newPeer(1)
        val host = startHost(listOf(trusted))
        repeat(5) {
            // A stranger's hello: the handshake fails.
            val c = client(host, newPeer(10 + it))
            await("closed") { c.status.value is ClientStatus.Closed }
        }
        // The good device is now put out too: the ban is by address.
        val good = client(host, trusted)
        await("closed") { good.status.value is ClientStatus.Closed }
        assertNull(good.snapshot.value.state)
    }

    @Test fun aSocketThatSaysNothingDoesNotHoldTheHost() {
        val me = newPeer(1)
        val host = startHost(listOf(me), handshakeMs = 400)
        val silent = Socket(InetAddress.getByName("127.0.0.1"), host.port)
        val c = client(host, me)
        await("ready") { c.status.value == ClientStatus.Ready }
        silent.close()
        assertNotNull(c.snapshot.value)
    }
}
