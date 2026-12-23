package com.appswork

/** Keeps a resized window usable and on screen. */
fun clampSize(wanted: Int, min: Int, screen: Int): Int = wanted.coerceIn(min, maxOf(min, screen))
