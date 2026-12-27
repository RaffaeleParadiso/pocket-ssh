package com.example.sshclient.ui.agents

import com.example.sshclient.ssh.agents.AgentConversation
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sshclient.ssh.SshSessionManager
import com.example.sshclient.ssh.agents.AgentHubClient
import com.example.sshclient.ssh.agents.AgentProbe
import com.example.sshclient.ssh.agents.AgentRequest
import com.example.sshclient.ssh.agents.AgentSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AgentsUi(
    val hostName: String = "",
    val connecting: Boolean = true,
    val connected: Boolean = false,
    val connectionError: String? = null,
    /** The host's key needs the owner's decision before the connection can continue. */
    val hostKeyPrompt: com.example.sshclient.ssh.HostKeyPrompt? = null,
    /** `null` until the host has answered once. */
    val probe: AgentProbe? = null,
    /** Setup or removal is running on the host. */
    val working: Boolean = false,
    /** Requests whose answer is on its way, so their buttons can be disabled. */
    val sending: Set<String> = emptySet(),
    val message: String? = null,
    /** The agent that is opened to read and write to, if any. */
    val openId: String? = null,
    /** Its conversation; `null` until the host has answered. */
    val conversation: AgentConversation? = null,
    /** A typed message is on its way to the agent. */
    val sendingMessage: Boolean = false
)

/**
 * Polls the host's agent companion while the screen is visible. Polling is
 * also what tells the companion "the owner is looking", which is the only
 * time an agent waits for an answer from here rather than asking locally.
 */
