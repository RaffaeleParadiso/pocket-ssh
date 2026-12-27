package com.example.sshclient.ui.keys

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sshclient.data.model.ManagedKey
import com.example.sshclient.data.repository.ManagedKeyRepository
import com.example.sshclient.ssh.SshKeyTools
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class ManagedKeysUi(
    val keys: List<ManagedKey> = emptyList(),
    val generating: Boolean = false,
    val message: String? = null
)

@HiltViewModel
class ManagedKeysViewModel @Inject constructor(
    private val repo: ManagedKeyRepository
) : ViewModel() {

    val keys: StateFlow<List<ManagedKey>> = repo.keys.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
    )

    private val _events = MutableStateFlow<String?>(null)
    val events: StateFlow<String?> = _events.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    fun generateRsa(label: String, bits: Int, comment: String) {
        viewModelScope.launch {
            _busy.value = true
            runCatching {
                val k = withContext(Dispatchers.Default) {
                    SshKeyTools.generateRsa(bits, comment.ifBlank { "sshclient-android" })
                }
                repo.save(
                    label = label.ifBlank { "rsa-$bits" },
                    keyType = "rsa",
                    publicKeyOpenSsh = k.publicOpenSsh,
                    privatePem = k.privatePem,
                    comment = comment
                )
                _events.value = "Generated RSA $bits key '${label.ifBlank { "rsa-$bits" }}'"
            }.onFailure { _events.value = "Error: ${it.message}" }
            _busy.value = false
        }
    }

    fun generateEd25519(label: String, comment: String) {
        viewModelScope.launch {
            _busy.value = true
            runCatching {
                val k = withContext(Dispatchers.Default) {
                    SshKeyTools.generateEd25519(comment.ifBlank { "sshclient-android" })
                }
                val lbl = label.ifBlank { "ed25519" }
                repo.save(
                    label = lbl,
                    keyType = "ed25519",
                    publicKeyOpenSsh = k.publicOpenSsh,
                    privatePem = k.privatePem,
                    comment = comment
                )
                _events.value = "Generated Ed25519 key '$lbl'"
            }.onFailure { _events.value = "Error: ${it.message}" }
            _busy.value = false
        }
    }

    fun import(label: String, pem: String, passphrase: String, publicKey: String, comment: String) {
        viewModelScope.launch {
            _busy.value = true
            runCatching {
                val detected = SshKeyTools.detectKeyType(pem)
                repo.save(
                    label = label.ifBlank { "imported" },
                    keyType = detected,
                    publicKeyOpenSsh = publicKey.trim(),
                    privatePem = pem,
                    passphrase = passphrase,
                    comment = comment
                )
                _events.value = "Imported key '${label.ifBlank { "imported" }}'"
            }.onFailure { _events.value = "Error: ${it.message}" }
            _busy.value = false
        }
    }

    fun delete(id: Int) {
        viewModelScope.launch {
            repo.delete(id)
            _events.value = "Key deleted"
        }
    }

    fun clearEvent() { _events.value = null }
}
