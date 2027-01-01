package com.sindbad.launcher.next.ui.components

/**
 * Wraps a left-to-right run in an isolate.
 *
 * Arabic is right-to-left, so a bare "121.88 MB" inside an Arabic sentence gets
 * reordered to "MB 121.88", and two Latin runs trade places: "Rust + Kotlin"
 * reads "Kotlin + Rust". An isolate tells the text engine to lay the run out
 * left-to-right without changing the surrounding paragraph direction.
 *
 * It is for every run the app does not translate, not only numbers: file paths,
 * URLs, version ids, runtime ids, renderer ids, and library names. The name is
 * older than that use; the job is the same one.
 */
fun ltrNumber(text: String): String = "\u2066$text\u2069"
