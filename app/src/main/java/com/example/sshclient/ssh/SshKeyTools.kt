package com.example.sshclient.ssh

import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.userauth.keyprovider.KeyProvider
import net.schmizz.sshj.userauth.password.PasswordUtils
import net.schmizz.sshj.userauth.keyprovider.KeyProviderUtil
import org.bouncycastle.asn1.ASN1OctetString
import org.bouncycastle.asn1.DEROctetString
import org.bouncycastle.asn1.edec.EdECObjectIdentifiers
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.StringReader
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/**
 * Generates the SSH key pairs the app keeps, and loads them back for a
 * connection.
 *
 *   * public  → one "ssh-ed25519 AAAA… comment" / "ssh-rsa AAAA… comment" line
 *   * private → RSA: PKCS#8 PEM ("PRIVATE KEY")
 *               Ed25519: OpenSSH's own format ("OPENSSH PRIVATE KEY")
 *
 * Ed25519 is not kept as PKCS#8 because sshj cannot read it that way: its
 * PKCS#8 reader knows RSA, DSA and ECDSA only and fails with "Unsupported
 * Algorithm [1.3.101.112]". Its OpenSSH reader handles Ed25519 fine.
 * Keys saved as PKCS#8 by earlier versions (or imported that way) are
 * converted on the fly in [keyProvider]; nothing stored has to change.
 */
object SshKeyTools {

    data class GeneratedKey(
        val keyType: String,        // "ed25519" or "rsa"
        val privatePem: String,
        val publicOpenSsh: String
    )

    fun generateEd25519(comment: String = "sshclient-android"): GeneratedKey {
        val gen = Ed25519KeyPairGenerator()
        gen.init(Ed25519KeyGenerationParameters(SecureRandom()))
        val pair = gen.generateKeyPair()

        val priv = pair.private as Ed25519PrivateKeyParameters
        val pub  = pair.public  as Ed25519PublicKeyParameters

        val privatePem = ed25519OpenSshPem(priv.encoded, pub.encoded, comment)

        // OpenSSH public key: "ssh-ed25519 <base64> <comment>"
        val baos = ByteArrayOutputStream()
        val dos  = DataOutputStream(baos)
        val type = "ssh-ed25519".toByteArray()
        dos.writeInt(type.size); dos.write(type)
        val rawPub = pub.encoded  // 32-byte public key
        dos.writeInt(rawPub.size); dos.write(rawPub)
        val publicOpenSsh = "ssh-ed25519 ${Base64.getEncoder().encodeToString(baos.toByteArray())} $comment"

        return GeneratedKey("ed25519", privatePem, publicOpenSsh)
    }

    /**
     * Turns a stored private key into what sshj signs in with. This is the
     * one place a key kept by the app is loaded, both for a connection and
     * in the tests.
     */
    fun keyProvider(client: SSHClient, pem: String, passphrase: String?): KeyProvider {
        if (!passphrase.isNullOrEmpty()) {
            return client.loadKeys(pem, null, PasswordUtils.createOneOff(passphrase.toCharArray()))
        }
        // An Ed25519 key in PKCS#8 form is one sshj cannot read; hand it over
        // in the form it can.
        val seed = ed25519SeedFromPkcs8(pem)
        val usable = if (seed == null) pem else {
            val publicKey = Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded
            ed25519OpenSshPem(seed, publicKey, "")
        }
        return client.loadKeys(usable, null, null)
    }

    /**
     * A stored private key as the text of a key file for other programs.
     *
     * The key goes out as it is kept, with two repairs: an Ed25519 key that an
     * earlier version stored as PKCS#8 is written in OpenSSH's format, the one
     * other SSH clients expect, and the text ends in exactly one line break,
     * without which OpenSSH calls an "OPENSSH PRIVATE KEY" file invalid.
     * A key imported with a passphrase stays encrypted with it.
     */
    fun exportPem(storedPem: String, comment: String = ""): String {
        val seed = ed25519SeedFromPkcs8(storedPem)
        val pem = if (seed == null) storedPem else {
            val publicKey = Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded
            ed25519OpenSshPem(seed, publicKey, comment)
        }
        return pem.replace("\r\n", "\n").replace('\r', '\n').trim() + "\n"
    }

    /** The name suggested for an exported key file: the key's label, kept to characters every file system takes. */
    fun exportFileName(label: String, keyType: String): String {
        val name = label.trim().replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_', '.')
        if (name.isNotEmpty()) return name.take(60)
        return when (keyType.lowercase()) {
            "ed25519" -> "id_ed25519"
            "rsa" -> "id_rsa"
            "ecdsa" -> "id_ecdsa"
            else -> "id_key"
        }
    }

    private val PEM_MARKER = Regex("-----(BEGIN|END) [A-Z ]+-----")

