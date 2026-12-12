package com.music.bitchord.connect

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** How the speaker icon looks (plan 6.1). */
enum class ConnectLook {
    /** No icon: the switch is off, no device is trusted, or no trusted device is found on this network. */
    HIDDEN,

    /** Grey: a trusted device was found. */
    IDLE,

    /** Grey with a small spinner. */
    CONNECTING,

    /** Accent colour: this device controls another one. */
    ATTACHED,
}

/** What a tap on the icon does (plan 6.1). */
enum class ConnectTap {
    NOTHING,

    /** One device, not found: a toast says so. */
    TOAST_NOT_FOUND,

    /** One device, found: attach to it. */
    ATTACH,

    /** One device, attached: detach. */
    DETACH,

    /** Two or more devices: the chooser. */
    OPEN_CHOOSER,
}

/** The pure rules of Dial Connect. They have tests; keep Android out of this file. */
object ConnectRules {

    /** The icon shows only when attached, connecting, or a trusted device is found now (see [FOUND_HOLD_MS]). */
    fun look(enabled: Boolean, trustedCount: Int, found: Boolean, connecting: Boolean, attached: Boolean): ConnectLook = when {
        !enabled || trustedCount == 0 -> ConnectLook.HIDDEN
        attached -> ConnectLook.ATTACHED
        connecting -> ConnectLook.CONNECTING
        found -> ConnectLook.IDLE
        else -> ConnectLook.HIDDEN
    }

    /** A device that was found stays "found" this long after the last sighting, so a short blip does not make the icon flicker. */
    const val FOUND_HOLD_MS = 5_000L

    /** True while [lastSeenAt] (or never, when null) is within [FOUND_HOLD_MS] of [now]. */
    fun heldFound(lastSeenAt: Long?, now: Long): Boolean = lastSeenAt != null && now - lastSeenAt in 0..FOUND_HOLD_MS

    /** What this device plays when the user takes the music back from the host. */
    data class TakeOver(
        /** Indexes (in the host's queue window) of the songs this device can play, in order. */
        val keep: List<Int>,
        /** Index of the current song inside [keep]. */
        val startIndex: Int,
        val positionMs: Long,
        val play: Boolean,
    )

    /**
     * The plan to move the host's music here. [playable] says for each song of the host's queue window
     * whether this device can play it (false: only on the host). Null when the current song cannot play
     * here: the caller then just detaches. A paused host gives a paused start.
     */
    fun takeOver(playable: List<Boolean>, current: Int, positionMs: Long, hostPlaying: Boolean): TakeOver? {
        if (current !in playable.indices || !playable[current]) return null
        val keep = playable.indices.filter { playable[it] }
        return TakeOver(keep, keep.indexOf(current), positionMs.coerceAtLeast(0L), hostPlaying)
    }

    fun tap(trustedCount: Int, found: Boolean, connecting: Boolean, attached: Boolean): ConnectTap = when {
        trustedCount <= 0 -> ConnectTap.NOTHING
        trustedCount >= 2 -> ConnectTap.OPEN_CHOOSER
        attached -> ConnectTap.DETACH
        connecting -> ConnectTap.NOTHING
        found -> ConnectTap.ATTACH
        else -> ConnectTap.TOAST_NOT_FOUND
    }

    /** What a device shows in the chooser, or what rule 6.2 needs of each host. */
    data class HostView(val id: String, val found: Boolean, val playing: Boolean)

    /**
     * The device to attach to by itself, or null (plan 6.2). All must hold: the
     * setting is on, the app is on screen, this device is not playing, not
     * casting and not in a party, exactly one found device plays, and the user
     * did not detach from it a short time ago.
     */
    fun autoAttach(
        showOthers: Boolean,
        onScreen: Boolean,
        localPlayWhenReady: Boolean,
        casting: Boolean,
        inParty: Boolean,
        hosts: List<HostView>,
        recentlyDetached: (String) -> Boolean,
    ): String? {
        if (!showOthers || !onScreen || localPlayWhenReady || casting || inParty) return null
        val playing = hosts.filter { it.found && it.playing }
        if (playing.size != 1) return null
        val only = playing.single()
        return only.id.takeUnless(recentlyDetached)
    }

