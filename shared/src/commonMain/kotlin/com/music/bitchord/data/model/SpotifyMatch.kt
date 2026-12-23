package com.music.bitchord.data.model

/**
 * A Spotify playlist page lists Spotify's tracks first and finds each one's
 * YouTube Music counterpart afterwards. Until then a row carries this prefix
 * on its video id; one with no counterpart carries [SPOTIFY_MISSING_PREFIX],
 * and one YouTube Music gave no answer for carries [SPOTIFY_FAILED_PREFIX].
 * None of them can be queued as they are.
 */
const val SPOTIFY_PENDING_PREFIX = "sp:"
const val SPOTIFY_MISSING_PREFIX = "sp-miss:"
const val SPOTIFY_FAILED_PREFIX = "sp-fail:"

/** Still looking for the YouTube Music version of this Spotify track. */
val Song.isMatchPending: Boolean get() = videoId.startsWith(SPOTIFY_PENDING_PREFIX)

/** Looked, and there is no YouTube Music version to play. */
val Song.isMatchMissing: Boolean get() = videoId.startsWith(SPOTIFY_MISSING_PREFIX)

/** The search for it did not get an answer, so whether there is a version to play is not known. A tap asks again. */
val Song.isMatchFailed: Boolean get() = videoId.startsWith(SPOTIFY_FAILED_PREFIX)

val Song.isUnresolvedSpotify: Boolean get() = isMatchPending || isMatchMissing || isMatchFailed
