package com.example.sshclient.ui.keys

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sshclient.data.model.ManagedKey
import com.example.sshclient.data.repository.ManagedKeyRepository
import com.example.sshclient.ssh.SshKeyTools
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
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
    private val repo: ManagedKeyRepository,
    @ApplicationContext private val context: Context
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

    /**
     * Writes the private key with id [keyId] to [target], a document the owner
     * just created with the system file picker. The file is not encrypted by
     * the app; a key imported with a passphrase keeps that passphrase.
     */
    fun exportPrivateKey(keyId: Int, target: Uri) {
        viewModelScope.launch {
            _busy.value = true
            val written = withContext(Dispatchers.IO) {
                runCatching {
                    val key = repo.getById(keyId) ?: error("the key is no longer on this device")
                    val (pem, _) = repo.decrypt(key)
                    require(pem.isNotBlank()) { "the key could not be read" }
                    val text = SshKeyTools.exportPem(pem, key.comment)
                    val out = context.contentResolver.openOutputStream(target, "wt")
                        ?: error("the file could not be opened")
                    out.use { it.write(text.toByteArray()) }
                    key.label
                }.onFailure {
                    // Nothing useful was written: do not leave an empty or half-written key file behind.
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
                }
            }
            _events.value = written.fold(
                onSuccess = { "Private key of '$it' saved" },
                onFailure = { "Could not save the key: ${it.message}" }
            )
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
