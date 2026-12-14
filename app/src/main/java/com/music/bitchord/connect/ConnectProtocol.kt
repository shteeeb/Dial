package com.music.bitchord.connect

import com.music.bitchord.data.model.ArtistRef
import com.music.bitchord.data.model.EpisodeInfo
import com.music.bitchord.data.model.QueueTier
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.isEpisode
import com.music.bitchord.data.sources.SourceTrackKeys
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The messages of a Dial Connect link. Each one is sealed JSON with a type name
 * (see [ConnectLink]). Unknown fields and unknown types are ignored, so a later
 * version can add to them.
 */
object ConnectMessages {
    const val PROTO = 1

    // Host to controller.
    const val WELCOME = "welcome"
    const val STATE = "state"
    const val QUEUE = "queue"
    const val RESULT = "result"
    const val BYE = "bye"

    // Controller to host.
    const val CMD = "cmd"
    const val PING = "ping"

    // The authentication frame, inside the handshake.
    const val AUTH = "auth"

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    fun encode(welcome: WireWelcome): ByteArray = json.encodeToString(WireWelcome.serializer(), welcome).encodeToByteArray()
    fun encode(state: WireState): ByteArray = json.encodeToString(WireState.serializer(), state).encodeToByteArray()
    fun encode(queue: WireQueue): ByteArray = json.encodeToString(WireQueue.serializer(), queue).encodeToByteArray()
    fun encode(result: WireResult): ByteArray = json.encodeToString(WireResult.serializer(), result).encodeToByteArray()
    fun encode(bye: WireBye): ByteArray = json.encodeToString(WireBye.serializer(), bye).encodeToByteArray()
    fun encode(command: WireCommand): ByteArray = json.encodeToString(WireCommand.serializer(), command).encodeToByteArray()
    fun encode(ping: WirePing): ByteArray = json.encodeToString(WirePing.serializer(), ping).encodeToByteArray()

    fun welcome(body: ByteArray): WireWelcome = json.decodeFromString(WireWelcome.serializer(), body.decodeToString())
    fun state(body: ByteArray): WireState = json.decodeFromString(WireState.serializer(), body.decodeToString())
    fun queue(body: ByteArray): WireQueue = json.decodeFromString(WireQueue.serializer(), body.decodeToString())
    fun result(body: ByteArray): WireResult = json.decodeFromString(WireResult.serializer(), body.decodeToString())
    fun bye(body: ByteArray): WireBye = json.decodeFromString(WireBye.serializer(), body.decodeToString())
    fun command(body: ByteArray): WireCommand = json.decodeFromString(WireCommand.serializer(), body.decodeToString())
    fun ping(body: ByteArray): WirePing = json.decodeFromString(WirePing.serializer(), body.decodeToString())
}

@Serializable
data class WireWelcome(
    val proto: Int = ConnectMessages.PROTO,
    val name: String = "",
    val appVersion: String = "",
    val caps: List<String> = emptyList(),
)

/** The host's playback, as one frame. Times are in milliseconds. */
@Serializable
data class WireState(
    val rev: Long = 0,
    val playing: Boolean = false,
    val playWhenReady: Boolean = false,
    val buffering: Boolean = false,
    val ended: Boolean = false,
    val positionMs: Long = 0,
    val speed: Float = 1f,
    val durationMs: Long = 0,
    val queueRev: Long = 0,
    val index: Int = -1,
    val entryId: String? = null,
    val repeat: Int = 0,
    val shuffle: Boolean = false,
    /** 0..100, or -1 when the host cannot say. */
    val volume: Int = -1,
    val canNext: Boolean = false,
    val canPrevious: Boolean = false,
    val locked: Boolean = false,
    val error: String? = null,
)

@Serializable
data class WireQueue(
    val queueRev: Long = 0,
    /** The index in the host's queue of the first song in [songs]. */
    val offset: Int = 0,
    /** The host's whole queue length. */
    val total: Int = 0,
    val songs: List<WireSong> = emptyList(),
)

@Serializable
data class WireArtist(val name: String, val browseId: String? = null)

/**
 * A song on the wire. Never carries a path or a local address: those mean
 * something on one device only (`localUri`, `localPath`, `downloadFormat`).
 */
