package com.music.bitchord.data

import com.music.bitchord.data.model.SPOTIFY_FAILED_PREFIX
import com.music.bitchord.data.model.SPOTIFY_MISSING_PREFIX
import com.music.bitchord.data.model.SPOTIFY_PENDING_PREFIX
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.spotify.SPOTIFY_PAGE_PREFIX
import com.music.bitchord.playback.contextEntryKey

/*
 * A Spotify page finds each row's song once, as it opens. A pick made by hand
 * after that (a file of this device or a YouTube Music song, from the sync page
 * or the player) has to reach the rows that are up already. These are the rules
 * for that; all are pure.
 */

/** The Spotify track the row [row] of a Spotify page stands for, or null where that is not known. */
internal fun spotifyTrackOfRow(row: Song, originOf: (String) -> String?): String? = when {
    row.videoId.startsWith(SPOTIFY_MISSING_PREFIX) -> row.videoId.removePrefix(SPOTIFY_MISSING_PREFIX)
    row.videoId.startsWith(SPOTIFY_PENDING_PREFIX) -> row.videoId.removePrefix(SPOTIFY_PENDING_PREFIX)
    row.videoId.startsWith(SPOTIFY_FAILED_PREFIX) -> row.videoId.removePrefix(SPOTIFY_FAILED_PREFIX)
    else -> originOf(row.videoId)
}

/**
 * [rows] with the song of [found], by Spotify track id, in each row that has
 * no song yet for that track; [rows] itself where there is none.
 */
internal fun rowsWithFound(rows: List<Song>, found: Map<String, Song>): List<Song> {
    var swapped = false
    val out = rows.map { row ->
        val open = row.videoId.startsWith(SPOTIFY_PENDING_PREFIX) || row.videoId.startsWith(SPOTIFY_FAILED_PREFIX)
        val song = if (open) found[row.videoId.substringAfter(':')] else null
        if (song == null) row else song.also { swapped = true }
    }
    return if (swapped) out else rows
}

/** The tracks whose pick is new or another one in [after] than in [before]. A pick that was let go is not one. */
internal fun changedPicks(before: Map<String, Any>, after: Map<String, Any>): Set<String> =
    after.filter { (trackId, pick) -> before[trackId] != pick }.keys

/**
 * [rows] with each row of a track in [changed] replaced by the song [pickOf]
 * gives for it; [rows] itself where no row changes.
 */
internal fun rowsWithPicks(
    rows: List<Song>,
    changed: Set<String>,
    originOf: (String) -> String?,
    pickOf: (String) -> Song?,
): List<Song> {
    var swapped = false
    val out = rows.map { row ->
        val pick = spotifyTrackOfRow(row, originOf)?.takeIf { it in changed }?.let(pickOf)
        if (pick == null || pick == row) row else pick.also { swapped = true }
    }
    return if (swapped) out else rows
}

/**
 * The songs a page of [rows] gains from [listed], the list the player keeps of
 * what was played from it. A Spotify page gains none: it lists its own rows,
 * and one of them that has a new pick is not in the player's list by its new
 * song, so the old song would come back as one more row.
 */
internal fun rowsFromPlayback(browseId: String, rows: List<Song>, listed: List<Song>): List<Song> {
    if (browseId.startsWith(SPOTIFY_PAGE_PREFIX)) return emptyList()
    val known = rows.mapTo(HashSet()) { it.contextEntryKey() }
    return listed.filter { known.add(it.contextEntryKey()) }
}

/**
 * What the queued [entry] plays instead, now that a track in [changed] has the
 * file [fileOf] gives; null where the entry stays. Only entries played from a
 * Spotify page are for a Spotify track.
 */
internal fun queuedFilePick(
    entry: Song,
    changed: Set<String>,
    originOf: (String) -> String?,
    fileOf: (String) -> Song?,
): Song? {
    if (entry.playbackSourceId?.startsWith(SPOTIFY_PAGE_PREFIX) != true) return null
    val trackId = originOf(entry.videoId)?.takeIf { it in changed } ?: return null
    val file = fileOf(trackId)?.takeIf { it.videoId != entry.videoId || it.localUri != entry.localUri } ?: return null
    return file.copy(
        queueTier = entry.queueTier,
        queueEntryId = entry.queueEntryId,
        radioName = entry.radioName,
        playbackSource = entry.playbackSource,
        playbackSourceType = entry.playbackSourceType,
        playbackSourceId = entry.playbackSourceId,
    )
}
