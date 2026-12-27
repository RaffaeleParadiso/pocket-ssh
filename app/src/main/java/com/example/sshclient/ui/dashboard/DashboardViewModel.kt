package com.example.sshclient.ui.dashboard

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sshclient.ssh.SshSessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A canned health-probe shown as a card on the dashboard. */
data class Probe(
    val id: String,
    val title: String,
    val command: String
)

data class ProbeResult(
    val output: String = "",
    val isError: Boolean = false,
    val running: Boolean = false,
    val runAtMs: Long = 0L
)

data class DashboardUi(
    val profileId: Int,
    val profileLabel: String = "",
    val connected: Boolean = false,
    val probes: List<Probe> = DEFAULT_PROBES,
    val results: Map<String, ProbeResult> = emptyMap(),
    val anyRunning: Boolean = false
)

private val DEFAULT_PROBES = listOf(
    Probe("uptime", "Uptime & load", "uptime"),
    Probe("memory", "Memory", "free -h 2>/dev/null || vm_stat"),
    Probe("disk", "Disk usage", "df -h"),
    Probe(
        "failed",
        "Failed services",
        "systemctl --failed --no-pager 2>/dev/null || echo 'systemd not available'"
    )
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val sessionManager: SshSessionManager
) : ViewModel() {

    private val profileId: Int = savedStateHandle.get<Int>("profileId") ?: -1

    private val _results = MutableStateFlow<Map<String, ProbeResult>>(emptyMap())

    val state: StateFlow<DashboardUi> =
        combine(sessionManager.stateOf(profileId), _results) { session, results ->
            DashboardUi(
                profileId = profileId,
                profileLabel = session.profileLabel,
                connected = session.isConnected,
                results = results,
                anyRunning = results.values.any { it.running }
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUi(profileId))

    fun refreshAll() {
        viewModelScope.launch {
            DEFAULT_PROBES.map { probe ->
                async { runProbe(probe) }
            }.awaitAll()
        }
    }

    fun refresh(probeId: String) {
        val probe = DEFAULT_PROBES.firstOrNull { it.id == probeId } ?: return
        viewModelScope.launch { runProbe(probe) }
    }

    private suspend fun runProbe(probe: Probe) {
        markRunning(probe.id, true)
        val result = runCatching { sessionManager.execOneShot(profileId, probe.command) }
        val now = System.currentTimeMillis()
        _results.update { map ->
            val r = result.fold(
                onSuccess = { cr ->
                    val out = cr.stdout.ifBlank { cr.stderr }.trimEnd()
                    ProbeResult(
                        output = out.ifBlank { "(no output)" },
                        isError = cr.exitCode != 0 && cr.stdout.isBlank(),
                        running = false,
                        runAtMs = now
                    )
                },
                onFailure = { e ->
                    ProbeResult(
                        output = e.message ?: e.javaClass.simpleName,
                        isError = true,
                        running = false,
                        runAtMs = now
                    )
                }
            )
            map + (probe.id to r)
        }
    }

    private fun markRunning(probeId: String, running: Boolean) {
        _results.update { map ->
            val current = map[probeId] ?: ProbeResult()
            map + (probeId to current.copy(running = running))
        }
    }
}
