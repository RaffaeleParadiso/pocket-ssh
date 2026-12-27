package com.example.sshclient.ssh

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** A host's vital signs, as shown on its card. Any part can be missing. */
data class HostHealth(
    /** One-minute load average. */
    val load: Double?,
    val cores: Int?,
    /** Share of memory in use, 0..1. */
    val memory: Float?,
    /** Share of the root filesystem in use, 0..1. */
    val disk: Float?,
    val at: Long
) {
    val isEmpty: Boolean get() = load == null && memory == null && disk == null
}

/**
 * Keeps load, memory and disk figures for every connected host, read over
 * the session that is already open. It only works while the home screen
 * is in front ([setWatching]); nothing runs in the background for it.
 */
@Singleton
class HostHealthMonitor @Inject constructor(
    private val sessions: SshSessionManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val watching = MutableStateFlow(false)
    private val _health = MutableStateFlow<Map<Int, HostHealth>>(emptyMap())
    val health: StateFlow<Map<Int, HostHealth>> = _health.asStateFlow()

    init {
        scope.launch {
            val connected = sessions.active
                .map { all -> all.filterValues { it.isConnected }.keys }
                .distinctUntilChanged()
            // Restarts (and so refreshes at once) whenever a host connects,
            // a host drops, or the home screen comes back to the front.
            combine(watching, connected) { on, ids -> if (on) ids else emptySet() }.collectLatest { ids ->
                _health.update { it.filterKeys { id -> id in ids } }
                if (ids.isEmpty()) return@collectLatest
                while (true) {
                    coroutineScope { ids.map { id -> async { refresh(id) } }.awaitAll() }
                    delay(REFRESH_MS)
                }
            }
        }
    }

    fun setWatching(on: Boolean) { watching.value = on }

    private suspend fun refresh(profileId: Int) {
        val text = withTimeoutOrNull(12_000) {
            runCatching { sessions.execOneShot(profileId, PROBE, 8_000) }.getOrNull()
        }?.stdout ?: return
        val parsed = parseHealth(text, System.currentTimeMillis())
        if (!parsed.isEmpty) _health.update { it + (profileId to parsed) }
    }

    companion object {
        private const val REFRESH_MS = 30_000L
        private const val SEP = "@@"

        /** Linux only; on anything else every part comes back empty and the card shows nothing. */
        private const val PROBE =
            "cat /proc/loadavg 2>/dev/null; echo $SEP; " +
                "nproc 2>/dev/null; echo $SEP; " +
                "grep -E '^(MemTotal|MemAvailable):' /proc/meminfo 2>/dev/null; echo $SEP; " +
                "df -P / 2>/dev/null | tail -n 1"

        internal fun parseHealth(text: String, now: Long): HostHealth {
            val parts = text.split(SEP).map { it.trim() }
            val load = parts.getOrNull(0)?.substringBefore(' ')?.toDoubleOrNull()
            val cores = parts.getOrNull(1)?.lineSequence()?.firstOrNull()?.trim()?.toIntOrNull()?.takeIf { it > 0 }

            var total = 0L
            var available = -1L
            parts.getOrNull(2)?.lineSequence()?.forEach { line ->
                val kb = line.substringAfter(':').trim().substringBefore(' ').toLongOrNull() ?: return@forEach
                if (line.startsWith("MemTotal")) total = kb
                if (line.startsWith("MemAvailable")) available = kb
            }
            val memory = if (total > 0 && available >= 0) (1f - available.toFloat() / total).coerceIn(0f, 1f) else null

            // "Filesystem 1024-blocks Used Available Capacity Mounted on"
            val disk = parts.getOrNull(3)?.split(Regex("\\s+"))
                ?.firstOrNull { it.endsWith("%") }?.removeSuffix("%")?.toIntOrNull()
                ?.let { it.coerceIn(0, 100) / 100f }

            return HostHealth(load, cores, memory, disk, now)
        }
    }
}
