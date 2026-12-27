package com.example.sshclient.ui.sftp

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sshclient.data.repository.ProfileRepository
import com.example.sshclient.ssh.HostKeyPrompt
import com.example.sshclient.ssh.InteractiveHostKeyVerifier
import com.example.sshclient.ssh.KnownHostsManager
import com.example.sshclient.ssh.SftpEntry
import com.example.sshclient.ssh.SftpSession
import com.example.sshclient.ssh.SshClientWrapper
import com.example.sshclient.ssh.SshSessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.concurrent.thread

data class TransferProgress(val label: String, val transferred: Long, val total: Long)

data class SftpUiState(
    val profileId: Int = -1,
    val title: String = "",
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    /** Connecting failed; shown full-screen with a retry. */
    val connectError: String? = null,
    val cwd: String = "",
    val entries: List<SftpEntry> = emptyList(),
    val isBusy: Boolean = false,
    /** One-shot notice for the snackbar (success or failure of an action). */
    val message: String? = null,
    val pendingPrompt: HostKeyPrompt? = null,
    val transfer: TransferProgress? = null
)

@HiltViewModel
class SftpBrowserViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val knownHostsManager: KnownHostsManager,
    private val sessionManager: SshSessionManager,
    @ApplicationContext private val appContext: Context,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val profileId: Int = savedStateHandle.get<Int>("profileId") ?: -1

    private val _state = MutableStateFlow(SftpUiState(profileId = profileId))
    val state: StateFlow<SftpUiState> = _state.asStateFlow()

    /** Only set when this screen had to open its own connection. */
    @Volatile private var ownClient: SshClientWrapper? = null
    @Volatile private var sftp: SftpSession? = null
    private val promptQueue = LinkedBlockingQueue<Boolean>(1)

    fun connect() {
        val cur = _state.value
        if (cur.isConnecting || cur.isConnected) return
        _state.update { it.copy(isConnecting = true, connectError = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val profile = profileRepository.getProfile(profileId)
                    ?: throw IllegalStateException("This host no longer exists")
                _state.update { it.copy(title = profile.label.ifBlank { "${profile.username}@${profile.host}" }) }

                // Ride on the open terminal session when there is one: no
                // second login, and it works for hosts behind a jump host.
                val shared = sessionManager.rawClient(profileId)
                    ?.takeIf { runCatching { it.isConnected && it.isAuthenticated }.getOrDefault(false) }
                val session = if (shared != null) {
                    SftpSession(shared)
                } else {
                    val auth = profileRepository.resolveAuth(profile)
                    promptQueue.clear()
                    val verifier = InteractiveHostKeyVerifier(
                        knownHostsFile = knownHostsManager.knownHostsFile,
                        profileId = profileId,
                        onUnknown = { prompt ->
                            _state.update { it.copy(pendingPrompt = prompt) }
                            val trust = promptQueue.poll(90, TimeUnit.SECONDS) ?: false
                            _state.update { it.copy(pendingPrompt = null) }
                            trust
                        },
                        onMismatch = { prompt -> _state.update { it.copy(pendingPrompt = prompt) } }
                    )
                    val c = SshClientWrapper()
                    ownClient = c
                    c.connect(profile, auth, verifier)
                    SftpSession(c.rawClient)
                }
                sftp = session

                val home = session.homeDir()
                val start = profile.lastSftpPath?.takeIf { session.stat(it)?.isDirectory == true } ?: home
                val list = session.list(start)
                _state.update {
                    it.copy(isConnecting = false, isConnected = true, cwd = start, entries = list, connectError = null)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                closeQuietly()
                _state.update {
                    it.copy(
                        isConnecting = false, isConnected = false,
                        connectError = when (t) {
                            is net.schmizz.sshj.userauth.UserAuthException ->
                                "Authentication failed. Check this host's login."
                            else -> t.message ?: t.javaClass.simpleName
                        }
                    )
                }
            }
        }
    }

    fun resolvePrompt(trust: Boolean) {
        _state.update { it.copy(pendingPrompt = null) }
        promptQueue.offer(trust)
    }

    fun forgetHostKeyAndRetry() = viewModelScope.launch(Dispatchers.IO) {
        profileRepository.getProfile(profileId)?.let { knownHostsManager.forget(it.host, it.port) }
        _state.update { it.copy(pendingPrompt = null, isConnecting = false, isConnected = false) }
        connect()
    }

    private fun op(busyLabel: String? = null, block: suspend (SftpSession) -> String?) =
        viewModelScope.launch(Dispatchers.IO) {
            val s = sftp ?: return@launch
            _state.update { it.copy(isBusy = true) }
            try {
                val notice = block(s)
                _state.update { it.copy(isBusy = false, transfer = null, message = notice ?: it.message) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isBusy = false, transfer = null,
                        message = (busyLabel?.let { l -> "$l failed: " } ?: "") + (t.message ?: t.javaClass.simpleName)
                    )
                }
            }
        }

    private suspend fun reload(s: SftpSession) {
        val list = s.list(_state.value.cwd)
        _state.update { it.copy(entries = list) }
    }

    private fun child(name: String) = "${_state.value.cwd.trimEnd('/')}/$name"

    fun refresh() = op("Refresh") { s -> reload(s); null }

    fun cd(path: String) = op("Open folder") { s ->
        val canonical = s.canonicalize(path)
        val list = s.list(canonical)
        _state.update { it.copy(cwd = canonical, entries = list) }
        runCatching { profileRepository.updateSftpPath(profileId, canonical) }
        null
    }

    val canGoUp: Boolean get() = _state.value.cwd.let { it.isNotEmpty() && it != "/" }

    fun up() {
        val cur = _state.value.cwd
        if (cur == "/" || cur.isEmpty()) return
        cd(cur.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" })
    }

    fun mkdir(name: String) {
        val n = name.trim()
        if (n.isEmpty() || n.contains('/')) return
        op("Create folder") { s -> s.mkdir(child(n)); reload(s); "Created $n" }
    }

    fun delete(entry: SftpEntry) = op("Delete") { s ->
        if (entry.isDirectory && !entry.isSymlink) s.deleteRecursive(entry.path)
        else s.delete(entry.path, false)
        reload(s)
        "Deleted ${entry.name}"
    }

    fun rename(entry: SftpEntry, newName: String) {
        val n = newName.trim()
        if (n.isEmpty() || n == entry.name || n.contains('/')) return
        op("Rename") { s -> s.rename(entry.path, child(n)); reload(s); "Renamed to $n" }
    }

    fun chmod(entry: SftpEntry, mode: Int) = op("Change permissions") { s ->
        s.chmod(entry.path, mode)
        reload(s)
        "Permissions set to ${mode.toString(8)}"
    }

    fun uploadFromUri(uri: Uri) = op("Upload") { s ->
        val name = (queryDisplayName(uri) ?: "upload.bin").replace('/', '_')
        _state.update { it.copy(transfer = TransferProgress("Uploading $name", 0, 0)) }
        val cacheFile = File(appContext.cacheDir, "upload-${System.currentTimeMillis()}.tmp")
        try {
            appContext.contentResolver.openInputStream(uri).use { input ->
                if (input == null) error("could not read the selected file")
                cacheFile.outputStream().use { output -> input.copyTo(output) }
            }
            s.uploadWithProgress(cacheFile, child(name)) { done, total ->
                _state.update { it.copy(transfer = TransferProgress("Uploading $name", done, total)) }
            }
        } finally {
            cacheFile.delete()
        }
        reload(s)
        "Uploaded $name"
    }

    fun downloadToUri(entry: SftpEntry, target: Uri) = op("Download") { s ->
        _state.update { it.copy(transfer = TransferProgress("Downloading ${entry.name}", 0, entry.size)) }
        val tmp = File(appContext.cacheDir, "dl-${System.currentTimeMillis()}.tmp")
        try {
            s.downloadWithProgress(entry.path, tmp) { done, total ->
                _state.update { it.copy(transfer = TransferProgress("Downloading ${entry.name}", done, total)) }
            }
            appContext.contentResolver.openOutputStream(target).use { out ->
                if (out == null) error("could not write to the chosen location")
                tmp.inputStream().use { it.copyTo(out) }
            }
        } finally {
            tmp.delete()
        }
        "Saved ${entry.name}"
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun queryDisplayName(uri: Uri): String? =
        runCatching {
            appContext.contentResolver.query(uri, null, null, null, null)?.use {
                if (!it.moveToFirst()) return@use null
                val idx = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx < 0) null else it.getString(idx)
            }
        }.getOrNull()

    private fun closeQuietly() {
        val s = sftp
        val c = ownClient
        sftp = null
        ownClient = null
        runCatching { s?.close() }
        runCatching { c?.disconnect() }
    }

    override fun onCleared() {
        super.onCleared()
        promptQueue.offer(false)
        // viewModelScope is already cancelled here, so close on a plain
        // thread; otherwise the extra SSH connection would stay open.
        thread(name = "sftp-close", isDaemon = true) { closeQuietly() }
    }
}
