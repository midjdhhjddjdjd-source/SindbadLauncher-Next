package com.sindbad.launcher.next.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One server a person keeps around. */
data class SavedServer(
    val name: String,
    /** `host` or `host:port`, as it will be handed to the game. */
    val address: String,
)

/** What saving a server came back with. */
enum class ServerSave {
    Done,

    /** The address is not something the game could connect to. */
    Invalid,

    /** A server with that address is already in the list. */
    Duplicate,

    /** The list could not be written. The saved file is unchanged. */
    Failed,
}

/**
 * The servers a person plays on, kept across instances.
 *
 * A server is not an instance's property: the same world is played from a vanilla
 * install and from a modded one, so the list belongs to the launcher and an
 * instance only says which one to join. It is a small JSON file rather than a
 * database, because the whole thing is a handful of name-and-address pairs and a
 * file can be read, backed up and repaired by hand.
 *
 * Addresses are normalised and checked here rather than in the screen: a
 * half-typed address that reaches the game is a launch that fails after the JVM
 * has started, which is the most expensive way to learn about a typo.
 */
class ServerList(private val file: File) {

    constructor(context: Context) : this(File(context.filesDir, "servers.json"))

    fun all(): List<SavedServer> {
        if (!file.isFile) return emptyList()
        val text = runCatching { file.readText() }.getOrNull() ?: return emptyList()
        val rows = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        val servers = ArrayList<SavedServer>(rows.length())
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val address = row.optString("address")
            if (address.isBlank()) continue
            servers += SavedServer(
                name = row.optString("name").ifBlank { address },
                address = address,
            )
        }
        return servers
    }

    fun add(name: String, address: String): ServerSave {
        val clean = normaliseAddress(address) ?: return ServerSave.Invalid
        val servers = all()
        if (servers.any { it.address == clean }) return ServerSave.Duplicate
        val label = name.trim().ifBlank { clean }
        return if (write(servers + SavedServer(label, clean))) ServerSave.Done else ServerSave.Failed
    }

    /**
     * Renames or re-addresses one entry.
     *
     * The entry is found by its old address, because that is the identity: two
     * servers may share a display name and neither is more right than the other.
     */
    fun update(oldAddress: String, name: String, address: String): ServerSave {
        val clean = normaliseAddress(address) ?: return ServerSave.Invalid
        val servers = all()
        val index = servers.indexOfFirst { it.address == oldAddress }
        if (index < 0) return ServerSave.Invalid
        if (clean != oldAddress && servers.any { it.address == clean }) return ServerSave.Duplicate
        val label = name.trim().ifBlank { clean }
        val updated = servers.toMutableList()
        updated[index] = SavedServer(label, clean)
        return if (write(updated)) ServerSave.Done else ServerSave.Failed
    }

    fun remove(address: String): Boolean {
        val servers = all()
        val remaining = servers.filterNot { it.address == address }
        if (remaining.size == servers.size) return false
        return write(remaining)
    }

    private fun write(servers: List<SavedServer>): Boolean = runCatching {
        val rows = JSONArray()
        servers.forEach { server ->
            rows.put(JSONObject().put("name", server.name).put("address", server.address))
        }
        file.parentFile?.mkdirs()
        file.writeText(rows.toString())
        true
    }.getOrDefault(false)

    companion object {

        /** Longest address the game can be handed without it being nonsense. */
        const val MAX_ADDRESS = 253

        /**
         * `host` or `host:port`, trimmed, with an accidental scheme taken off.
         *
         * Null means "the game could not connect to this", and every caller treats
         * that as a refusal rather than saving something that will fail later.
         */
        fun normaliseAddress(raw: String): String? {
            var value = raw.trim()
            if (value.isEmpty() || value.length > MAX_ADDRESS) return null
            // People paste what they see: minecraft:// or a trailing slash.
            value = value.removePrefix("minecraft://").removePrefix("Minecraft://")
            value = value.trimEnd('/')
            if (value.isEmpty()) return null
            if (value.any { it.isWhitespace() }) return null

            val host: String
            val port: String?
            if (value.startsWith("[")) {
                // IPv6 in brackets, optionally with a port.
                val end = value.indexOf(']')
                if (end < 0) return null
                host = value.substring(1, end)
                val rest = value.substring(end + 1)
                port = when {
                    rest.isEmpty() -> null
                    rest.startsWith(":") -> rest.substring(1)
                    else -> return null
                }
            } else {
                val colon = value.lastIndexOf(':')
                val multiple = value.indexOf(':') != colon
                // More than one colon and no brackets is an unbracketed IPv6,
                // which the game cannot be handed in this field.
                if (multiple) return null
                if (colon >= 0) {
                    host = value.substring(0, colon)
                    port = value.substring(colon + 1)
                } else {
                    host = value
                    port = null
                }
            }
            if (host.isBlank()) return null
            if (host.contains('/') || host.contains('\\')) return null
            if (port != null) {
                val number = port.toIntOrNull() ?: return null
                if (number !in 1..65535) return null
            }
            // An IPv6 host keeps its brackets on the way out: without them,
            // "::1" plus a port is a string the game cannot split.
            val rendered = if (host.contains(':')) "[$host]" else host
            return if (port == null) rendered else "$rendered:$port"
        }
    }
}

/**
 * Saying "join this server" to the plan.
 *
 * Quick play is the one field the game reads for this, and it is per instance
 * because that is where the game is started from. The mode is snake_case on the
 * wire: `server`, not `Server`, and a wrong case here would be a launch that
 * quietly starts at the title screen.
 *
 * `settings.server_ip` is deliberately left alone. It is the older direct-connect
 * field, and writing both would be two ways to say one thing, which is a way for
 * them to disagree.
 */
object QuickPlayTarget {
    fun forServer(config: JSONObject, address: String): JSONObject {
        config.put(
            "quickPlay",
            JSONObject()
                .put("mode", "server")
                .put("target", address),
        )
        return config
    }
}
