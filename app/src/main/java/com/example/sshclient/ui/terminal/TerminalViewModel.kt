package com.example.sshclient.ui.terminal

import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import com.example.sshclient.ai.AiSuggester
import com.example.sshclient.ai.AiModel
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import com.example.sshclient.data.repository.SnippetRepository
import com.example.sshclient.data.repository.CommandHistoryRepository
import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sshclient.data.prefs.AppPrefs
import com.example.sshclient.data.prefs.AppPrefsRepository
import com.example.sshclient.data.prefs.CursorStyle
import com.example.sshclient.data.prefs.TerminalTheme
import com.example.sshclient.ssh.CommandResult
import com.example.sshclient.ssh.HostKeyPrompt
import com.example.sshclient.ssh.SftpSession
import com.example.sshclient.ssh.SshSessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class TerminalUiState(
    val title: String = "",
    val profileLabel: String = "",
    val host: String = "",
    val port: Int = 22,
    val username: String = "",
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    val isReconnecting: Boolean = false,
    val reconnectAttempt: Int = 0,
    val error: String? = null,
    val ended: Boolean = false,
    val pendingPrompt: HostKeyPrompt? = null
)

data class SessionTab(
    val profileId: Int,
    val name: String,
    val isConnected: Boolean
)

/**
 * Thin per-host façade over [SshSessionManager]. The session itself
 * lives in the manager, so this ViewModel can come and go (navigation,
 * rotation) without touching the connection.
 */
