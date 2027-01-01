/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

package com.sindbad.engine.plan

/** Thrown by [Reader] when a field is missing or has the wrong type. */
internal class PlanException(message: String) : Exception(message)

/**
 * Reads a parsed JSON object strictly.
 *
 * There are no defaults and no coercions: a missing field is an error, not a zero
 * value. That is deliberate. A plan that is half understood must never reach a JVM,
 * and the only way to guarantee that is to refuse to guess.
 */
internal class Reader(
    private val map: Map<String, Any?>,
    private val path: String = "",
) {
    private fun full(name: String): String = if (path.isEmpty()) name else "$path.$name"

    private fun missing(name: String): Nothing =
        throw PlanException("missing field '${full(name)}'")

    private fun wrong(name: String, expected: String, got: Any?): Nothing =
        throw PlanException("field '${full(name)}' must be $expected, was ${got?.javaClass?.simpleName ?: "null"}")

    fun string(name: String): String {
        val v = map[name] ?: missing(name)
        return v as? String ?: wrong(name, "a string", v)
    }

    fun stringOrNull(name: String): String? {
        if (!map.containsKey(name)) return null
        val v = map[name] ?: return null
        return v as? String ?: wrong(name, "a string or null", v)
    }

    fun has(name: String): Boolean = map.containsKey(name) && map[name] != null

    fun booleanOrNull(name: String): Boolean? {
        if (!map.containsKey(name)) return null
        val v = map[name] ?: return null
        return v as? Boolean ?: wrong(name, "a boolean or null", v)
    }

    fun bool(name: String): Boolean {
        val v = map[name] ?: missing(name)
        return v as? Boolean ?: wrong(name, "a boolean", v)
    }

    fun int(name: String): Int {
        val v = map[name] ?: missing(name)
        return (v as? Number)?.toInt() ?: wrong(name, "an integer", v)
    }

    fun intOrNull(name: String): Int? {
        if (!map.containsKey(name)) return null
        val v = map[name] ?: return null
        return (v as? Number)?.toInt() ?: wrong(name, "an integer or null", v)
    }

    fun obj(name: String): Reader {
        val v = map[name] ?: missing(name)
        @Suppress("UNCHECKED_CAST")
        val child = v as? Map<String, Any?> ?: wrong(name, "an object", v)
        return Reader(child, full(name))
    }

    fun objOrNull(name: String): Reader? {
        if (!map.containsKey(name)) return null
        val v = map[name] ?: return null
        @Suppress("UNCHECKED_CAST")
        val child = v as? Map<String, Any?> ?: wrong(name, "an object or null", v)
        return Reader(child, full(name))
    }

    fun strings(name: String): List<String> {
        val v = map[name] ?: missing(name)
        val list = v as? List<*> ?: wrong(name, "an array of strings", v)
        return list.map {
            it as? String ?: throw PlanException("field '${full(name)}' must contain only strings")
        }
    }

    fun stringMap(name: String): Map<String, String> {
        val v = map[name] ?: missing(name)
        @Suppress("UNCHECKED_CAST")
        val child = v as? Map<String, Any?> ?: wrong(name, "an object of strings", v)
        return child.mapValues { (k, value) ->
            value as? String
                ?: throw PlanException("field '${full(name)}.$k' must be a string")
        }
    }
}
