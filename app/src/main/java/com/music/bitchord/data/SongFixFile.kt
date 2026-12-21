package com.music.bitchord.data

import com.music.bitchord.data.model.Song
import com.music.bitchord.data.spotify.SPOTIFY_PAGE_PREFIX

/*
 * What "Fix song match" in the player does with a file of this device. Pure,
 * so that the rules can be tested.
 */

/**
 * The Spotify track whose match a pick changes: the one [song] stands for,
 * where it was played from a Spotify page. A song played from anywhere else
 * is fixed as itself, so that a pick there changes no synced playlist.
 */
internal fun spotifyTrackToFix(song: Song, originOf: (String) -> String?): String? =
    if (song.playbackSourceId?.startsWith(SPOTIFY_PAGE_PREFIX) == true) originOf(song.videoId) else null

/** What a pick changes for good, for a song with no Spotify track to fix. */
internal data class FileTie(
    /** The YouTube Music song the entry stands for, or null where it is none. */
    val song: String? = null,
    /** The picked file is tied to [song]: Dial plays it for that song from now on. */
    val tie: Boolean = false,
    /** A file tied to [song] before, to let go; null where there is none. */
    val letGo: String? = null,
)

/**
 * [songTiedTo] gives the YouTube Music song a file is tied to, [fileTiedTo]
 * the file a YouTube Music song plays from.
 */
internal fun planFileTie(
    song: Song,
    picked: Song,
    songTiedTo: (String) -> String?,
    fileTiedTo: (String) -> String?,
): FileTie {
    // The entry is a YouTube Music song, or a file of the listener's tied to one.
    val target = if (song.hasYouTubeId()) song.videoId else song.localUri?.let(songTiedTo)
    target ?: return FileTie()
    val current = song.localUri?.takeIf { songTiedTo(it) == target } ?: fileTiedTo(target)
    val file = picked.localUri
    // A pick that is not a file says the file was not the right audio.
    return if (file == null) FileTie(song = target, letGo = current)
    else FileTie(song = target, tie = true, letGo = current?.takeIf { it != file })
}
