package com.example.sshclient.ssh

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.direct.Session
import net.schmizz.sshj.connection.channel.direct.SessionChannel
import java.io.ByteArrayOutputStream

/**
 * One interactive PTY shell on an authenticated [SSHClient].
 *
 * Output is pushed to [onOutput] from a single reader coroutine. Input is
 * funnelled through a channel drained by a single writer coroutine, so
 * keystrokes always reach the server in the order they were typed.
 *
 * [onClosed] fires exactly once when the remote side ends the shell:
 * with `null` for a clean exit (the user typed `exit`), or with the
 * error that killed the transport.
 */
class ShellSession(
    private val sshClient: SSHClient,
    private val onOutput: (ByteArray) -> Unit,
    private val onClosed: (Throwable?) -> Unit
) {
    private var session: Session? = null
    private var shell: Session.Shell? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val writes = Channel<ByteArray>(Channel.UNLIMITED)
    private val resizes = Channel<Pair<Int, Int>>(Channel.CONFLATED)
    @Volatile private var closedLocally = false

    fun start(termType: String = "xterm-256color", cols: Int = 80, rows: Int = 24) {
        val s = sshClient.startSession()
        session = s
        s.allocatePTY(termType, cols.coerceAtLeast(2), rows.coerceAtLeast(2), 0, 0, emptyMap())
        val sh = s.startShell()
        shell = sh

        scope.launch {
            val buffer = ByteArray(8192)
            var failure: Throwable? = null
            try {
                val input = sh.inputStream
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (n > 0) onOutput(buffer.copyOf(n))
                }
            } catch (t: Throwable) {
                failure = t
            }
            if (!closedLocally) onClosed(failure)
        }

        scope.launch {
            val out = sh.outputStream
            val batch = ByteArrayOutputStream()
            for (first in writes) {
                batch.reset()
                batch.write(first)
                // Coalesce whatever else is already queued into one packet.
                while (true) {
                    val more = writes.tryReceive().getOrNull() ?: break
                    batch.write(more)
                }
                try {
                    out.write(batch.toByteArray())
                    out.flush()
                } catch (_: Throwable) {
                    break
                }
            }
        }

        scope.launch {
            for ((c, r) in resizes) {
                runCatching { (s as? SessionChannel)?.changeWindowDimensions(c, r, 0, 0) }
            }
        }
    }

    fun write(input: String) {
        if (input.isEmpty()) return
        writes.trySend(input.toByteArray(Charsets.UTF_8))
    }

    fun resize(cols: Int, rows: Int) {
        if (cols < 2 || rows < 2) return
        resizes.trySend(cols to rows)
    }

    fun close() {
        closedLocally = true
        writes.close()
        resizes.close()
        scope.cancel()
        runCatching { shell?.close() }
        runCatching { session?.close() }
    }
}
