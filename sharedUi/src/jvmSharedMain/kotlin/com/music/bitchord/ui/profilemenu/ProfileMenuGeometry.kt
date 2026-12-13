package com.music.bitchord.ui.profilemenu

/*
 * The profile menu's sizes, in pixels, measured from the leading edge of the
 * menu at its full width. Pure, for the tests: the layout and the drawing both
 * read these.
 *
 * From the trailing end: the X, then Settings, both fixed. The tabs take what
 * is left of them. In the compact row each tab is one target wide. With a panel
 * up the menu is at full width, every tab shares the added room evenly, and the
 * picked one takes the room for its name on top.
 */

/** The menu's width with a panel up, and the room a name needs; 0 [extra] means names are not shown. */
data class ProfileMenuWidths(val full: Float, val compact: Float, val extra: Float)

/**
 * [target] is one touch target, [lead] the space before the first tab, [label]
 * the widest name with its gap, [preferred] to [widest] the width wanted with a
 * panel up, and [available] the room in the pane.
 */
fun profileMenuWidths(
    tabs: Int,
    target: Float,
    lead: Float,
    label: Float,
    preferred: Float,
    widest: Float,
    available: Float,
): ProfileMenuWidths {
    val compact = (tabs + 2) * target + lead
    val extra = if (compact + label <= available) label else 0f
    val wanted = maxOf(preferred, compact + extra)
    val limit = minOf(maxOf(widest, compact + extra), available)
    return ProfileMenuWidths(minOf(wanted, limit).coerceAtLeast(compact), compact, extra)
}

/** Each tab's left edge and width, [panel] of the way to full width, with [shares] adding up to 1. */
fun profileMenuTabs(widths: ProfileMenuWidths, target: Float, panel: Float, shares: FloatArray): Pair<FloatArray, FloatArray> {
    val count = shares.size
    val x = FloatArray(count)
    val w = FloatArray(count)
    if (count == 0) return x to w
    val t = panel.coerceIn(0f, 1f)
    val area = count * target + (widths.full - widths.compact) * t
    val slot = (area - widths.extra * t) / count
    var at = widths.full - 2 * target - area
    for (i in 0 until count) {
        x[i] = at
        w[i] = slot + widths.extra * t * shares[i]
        at += w[i]
    }
    return x to w
}

/** How wide the menu shows: from the closed photo ([anchor]) to the row or the panel. */
fun profileMenuShownWidth(widths: ProfileMenuWidths, anchor: Float, open: Float, panel: Float): Float {
    val row = widths.compact + (widths.full - widths.compact) * panel.coerceIn(0f, 1f)
    return anchor + (row - anchor) * open.coerceIn(0f, 1f)
}

/** 0 up to [from], 1 from [to], eased between. */
fun profileMenuFade(value: Float, from: Float, to: Float): Float {
    val t = ((value - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
