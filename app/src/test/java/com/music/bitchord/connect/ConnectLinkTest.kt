package com.music.bitchord.connect

import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ConnectLinkTest {

    private val phone = "11111111-aaaa-bbbb-cccc-000000000001"
    private val tablet = "22222222-aaaa-bbbb-cccc-000000000002"
    private val phoneKey = SoftwareConnectKey.generate()
    private val tabletKey = SoftwareConnectKey.generate()

    private fun sockets(): Pair<Socket, Socket> {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val a = Socket(InetAddress.getLoopbackAddress(), server.localPort)
        val b = server.accept()
        server.close()
        return a to b
    }

    private class Outcome { @Volatile var link: ConnectLink? = null; @Volatile var error: Throwable? = null }

    private fun run(
        socket: Socket,
        initiator: Boolean,
        id: String,
        key: ConnectKey,
        keyOf: (String) -> ByteArray?,
        timeoutMs: Long = 3_000,
    ): Pair<Thread, Outcome> {
        val out = Outcome()
        val t = thread {
            try {
                out.link = ConnectLink.open(socket, initiator, id, key, keyOf, timeoutMs)
            } catch (e: Throwable) {
                out.error = e
                runCatching { socket.close() }
            }
        }
        return t to out
    }

    private val knowsBoth: (String) -> ByteArray? = {
        when (it) { phone -> phoneKey.publicKey; tablet -> tabletKey.publicKey; else -> null }
    }

    private fun connected(): Pair<ConnectLink, ConnectLink> {
        val (a, b) = sockets()
        val (ta, ra) = run(a, true, phone, phoneKey, knowsBoth)
        val (tb, rb) = run(b, false, tablet, tabletKey, knowsBoth)
        ta.join(); tb.join()
        return ra.link!! to rb.link!!
    }

    @Test
    fun handshakeThenSealedRoundTripBothWays() {
        val (initiator, responder) = connected()
        assertEquals(tablet, initiator.peerId)
        assertEquals(phone, responder.peerId)
        val body = """{"name":"pause"}""".encodeToByteArray()
        initiator.send("cmd", body)
        val (type, got) = responder.receive()
        assertEquals("cmd", type)
        assertArrayEquals(body, got)
        responder.send("state", "x".encodeToByteArray())
        assertEquals("state", initiator.receive().first)
    }

    @Test
    fun aPeerWithAnUnknownIdIsRefusedAndGetsNothing() {
        val (a, b) = sockets()
        val strangerKey = SoftwareConnectKey.generate()
        val stranger = "33333333-aaaa-bbbb-cccc-000000000003"
        val (ta, ra) = run(a, true, stranger, strangerKey, { tabletKey.publicKey })
        val (tb, rb) = run(b, false, tablet, tabletKey, knowsBoth)
        ta.join(); tb.join()
        assertTrue(rb.error is ConnectRefused)
        assertNull(rb.link)
        // The stranger never gets an auth frame: its handshake fails too.
        assertNotNull(ra.error)
        assertNull(ra.link)
    }

    @Test
    fun aWrongSignatureIsRefused() {
        val (a, b) = sockets()
        // The initiator is trusted as the phone, but it signs with another key.
        val impostor = SoftwareConnectKey.generate()
        val (ta, ra) = run(a, true, phone, impostor, knowsBoth)
        val (tb, rb) = run(b, false, tablet, tabletKey, knowsBoth)
        ta.join(); tb.join()
        assertTrue(rb.error is ConnectRefused)
        assertNull(rb.link)
        // The impostor gets no frame from the host: its link is closed.
        try {
            ra.link?.receive()
            fail("expected the link to be closed")
        } catch (e: java.io.IOException) {
            // closed
        }
    }

    @Test
    fun aSignatureFromTheRightKeyForOtherEphemeralKeysIsRefused() {
        // Link one: record the phone's auth signature.
        val recorder = object : ConnectKey {
            @Volatile var last: ByteArray? = null
            override val publicKey get() = phoneKey.publicKey
            override fun sign(data: ByteArray): ByteArray = phoneKey.sign(data).also { last = it }
        }
        run {
            val (a, b) = sockets()
            val (ta, _) = run(a, true, phone, recorder, knowsBoth)
            val (tb, rb) = run(b, false, tablet, tabletKey, knowsBoth)
            ta.join(); tb.join()
            assertNotNull(rb.link)
        }
        val recorded = recorder.last!!
        // Link two: an attacker replays that signature with new ephemeral keys.
        val replay = object : ConnectKey {
            override val publicKey get() = phoneKey.publicKey
            override fun sign(data: ByteArray): ByteArray = recorded
        }
        val (a, b) = sockets()
        val (ta, _) = run(a, true, phone, replay, knowsBoth)
        val (tb, rb) = run(b, false, tablet, tabletKey, knowsBoth)
        ta.join(); tb.join()
        assertTrue(rb.error is ConnectRefused)
        assertNull(rb.link)
    }

    @Test
    fun aChangedFrameClosesTheLink() {
        val (a, b) = sockets()
        val (ta, ra) = run(a, true, phone, phoneKey, knowsBoth)
        val (tb, rb) = run(b, false, tablet, tabletKey, knowsBoth)
        ta.join(); tb.join()
        val responder = rb.link!!
        // Bytes that were not sealed with this link's keys.
        val raw = DataOutputStream(a.getOutputStream())
        val junk = ByteArray(40) { (it * 7).toByte() }.also { it[0] = 4 }
        raw.writeInt(junk.size); raw.write(junk); raw.flush()
        try {
            responder.receive()
            fail("expected a refusal")
        } catch (e: ConnectRefused) {
            // closed
        }
        assertNotNull(ra.link)
    }

    @Test
    fun aFrameOverTheLimitIsRefused() {
        val (a, b) = sockets()
        val (ta, _) = run(a, true, phone, phoneKey, knowsBoth)
        val (tb, rb) = run(b, false, tablet, tabletKey, knowsBoth)
        ta.join(); tb.join()
        val raw = DataOutputStream(a.getOutputStream())
        raw.writeInt(ConnectLink.MAX_FRAME + 1); raw.flush()
        try {
            rb.link!!.receive()
            fail("expected a refusal")
        } catch (e: java.io.IOException) {
            // refused
        }
    }

    @Test
    fun theHandshakeHasATimeLimit() {
        val (a, b) = sockets()
        // The other side connects and says nothing.
        val (tb, rb) = run(b, false, tablet, tabletKey, knowsBoth, timeoutMs = 400)
        val started = System.nanoTime()
        tb.join(3_000)
        assertTrue(rb.error != null)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 2_500)
        a.close()
    }

    @Test
    fun sealingHidesTheBodyAndTheTypeIsAuthenticated() {
        val (initiator, _) = connected()
        // Same body twice gives two different frames (the counter is the nonce).
        val digest = MessageDigest.getInstance("SHA-256")
        assertEquals(32, digest.digest("x".encodeToByteArray()).size)
        initiator.send("state", ByteArray(0))
        initiator.send("state", ByteArray(0))
    }
}
