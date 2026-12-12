package com.music.bitchord.connect

import androidx.media3.common.Player
import com.music.bitchord.data.model.Song
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The adapter listens to the session player only while a host is attached.
 * Before, a player handoff (each crossfade, each output rebuild) added the
 * listener with Dial Connect off, and every player event after it read the
 * volume and could convert 500 songs for nobody.
 */
class HostPlayerAdapterTest {

    /** A Player that only counts its listeners; every other call gives a default. */
    private class CountingPlayer {
        val listeners = mutableListOf<Player.Listener>()
        val player: Player = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java),
        ) { _, method, args ->
            when (method.name) {
                "addListener" -> { listeners += args!![0] as Player.Listener; null }
                "removeListener" -> { listeners -= args!![0] as Player.Listener; null }
                else -> when (method.returnType) {
                    androidx.media3.common.PlaybackParameters::class.java -> androidx.media3.common.PlaybackParameters.DEFAULT
                    androidx.media3.common.DeviceInfo::class.java -> androidx.media3.common.DeviceInfo.UNKNOWN
                    java.lang.Boolean.TYPE -> false
                    Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    java.lang.Float.TYPE -> 0f
                    else -> null
                }
            }
        } as Player
    }

    private class Bridge(var current: Player?) : ConnectServiceBridge {
        override fun localPlayer() = current
        override fun setSessionPlayer(mirror: Player?) {}
        override fun pauseLocal() {}
        override fun toggleShuffle() {}
        override fun shuffleEnabled() = false
        override fun controlsLocked() = false
        override fun isCasting() = false
        override fun inParty() = false
        override fun playSongs(songs: List<Song>, startIndex: Int, positionMs: Long, play: Boolean) {}
        override fun insertSongs(index: Int, songs: List<Song>) {}
    }

    private val sink = object : HostSink {
        override fun stateChanged() {}
        override fun queueChanged() {}
    }

    /** Main-thread tasks, run when the test says. */
    private val posted = ArrayDeque<Runnable>()
    private fun runPosted() { while (posted.isNotEmpty()) posted.removeFirst().run() }

    @Test
    fun `a handoff with no host attached adds no listener`() {
        val first = CountingPlayer()
        val bridge = Bridge(first.player)
        val adapter = HostPlayerAdapter({ bridge }, null) { posted.addLast(it) }
        adapter.rebind()
        val second = CountingPlayer()
        bridge.current = second.player
        adapter.rebind()
        runPosted()
        assertEquals(0, first.listeners.size)
        assertEquals(0, second.listeners.size)
    }

    @Test
    fun `attach listens, a handoff moves the listener, detach removes it`() {
        val first = CountingPlayer()
        val bridge = Bridge(first.player)
        val adapter = HostPlayerAdapter({ bridge }, null) { posted.addLast(it) }
        adapter.attach(sink)
        runPosted()
        assertEquals(1, first.listeners.size)
        val second = CountingPlayer()
        bridge.current = second.player
        adapter.rebind()
        assertEquals(0, first.listeners.size)
        assertEquals(1, second.listeners.size)
        adapter.detach()
        runPosted()
        assertEquals(0, second.listeners.size)
    }

    @Test
    fun `an attach that is detached before its task runs adds nothing`() {
        val player = CountingPlayer()
        val bridge = Bridge(player.player)
        val adapter = HostPlayerAdapter({ bridge }, null) { posted.addLast(it) }
        adapter.attach(sink)
        adapter.detach()
        runPosted()
        assertEquals(0, player.listeners.size)
        // And attached again (a reconnect): listens once.
        adapter.attach(sink)
        adapter.attach(sink)
        runPosted()
        assertEquals(1, player.listeners.size)
    }
}
