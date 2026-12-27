package com.example.sshclient.ssh

import com.example.sshclient.data.model.AuthMethod
import com.example.sshclient.data.model.SshProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.schmizz.keepalive.KeepAliveProvider
import net.schmizz.keepalive.KeepAliveRunner
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.direct.DirectConnection
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import net.schmizz.sshj.userauth.keyprovider.KeyProvider
import net.schmizz.sshj.userauth.password.PasswordUtils
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

data class CommandResult(val exitCode: Int, val stdout: String, val stderr: String)

class SshClientWrapper {
    /**
     * `keepalive@openssh.com` probes (instead of sshj's default one-way
     * heartbeat) so a dead link is noticed after a few missed replies
     * rather than whenever TCP finally gives up.
     */
    val rawClient: SSHClient = SSHClient(
        DefaultConfig().apply { keepAliveProvider = KeepAliveProvider.KEEP_ALIVE }
    )

    suspend fun connect(
        profile: SshProfile,
        auth: AuthMethod,
        verifier: HostKeyVerifier,
        keepAliveSec: Int = profile.keepAliveSec,
        proxyConn: DirectConnection? = null
    ) = withContext(Dispatchers.IO) {
        rawClient.addHostKeyVerifier(verifier)
        rawClient.connectTimeout = 15_000
        rawClient.timeout = 15_000

        // NOTE: keepAlive MUST be configured *after* authentication.
        // Scheduling it before the transport has finished KEX makes the
        // keep-alive thread emit packets that race the initial KEXINIT,
        // which OpenSSH >= 9.6 rejects ("strict KEX violation").

        if (proxyConn != null) {
            rawClient.connectVia(proxyConn)
        } else {
            rawClient.connect(profile.host, profile.port)
        }

        // Send every keystroke the moment it is typed. By default TCP holds
        // a small packet back while an earlier one is unacknowledged, which
        // on a slow link shows up as typing that lags behind the fingers.
        // OpenSSH turns this off for interactive sessions too.
        runCatching { rawClient.socket?.tcpNoDelay = true }

        when (auth) {
            is AuthMethod.Password -> rawClient.authPassword(profile.username, auth.password)
            is AuthMethod.PrivateKey -> {
                val keyProvider = if (auth.passphrase != null)
                    rawClient.loadKeys(
                        auth.keyPath,
                        null,
                        PasswordUtils.createOneOff(auth.passphrase.toCharArray())
                    )
                else
                    rawClient.loadKeys(auth.keyPath)
                rawClient.authPublickey(profile.username, keyProvider)
            }
            is AuthMethod.ManagedKeyAuth -> {
                val kp: KeyProvider = SshKeyTools.keyProvider(rawClient, auth.pem, auth.passphrase)
                rawClient.authPublickey(profile.username, kp)
            }
        }

        if (keepAliveSec > 0) {
            runCatching {
                val ka = rawClient.connection.keepAlive
                (ka as? KeepAliveRunner)?.maxAliveCount = 3
                ka.keepAliveInterval = keepAliveSec
            }
        }
    }

    /**
     * Runs [command] without a PTY and collects its output.
     *
     * stdout and stderr are drained concurrently (a command that fills
     * one pipe can no longer stall the other), output is capped, and a
     * command that never finishes is cut off after [timeoutMs] with
     * whatever it printed so far.
     */
    suspend fun exec(command: String, timeoutMs: Long = 30_000): CommandResult = withContext(Dispatchers.IO) {
        val session = rawClient.startSession()
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        try {
            val cmd = session.exec(command)
            val finished = withTimeoutOrNull(timeoutMs) {
                coroutineScope {
                    val a = async { runInterruptible { drain(cmd.inputStream, out) } }
                    val b = async { runInterruptible { drain(cmd.errorStream, err) } }
                    a.await(); b.await()
                }
                true
            } ?: false
            if (finished) {
                runCatching { cmd.join(5, TimeUnit.SECONDS) }
                CommandResult(cmd.exitStatus ?: -1, out.text(), err.text())
            } else {
                CommandResult(
                    -1, out.text(),
                    (err.text() + "\nStopped after ${timeoutMs / 1000}s without finishing.").trim()
                )
            }
        } finally {
            runCatching { session.close() }
        }
    }

    /**
     * Runs a command that keeps printing (a log being followed) and emits
     * its output as batches of whole lines, until the collector stops.
     *
     * A terminal is attached to the command so that closing the channel
     * hangs it up at once; without one, `tail -f` would stay behind on the
     * server until the next time it tried to write. The terminal is "dumb"
     * and very wide, so programs neither colour nor fold their lines.
     */
    fun follow(command: String): Flow<List<String>> = flow {
        val session = rawClient.startSession()
        try {
            session.allocatePTY("dumb", 400, 50, 0, 0, emptyMap())
            val input = session.exec(command).inputStream
            val buf = ByteArray(16_384)
            var held = ByteArray(0)             // bytes after the last complete line
            while (true) {
                val n = runInterruptible { input.read(buf) }
                if (n < 0) break
                if (n == 0) continue
                val data = held + buf.copyOf(n)
                var cut = data.lastIndexOf('\n'.code.toByte())
                // A "line" that never ends (a progress bar, binary junk) is
                // passed on in pieces instead of being held for ever.
                if (cut < 0 && data.size > MAX_LINE_BYTES) cut = data.size - 1
                if (cut < 0) { held = data; continue }
                held = data.copyOfRange(cut + 1, data.size)
                val lines = String(data, 0, cut + 1, Charsets.UTF_8).split('\n').dropLast(1)
                    .map { it.trimEnd('\r') }
                if (lines.isNotEmpty()) emit(lines)
            }
            if (held.isNotEmpty()) emit(listOf(String(held, Charsets.UTF_8).trimEnd('\r')))
        } finally {
            runCatching { session.close() }
        }
    }.flowOn(Dispatchers.IO)

    private fun drain(input: InputStream, into: ByteArrayOutputStream) {
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            synchronized(into) {
                val room = MAX_EXEC_OUTPUT - into.size()
                if (room > 0) into.write(buf, 0, minOf(n, room))
            }
        }
    }

    private fun ByteArrayOutputStream.text(): String =
        synchronized(this) { toString(Charsets.UTF_8.name()) }

    fun disconnect() {
        runCatching { rawClient.disconnect() }
    }

    private companion object {
        const val MAX_EXEC_OUTPUT = 1_048_576
        const val MAX_LINE_BYTES = 32_768
    }
}
