package com.example.sshclient.ssh

import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.Factory
import net.schmizz.sshj.common.KeyType
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.PosixFilePermissions
import java.security.PublicKey
import java.security.SecureRandom
import java.util.Base64

/**
 * A key made in the app must be usable to sign in: it is generated,
 * loaded back the way a connection loads it ([SshKeyTools.keyProvider]),
 * and used to sign the way public-key authentication signs. The
 * signature is then checked against the public key the app shows the
 * owner, which is the one that ends up in `authorized_keys`.
 */
class GeneratedKeyLoginTest {

    private val config = DefaultConfig()

    /** Signs [data] as sshj's public-key authentication does, and verifies it with [verifyWith]. */
    private fun signsAndVerifies(pem: String, passphrase: String?, verifyWith: PublicKey, data: ByteArray): KeyType {
        val provider = SshKeyTools.keyProvider(SSHClient(config), pem, passphrase)
        val type = KeyType.fromKey(provider.private)
        assertEquals("the loaded private and public halves must be the same kind of key", type, KeyType.fromKey(provider.public))

        // RSA keys sign as rsa-sha2-512 on a current OpenSSH server; the others under their own name.
        val algorithm = if (type == KeyType.RSA) "rsa-sha2-512" else type.toString()
        val signer = Factory.Named.Util.create(config.keyAlgorithms, algorithm).newSignature()
        signer.initSign(provider.private)
        signer.update(data)
        val signature = signer.sign()

        val verifier = Factory.Named.Util.create(config.keyAlgorithms, algorithm).newSignature()
        verifier.initVerify(verifyWith)
        verifier.update(data)
        // verify() takes the signature in its wire form: name, then the signature bytes.
        val wire = Buffer.PlainBuffer().putString(algorithm).putBytes(signature).compactData
        assertTrue("signature made with the stored private key must verify", verifier.verify(wire))
        return type
    }

    /** The public key as a server reads it from an authorized_keys line. */
    private fun publicKeyFromLine(line: String): PublicKey {
        val blob = Base64.getDecoder().decode(line.trim().split(" ")[1])
        return Buffer.PlainBuffer(blob).readPublicKey()
    }

    @Test
    fun ed25519KeyMadeInTheAppLoadsAndSigns() {
        val key = SshKeyTools.generateEd25519("phone")
        val type = signsAndVerifies(key.privatePem, null, publicKeyFromLine(key.publicOpenSsh), "session data".toByteArray())
        assertEquals(KeyType.ED25519, type)
    }

    @Test
    fun ed25519PublicKeyLineKeepsItsFormat() {
        val key = SshKeyTools.generateEd25519("phone")
        val parts = key.publicOpenSsh.split(" ")
        assertEquals(3, parts.size)
        assertEquals("ssh-ed25519", parts[0])
        assertEquals("phone", parts[2])
        val blob = Base64.getDecoder().decode(parts[1])
        // uint32 11, "ssh-ed25519", uint32 32, 32 key bytes
        assertEquals(4 + 11 + 4 + 32, blob.size)
        assertArrayEquals(byteArrayOf(0, 0, 0, 11) + "ssh-ed25519".toByteArray(), blob.copyOfRange(0, 15))
        assertEquals(KeyType.ED25519, KeyType.fromKey(publicKeyFromLine(key.publicOpenSsh)))
    }

    @Test
    fun ed25519KeyStoredByAnEarlierVersionStillLoadsAndSigns() {
        // A fresh key, put in the form the app saved before this fix: bare
        // PKCS#8, which sshj refuses with "Unsupported Algorithm [1.3.101.112]".
        val seed = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val storedPem = SshKeyTools.ed25519Pkcs8Pem(seed)
        assertTrue(storedPem.startsWith("-----BEGIN PRIVATE KEY-----"))

        // Its public half, worked out independently of the code under test.
        val publicBytes = Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded
        val shownPublicKey = Buffer.PlainBuffer().putString("ssh-ed25519").putBytes(publicBytes).readPublicKey()

        val type = signsAndVerifies(storedPem, null, shownPublicKey, "session data".toByteArray())
        assertEquals(KeyType.ED25519, type)
    }

