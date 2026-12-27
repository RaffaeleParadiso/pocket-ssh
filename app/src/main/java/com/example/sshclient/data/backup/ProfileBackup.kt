package com.example.sshclient.data.backup

import com.example.sshclient.data.model.SshProfile
import com.example.sshclient.data.repository.ProfileRepository
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton
import java.util.Base64

@Serializable
data class ProfileBackup(
    val version: Int = 1,
    val encrypted: Boolean,
    val profiles: List<BackupProfile>? = null,
    val ciphertext: String? = null,
    val iv: String? = null,
    val salt: String? = null
)

@Serializable
data class BackupProfile(
    val label: String,
    val host: String,
    val port: Int,
    val username: String,
    val authType: String,
    val keyPath: String? = null,
    val keepAliveSec: Int = 30,
    val startingDir: String? = null,
    val autoRunCommands: String? = null,
    val envVars: String? = null,
    /** Only present when the backup was exported *with* a passphrase. */
    val secretPlaintext: String? = null
)

@Singleton
class ProfileBackupService @Inject constructor(
    private val profileRepository: ProfileRepository
) {

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    /**
     * Serialise all profiles. If [passphrase] is empty, secrets are stripped
     * (users must re-enter them after import). Otherwise the plaintext list
     * is AES-GCM encrypted with a PBKDF2-derived key and the envelope stored.
     */
    suspend fun export(passphrase: String = ""): String {
        val profiles = profileRepository.allProfiles()
        val basicList = profiles.map { p ->
            BackupProfile(
                label = p.label,
                host = p.host,
                port = p.port,
                username = p.username,
                authType = p.authType,
                keyPath = p.keyPath,
                keepAliveSec = p.keepAliveSec,
                startingDir = p.startingDir,
                autoRunCommands = p.autoRunCommands,
                envVars = p.envVars,
                secretPlaintext = if (passphrase.isEmpty()) null else decryptProfileSecret(p)
            )
        }

        val backup = if (passphrase.isEmpty()) {
            ProfileBackup(encrypted = false, profiles = basicList.map { it.copy(secretPlaintext = null) })
        } else {
            val plaintext = json.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(BackupProfile.serializer()),
                basicList
            ).toByteArray()
            val salt = randomBytes(16)
            val iv = randomBytes(12)
            val key = deriveKey(passphrase, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            val ct = cipher.doFinal(plaintext)
            ProfileBackup(
                encrypted = true,
                ciphertext = Base64.getEncoder().encodeToString(ct),
                iv = Base64.getEncoder().encodeToString(iv),
                salt = Base64.getEncoder().encodeToString(salt)
            )
        }
        return json.encodeToString(ProfileBackup.serializer(), backup)
    }

    /**
     * Reads a backup blob and writes each profile back into the local DB.
     * Returns the number of profiles imported.
     */
    suspend fun import(raw: String, passphrase: String = ""): Int {
        val backup = json.decodeFromString(ProfileBackup.serializer(), raw)
        val list: List<BackupProfile> = if (backup.encrypted) {
            requireNotNull(backup.ciphertext)
            requireNotNull(backup.iv)
            requireNotNull(backup.salt)
            require(passphrase.isNotEmpty()) { "Backup is encrypted — passphrase required." }
            val ct = Base64.getDecoder().decode(backup.ciphertext)
            val iv = Base64.getDecoder().decode(backup.iv)
            val salt = Base64.getDecoder().decode(backup.salt)
            val key = deriveKey(passphrase, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            val plaintext = String(cipher.doFinal(ct))
            json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(BackupProfile.serializer()),
                plaintext
            )
        } else {
            backup.profiles.orEmpty()
        }

        for (p in list) {
            profileRepository.saveProfile(
                label = p.label,
                host = p.host,
                port = p.port,
                username = p.username,
                authType = if (p.authType == "key") com.example.sshclient.data.model.AuthType.KEY
                           else com.example.sshclient.data.model.AuthType.PASSWORD,
                secret = p.secretPlaintext.orEmpty(),
                keyPath = p.keyPath,
                keepAliveSec = p.keepAliveSec,
                startingDir = p.startingDir,
                autoRunCommands = p.autoRunCommands,
                envVars = p.envVars
            )
        }
        return list.size
    }

    private suspend fun decryptProfileSecret(profile: SshProfile): String? {
        if (profile.encryptedSecret.isEmpty()) return null
        val auth = profileRepository.resolveAuth(profile)
        return when (auth) {
            is com.example.sshclient.data.model.AuthMethod.Password -> auth.password
            is com.example.sshclient.data.model.AuthMethod.PrivateKey -> auth.passphrase
            is com.example.sshclient.data.model.AuthMethod.ManagedKeyAuth -> auth.passphrase
        }
    }

    private fun deriveKey(passphrase: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, 120_000, 256)
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return f.generateSecret(spec).encoded
    }

    private fun randomBytes(len: Int) = ByteArray(len).also { java.security.SecureRandom().nextBytes(it) }
}
