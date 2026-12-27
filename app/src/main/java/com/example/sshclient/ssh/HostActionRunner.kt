package com.example.sshclient.ssh

import com.example.sshclient.data.prefs.HostAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs a host's pinned actions. It belongs to the app rather than to a
 * screen, so a deploy that takes a minute is not cut short by leaving the
 * home screen; the result is still there on coming back.
 *
 * The command goes over the host's open session when there is one, and
 * over a short connection of its own otherwise.
 */
@Singleton
class HostActionRunner @Inject constructor(
    private val sessions: SshSessionManager
) {
    data class Run(
        val profileId: Int,
        val hostName: String,
        val action: HostAction,
        val running: Boolean,
        val startedAt: Long,
        val finishedAt: Long? = null,
        /** Null while running, and when the command could not be started at all. */
        val exitCode: Int? = null,
        val output: String = "",
        /** Why it could not be run (no connection, unknown host key). */
        val error: String? = null
    ) {
        val succeeded: Boolean get() = !running && error == null && exitCode == 0
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _run = MutableStateFlow<Run?>(null)

    /** The action in flight, or the last one finished until it is dismissed. */
    val run: StateFlow<Run?> = _run.asStateFlow()

    /** Starts [action]; ignored while another one is still running. */
    fun start(profileId: Int, hostName: String, action: HostAction) {
        if (_run.value?.running == true) return
        val started = Run(profileId, hostName, action, running = true, startedAt = System.currentTimeMillis())
        _run.value = started
        scope.launch {
            val done = try {
                val r = sessions.execOneShot(profileId, action.command, TIMEOUT_MS)
                started.copy(
                    running = false,
                    finishedAt = System.currentTimeMillis(),
                    exitCode = r.exitCode,
                    output = listOf(r.stdout.trimEnd(), r.stderr.trimEnd()).filter { it.isNotEmpty() }.joinToString("\n")
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                started.copy(
                    running = false,
                    finishedAt = System.currentTimeMillis(),
                    error = (e.message ?: e.javaClass.simpleName) +
                        "\n\nIf this host has never been connected from this phone, open its terminal once first."
                )
            }
            // Only replace the entry this coroutine created.
            if (_run.value === started) _run.value = done
        }
    }

    /** Forgets a finished run. A run in flight stays. */
    fun dismiss() {
        if (_run.value?.running != true) _run.value = null
    }

    private companion object {
        const val TIMEOUT_MS = 180_000L
    }
}
