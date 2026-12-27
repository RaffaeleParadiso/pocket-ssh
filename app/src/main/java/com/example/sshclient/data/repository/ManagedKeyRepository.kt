package com.example.sshclient.data.repository

import com.example.sshclient.data.local.ManagedKeyDao
import com.example.sshclient.data.model.ManagedKey
import com.example.sshclient.security.KeystoreHelper
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ManagedKeyRepository @Inject constructor(
    private val dao: ManagedKeyDao
) {
    val keys: Flow<List<ManagedKey>> = dao.observeAll()

    suspend fun getById(id: Int): ManagedKey? = dao.getById(id)

    suspend fun save(
        label: String,
        keyType: String,
        publicKeyOpenSsh: String,
        privatePem: String,
        passphrase: String = "",
        comment: String = "",
        existingId: Int = 0
    ): Int {
        val encryptedPem = KeystoreHelper.encrypt(privatePem)
        val encryptedPass = if (passphrase.isNotEmpty()) KeystoreHelper.encrypt(passphrase) else ""
        val key = ManagedKey(
            id = existingId,
            label = label,
            keyType = keyType,
            publicKeyOpenSsh = publicKeyOpenSsh,
            encryptedPrivatePem = encryptedPem,
            encryptedPassphrase = encryptedPass,
            comment = comment
        )
        val id = dao.insert(key)
        return if (existingId == 0) id.toInt() else existingId
    }

    /** Returns the decrypted PEM + decrypted passphrase (if any). */
    suspend fun decrypt(key: ManagedKey): Pair<String, String?> {
        val pem = runCatching { KeystoreHelper.decrypt(key.encryptedPrivatePem) }.getOrDefault("")
        val pass = if (key.encryptedPassphrase.isEmpty()) null
        else runCatching { KeystoreHelper.decrypt(key.encryptedPassphrase) }.getOrDefault(null)
        return pem to pass
    }

    suspend fun delete(id: Int) = dao.delete(id)
}
