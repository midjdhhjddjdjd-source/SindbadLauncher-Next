/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

package com.sindbad.engine

import com.sindbad.engine.plan.LaunchPlan
import com.sindbad.engine.plan.PlanParseResult

/**
 * The plan fixtures, checked in as JSON so both languages can run them.
 *
 * Each invalid fixture is invalid for exactly one reason, and `index.txt` records the
 * phrase its rejection must contain. A fixture that failed for two reasons would tell
 * us nothing about which side changed.
 */
internal object Fixtures {
    data class Case(val name: String, val expectOk: Boolean, val reasonContains: String?)

    private const val DIR = "/fixtures/plan"

    fun cases(): List<Case> =
        read("$DIR/index.txt").lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { line ->
                val parts = line.split('\t')
                Case(
                    name = parts[0],
                    expectOk = parts[1] == "ok",
                    reasonContains = parts.getOrNull(2),
                )
            }

    fun plan(name: String): Map<String, Any?> {
        @Suppress("UNCHECKED_CAST")
        return MiniJson.parse(read("$DIR/$name")) as Map<String, Any?>
    }

    private fun read(path: String): String =
        Fixtures::class.java.getResourceAsStream(path)?.bufferedReader()?.use { it.readText() }
            ?: error("fixture not found on the classpath: $path")

    /** Runs every fixture and returns the failures, so the caller prints them all at once. */
    fun failures(): List<String> = cases().mapNotNull { case ->
        when (val result = LaunchPlan.parse(plan(case.name))) {
            is PlanParseResult.Ok ->
                if (case.expectOk) null else "${case.name}: accepted, but it should have been refused"
            is PlanParseResult.Rejected -> when {
                case.expectOk -> "${case.name}: refused (${result.reason}), but it should have been accepted"
                case.reasonContains != null && !result.reason.contains(case.reasonContains) ->
                    "${case.name}: refused for the wrong reason: ${result.reason}"
                else -> null
            }
        }
    }
}

/**
 * A JSON reader for the fixtures only. The engine itself never parses JSON: a plan
 * arrives already parsed, so the shipped code stays free of a JSON dependency and the
 * strictness lives in one place.
 */
internal object MiniJson {
    fun parse(text: String): Any? = Parser(text).run {
        val value = value()
        skipSpace()
        require(position == text.length) { "trailing content at $position" }
        value
    }

    private class Parser(val s: String) {
        var position = 0

        fun skipSpace() {
            while (position < s.length && s[position].isWhitespace()) position++
        }

        fun value(): Any? {
            skipSpace()
            return when (val c = s[position]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) number() else error("unexpected '$c' at $position")
            }
        }

        private fun literal(word: String, result: Any?): Any? {
            require(s.startsWith(word, position)) { "expected $word at $position" }
            position += word.length
            return result
        }

        private fun obj(): Map<String, Any?> {
            position++ // {
            val map = LinkedHashMap<String, Any?>()
            skipSpace()
            if (s[position] == '}') { position++; return map }
            while (true) {
                skipSpace()
                val key = string()
                skipSpace()
                require(s[position] == ':') { "expected ':' at $position" }
                position++
                map[key] = value()
                skipSpace()
                when (s[position]) {
                    ',' -> position++
                    '}' -> { position++; return map }
                    else -> error("expected ',' or '}' at $position")
                }
            }
        }

        private fun array(): List<Any?> {
            position++ // [
            val list = ArrayList<Any?>()
            skipSpace()
            if (s[position] == ']') { position++; return list }
            while (true) {
                list += value()
                skipSpace()
                when (s[position]) {
                    ',' -> position++
                    ']' -> { position++; return list }
                    else -> error("expected ',' or ']' at $position")
                }
            }
        }

        private fun string(): String {
            require(s[position] == '"') { "expected '\"' at $position" }
            position++
            val out = StringBuilder()
            while (true) {
                when (val c = s[position++]) {
                    '"' -> return out.toString()
                    '\\' -> when (val e = s[position++]) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'r' -> out.append('\r')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'u' -> { out.append(s.substring(position, position + 4).toInt(16).toChar()); position += 4 }
                        else -> error("bad escape \\$e")
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun number(): Any {
            val start = position
            if (s[position] == '-') position++
            while (position < s.length && (s[position].isDigit() || s[position] == '.' || s[position] == 'e' || s[position] == 'E' || s[position] == '+' || s[position] == '-')) position++
            val raw = s.substring(start, position)
            return raw.toIntOrNull() ?: raw.toLongOrNull() ?: raw.toDouble()
        }
    }
}
