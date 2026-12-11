package com.music.bitchord.connect

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** What the controller last heard from one host. */
data class ConnectSnapshot(
    val welcome: WireWelcome? = null,
    val state: WireState? = null,
    /** When [state] arrived, by the local clock. */
    val stateAt: Long = 0,
    val queue: WireQueue? = null,
)

/** Where a link to one host is. */
sealed interface ClientStatus {
    data object Connecting : ClientStatus
    data object Ready : ClientStatus

    /** [reason] is the host's `bye` reason, or "lost" / "refused" / "closed". */
    data class Closed(val reason: String) : ClientStatus
}

/**
 * One link from this device (the controller) to one host. Pure JVM. The
 * state arrives as frames; commands go out and are answered with a `result`.
 * It does not reconnect by itself: [DialConnect] makes a new client.
 */
class ConnectClient(
    val peerId: String,
    private val host: String,
    private val port: Int,
    private val myId: String,
    private val myKey: ConnectKey,
    private val keyOf: (String) -> ByteArray?,
    private val now: () -> Long = System::currentTimeMillis,
    private val handshakeMs: Long = ConnectLink.HANDSHAKE_MS,
    /** No frame for this long means the link is lost. */
    private val lostMs: Int = 20_000,
    private val pingMs: Long = 6_000,
    private val log: (String) -> Unit = {},
) {
    private val _status = MutableStateFlow<ClientStatus>(ClientStatus.Connecting)
    val status: StateFlow<ClientStatus> = _status.asStateFlow()

    private val _snapshot = MutableStateFlow(ConnectSnapshot())
    val snapshot: StateFlow<ConnectSnapshot> = _snapshot.asStateFlow()

    /** Called (on the link's thread) after each new state or queue. */
    val listeners = CopyOnWriteArraySet<() -> Unit>()

    private val closing = AtomicBoolean(false)
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "dial-connect-write").apply { isDaemon = true } }
    private val nextId = AtomicInteger(1)
    private val waiting = ConcurrentHashMap<Int, CompletableFuture<WireResult>>()
    @Volatile private var socket: Socket? = null
    @Volatile private var link: ConnectLink? = null
    @Volatile private var byeReason: String? = null

    fun start() {
        Thread(::run, "dial-connect-client").apply { isDaemon = true }.start()
    }

    private fun run() {
        val s = Socket()
        socket = s
        try {
            s.tcpNoDelay = true
            s.connect(InetSocketAddress(host, port), handshakeMs.toInt())
            val l = ConnectLink.open(s, initiator = true, myId = myId, myKey = myKey, keyOf = keyOf, timeoutMs = handshakeMs)
            link = l
            s.soTimeout = lostMs
            _status.value = ClientStatus.Ready
            log("link ready ${peerId.take(8)}")
            PINGER.scheduleWithFixedDelay({ ping() }, pingMs, pingMs, TimeUnit.MILLISECONDS).also { task ->
                try {
                    readLoop(l)
                } finally {
                    task.cancel(false)
                }
            }
        } catch (e: ConnectRefused) {
            log("connect refused: ${e.message?.take(60)}")
            finish("refused")
        } catch (e: IOException) {
            log("connect io: ${e.javaClass.simpleName} ${e.message?.take(60)}")
            finish(if (closing.get()) "closed" else "lost")
        } catch (e: Exception) {
            log("connect error: ${e.javaClass.simpleName} ${e.message?.take(60)}")
            finish("lost")
        } finally {
            finish(byeReason ?: if (closing.get()) "closed" else "lost")
        }
    }

    private fun readLoop(l: ConnectLink) {
        while (!closing.get()) {
            val (type, body) = l.receive()
            when (type) {
                ConnectMessages.WELCOME -> update { it.copy(welcome = ConnectMessages.welcome(body)) }
                ConnectMessages.STATE -> {
                    val state = ConnectMessages.state(body)
                    update { it.copy(state = state, stateAt = now()) }
                }
                ConnectMessages.QUEUE -> {
                    val queue = ConnectMessages.queue(body)
                    update { it.copy(queue = queue) }
                }
                ConnectMessages.RESULT -> {
                    val result = ConnectMessages.result(body)
                    waiting.remove(result.id)?.complete(result)
                }
                ConnectMessages.BYE -> {
                    byeReason = runCatching { ConnectMessages.bye(body).reason }.getOrDefault("closing")
                    return
                }
                else -> Unit
            }
        }
    }

    private fun update(change: (ConnectSnapshot) -> ConnectSnapshot) {
        _snapshot.value = change(_snapshot.value)
        listeners.forEach { runCatching { it() } }
    }

    private fun ping() {
        val l = link ?: return
        runCatching { l.send(ConnectMessages.PING, ConnectMessages.encode(WirePing(now()))) }
    }

    /**
     * Sends [command] (its id is set here). The future completes with the host's
     * answer, or with `ok = false, reason = "timeout"` after [timeoutMs], or
     * `"closed"` when the link ends.
     */
    fun send(command: WireCommand, timeoutMs: Long = 2_000): CompletableFuture<WireResult> {
        val id = nextId.getAndIncrement()
        val future = CompletableFuture<WireResult>()
        val l = link
        if (l == null || _status.value != ClientStatus.Ready) {
            future.complete(WireResult(id, false, "closed"))
            return future
        }
        waiting[id] = future
        // The write goes out on the client's own thread: a caller may be the main thread, where a socket write is not allowed.
        writer.execute {
            try {
                l.send(ConnectMessages.CMD, ConnectMessages.encode(command.copy(id = id)))
            } catch (e: Exception) {
                log("send ${command.name} failed: ${e.javaClass.simpleName} ${e.message?.take(60)}")
                waiting.remove(id)?.complete(WireResult(id, false, "closed"))
            }
        }
        PINGER.schedule({
            waiting.remove(id)?.complete(WireResult(id, false, "timeout"))
        }, timeoutMs, TimeUnit.MILLISECONDS)
        return future
    }

    fun close() {
        closing.set(true)
        runCatching { socket?.close() }
    }

    private fun finish(reason: String) {
        runCatching { socket?.close() }
        runCatching { writer.shutdown() }
        if (_status.value !is ClientStatus.Closed) _status.value = ClientStatus.Closed(reason)
        waiting.entries.toList().forEach { (id, f) ->
            waiting.remove(id)?.complete(WireResult(id, false, "closed"))
        }
        listeners.forEach { runCatching { it() } }
    }

    private companion object {
        val PINGER = Executors.newScheduledThreadPool(1) { r -> Thread(r, "dial-connect-timer").apply { isDaemon = true } }
    }
}
