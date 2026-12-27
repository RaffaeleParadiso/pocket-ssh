package com.example.sshclient.ui.tunnels

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sshclient.data.model.PortForward
import com.example.sshclient.data.repository.PortForwardRepository
import com.example.sshclient.data.repository.ProfileRepository
import com.example.sshclient.ssh.SshSessionManager
import com.example.sshclient.ssh.TunnelManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class TunnelsUi(
    val profileId: Int,
    val profileLabel: String = "",
    val connected: Boolean = false,
    val rules: List<PortForward> = emptyList(),
    val running: Set<Int> = emptySet(),
    val message: String? = null
)

@HiltViewModel
class TunnelsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repo: PortForwardRepository,
    private val profileRepo: ProfileRepository,
    private val sessionManager: SshSessionManager,
    private val tunnelManager: TunnelManager
) : ViewModel() {

    private val profileId: Int = savedStateHandle.get<Int>("profileId") ?: -1

    private val _msg = MutableStateFlow<String?>(null)

    val state: StateFlow<TunnelsUi> =
        combine(
            repo.forProfile(profileId),
            sessionManager.stateOf(profileId),
            tunnelManager.running,
            _msg
        ) { rules, sessionState, running, msg ->
            TunnelsUi(
                profileId = profileId,
                profileLabel = sessionState.profileLabel,
                connected = sessionState.isConnected,
                rules = rules,
                running = running,
                message = msg
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TunnelsUi(profileId))

    fun save(rule: PortForward, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            if (rule.id == 0) repo.save(rule) else {
                // A running tunnel keeps its old ports; restart it with the new ones.
                tunnelManager.stop(rule.id)
                repo.update(rule)
            }
            onDone()
        }
    }

    fun delete(id: Int) = viewModelScope.launch {
        tunnelManager.stop(id)
        repo.delete(id)
    }

    fun toggle(rule: PortForward) {
        viewModelScope.launch {
            if (tunnelManager.isRunning(rule.id)) {
                tunnelManager.stop(rule.id)
                _msg.value = "Tunnel stopped"
            } else {
                val client = sessionManager.rawClient(profileId)
                if (client == null) {
                    _msg.value = "Open a terminal session to this host first. Tunnels run through it."
                } else {
                    val result = withContext(Dispatchers.IO) { tunnelManager.start(client, rule) }
                    result.onSuccess { _msg.value = "Tunnel started on port ${rule.listenPort}" }
                        .onFailure { _msg.value = "Could not start: ${it.message ?: it.javaClass.simpleName}" }
                }
            }
        }
    }

    /**
     * Ensure the tunnel is running, then invoke [onReady] with the local
     * listen host/port so the caller can navigate to the in-app browser.
     * Used by the "Open in browser" shortcut on LOCAL forward rules.
     */
    fun openInBrowser(rule: PortForward, onReady: (host: String, port: Int) -> Unit) {
        viewModelScope.launch {
            if (!tunnelManager.isRunning(rule.id)) {
                val client = sessionManager.rawClient(profileId)
                if (client == null) {
                    _msg.value = "Open a terminal session to this host first. Tunnels run through it."
                    return@launch
                }
                val result = withContext(Dispatchers.IO) { tunnelManager.start(client, rule) }
                result.onFailure {
                    _msg.value = "Could not start: ${it.message ?: it.javaClass.simpleName}"
                    return@launch
                }
            }
            onReady(rule.listenHost.ifBlank { "127.0.0.1" }, rule.listenPort)
        }
    }

    fun clearMessage() { _msg.value = null }
}
