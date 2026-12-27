package com.example.sshclient.ui.dashboard

/**
 * Best-effort parsers for the canned probe outputs. Each returns null (or
 * an empty list) when the input doesn't match its expected shape, so the
 * UI can fall back to raw monospaced text without losing information.
 */

// ── uptime ───────────────────────────────────────────────────────────────

data class UptimeData(
    val uptime: String,
    val users: Int?,
    val load1: Double,
    val load5: Double,
    val load15: Double
)

private val LOAD_RE = Regex("""load average[s]?:\s*([\d.]+)[,\s]+([\d.]+)[,\s]+([\d.]+)""")
private val UP_RE = Regex("""up\s+(.*?)(?:,\s*\d+\s+user|,\s*load|$)""")
private val USERS_RE = Regex("""(\d+)\s+user""")

fun parseUptime(text: String): UptimeData? {
    val line = text.lineSequence().firstOrNull { LOAD_RE.containsMatchIn(it) } ?: return null
    val load = LOAD_RE.find(line) ?: return null
    val up = UP_RE.find(line)?.groupValues?.get(1)?.trim()?.removeSuffix(",")?.trim()
        ?: return null
    val users = USERS_RE.find(line)?.groupValues?.get(1)?.toIntOrNull()
    return UptimeData(
        uptime = up,
        users = users,
        load1 = load.groupValues[1].toDouble(),
        load5 = load.groupValues[2].toDouble(),
        load15 = load.groupValues[3].toDouble()
    )
}

// ── free -h ──────────────────────────────────────────────────────────────

data class MemRow(
    val total: String,
    val used: String,
    val available: String?,
    val totalBytes: Long,
    val usedBytes: Long
) {
    val usedFraction: Float
        get() = if (totalBytes <= 0) 0f else (usedBytes.toFloat() / totalBytes.toFloat())
}

data class FreeOutput(val mem: MemRow?, val swap: MemRow?)

fun parseFreeOutput(text: String): FreeOutput? {
    var mem: MemRow? = null
    var swap: MemRow? = null
    for (line in text.lineSequence().map { it.trim() }) {
        if (line.startsWith("Mem:", ignoreCase = true)) {
            mem = parseMemLine(line)
        } else if (line.startsWith("Swap:", ignoreCase = true)) {
            swap = parseMemLine(line)
        }
    }
    if (mem == null && swap == null) return null
    return FreeOutput(mem, swap)
}

private fun parseMemLine(line: String): MemRow? {
    val parts = line.split(Regex("""\s+""")).drop(1)  // drop "Mem:" / "Swap:"
    if (parts.size < 2) return null
    val total = parts.getOrNull(0) ?: return null
    val used = parts.getOrNull(1) ?: return null
    val available = parts.lastOrNull()?.takeIf { parts.size >= 6 }  // free -h has 6 cols for Mem
    val totalBytes = parseSize(total) ?: return null
    val usedBytes = parseSize(used) ?: return null
    return MemRow(total, used, available, totalBytes, usedBytes)
}

// ── df -h ────────────────────────────────────────────────────────────────

data class DfRow(
    val filesystem: String,
    val size: String,
    val used: String,
    val mount: String,
    val usedFraction: Float
)

fun parseDfOutput(text: String): List<DfRow> {
    val out = mutableListOf<DfRow>()
    for ((index, raw) in text.lineSequence().withIndex()) {
        if (index == 0) continue  // header
        val line = raw.trim()
        if (line.isEmpty()) continue
        val parts = line.split(Regex("""\s+"""))
        // typical: Filesystem Size Used Avail Use% Mounted-on
        if (parts.size < 6) continue
        val pct = parts[4].removeSuffix("%").toIntOrNull() ?: continue
        // Mount can contain spaces; rejoin remainder
        val mount = parts.subList(5, parts.size).joinToString(" ")
        out += DfRow(
            filesystem = parts[0],
            size = parts[1],
            used = parts[2],
            mount = mount,
            usedFraction = pct.coerceIn(0, 100) / 100f
        )
    }
    return out
}

// ── systemctl --failed ───────────────────────────────────────────────────

data class FailedUnits(val failed: List<String>)

fun parseSystemctlFailed(text: String): FailedUnits? {
    // Common outputs:
    //   "0 loaded units listed."
    //   header + bullet lines like "● nginx.service loaded failed failed Nginx"
    //   "systemd not available" (our fallback)
    if (text.contains("systemd not available", ignoreCase = true)) return null
    val units = mutableListOf<String>()
    for (raw in text.lineSequence()) {
        val line = raw.trim()
        // The bullet glyph varies; match common ones plus a plain unit name fallback.
        val cleaned = line.trimStart('●', '*', '×', '✗', ' ').trim()
        if (cleaned.endsWith(".service") || cleaned.contains(".service ")) {
            val name = cleaned.substringBefore(' ').trim()
            if (name.endsWith(".service")) units += name
        } else if (line.startsWith("●") || line.startsWith("*")) {
            val name = cleaned.substringBefore(' ').trim()
            if (name.isNotEmpty()) units += name
        }
    }
    return FailedUnits(units.distinct())
}

// ── size parsing ─────────────────────────────────────────────────────────

private val SIZE_RE = Regex("""^([\d.]+)\s*([KMGTPE])?i?[Bb]?$""", RegexOption.IGNORE_CASE)

/** Parses sizes like "7.7Gi", "234Mi", "2.0G", "512B", "0". Returns bytes. */
fun parseSize(s: String): Long? {
    val trimmed = s.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed == "0" || trimmed == "0B" || trimmed == "0Bi") return 0L
    val m = SIZE_RE.matchEntire(trimmed) ?: return null
    val num = m.groupValues[1].toDoubleOrNull() ?: return null
    val mult: Long = when (m.groupValues[2].uppercase()) {
        "K" -> 1024L
        "M" -> 1024L * 1024
        "G" -> 1024L * 1024 * 1024
        "T" -> 1024L * 1024 * 1024 * 1024
        "P" -> 1024L * 1024 * 1024 * 1024 * 1024
        "E" -> 1024L * 1024 * 1024 * 1024 * 1024 * 1024
        else -> 1L
    }
    return (num * mult).toLong()
}
