package com.example.sshclient.ui.profiles

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sshclient.data.model.AuthMethod
import com.example.sshclient.data.model.AuthType
import com.example.sshclient.data.model.ManagedKey
import com.example.sshclient.data.model.SshProfile
import com.example.sshclient.data.repository.ManagedKeyRepository
import com.example.sshclient.data.repository.ProfileRepository
import com.example.sshclient.ssh.SshClientWrapper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.schmizz.sshj.transport.verification.PromiscuousVerifier
import net.schmizz.sshj.userauth.UserAuthException
import javax.inject.Inject

data class TestResult(val ok: Boolean, val message: String)

data class EditorState(
    val isNew: Boolean = true,
    val loaded: Boolean = false,
    val label: String = "",
    val host: String = "",
    val port: String = "22",
    val username: String = "",
    val authType: AuthType = AuthType.PASSWORD,
    val secret: String = "",
    val keyPath: String = "",
    val managedKeyId: Int? = null,
    val keepAliveSec: String = "30",
    val jumpHostId: Int? = null,
    val startingDir: String = "",
    val autoRunCommands: String = "",
    val envVars: String = "",
    val isTesting: Boolean = false,
    val isSaving: Boolean = false,
    val testResult: TestResult? = null,
    val availableProfiles: List<SshProfile> = emptyList(),
    val availableKeys: List<ManagedKey> = emptyList()
) {
    val portValue: Int? get() = port.trim().toIntOrNull()?.takeIf { it in 1..65535 }
    val portError: Boolean get() = portValue == null
    val isValid: Boolean
        get() = host.isNotBlank() && username.isNotBlank() && !portError
    val hasAdvanced: Boolean
        get() = jumpHostId != null || startingDir.isNotBlank() || autoRunCommands.isNotBlank() ||
            envVars.isNotBlank() || keepAliveSec != "30"
}

@HiltViewModel
class ProfileEditorViewModel @Inject constructor(
    private val repository: ProfileRepository,
    private val keyRepository: ManagedKeyRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val profileId: Int = savedStateHandle.get<Int>("profileId") ?: -1

    private val _state = MutableStateFlow(EditorState(isNew = profileId == -1, loaded = profileId == -1))
    val state: StateFlow<EditorState> = _state.asStateFlow()

    /** The secret as it was when the editor opened; saving only re-encrypts a real change. */
    private var originalSecret = ""
    private var originalAuthType: AuthType? = null

    init {
        viewModelScope.launch {
            val others = repository.allProfiles().filter { it.id != profileId }
            _state.update { it.copy(availableProfiles = others) }
        }
        viewModelScope.launch {
            keyRepository.keys.collect { list -> _state.update { it.copy(availableKeys = list) } }
        }
        if (profileId != -1) {
            viewModelScope.launch {
                val profile = repository.getProfile(profileId)
                if (profile == null) {
                    _state.update { it.copy(loaded = true) }
                    return@launch
                }
                val secret = when (val auth = repository.resolveAuth(profile)) {
                    is AuthMethod.Password -> auth.password
                    is AuthMethod.PrivateKey -> auth.passphrase ?: ""
                    is AuthMethod.ManagedKeyAuth -> ""
                }
                originalSecret = secret
                originalAuthType = if (profile.authType == "key") AuthType.KEY else AuthType.PASSWORD
                _state.update {
                    it.copy(
                        isNew = false,
                        loaded = true,
                        label = profile.label,
                        host = profile.host,
                        port = profile.port.toString(),
                        username = profile.username,
                        authType = originalAuthType!!,
                        secret = secret,
                        keyPath = profile.keyPath ?: "",
                        managedKeyId = profile.managedKeyId,
                        keepAliveSec = profile.keepAliveSec.toString(),
                        jumpHostId = profile.jumpHostId,
                        startingDir = profile.startingDir ?: "",
                        autoRunCommands = profile.autoRunCommands ?: "",
                        envVars = profile.envVars ?: ""
                    )
                }
            }
        }
    }

    fun update(block: EditorState.() -> EditorState) {
        _state.update { it.block().copy(testResult = null) }
    }

    fun save(onDone: () -> Unit) {
        val s = _state.value
        if (!s.isValid || s.isSaving) return
        _state.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            val host = s.host.trim()
            val user = s.username.trim()
            runCatching {
                repository.saveProfile(
                    label = s.label.trim().ifBlank { "$user@$host" },
                    host = host,
                    port = s.portValue ?: 22,
                    username = user,
                    authType = s.authType,
                    secret = s.secret,
                    keyPath = s.keyPath.trim().ifBlank { null },
                    existingId = if (profileId == -1) 0 else profileId,
                    keepAliveSec = s.keepAliveSec.toIntOrNull()?.coerceIn(0, 3600) ?: 30,
                    jumpHostId = s.jumpHostId,
                    startingDir = s.startingDir.trim().ifBlank { null },
                    autoRunCommands = s.autoRunCommands.ifBlank { null },
                    envVars = s.envVars.ifBlank { null },
                    managedKeyId = if (s.authType == AuthType.KEY) s.managedKeyId else null,
                    secretChanged = s.secret != originalSecret || s.authType != originalAuthType
                )
            }.onSuccess { onDone() }
                .onFailure { e ->
                    _state.update {
                        it.copy(isSaving = false, testResult = TestResult(false, "Could not save: ${e.message}"))
                    }
                }
        }
    }

    /** Tries a real login with exactly what is in the form right now. */
    fun testConnection() {
        val s = _state.value
        if (!s.isValid || s.isTesting) return
        _state.update { it.copy(isTesting = true, testResult = null) }
        viewModelScope.launch {
            val client = SshClientWrapper()
            val result = runCatching {
                val profile = SshProfile(
                    label = s.label, host = s.host.trim(),
                    port = s.portValue ?: 22, username = s.username.trim()
                )
                val managed = if (s.authType == AuthType.KEY) s.managedKeyId?.let { keyRepository.getById(it) } else null
                val auth = when {
                    managed != null -> {
                        val (pem, pass) = keyRepository.decrypt(managed)
                        AuthMethod.ManagedKeyAuth(pem, pass)
                    }
                    s.authType == AuthType.KEY -> AuthMethod.PrivateKey(s.keyPath.trim(), s.secret.ifBlank { null })
                    else -> AuthMethod.Password(s.secret)
                }
                client.connect(profile, auth, PromiscuousVerifier(), keepAliveSec = 0)
                val r = client.exec("uname -sr 2>/dev/null || echo connected", timeoutMs = 10_000)
                TestResult(true, "Login works. ${r.stdout.trim().lineSequence().firstOrNull().orEmpty()}".trim())
            }.getOrElse { e ->
                TestResult(
                    false,
                    when (e) {
                        is UserAuthException -> "The server refused this login. Check the user and the password or key."
                        is java.net.UnknownHostException -> "Address not found: ${s.host.trim()}"
                        is java.net.SocketTimeoutException -> "No answer from ${s.host.trim()}:${s.portValue}."
                        is java.net.ConnectException -> "Could not reach ${s.host.trim()}:${s.portValue}."
                        else -> e.message ?: e.javaClass.simpleName
                    }
                )
            }
            client.disconnect()
            _state.update { it.copy(isTesting = false, testResult = result) }
        }
    }
}
