package com.sindbad.launcher.next.ui.components

/**
 * Wraps a number, or a number with its unit, in a left-to-right isolate.
 *
 * Arabic is right-to-left, so a bare "121.88 MB" inside an Arabic sentence gets
 * reordered to "MB 121.88". An isolate tells the text engine to lay the run out
 * left-to-right without changing the surrounding paragraph direction.
 */
fun ltrNumber(text: String): String = "\u2066$text\u2069"
