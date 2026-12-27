package com.example.sshclient.data.prefs

import org.json.JSONArray
import org.json.JSONObject

/** A command pinned to a host, run with one tap from the home screen. */
data class HostAction(
    val id: String,
    val label: String,
    val command: String,
    /** Ask "Run this?" first. For anything that restarts, deletes or deploys. */
    val confirm: Boolean
)

/** What a log view follows on a host. */
data class LogSource(val kind: Kind, val value: String) {
    enum class Kind { FILE, SERVICE, COMMAND }

    val title: String
        get() = when (kind) {
            Kind.FILE -> value
            Kind.SERVICE -> value.ifBlank { "System journal" }
            Kind.COMMAND -> value
        }

    /** The command that prints the last [lines] lines and then keeps following. */
    fun command(lines: Int = 200): String = when (kind) {
        Kind.FILE -> "tail -n $lines -F -- ${shellQuote(value)}"
        Kind.SERVICE -> "journalctl --no-pager -n $lines -f" +
            if (value.isBlank()) "" else " -u ${shellQuote(value)}"
        Kind.COMMAND -> value
    }
}

/** Wraps [s] so a POSIX shell reads it as one literal word. */
fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

/**
 * Actions and log sources live in the settings store as JSON, keyed by
 * host id. Keeping them out of the database means adding them needed no
 * schema change.
 */
internal object HostExtrasJson {

    fun decodeActions(raw: String?): Map<Int, List<HostAction>> = decode(raw) { o ->
        val label = o.optString("label").trim()
        val command = o.optString("command")
        if (label.isEmpty() || command.isBlank()) null
        else HostAction(
            id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
            label = label,
            command = command,
            confirm = o.optBoolean("confirm", false)
        )
    }

    fun encodeActions(map: Map<Int, List<HostAction>>): String = encode(map) { a ->
        JSONObject().put("id", a.id).put("label", a.label).put("command", a.command).put("confirm", a.confirm)
    }

    fun decodeSources(raw: String?): Map<Int, List<LogSource>> = decode(raw) { o ->
        val kind = runCatching { LogSource.Kind.valueOf(o.optString("kind")) }.getOrNull()
        val value = o.optString("value")
        when {
            kind == null -> null
            kind != LogSource.Kind.SERVICE && value.isBlank() -> null
            else -> LogSource(kind, value)
        }
    }

    fun encodeSources(map: Map<Int, List<LogSource>>): String = encode(map) { s ->
        JSONObject().put("kind", s.kind.name).put("value", s.value)
    }

    private fun <T> decode(raw: String?, item: (JSONObject) -> T?): Map<Int, List<T>> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            val out = LinkedHashMap<Int, List<T>>()
            for (key in root.keys()) {
                val id = key.toIntOrNull() ?: continue
                val arr = root.optJSONArray(key) ?: continue
                val list = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(item) }
                if (list.isNotEmpty()) out[id] = list
            }
            out
        }.getOrDefault(emptyMap())
    }

    private fun <T> encode(map: Map<Int, List<T>>, item: (T) -> JSONObject): String {
        val root = JSONObject()
        for ((id, list) in map) {
            if (list.isEmpty()) continue
            val arr = JSONArray()
            list.forEach { arr.put(item(it)) }
            root.put(id.toString(), arr)
        }
        return root.toString()
    }
}