    /** The 32-byte secret inside a PKCS#8 Ed25519 key, or null when [pem] is anything else. */
    internal fun ed25519SeedFromPkcs8(pem: String): ByteArray? {
        if ("-----BEGIN PRIVATE KEY-----" !in pem) return null
        return runCatching {
            // Tolerant of a key pasted with its line breaks lost.
            val body = pem.replace(PEM_MARKER, "").filterNot { it.isWhitespace() }
            val info = PrivateKeyInfo.getInstance(Base64.getDecoder().decode(body))
            if (info.privateKeyAlgorithm.algorithm != EdECObjectIdentifiers.id_Ed25519) null
            else ASN1OctetString.getInstance(info.parsePrivateKey()).octets.takeIf { it.size == 32 }
        }.getOrNull()
    }

    /** The PKCS#8 form of an Ed25519 key, as versions before the fix stored it. Kept for the tests. */
    internal fun ed25519Pkcs8Pem(seed: ByteArray): String =
        wrapPem(
            "PRIVATE KEY",
            PrivateKeyInfo(AlgorithmIdentifier(EdECObjectIdentifiers.id_Ed25519), DEROctetString(seed)).encoded
        )

    /**
     * An unencrypted Ed25519 key in OpenSSH's private-key format
     * (PROTOCOL.key, "openssh-key-v1"), the same file `ssh-keygen -t ed25519`
     * writes.
     */
    internal fun ed25519OpenSshPem(seed: ByteArray, publicKey: ByteArray, comment: String): String {
        require(seed.size == 32 && publicKey.size == 32) { "An Ed25519 key is 32 bytes each way" }
        val type = "ssh-ed25519".toByteArray()

        fun DataOutputStream.string(b: ByteArray) { writeInt(b.size); write(b) }
        fun bytes(build: DataOutputStream.() -> Unit): ByteArray =
            ByteArrayOutputStream().also { DataOutputStream(it).build() }.toByteArray()

        val publicBlob = bytes { string(type); string(publicKey) }
        val privateSection = bytes {
            // The same random number twice: how a reader tells a good decryption from a bad one.
            val check = SecureRandom().nextInt()
            writeInt(check); writeInt(check)
            string(type)
            string(publicKey)
            string(seed + publicKey)
            string(comment.toByteArray())
            // Padded with 1, 2, 3… to the cipher's block size (8 for "none").
            var pad = 1
            while (size() % 8 != 0) writeByte(pad++)
        }
        val file = bytes {
            write("openssh-key-v1".toByteArray()); writeByte(0)
            string("none".toByteArray())      // cipher
            string("none".toByteArray())      // key derivation
            string(ByteArray(0))              // its options
            writeInt(1)                       // one key
            string(publicBlob)
            string(privateSection)
        }
        val b64 = Base64.getEncoder().encodeToString(file).chunked(70).joinToString("\n")
        return "-----BEGIN OPENSSH PRIVATE KEY-----\n$b64\n-----END OPENSSH PRIVATE KEY-----\n"
    }

    fun generateRsa(bits: Int = 3072, comment: String = "sshclient-android"): GeneratedKey {
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(bits) }
        val kp = kpg.generateKeyPair()

        val pkcs8 = kp.private.encoded
        val privatePem = wrapPem("PRIVATE KEY", pkcs8)

        val publicOpenSsh = rsaPublicKeyToOpenSsh(kp.public as RSAPublicKey, comment)
        return GeneratedKey("rsa", privatePem, publicOpenSsh)
    }

    /**
     * Parses a pasted PEM and returns ("rsa" | "ed25519" | "other", canonicalPem).
     * Does NOT compute the public key (that requires more crypto code than we
     * want in this path). User may paste the public part separately, or we
     * simply store an empty public-key string.
     */
    fun detectKeyType(pem: String): String {
        return when {
            "OPENSSH PRIVATE KEY" in pem -> "ed25519-or-rsa"
            "RSA PRIVATE KEY" in pem || "RSA PUBLIC KEY" in pem -> "rsa"
            "EC PRIVATE KEY" in pem -> "ecdsa"
            "PRIVATE KEY" in pem -> "pkcs8"
            else -> "unknown"
        }
    }

    private fun wrapPem(header: String, bytes: ByteArray): String {
        val b64 = Base64.getEncoder().encodeToString(bytes)
        val wrapped = b64.chunked(64).joinToString("\n")
        return "-----BEGIN $header-----\n$wrapped\n-----END $header-----\n"
    }

    private fun rsaPublicKeyToOpenSsh(pk: RSAPublicKey, comment: String): String {
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)

        val type = "ssh-rsa".toByteArray()
        dos.writeInt(type.size)
        dos.write(type)

        val e = pk.publicExponent.toByteArray()
        dos.writeInt(e.size)
        dos.write(e)

        val n = pk.modulus.toByteArray()
        dos.writeInt(n.size)
        dos.write(n)

        val b64 = Base64.getEncoder().encodeToString(baos.toByteArray())
        return "ssh-rsa $b64 $comment"
    }
}
