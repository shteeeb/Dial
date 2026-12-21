package com.music.bitchord.data

import com.music.bitchord.data.model.SPOTIFY_MISSING_PREFIX
import com.music.bitchord.data.model.SPOTIFY_PENDING_PREFIX
import com.music.bitchord.data.model.Song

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
    else -> originOf(row.videoId)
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