    /**
     * Where the host's playhead is now. While paused it stands still; while
     * playing it moves with the local clock at [speed]. A clock that went
     * backwards (now before [receivedAt]) does not move the playhead back.
     */
    fun positionAt(
        positionMs: Long,
        receivedAt: Long,
        now: Long,
        speed: Float,
        playing: Boolean,
        durationMs: Long,
    ): Long {
        if (!playing) return positionMs.coerceAtLeast(0L)
        val elapsed = (now - receivedAt).coerceAtLeast(0L)
        val moved = positionMs + (elapsed * speed.coerceIn(0.1f, 4f)).toLong()
        return if (durationMs > 0) moved.coerceIn(0L, durationMs) else moved.coerceAtLeast(0L)
    }

    /**
     * Whether the host may accept a socket from [address]. Local networks only:
     * IPv4 private ranges and link-local, IPv6 link-local and unique-local.
     * Loopback and public addresses are refused, so the port stays closed to the internet.
     */
    fun isLocalAddress(address: InetAddress): Boolean = when (address) {
        is Inet4Address -> {
            val b = address.address
            val a0 = b[0].toInt() and 0xff
            val a1 = b[1].toInt() and 0xff
            a0 == 10 || (a0 == 172 && a1 in 16..31) || (a0 == 192 && a1 == 168) || (a0 == 169 && a1 == 254)
        }
        is Inet6Address -> {
            val b = address.address
            val first = b[0].toInt() and 0xff
            val second = b[1].toInt() and 0xff
            (first == 0xfe && (second and 0xc0) == 0x80) || (first and 0xfe) == 0xfc
        }
        else -> false
    }

    /** What the second line of a device row says. */
    enum class DeviceStatus { PLAYING, PAUSED, CONNECTING, UNREACHABLE, NOT_FOUND }

    /** [unreachable]: found on the network, but a link failed to open (the device does not answer). */
    fun deviceStatus(found: Boolean, connected: Boolean, playing: Boolean, unreachable: Boolean = false): DeviceStatus = when {
        !found -> DeviceStatus.NOT_FOUND
        !connected && unreachable -> DeviceStatus.UNREACHABLE
        !connected -> DeviceStatus.CONNECTING
        playing -> DeviceStatus.PLAYING
        else -> DeviceStatus.PAUSED
    }

    enum class AttachKind {
        /** Show the host's own queue (nothing moves). */
        MIRROR,

        /** Send this device's queue to the host, then control it. */
        MOVE,

        /** The current song is only on this device: do not move; attach as before. */
        DEVICE_ONLY,
    }

    /** [keep]: indexes of this device's queue to send, in order; [startIndex]: the current song inside [keep]. */
    data class AttachPlan(val kind: AttachKind, val keep: List<Int> = emptyList(), val startIndex: Int = 0)

    /**
     * What a tap on a device does with this device's music. The queue moves to the host only when
     * the user chose the device ([manual]; auto-attach never moves it), this device plays now, and
     * it neither casts nor sits in a party. Songs that only exist on this device ([playable] false)
     * are left out; when the current one is such a song nothing moves. Only a window around the
     * current song is sent.
     */
    fun attachPlan(
        manual: Boolean,
        localPlaying: Boolean,
        casting: Boolean,
        inParty: Boolean,
        playable: List<Boolean>,
        current: Int,
        before: Int = 100,
        after: Int = 300,
    ): AttachPlan {
        if (!manual || !localPlaying || casting || inParty || current !in playable.indices) return AttachPlan(AttachKind.MIRROR)
        if (!playable[current]) return AttachPlan(AttachKind.DEVICE_ONLY)
        val from = (current - before).coerceAtLeast(0)
        val to = (current + after + 1).coerceAtMost(playable.size)
        val keep = (from until to).filter { playable[it] }
        return AttachPlan(AttachKind.MOVE, keep, keep.indexOf(current))
    }

    /** The host starts this much later than the position read here: the time a command needs on the network. */
    const val LINK_DELAY_MS = 120L
}
