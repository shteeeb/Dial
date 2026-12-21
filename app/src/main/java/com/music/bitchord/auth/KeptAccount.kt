package com.music.bitchord.auth

import com.music.bitchord.data.model.Account

/*
 * The account's name and photo, as the app keeps them with each profile. The
 * answer from YouTube Music is not always there: these stand for it, so that a
 * good photo does not turn into the placeholder. Pure, for the tests.
 */

/** The account as it is stored for [profileId], or null where nothing of it is known. */
internal fun savedAccount(session: GoogleAccountSession?, profileId: String?): Account? {
    val profile = session?.profiles?.firstOrNull { it.profileId == profileId } ?: return null
    if (profile.name.isBlank() && profile.avatar == null) return null
    return Account(name = profile.name, email = profile.handle, thumbnailUrl = profile.avatar)
}

/**
 * What to show after a read of the account. [fresh] is null where the read
 * failed, and may come with no photo: what is [known] of this identity stays
 * in both cases.
 */
internal fun keptAccount(fresh: Account?, known: Account?): Account? = when {
    fresh == null -> known
    fresh.thumbnailUrl == null -> fresh.copy(thumbnailUrl = known?.thumbnailUrl)
    else -> fresh
}

/** The waits before a failed read of the account is made again. */
internal val ACCOUNT_RETRY_WAITS_MS = listOf(2_000L, 10_000L, 60_000L)