@HiltViewModel
class TerminalViewModel @Inject constructor(
    private val sessionManager: SshSessionManager,
    private val prefsRepository: AppPrefsRepository,
    @ApplicationContext private val appContext: Context,
    private val screens: com.example.sshclient.ssh.agents.ScreenTracker,
    historyRepository: CommandHistoryRepository,
    snippetRepository: SnippetRepository,
    private val ai: AiSuggester,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    val profileId: Int = savedStateHandle.get<Int>("profileId") ?: -1

    val prefs: StateFlow<AppPrefs> = prefsRepository.prefs.stateIn(
        viewModelScope, SharingStarted.Eagerly, AppPrefs()
    )

    /** Every live session, for the switcher in the toolbar. */
    val sessions: StateFlow<List<SessionTab>> = sessionManager.active
        .map { map ->
            map.values
                .map { SessionTab(it.profileId, it.title.ifBlank { it.profileLabel.ifBlank { "Session" } }, it.isConnected) }
                .sortedBy { it.name.lowercase() }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun setTheme(t: TerminalTheme) = viewModelScope.launch { prefsRepository.setTheme(t) }
    fun setFontSize(v: Float) = viewModelScope.launch { prefsRepository.setFontSize(v) }
    fun setCursorStyle(s: CursorStyle) = viewModelScope.launch { prefsRepository.setCursorStyle(s) }
    fun setCursorBlink(b: Boolean) = viewModelScope.launch { prefsRepository.setCursorBlink(b) }

    val uiState: StateFlow<TerminalUiState> = sessionManager.stateOf(profileId)
        .map { s ->
            TerminalUiState(
                title = s.title,
                profileLabel = s.profileLabel,
                host = s.host,
                port = s.port,
                username = s.username,
                isConnecting = s.isConnecting,
                isConnected = s.isConnected,
                isReconnecting = s.isReconnecting,
                reconnectAttempt = s.reconnectAttempt,
                error = s.error,
                ended = s.ended,
                pendingPrompt = s.pendingPrompt
            )
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, TerminalUiState())

    val output: Flow<ByteArray> = sessionManager.outputOf(profileId)

    /** The terminal came to the front or left it; agent alerts stay quiet while it is in front. */
    fun setInFront(inFront: Boolean) {
        if (inFront) screens.terminalInFront.value = profileId
        else screens.terminalInFront.compareAndSet(profileId, null)
    }

    fun connect() = sessionManager.connect(profileId)

    fun send(data: String) {
        noteTyped(data)
        sessionManager.write(profileId, data)
    }

    // ── Command suggestions ──────────────────────────────────────────
    //
    // The page reports the cursor's line whenever it changes. While nothing
    // has been typed since the last Enter, that line *is* the prompt; from
    // then on, whatever stands after it is the command being typed. Reading
    // it off the screen (rather than counting key presses) keeps it right
    // after Tab completion, history recall and editing in the middle.

    /** What is typed after the prompt, or null when this is not a shell prompt. */
    private val typedLine = MutableStateFlow<String?>(null)
    private var promptText: String? = null
    private var typedSinceEnter = false
    private var lastCursorLine: String? = null

    private fun noteTyped(data: String) {
        // Enter, Ctrl-C and Ctrl-D end the line; the next line seen is a prompt again.
        if (data.any { it == '\r' || it == '\n' || it == '\u0003' || it == '\u0004' }) {
            typedSinceEnter = false
            typedLine.value = null
        } else if (!typedSinceEnter) {
            // First key of a new command: what the screen showed until now was the prompt.
            typedSinceEnter = true
            promptText = lastCursorLine
        }
    }

    fun onCursorLine(line: String?) {
        lastCursorLine = line
        typedLine.value = when {
            line == null -> null
            !typedSinceEnter -> if (CommandSuggester.looksLikeShellPrompt(line)) "" else null
            else -> promptText?.takeIf { CommandSuggester.looksLikeShellPrompt(it) && line.startsWith(it) }
                ?.let { line.substring(it.length) }
        }
    }

    private val historyCommands: StateFlow<List<String>> = historyRepository.forProfile(profileId, 500)
        .map { rows -> rows.map { it.command } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val savedCommands: StateFlow<List<String>> = snippetRepository.observe()
        .map { rows -> rows.map { it.command } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Names of the programs on the host, asked once per connection. */
    private val hostCommands = MutableStateFlow<List<String>>(emptyList())

    init {
        viewModelScope.launch {
            sessionManager.stateOf(profileId).map { it.isConnected }.distinctUntilChanged().collect { up ->
                if (!up || hostCommands.value.isNotEmpty()) return@collect
                // `compgen -c` only lists names; it runs nothing.
                val r = runCatching {
                    sessionManager.execOneShot(profileId, "bash -lc 'compgen -c' 2>/dev/null | sort -u | head -n 6000", 12_000)
                }.getOrNull() ?: return@collect
                hostCommands.value = r.stdout.lineSequence()
                    .map { it.trim() }
                    .filter { it.length in 2..40 && it.all { c -> c.isLetterOrDigit() || c in "._+-" } }
                    .toList()
            }
        }
    }

    private val localSuggestions: Flow<List<Suggestion>> =
        combine(typedLine, historyCommands, savedCommands, hostCommands, prefs) { typed, history, saved, host, p ->
            if (typed == null || !p.commandSuggestions) emptyList()
            else CommandSuggester.suggest(typed, history, saved, host)
        }.flowOn(Dispatchers.Default)

    // ── AI suggestions ───────────────────────────────────────────────
    //
    // Asked only at a shell prompt, only after typing has paused, and the
    // question in flight is dropped the moment the line changes.

    private val aiSuggestions = MutableStateFlow<List<Suggestion>>(emptyList())
    private val _aiBusy = MutableStateFlow(false)
    /** A question is with the AI right now. */
    val aiBusy: StateFlow<Boolean> = _aiBusy.asStateFlow()
    private val _aiProblem = MutableStateFlow<String?>(null)
    /** Why the AI is not answering, to show once. */
    val aiProblem: StateFlow<String?> = _aiProblem.asStateFlow()
    fun clearAiProblem() { _aiProblem.value = null }

    private var screenTail: String? = null
    fun onScreenTail(text: String) { screenTail = text }

    private val aiAnswers = object : LinkedHashMap<String, List<String>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?) = size > 40
    }
    private var aiPausedUntil = 0L

    private data class AiConfig(val on: Boolean, val model: String, val screen: Boolean)

    init {
        viewModelScope.launch {
            val config = prefs.map { AiConfig(it.aiSuggestions && it.commandSuggestions, it.aiModel, it.aiSendScreen) }
                .distinctUntilChanged()
            combine(typedLine, config) { typed, c -> typed to c }.collectLatest { (typed, c) ->
                aiSuggestions.value = emptyList()
                _aiBusy.value = false
                if (typed == null || !c.on) return@collectLatest
                // Wait for a pause in the typing; longer when nothing is typed yet.
                delay(if (typed.isBlank()) 1_200 else 800)
                if (System.currentTimeMillis() < aiPausedUntil) return@collectLatest
                val key = prefsRepository.aiApiKey()
                if (key.isEmpty()) return@collectLatest

                val history = historyCommands.value
                val screen = screenTail.takeIf { c.screen }
                val line = typed.trimStart()
                val cacheKey = line + "\u0000" + history.firstOrNull() + "\u0000" + screen.hashCode()
                val commands = aiAnswers[cacheKey] ?: run {
                    _aiBusy.value = true
                    val outcome = try {
                        ai.suggest(key, AiModel.of(c.model), line, history.take(20).reversed(), screen)
                    } finally {
                        _aiBusy.value = false
                    }
                    when (outcome) {
                        is AiSuggester.Outcome.Ok -> outcome.commands.also { aiAnswers[cacheKey] = it }
                        is AiSuggester.Outcome.Failed -> {
                            // Do not hammer a service that is refusing; say why, once.
                            aiPausedUntil = System.currentTimeMillis() + when (outcome.reason) {
                                AiSuggester.Reason.BAD_KEY -> 10 * 60_000L
                                AiSuggester.Reason.RATE_LIMITED -> 60_000L
                                else -> 20_000L
                            }
                            if (outcome.reason != AiSuggester.Reason.OFFLINE) _aiProblem.value = outcome.message
                            emptyList()
                        }
                    }
                }
                aiSuggestions.value = commands.filter { it != line }.map { cmd ->
                    // Continue the line where it does; otherwise clear the line (Ctrl-U) and type the command.
                    val insert = if (cmd.startsWith(line)) cmd.substring(line.length) else "\u0015$cmd"
                    Suggestion(cmd, insert, fromAi = true)
                }
            }
        }
    }

    val suggestions: StateFlow<List<Suggestion>> =
        combine(localSuggestions, aiSuggestions) { local, fromAi ->
            // The AI's first; the same command is not shown twice.
            (fromAi + local).distinctBy { it.insert }.take(10)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setAiSuggestions(on: Boolean) = viewModelScope.launch { prefsRepository.setAiSuggestions(on) }
    fun saveAi(key: String?, model: AiModel, sendScreen: Boolean) = viewModelScope.launch {
        aiPausedUntil = 0
        prefsRepository.saveAiSettings(key, model.id, sendScreen, enable = true)
    }
    fun removeAiKey() = viewModelScope.launch { prefsRepository.removeAiKey() }

    /** Types the rest of a suggestion. */
    fun acceptSuggestion(s: Suggestion) = send(s.insert)
    fun onResize(cols: Int, rows: Int) = sessionManager.resize(profileId, cols, rows)
    fun disconnect() = sessionManager.disconnect(profileId)

    fun resolvePrompt(trust: Boolean) = sessionManager.resolveHostKeyPrompt(profileId, trust)

    /** Drops the stored key for this host, then tries again so the user can re-trust it. */
    fun forgetHostKeyAndRetry() = viewModelScope.launch {
        withContext(Dispatchers.IO) { sessionManager.forgetHostKey(profileId) }
        sessionManager.resolveHostKeyPrompt(profileId, false)
        sessionManager.disconnect(profileId)
        sessionManager.connect(profileId)
    }

    // ── Run a command and show its output ────────────────────────────

    private val _execResult = MutableStateFlow<CommandResult?>(null)
    val execResult: StateFlow<CommandResult?> = _execResult.asStateFlow()

    private val _execBusy = MutableStateFlow(false)
    val execBusy: StateFlow<Boolean> = _execBusy.asStateFlow()

    private var execJob: Job? = null

    private fun launchExec(block: suspend () -> CommandResult) {
        execJob?.cancel()
        execJob = viewModelScope.launch {
            _execBusy.value = true
            _execResult.value = null
            try {
                _execResult.value = block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _execResult.value = CommandResult(-1, "", t.message ?: t.javaClass.simpleName)
            } finally {
                _execBusy.value = false
            }
        }
    }

    fun runExec(command: String) {
        if (command.isBlank()) return
        launchExec { sessionManager.execOneShot(profileId, command.trim(), timeoutMs = 60_000) }
    }

    /** Stops a running command and forgets the last result. */
    fun cancelExec() {
        execJob?.cancel()
        execJob = null
        _execBusy.value = false
        _execResult.value = null
    }

    /** Uploads a local script to a temp file on the host, runs it, removes it. */
    fun runScript(uri: Uri) = launchExec {
        val raw = sessionManager.rawClient(profileId) ?: error("Connect the session first")
        val remotePath = "/tmp/.sshclient_${System.currentTimeMillis()}.sh"
        val tmp = File(appContext.cacheDir, "run_script_${System.currentTimeMillis()}.tmp")
        val sftp = SftpSession(raw)
        try {
            withContext(Dispatchers.IO) {
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { out -> input.copyTo(out) }
                } ?: error("Could not read the selected file")
            }
            sftp.upload(tmp, remotePath)
            sftp.chmod(remotePath, "700".toInt(8))
        } finally {
            tmp.delete()
            sftp.close()
        }
        sessionManager.execOneShot(
            profileId,
            "sh '$remotePath'; _rc=\$?; rm -f '$remotePath'; exit \$_rc",
            timeoutMs = 120_000
        )
    }
}