@Serializable
data class WireSong(
    val videoId: String,
    val title: String = "",
    val artist: String = "",
    val thumbnailUrl: String? = null,
    val durationText: String? = null,
    val artistId: String? = null,
    val artists: List<WireArtist> = emptyList(),
    val albumId: String? = null,
    val albumName: String? = null,
    val isExplicit: Boolean? = null,
    val isEpisode: Boolean = false,
    val showId: String? = null,
    val queueTier: String? = null,
    val queueEntryId: String? = null,
    val fromAutoplay: Boolean = false,
    val radioName: String? = null,
) {
    /** The song as the controller's UI shows it. Music videos arrive as audio: the picture stays on the host. */
    fun toSong(): Song = Song(
        videoId = videoId,
        title = title,
        artist = artist,
        thumbnailUrl = thumbnailUrl,
        durationText = durationText,
        artistId = artistId,
        artists = artists.map { ArtistRef(it.name, it.browseId) },
        albumId = albumId,
        albumName = albumName,
        isVideo = false,
        isVideoOrigin = false,
        queueTier = queueTier?.let { runCatching { QueueTier.valueOf(it) }.getOrNull() }
            ?: if (fromAutoplay) QueueTier.AUTOPLAY else QueueTier.CONTEXT,
        queueEntryId = queueEntryId,
        radioName = radioName,
        isExplicit = isExplicit,
        episode = if (isEpisode) EpisodeInfo(showId = showId) else null,
    )

    companion object {
        /**
         * The wire form of [song], or null when the song exists only on this
         * device (a file, an SMB, Plex or Jellyfin item): another device cannot play it.
         */
        fun from(song: Song): WireSong? = if (isDeviceOnly(song)) null else of(song)

        /** The wire form of [song] with no check: for showing the host's own queue, which may hold its files. Never carries a path. */
        fun of(song: Song): WireSong {
            return WireSong(
                videoId = song.videoId,
                title = song.title,
                artist = song.artist,
                thumbnailUrl = song.thumbnailUrl,
                durationText = song.durationText,
                artistId = song.artistId,
                artists = song.artists.map { WireArtist(it.name, it.browseId) },
                albumId = song.albumId,
                albumName = song.albumName,
                isExplicit = song.isExplicit,
                isEpisode = song.isEpisode,
                showId = song.episode?.showId,
                queueTier = song.queueTier.name,
                queueEntryId = song.queueEntryId,
                fromAutoplay = song.fromAutoplay,
                radioName = song.radioName,
            )
        }

        /**
         * A song only this device has: a file or content address, or an item of
         * one of this device's own sources (Plex, Jellyfin, SMB, a folder).
         */
        fun isDeviceOnly(song: Song): Boolean {
            val id = song.videoId
            if (id.startsWith("content://") || id.startsWith("file://")) return true
            return SourceTrackKeys.parse(id) != null
        }
    }
}

@Serializable
data class WireCommand(
    val id: Int = 0,
    /** play, pause, seek, next, previous, previousItem, jump, repeat, shuffleToggle, volume, volumeStep, move, remove, playSongs, insert, playContext, beginRadio. */
    val name: String,
    val positionMs: Long? = null,
    val index: Int? = null,
    val entryId: String? = null,
    val mode: Int? = null,
    val level: Int? = null,
    val delta: Int? = null,
    val from: Int? = null,
    val to: Int? = null,
    val songs: List<WireSong> = emptyList(),
    val startIndex: Int? = null,
    val source: String? = null,
    val sourceType: String? = null,
    val sourceId: String? = null,
    val continuationToken: String? = null,
    val shuffle: Boolean? = null,
)

@Serializable
data class WireResult(
    val id: Int = 0,
    val ok: Boolean = true,
    val reason: String? = null,
    /** For pause: where the playhead stopped, so a controller that takes the music over starts there. */
    val positionMs: Long? = null,
)

@Serializable
data class WireBye(val reason: String = "closing")

@Serializable
data class WirePing(val t: Long = 0)

object ConnectCommands {
    const val PLAY = "play"
    const val PAUSE = "pause"
    const val SEEK = "seek"
    const val NEXT = "next"
    const val PREVIOUS = "previous"
    const val PREVIOUS_ITEM = "previousItem"
    const val JUMP = "jump"
    const val REPEAT = "repeat"
    const val SHUFFLE_TOGGLE = "shuffleToggle"
    const val VOLUME = "volume"
    const val VOLUME_STEP = "volumeStep"
    const val MOVE = "move"
    const val REMOVE = "remove"
    const val PLAY_SONGS = "playSongs"
    const val INSERT = "insert"
    const val PLAY_CONTEXT = "playContext"
    const val BEGIN_RADIO = "beginRadio"
}
