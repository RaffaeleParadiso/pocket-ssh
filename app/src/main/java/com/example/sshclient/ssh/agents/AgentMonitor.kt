package com.example.sshclient.ssh.agents

import com.example.sshclient.data.prefs.AppPrefsRepository
import com.example.sshclient.ssh.SshSessionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * Which host-specific screens are in front right now. The monitor uses it
 * to stay out of the way: no alert about something the owner is already
 * looking at, and no agent kept waiting on the phone while its own
 * terminal is open on the phone.
 */
@Singleton
class ScreenTracker @Inject constructor() {
    val terminalInFront = MutableStateFlow<Int?>(null)
    val agentsInFront = MutableStateFlow<Int?>(null)
}

/**
 * Keeps an eye on the agents of every connected host that has monitoring
 * set up, and raises a notification when one needs a decision.
 *
 * It only works over a live session: the connection that the foreground
 * service already keeps open is what the checks travel on. While it is
 * checking, agents wait for an answer from the phone (so Allow / Deny on
 * the notification work); the moment the host's terminal is opened here,
 * it tells the host to stop waiting so the agent asks in that terminal.
 */
@Singleton
class AgentMonitor @Inject constructor(
    private val sessionManager: SshSessionManager,
    private val hub: AgentHubClient,
    private val prefs: AppPrefsRepository,
    private val screens: ScreenTracker,
    private val notifier: AgentNotifier
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val jobs = mutableMapOf<Int, Job>()
    @Volatile private var started = false

    fun start() {
        if (started) return
        started = true

        scope.launch {
            combine(sessionManager.active, prefs.prefs) { active, p ->
                if (!p.agentAlerts) emptySet()
                else active.filterValues { it.isConnected }.keys.intersect(p.agentHosts)
            }.distinctUntilChanged().collect { wanted -> reconcile(wanted) }
        }

        // The owner opened this host's terminal: release any agent that is
        // waiting on the phone right now, rather than at the next check.
        scope.launch {
            screens.terminalInFront.collect { id ->
                if (id != null && synchronized(jobs) { id in jobs }) {
                    notifier.clearHost(id)
                    hub.unwatch(id)
                }
            }
        }
    }

    private fun reconcile(wanted: Set<Int>) {
        synchronized(jobs) {
            (jobs.keys - wanted).toList().forEach { id ->
                jobs.remove(id)?.cancel()
                notifier.clearHost(id)
            }
            (wanted - jobs.keys).forEach { id -> jobs[id] = scope.launch { watch(id) } }
        }
    }

    private suspend fun watch(profileId: Int) {
        var previous = emptyMap<String, String>()   // session id -> status at the last check
        while (coroutineContext.isActive) {
            var pause = SLOW_MS
            if (screens.agentsInFront.value == profileId) {
                // The Agents screen does its own checking and shows everything itself.
                notifier.clearHost(profileId)
                pause = FAST_MS
            } else {
                val looking = screens.terminalInFront.value == profileId
                when (val probe = hub.probe(profileId, watching = !looking)) {
                    is AgentProbe.Ready, is AgentProbe.Outdated -> {
                        val status = if (probe is AgentProbe.Ready) probe.status else (probe as AgentProbe.Outdated).status
                        if (looking) notifier.clearHost(profileId)
                        else notifier.update(profileId, hostName(profileId), status, previous)
                        previous = status.sessions.associate { it.id to it.status }
                        if (status.sessions.any { it.status == "working" || it.needsYou }) pause = FAST_MS
                    }
                    is AgentProbe.NotInstalled -> {
                        // Monitoring was removed on the host: stop checking it.
                        prefs.setAgentHost(profileId, false)
                        notifier.clearHost(profileId)
                        return
                    }
                    is AgentProbe.Failed -> Unit   // a hiccup; try again next round
                }
            }
            delay(pause)
        }
    }

    private fun hostName(profileId: Int): String =
        sessionManager.stateOf(profileId).value.let { it.title.ifBlank { it.profileLabel } }

    private companion object {
        /** While something is running or waiting: quick enough to feel immediate. */
        const val FAST_MS = 4_000L
        /** Nothing going on: slower, but still inside the host's 20 s "watching" window. */
        const val SLOW_MS = 12_000L
    }
}
