package com.example.sshclient.ui

import android.net.Uri
import com.example.sshclient.data.model.AuthType
import com.example.sshclient.data.repository.ProfileRepository
import com.example.sshclient.ssh.SshSessionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Router for `ssh://user@host[:port]` links.
 *
 * A link to a host that is already saved opens that host (with its stored
 * credentials). Only an unknown address creates a new entry, so opening
 * the same link twice no longer piles up duplicates.
 */
@Singleton
class IncomingUriRouter @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val sessionManager: SshSessionManager
) {
    sealed class Route {
        data class OpenTerminal(val profileId: Int) : Route()
        data class OpenAgents(val profileId: Int) : Route()
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // A channel (not a SharedFlow) so a link that arrives before the UI is
    // collecting, e.g. on a cold start, is delivered once the UI is ready.
    private val _routes = Channel<Route>(Channel.BUFFERED)
    val routes: Flow<Route> = _routes.receiveAsFlow()

    /** A notification about this host's agents was tapped. */
    fun openAgents(profileId: Int) {
        if (profileId < 0) return
        scope.launch { _routes.send(Route.OpenAgents(profileId)) }
    }

    fun handle(uri: Uri?) {
        uri ?: return
        if (uri.scheme != "ssh") return
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return
        val port = uri.port.takeIf { it in 1..65535 } ?: 22
        val user = uri.userInfo?.substringBefore(':')?.takeIf { it.isNotBlank() } ?: "root"
        val autoRun = runCatching { uri.getQueryParameter("autorun") }.getOrNull()?.trim()

        scope.launch {
            runCatching {
                val profile = profileRepository.findByAddress(host, port, user)
                    ?: profileRepository.saveProfile(
                        label = "$user@$host",
                        host = host,
                        port = port,
                        username = user,
                        authType = AuthType.PASSWORD,
                        secret = ""
                    )
                // A link can come from anywhere, so it may only trigger the
                // one command this app itself puts into shared links.
                if (autoRun == SHARED_TMUX_COMMAND) {
                    sessionManager.queueOneShotCommand(profile.id, SHARED_TMUX_COMMAND)
                }
                _routes.send(Route.OpenTerminal(profile.id))
            }
        }
    }

    companion object {
        const val SHARED_TMUX_COMMAND = "tmux attach -t shared || tmux new -s shared"
    }
}
