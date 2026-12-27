package com.example.sshclient.ui.logs

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sshclient.data.prefs.AppPrefsRepository
import com.example.sshclient.data.prefs.LogSource
import com.example.sshclient.ssh.SshSessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LogLine(val id: Long, val text: String, val level: Level) {
    enum class Level { NORMAL, WARNING, ERROR }
}

/** Where the view of one source stands. */
data class LogFeed(
    val source: LogSource? = null,
    val lines: List<LogLine> = emptyList(),
    val paused: Boolean = false,
    /** Lines that arrived while paused and are not shown yet. */
    val held: Int = 0,
    /** The command stopped by itself (file removed, service gone, permission denied). */
    val ended: Boolean = false,
    val error: String? = null
)

data class LogUi(
    val hostName: String = "",
    val connected: Boolean = false,
    val recents: List<LogSource> = emptyList(),
    val feed: LogFeed = LogFeed()
)

@HiltViewModel
class LogViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val sessions: SshSessionManager,
    private val prefs: AppPrefsRepository
) : ViewModel() {

    private val profileId: Int = savedStateHandle.get<Int>("profileId") ?: -1

    private val feed = MutableStateFlow(LogFeed())

    // Everything received, newest last. Touched only on the main thread.
    private val buffer = ArrayDeque<LogLine>()
    private var nextId = 0L
    private var dirty = false
    private var heldSincePause = 0
    private var job: Job? = null

    val ui: StateFlow<LogUi> = combine(
        sessions.stateOf(profileId),
        prefs.logSources.map { it[profileId].orEmpty() },
        feed
    ) { session, recents, f ->
        LogUi(
            hostName = session.title.ifBlank { session.profileLabel },
            connected = session.isConnected,
            recents = recents,
            feed = f
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LogUi())

    init {
        // The list is refreshed a few times a second at most, however fast
        // the log is written.
        viewModelScope.launch {
            while (true) {
                delay(120)
                if (!dirty) continue
                dirty = false
                if (feed.value.paused) feed.update { it.copy(held = heldSincePause) }
                else feed.update { it.copy(lines = buffer.toList(), held = 0) }
            }
        }
    }

    fun open(source: LogSource) {
        job?.cancel()
        buffer.clear(); dirty = false; heldSincePause = 0
        feed.value = LogFeed(source = source)
        viewModelScope.launch { prefs.rememberLogSource(profileId, source) }
        job = viewModelScope.launch {
            try {
                sessions.follow(profileId, source.command()).collect { batch ->
                    for (raw in batch) {
                        val text = ANSI.replace(raw, "")
                        buffer.addLast(LogLine(nextId++, text, levelOf(text)))
                    }
                    while (buffer.size > MAX_LINES) buffer.removeFirst()
                    if (feed.value.paused) heldSincePause += batch.size
                    dirty = true
                }
                feed.update { it.copy(lines = buffer.toList(), ended = true, held = 0) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                feed.update { it.copy(lines = buffer.toList(), error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    /** Back to choosing a source. */
    fun close() {
        job?.cancel(); job = null
        buffer.clear()
        feed.value = LogFeed()
    }

    fun setPaused(paused: Boolean) {
        heldSincePause = 0
        feed.update { if (paused) it.copy(paused = true, held = 0) else it.copy(paused = false, held = 0, lines = buffer.toList()) }
    }

    fun clear() {
        buffer.clear(); heldSincePause = 0
        feed.update { it.copy(lines = emptyList(), held = 0) }
    }

    fun forget(source: LogSource) = viewModelScope.launch { prefs.forgetLogSource(profileId, source) }

    private companion object {
        const val MAX_LINES = 5_000
        val ANSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")
        val ERROR = Regex("\\b(ERROR|ERR|FATAL|CRIT|CRITICAL|PANIC|EMERG|Traceback|Exception)\\b|\\bfailed\\b", RegexOption.IGNORE_CASE)
        val WARNING = Regex("\\b(WARN|WARNING)\\b", RegexOption.IGNORE_CASE)

        fun levelOf(text: String): LogLine.Level = when {
            ERROR.containsMatchIn(text) -> LogLine.Level.ERROR
            WARNING.containsMatchIn(text) -> LogLine.Level.WARNING
            else -> LogLine.Level.NORMAL
        }
    }
}
