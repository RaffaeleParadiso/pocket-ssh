package com.example.sshclient.ui.profiles

import com.example.sshclient.data.repository.SnippetRepository
import com.example.sshclient.data.model.CommandSnippet
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sshclient.data.model.SshProfile
import com.example.sshclient.data.prefs.AppPrefsRepository
import com.example.sshclient.data.prefs.HostAction
import com.example.sshclient.data.repository.ManagedKeyRepository
import com.example.sshclient.data.repository.PortForwardRepository
import com.example.sshclient.data.repository.ProfileRepository
import com.example.sshclient.ssh.HostActionRunner
import com.example.sshclient.ssh.HostHealth
import com.example.sshclient.ssh.HostHealthMonitor
import com.example.sshclient.ssh.SshSessionManager
import com.example.sshclient.ssh.TunnelManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Everything the home screen shows about one host. */
data class HostRow(
    val profile: SshProfile,
    val session: SshSessionManager.SessionState?,
    /** Saved tunnels for this host, and how many of them are forwarding now. */
    val tunnels: Int,
    val tunnelsRunning: Int,
    /** Name of the in-app key it signs in with, if any. */
    val keyName: String?,
    /** Name of the host it connects through, if any. */
    val jumpName: String?,
    /** Commands pinned to this host. */
    val actions: List<HostAction> = emptyList(),
    /** Load, memory and disk, while the host is connected. */
    val health: HostHealth? = null
) {
    val isLive: Boolean get() = session != null
}

@HiltViewModel
class ProfileListViewModel @Inject constructor(
    private val repository: ProfileRepository,
    private val sessionManager: SshSessionManager,
    forwards: PortForwardRepository,
    tunnelManager: TunnelManager,
    keys: ManagedKeyRepository,
    private val prefs: AppPrefsRepository,
    private val runner: HostActionRunner,
    private val healthMonitor: HostHealthMonitor,
    snippets: SnippetRepository
) : ViewModel() {

    /** The owner's saved commands, offered when pinning an action. */
    val savedCommands: StateFlow<List<CommandSnippet>> =
        snippets.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val base = combine(
        repository.profiles,
        sessionManager.active,
        forwards.all(),
        tunnelManager.running,
        keys.keys
    ) { profiles, active, rules, running, keyList ->
        val byId = profiles.associateBy { it.id }
        profiles.map { p ->
            val mine = rules.filter { it.profileId == p.id }
            HostRow(
                profile = p,
                session = active[p.id],
                tunnels = mine.size,
                tunnelsRunning = mine.count { it.id in running },
                keyName = if (p.authType == "key") keyList.firstOrNull { it.id == p.managedKeyId }?.label else null,
                jumpName = p.jumpHostId?.let { byId[it]?.label }
            )
        }
            // Live sessions first; within each group the most recently used.
            .sortedWith(compareByDescending<HostRow> { it.isLive }.thenByDescending { it.profile.lastConnected ?: 0L })
    }

    /** `null` while the first load is in flight, so the empty state never flashes. */
    val hosts: StateFlow<List<HostRow>?> = combine(base, prefs.hostActions, healthMonitor.health) { rows, actions, health ->
        rows.map { row ->
            row.copy(
                actions = actions[row.profile.id].orEmpty(),
                health = if (row.session?.isConnected == true) health[row.profile.id] else null
            )
        } as List<HostRow>?
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** The pinned action that is running, or the last one that finished. */
    val actionRun: StateFlow<HostActionRunner.Run?> = runner.run

    fun runAction(profile: SshProfile, action: HostAction) = runner.start(profile.id, profile.label, action)
    fun dismissActionRun() = runner.dismiss()

    fun saveActions(profileId: Int, actions: List<HostAction>) = viewModelScope.launch {
        prefs.setHostActions(profileId, actions)
    }

    /** Health figures are only kept fresh while the home screen is showing. */
    fun setVisible(visible: Boolean) = healthMonitor.setWatching(visible)

    override fun onCleared() {
        healthMonitor.setWatching(false)
    }

    fun deleteProfile(id: Int) = viewModelScope.launch {
        sessionManager.disconnect(id)
        repository.deleteProfile(id)
        prefs.forgetHost(id)
    }

    fun duplicateProfile(profile: SshProfile) = viewModelScope.launch {
        repository.duplicateProfile(profile)
    }

    fun disconnect(id: Int) = sessionManager.disconnect(id)
    fun disconnectAll() = sessionManager.disconnectAll()
}
