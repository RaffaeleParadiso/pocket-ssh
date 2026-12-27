package com.example.sshclient.ssh

import android.util.Base64
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import java.io.File
import java.security.MessageDigest
import java.security.PublicKey
import java.util.Locale

/**
 * Outcome the UI must supply when the verifier pauses and asks the user
 * whether to trust an unknown or changed host key.
 */
sealed class HostKeyPrompt {
    abstract val profileId: Int
    abstract val host: String
    abstract val port: Int
    abstract val keyType: String
    abstract val sha256: String
    abstract val md5: String

    data class Unknown(
        override val profileId: Int,
        override val host: String,
        override val port: Int,
        override val keyType: String,
        override val sha256: String,
        override val md5: String
    ) : HostKeyPrompt()

    data class Mismatch(
        override val profileId: Int,
        override val host: String,
        override val port: Int,
        override val keyType: String,
        override val sha256: String,
        override val md5: String
    ) : HostKeyPrompt()
}

/**
 * Hand-rolled known_hosts verifier. Reads/writes an OpenSSH-style
 * known_hosts file but bypasses sshj's internal prompt hooks so we can
 * reliably suspend a connection on unknown keys without poking private
 * library state.
 */
class InteractiveHostKeyVerifier(
    private val knownHostsFile: File,
    private val profileId: Int,
    /** Returns true if the user accepted a first-time host key. */
    private val onUnknown: (HostKeyPrompt.Unknown) -> Boolean,
    /** Called on host-key mismatch; verifier then always rejects. */
    private val onMismatch: (HostKeyPrompt.Mismatch) -> Unit
) : HostKeyVerifier {

    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
        val storedKeys = loadKeys(hostname, port)
        val keyType = KeyType.fromKey(key).toString()
        // Fingerprints are computed over the SSH wire encoding of the key,
        // which is what `ssh-keygen -lf` and every server console show.
        val wire = wireBlob(key)
        val sha256 = sha256Fingerprint(wire)
        val md5 = md5Fingerprint(wire)

        if (storedKeys.isEmpty()) {
            val prompt = HostKeyPrompt.Unknown(
                profileId = profileId,
                host = hostname,
                port = port,
                keyType = keyType,
                sha256 = sha256,
                md5 = md5
            )
            val trust = onUnknown(prompt)
            if (trust) appendKnownHost(hostname, port, key)
            return trust
        }

        // Entries written by older builds stored the X.509 encoding instead
        // of the OpenSSH wire blob; accept both so hosts that were already
        // trusted stay trusted.
        val wireB64 = Base64.encodeToString(wire, Base64.NO_WRAP)
        val legacyB64 = Base64.encodeToString(key.encoded, Base64.NO_WRAP)
        val match = storedKeys.any {
            it.type == keyType && (it.base64 == wireB64 || it.base64 == legacyB64)
        }
        if (match) return true

        onMismatch(
            HostKeyPrompt.Mismatch(
                profileId = profileId,
                host = hostname,
                port = port,
                keyType = keyType,
                sha256 = sha256,
                md5 = md5
            )
        )
        return false
    }

    override fun findExistingAlgorithms(hostname: String, port: Int): List<String> {
        return loadKeys(hostname, port).map { it.type }
    }

    // ── known_hosts file handling ────────────────────────────────────

    private data class KnownKey(val type: String, val base64: String)

    private fun normalizedHost(hostname: String, port: Int): String =
        if (port == 22) hostname.lowercase(Locale.ROOT)
        else "[${hostname.lowercase(Locale.ROOT)}]:$port"

    private fun loadKeys(hostname: String, port: Int): List<KnownKey> {
        if (!knownHostsFile.exists()) return emptyList()
        val target = normalizedHost(hostname, port)
        val out = mutableListOf<KnownKey>()
        knownHostsFile.forEachLine { line ->
            if (line.isBlank() || line.startsWith("#")) return@forEachLine
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 3) return@forEachLine
            val hosts = parts[0].split(",")
            val matches = hosts.any { it.lowercase(Locale.ROOT) == target }
            if (matches) out += KnownKey(parts[1], parts[2])
        }
        return out
    }

    private fun appendKnownHost(hostname: String, port: Int, key: PublicKey) {
        val parent = knownHostsFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val keyType = KeyType.fromKey(key).toString()
        val b64 = Base64.encodeToString(wireBlob(key), Base64.NO_WRAP)
        val host = normalizedHost(hostname, port)
        synchronized(FILE_LOCK) { knownHostsFile.appendText("$host $keyType $b64\n") }
    }

    private fun wireBlob(key: PublicKey): ByteArray =
        runCatching { Buffer.PlainBuffer().putPublicKey(key).compactData }
            .getOrElse { key.encoded }

    private fun sha256Fingerprint(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return "SHA256:" + Base64.encodeToString(digest, Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun md5Fingerprint(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("MD5").digest(bytes)
        return "MD5:" + digest.joinToString(":") { String.format("%02x", it) }
    }

    private companion object {
        val FILE_LOCK = Any()
    }
}
