package com.appswork

/** Keeps a resized window usable and on screen. */
fun clampSize(wanted: Int, min: Int, screen: Int): Int = wanted.coerceIn(min, maxOf(min, screen))

/** Top-left of a column of [count] bubbles beside a window: right of it, else left, else over the screen edge. */
fun stackPosition(
    x: Int, y: Int, width: Int, count: Int, size: Int, screenWidth: Int, screenHeight: Int,
): Pair<Int, Int> {
    val left = when {
        x + width + size <= screenWidth -> x + width
        x - size >= 0 -> x - size
        else -> screenWidth - size
    }
    return left to y.coerceIn(0, maxOf(0, screenHeight - count * size))
}

private val chatApps = setOf(
    "com.whatsapp", "com.whatsapp.w4b", "com.instagram.android", "org.telegram.messenger",
    "com.facebook.orca", "com.discord", "jp.naver.line.android",
)

/** Which notifications become a floating message card. */
fun isMessage(packageName: String, category: String?, ongoing: Boolean, summary: Boolean): Boolean =
    !ongoing && !summary && (category == "msg" || (packageName in chatApps && category == null))