@HiltViewModel
class AgentsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val sessionManager: SshSessionManager,
    private val hub: AgentHubClient,
    private val prefs: com.example.sshclient.data.prefs.AppPrefsRepository,
    private val screens: com.example.sshclient.ssh.agents.ScreenTracker
) : ViewModel() {

    val profileId: Int = savedStateHandle.get<Int>("profileId") ?: -1

    private val _ui = MutableStateFlow(AgentsUi())
    val ui: StateFlow<AgentsUi> = _ui.asStateFlow()

    private var pollJob: Job? = null

    init {
        viewModelScope.launch {
            sessionManager.stateOf(profileId).collect { s ->
                _ui.update {
                    it.copy(
                        hostName = s.title.ifBlank { s.profileLabel },
                        connecting = s.isConnecting || s.isReconnecting,
                        connected = s.isConnected,
                        connectionError = if (s.isConnected || s.isConnecting || s.isReconnecting) null else s.error,
                        hostKeyPrompt = s.pendingPrompt
                    )
                }
            }
        }
    }

    /** The screen came to the foreground. */
    fun start() {
        screens.agentsInFront.value = profileId
        sessionManager.connect(profileId)
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            while (isActive) {
                if (_ui.value.connected && !_ui.value.working) { refresh(); loadConversation() }
                delay(if (_ui.value.connected) POLL_MS else 600)
            }
        }
    }

    /** The screen left the foreground: stop polling, so agents stop waiting on the phone. */
    fun stop() {
        screens.agentsInFront.compareAndSet(profileId, null)
        pollJob?.cancel()
        pollJob = null
    }

    fun retryConnection() = sessionManager.connect(profileId)

    fun resolveHostKey(trust: Boolean) = sessionManager.resolveHostKeyPrompt(profileId, trust)

    fun forgetHostKeyAndRetry() = viewModelScope.launch {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { sessionManager.forgetHostKey(profileId) }
        sessionManager.resolveHostKeyPrompt(profileId, false)
        sessionManager.disconnect(profileId)
        sessionManager.connect(profileId)
    }

    private suspend fun refresh() {
        val raw = hub.probe(profileId, watching = true)
        // The script can be present while Claude Code no longer calls it
        // (monitoring was removed): that is "not set up", not an empty list.
        val p = when {
            raw is AgentProbe.Ready && !raw.status.hooks -> AgentProbe.NotInstalled(python = true)
            raw is AgentProbe.Outdated && !raw.status.hooks -> AgentProbe.NotInstalled(python = true)
            else -> raw
        }
        // Background alerts only make sense for hosts that have the helper.
        when (p) {
            is AgentProbe.Ready, is AgentProbe.Outdated -> prefs.setAgentHost(profileId, true)
            is AgentProbe.NotInstalled -> prefs.setAgentHost(profileId, false)
            is AgentProbe.Failed -> Unit
        }
        _ui.update { cur ->
            // A single failed poll should not blank a list that was fine a moment ago.
            if (p is AgentProbe.Failed && cur.probe is AgentProbe.Ready) cur else cur.copy(probe = p)
        }
    }

    fun install() = hostJob { hub.install(profileId) }
    fun uninstall() = hostJob { hub.uninstall(profileId) }

    private fun hostJob(block: suspend () -> Result<String>) {
        if (_ui.value.working) return
        _ui.update { it.copy(working = true) }
        viewModelScope.launch {
            val r = block()
            _ui.update { it.copy(working = false, message = r.getOrElse { e -> e.message ?: "It did not work" }) }
            refresh()
        }
    }

    fun decide(request: AgentRequest, decision: String) = send(request.id) {
        hub.answerPermission(profileId, request.id, decision)
    }

    fun choose(request: AgentRequest, choices: List<List<String>>) = send(request.id) {
        hub.answerQuestion(profileId, request.id, choices)
    }

    fun letAgentAskThere(request: AgentRequest) = send(request.id) {
        hub.answerPermission(profileId, request.id, "pass")
    }

    private fun send(requestId: String, block: suspend () -> Result<Unit>) {
        if (requestId in _ui.value.sending) return
        _ui.update { it.copy(sending = it.sending + requestId) }
        viewModelScope.launch {
            val r = block()
            r.onFailure { e -> _ui.update { it.copy(message = e.message ?: "Could not send the answer") } }
            refresh()
            _ui.update { it.copy(sending = it.sending - requestId) }
        }
    }

    // ── One agent, opened ───────────────────────────────────────────────

    fun open(sessionId: String) {
        _ui.update { it.copy(openId = sessionId, conversation = null) }
        viewModelScope.launch { loadConversation() }
    }

    fun close() = _ui.update { it.copy(openId = null, conversation = null) }

    private fun openSession(): AgentSession? {
        val id = _ui.value.openId ?: return null
        val sessions = when (val p = _ui.value.probe) {
            is AgentProbe.Ready -> p.status.sessions
            is AgentProbe.Outdated -> p.status.sessions
            else -> emptyList()
        }
        return sessions.firstOrNull { it.id == id }
    }

    private suspend fun loadConversation() {
        val id = _ui.value.openId ?: return
        hub.conversation(profileId, id).onSuccess { c ->
            _ui.update { if (it.openId == id) it.copy(conversation = c) else it }
        }
    }

    /** Sends what the owner typed to the opened agent, as if typed at its prompt. */
    fun sendMessage(text: String) {
        val session = openSession() ?: return
        val line = text.trim().split(Regex("\\s+")).joinToString(" ")
        if (line.isEmpty() || _ui.value.sendingMessage) return
        _ui.update { it.copy(sendingMessage = true) }
        viewModelScope.launch {
            val result: Result<Unit> = when (session.reach) {
                // The agent sits in this app's own terminal for the host:
                // type into that terminal, then press Enter.
                "here" -> runCatching {
                    sessionManager.write(profileId, line)
                    delay(300)
                    sessionManager.write(profileId, "\r")
                }
                "tmux" -> hub.send(profileId, session.id, line)
                else -> Result.failure(IllegalStateException("This agent cannot be reached from here"))
            }
            result.onFailure { e -> _ui.update { it.copy(message = e.message ?: "Could not send the message") } }
            delay(700)
            refresh(); loadConversation()
            _ui.update { it.copy(sendingMessage = false) }
        }
    }

    /** Presses Esc for the opened agent: stops what it is doing. */
    fun interrupt() {
        val session = openSession() ?: return
        viewModelScope.launch {
            when (session.reach) {
                "here" -> sessionManager.write(profileId, "\u001b")
                "tmux" -> hub.interrupt(profileId, session.id)
                    .onFailure { e -> _ui.update { it.copy(message = e.message ?: "Could not stop it") } }
            }
            delay(500)
            refresh()
        }
    }

    fun dismiss(session: AgentSession) {
        viewModelScope.launch {
            hub.dismiss(profileId, session.id)
            refresh()
        }
    }

    /** Types (without running) the command that attaches to the agent's tmux session. */
    fun typeAttachCommand(tmux: String): Boolean {
        if (!AgentHubClient.SAFE_TMUX.matches(tmux)) return false
        sessionManager.write(profileId, "tmux attach -t $tmux")
        return true
    }

    fun clearMessage() = _ui.update { it.copy(message = null) }

    override fun onCleared() {
        stop()
        super.onCleared()
    }

    private companion object {
        const val POLL_MS = 2_000L
    }
}
