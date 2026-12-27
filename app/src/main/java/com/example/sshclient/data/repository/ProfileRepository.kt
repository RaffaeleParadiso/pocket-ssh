package com.example.sshclient.data.repository

import com.example.sshclient.data.local.CommandHistoryDao
import com.example.sshclient.data.local.PortForwardDao
import com.example.sshclient.data.local.ProfileDao
import com.example.sshclient.data.model.AuthMethod
import com.example.sshclient.data.model.AuthType
import com.example.sshclient.data.model.SshProfile
import com.example.sshclient.security.KeystoreHelper
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProfileRepository @Inject constructor(
    private val dao: ProfileDao,
    private val managedKeyRepository: ManagedKeyRepository,
    private val portForwardDao: PortForwardDao,
    private val historyDao: CommandHistoryDao
) {
    val profiles: Flow<List<SshProfile>> = dao.observeAll()

    suspend fun getProfile(id: Int): SshProfile? = dao.getById(id)

    suspend fun resolveAuth(profile: SshProfile): AuthMethod {
        val secret = if (profile.encryptedSecret.isEmpty()) ""
                     else runCatching { KeystoreHelper.decrypt(profile.encryptedSecret) }.getOrDefault("")
        return when (profile.authType) {
            "key" -> {
                val mk = profile.managedKeyId?.let { managedKeyRepository.getById(it) }
                if (mk != null) {
                    val (pem, pass) = managedKeyRepository.decrypt(mk)
                    AuthMethod.ManagedKeyAuth(pem = pem, passphrase = pass)
                } else {
                    AuthMethod.PrivateKey(
                        keyPath = profile.keyPath ?: "",
                        passphrase = secret.ifEmpty { null }
                    )
                }
            }
            else -> AuthMethod.Password(secret)
        }
    }

    /**
     * Creates a host, or updates [existingId] in place.
     *
     * Updating keeps everything the editor does not show (last connected
     * time, last SFTP folder). The stored secret is only re-encrypted when
     * it actually changed, so a secret that could not be decrypted for
     * display is never silently replaced by an empty one.
     */
    suspend fun saveProfile(
        label: String, host: String, port: Int, username: String,
        authType: AuthType, secret: String, keyPath: String? = null,
        existingId: Int = 0,
        keepAliveSec: Int = 30,
        jumpHostId: Int? = null,
        startingDir: String? = null,
        autoRunCommands: String? = null,
        envVars: String? = null,
        managedKeyId: Int? = null,
        secretChanged: Boolean = true
    ): SshProfile {
        val existing = if (existingId != 0) dao.getById(existingId) else null
        val encrypted = when {
            existing != null && !secretChanged -> existing.encryptedSecret
            secret.isNotEmpty() -> KeystoreHelper.encrypt(secret)
            else -> ""
        }
        val base = existing ?: SshProfile(label = label, host = host, username = username)
        val profile = base.copy(
            id = existingId,
            label = label, host = host, port = port, username = username,
            authType = authType.key, encryptedSecret = encrypted, keyPath = keyPath,
            keepAliveSec = keepAliveSec,
            jumpHostId = jumpHostId,
            startingDir = startingDir,
            autoRunCommands = autoRunCommands,
            envVars = envVars,
            managedKeyId = managedKeyId
        )
        return if (existing != null) {
            dao.update(profile)
            profile
        } else {
            val id = dao.insert(profile.copy(id = 0))
            profile.copy(id = id.toInt())
        }
    }

    suspend fun allProfiles(): List<SshProfile> = dao.allSnapshot()

    /** First saved host with this exact address and user, if any. */
    suspend fun findByAddress(host: String, port: Int, username: String): SshProfile? =
        dao.allSnapshot().firstOrNull {
            it.host.equals(host, ignoreCase = true) && it.port == port && it.username == username
        }

    /** Removes the host together with its tunnels and command history. */
    suspend fun deleteProfile(id: Int) {
        portForwardDao.deleteForProfile(id)
        historyDao.clearForProfile(id)
        dao.delete(id)
    }

    suspend fun markConnected(id: Int) = dao.updateLastConnected(id, System.currentTimeMillis())

    suspend fun duplicateProfile(profile: SshProfile) {
        dao.insert(profile.copy(id = 0, label = "${profile.label} (copy)", lastConnected = null))
    }

    suspend fun updateSftpPath(id: Int, path: String) = dao.updateSftpPath(id, path)
}