    @Test
    fun newEd25519KeysAreStoredInOpenSshFormat() {
        val key = SshKeyTools.generateEd25519("phone")
        assertTrue(key.privatePem.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"))
        assertEquals("ed25519", key.keyType)
    }

    @Test
    fun pkcs8ConversionOnlyTouchesEd25519() {
        assertEquals(null, SshKeyTools.ed25519SeedFromPkcs8(SshKeyTools.generateRsa(2048).privatePem))
        assertEquals(null, SshKeyTools.ed25519SeedFromPkcs8(SshKeyTools.generateEd25519().privatePem))
        assertEquals(null, SshKeyTools.ed25519SeedFromPkcs8("not a key"))
        val seed = ByteArray(32) { it.toByte() }
        assertArrayEquals(seed, SshKeyTools.ed25519SeedFromPkcs8(SshKeyTools.ed25519Pkcs8Pem(seed)))
        // A key pasted on one line, its line breaks lost, is still recognised.
        assertArrayEquals(seed, SshKeyTools.ed25519SeedFromPkcs8(SshKeyTools.ed25519Pkcs8Pem(seed).replace("\n", "")))
    }

    // ── OpenSSH's own tools must accept the key too ─────────────────────

    /** OpenSSH's ssh-keygen on this machine, or null (then these checks are skipped). */
    private fun sshKeygen(): String? {
        val windows = File("C:\\Windows\\System32\\OpenSSH\\ssh-keygen.exe")
        if (System.getProperty("os.name").startsWith("Windows")) return windows.takeIf { it.exists() }?.path
        return listOf("/usr/bin/ssh-keygen", "/usr/local/bin/ssh-keygen").firstOrNull { File(it).exists() }
    }

    /** OpenSSH refuses a private key file that anyone but its owner can read. */
    private fun ownerOnly(file: File) {
        val path = file.toPath()
        runCatching { Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------")) }
        // Windows: replace whatever the folder handed down with one entry, for the owner.
        Files.getFileAttributeView(path, AclFileAttributeView::class.java)?.let { view ->
            view.acl = listOf(
                AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(view.owner)
                    .setPermissions(*AclEntryPermission.values())
                    .build()
            )
        }
    }

    private fun run(dir: File, stdin: File?, vararg command: String): Pair<Int, String> {
        val builder = ProcessBuilder(*command).directory(dir).redirectErrorStream(true)
        if (stdin != null) builder.redirectInput(stdin)
        val process = builder.start()
        val out = process.inputStream.bufferedReader().readText()
        return process.waitFor() to out
    }

    @Test
    fun openSshReadsTheStoredKeyAndItsSignatureMatchesTheShownPublicKey() {
        val keygen = sshKeygen()
        assumeTrue("ssh-keygen is not installed here", keygen != null)
        keygen!!

        val key = SshKeyTools.generateEd25519("phone")
        val dir = Files.createTempDirectory("sshclient-keytest").toFile()
        try {
            val privateFile = File(dir, "id_ed25519").apply { writeText(key.privatePem) }
            ownerOnly(privateFile)

            // 1. OpenSSH derives the public key from the private file: it must be the one the app shows.
            val (derivedExit, derived) = run(dir, null, keygen, "-y", "-f", privateFile.path)
            assertEquals("ssh-keygen -y failed: $derived", 0, derivedExit)
            assertEquals(
                key.publicOpenSsh.split(" ").take(2),
                derived.trim().lines().last().split(" ").take(2)
            )

            // 2. OpenSSH signs with the private file, and verifies against the shown public key.
            val data = File(dir, "data.txt").apply { writeText("session data") }
            val (signExit, signOut) = run(dir, null, keygen, "-Y", "sign", "-f", privateFile.path, "-n", "file", data.path)
            assertEquals("ssh-keygen -Y sign failed: $signOut", 0, signExit)
            val allowed = File(dir, "allowed_signers").apply {
                writeText("owner " + key.publicOpenSsh.split(" ").take(2).joinToString(" ") + "\n")
            }
            val (verifyExit, verifyOut) = run(
                dir, data, keygen, "-Y", "verify", "-f", allowed.path, "-I", "owner", "-n", "file", "-s", data.path + ".sig"
            )
            assertEquals("ssh-keygen -Y verify failed: $verifyOut", 0, verifyExit)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── Exporting a key to a file for another program ───────────────────

    /** The public key OpenSSH works out from the private key in [pem] ("type base64"). */
    private fun publicKeyOpenSshDerives(keygen: String, pem: String): List<String> {
        val dir = Files.createTempDirectory("sshclient-export").toFile()
        try {
            val file = File(dir, "key").apply { writeText(pem) }
            ownerOnly(file)
            val (exit, out) = run(dir, null, keygen, "-y", "-f", file.path)
            assertEquals("ssh-keygen -y failed: $out", 0, exit)
            return out.trim().lines().last().split(" ").take(2)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun exportedKeyIsTheStoredOne() {
        val ed = SshKeyTools.generateEd25519("phone")
        assertEquals(ed.privatePem, SshKeyTools.exportPem(ed.privatePem, "phone"))
        val rsa = SshKeyTools.generateRsa(2048, "phone")
        assertEquals(rsa.privatePem, SshKeyTools.exportPem(rsa.privatePem, "phone"))
    }

    @Test
    fun exportedFileEndsInOneLineBreakWhateverWasPasted() {
        val pem = SshKeyTools.generateEd25519("phone").privatePem
        val pasted = "  " + pem.trim().replace("\n", "\r\n")
        assertEquals(pem, SshKeyTools.exportPem(pasted))
        assertEquals(pem, SshKeyTools.exportPem(pem + "\n\n"))
    }

    @Test
    fun ed25519KeyStoredByAnEarlierVersionIsExportedInOpenSshFormat() {
        val seed = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val exported = SshKeyTools.exportPem(SshKeyTools.ed25519Pkcs8Pem(seed), "phone")
        assertTrue(exported.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----\n"))
        assertTrue(exported.endsWith("-----END OPENSSH PRIVATE KEY-----\n"))

        val publicBytes = Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded
        val publicKey = Buffer.PlainBuffer().putString("ssh-ed25519").putBytes(publicBytes).readPublicKey()
        assertEquals(KeyType.ED25519, signsAndVerifies(exported, null, publicKey, "session data".toByteArray()))
    }

    @Test
    fun openSshReadsEveryKindOfExportedKey() {
        val keygen = sshKeygen()
        assumeTrue("ssh-keygen is not installed here", keygen != null)
        keygen!!

        val ed = SshKeyTools.generateEd25519("phone")
        assertEquals(
            ed.publicOpenSsh.split(" ").take(2),
            publicKeyOpenSshDerives(keygen, SshKeyTools.exportPem(ed.privatePem, "phone"))
        )

        val rsa = SshKeyTools.generateRsa(2048, "phone")
        assertEquals(
            rsa.publicOpenSsh.split(" ").take(2),
            publicKeyOpenSshDerives(keygen, SshKeyTools.exportPem(rsa.privatePem, "phone"))
        )

        // An Ed25519 key as an earlier version stored it.
        val seed = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val publicBytes = Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded
        val blob = Buffer.PlainBuffer().putString("ssh-ed25519").putBytes(publicBytes).compactData
        assertEquals(
            listOf("ssh-ed25519", Base64.getEncoder().encodeToString(blob)),
            publicKeyOpenSshDerives(keygen, SshKeyTools.exportPem(SshKeyTools.ed25519Pkcs8Pem(seed), "phone"))
        )
    }

    @Test
    fun exportedFileIsNamedAfterTheKey() {
        assertEquals("home-server", SshKeyTools.exportFileName("home-server", "ed25519"))
        assertEquals("My_NAS_key", SshKeyTools.exportFileName(" My NAS key ", "rsa"))
        assertEquals("a_b", SshKeyTools.exportFileName("../a/b", "rsa"))
        assertEquals("id_ed25519", SshKeyTools.exportFileName("", "ed25519"))
        assertEquals("id_rsa", SshKeyTools.exportFileName("///", "RSA"))
        assertEquals("id_key", SshKeyTools.exportFileName("  ", "ed25519-or-rsa"))
    }

    @Test
    fun rsaKeyMadeInTheAppLoadsAndSigns() {
        val key = SshKeyTools.generateRsa(2048, "phone")
        val type = signsAndVerifies(key.privatePem, null, publicKeyFromLine(key.publicOpenSsh), "session data".toByteArray())
        assertEquals(KeyType.RSA, type)
        assertTrue(key.publicOpenSsh.startsWith("ssh-rsa "))
    }
}
