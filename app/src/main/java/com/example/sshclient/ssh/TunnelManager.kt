package com.example.sshclient.ssh

import com.example.sshclient.data.model.PortForward
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.forwarded.RemotePortForwarder
import net.schmizz.sshj.connection.channel.forwarded.SocketForwardingConnectListener
import net.schmizz.sshj.connection.channel.direct.Parameters
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages active SSH port-forwarding rules. Rules run attached to a live
 * [SshSessionManager] session. Each tunnel runs in a long-lived coroutine;
 * closing the connection or calling [stop] tears it down.
 */
@Singleton
class TunnelManager @Inject constructor() {

    data class ActiveTunnel(
        val ruleId: Int,
        val profileId: Int,
        val kind: String,
        val display: String,
        val job: Job,
        val server: ServerSocket? = null,
        val remoteForward: RemotePortForwarder.Forward? = null,
        val clientRef: SSHClient? = null
    )

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val lock = Any()
    private val active = mutableMapOf<Int, ActiveTunnel>() // key: rule.id

    private val _running = MutableStateFlow<Set<Int>>(emptySet())
    /** Ids of the rules that are forwarding right now. */
    val running: StateFlow<Set<Int>> = _running.asStateFlow()

    private fun publish() {
        _running.value = synchronized(lock) { active.keys.toSet() }
    }

    private fun register(t: ActiveTunnel) {
        synchronized(lock) { active[t.ruleId] = t }
        publish()
    }

    fun isRunning(ruleId: Int): Boolean = synchronized(lock) { active.containsKey(ruleId) }

    fun activeForProfile(profileId: Int): Set<Int> = synchronized(lock) {
        active.values.filter { it.profileId == profileId }.map { it.ruleId }.toSet()
    }

    fun start(client: SSHClient, rule: PortForward): Result<Unit> = runCatching {
        synchronized(lock) { if (active.containsKey(rule.id)) return@runCatching }

        when (rule.kind.uppercase()) {
            "LOCAL" -> { requirePort(rule.listenPort); requirePort(rule.targetPort); startLocal(client, rule) }
            "REMOTE" -> { requirePort(rule.listenPort); requirePort(rule.targetPort); startRemote(client, rule) }
            "DYNAMIC" -> { requirePort(rule.listenPort); startDynamic(client, rule) }
            else -> throw IllegalArgumentException("Unknown tunnel kind ${rule.kind}")
        }
    }

    private fun requirePort(port: Int) {
        require(port in 1..65535) { "Port $port is out of range (1-65535)" }
    }

    private fun startLocal(client: SSHClient, rule: PortForward) {
        val server = ServerSocket()
        server.reuseAddress = true
        server.bind(InetSocketAddress(rule.listenHost, rule.listenPort))

        val job = scope.launch {
            runCatching {
                val params = Parameters(rule.listenHost, rule.listenPort, rule.targetHost, rule.targetPort)
                client.newLocalPortForwarder(params, server).listen()
            }
            // The listener only returns when the socket or the session died.
            stopIfOwner(rule.id, server)
        }

        register(
            ActiveTunnel(
                ruleId = rule.id,
                profileId = rule.profileId,
                kind = "LOCAL",
                display = "L ${rule.listenPort} → ${rule.targetHost}:${rule.targetPort}",
                job = job,
                server = server
            )
        )
    }

    private fun startRemote(client: SSHClient, rule: PortForward) {
        val fwd = client.remotePortForwarder.bind(
            RemotePortForwarder.Forward(rule.listenHost, rule.listenPort),
            SocketForwardingConnectListener(InetSocketAddress(rule.targetHost, rule.targetPort))
        )
        val job = scope.launch { /* sshj runs the accept loop internally */ }
        register(
            ActiveTunnel(
                ruleId = rule.id,
                profileId = rule.profileId,
                kind = "REMOTE",
                display = "R ${rule.listenPort} → ${rule.targetHost}:${rule.targetPort}",
                job = job,
                remoteForward = fwd,
                clientRef = client
            )
        )
    }

    private fun startDynamic(client: SSHClient, rule: PortForward) {
        val server = ServerSocket()
        server.reuseAddress = true
        server.bind(InetSocketAddress(rule.listenHost, rule.listenPort))

        val job = scope.launch {
            runCatching {
                while (true) {
                    val sock = server.accept()
                    launch(Dispatchers.IO) { handleSocks5(client, sock) }
                }
            }
            stopIfOwner(rule.id, server)
        }

        register(
            ActiveTunnel(
                ruleId = rule.id,
                profileId = rule.profileId,
                kind = "DYNAMIC",
                display = "D :${rule.listenPort} (SOCKS5)",
                job = job,
                server = server
            )
        )
    }

    private suspend fun handleSocks5(sshClient: SSHClient, sock: Socket) {
        runCatching {
            sock.soTimeout = 30_000
            sock.use { s ->
                val ins = s.inputStream
                val out = s.outputStream

                // --- Greeting ---
                if (ins.read() != 5) return  // wrong SOCKS version
                val nMethods = ins.read()
                ins.skip(nMethods.toLong())
                out.write(byteArrayOf(5, 0))  // version 5, no-auth
                out.flush()

                // --- Request ---
                if (ins.read() != 5) return  // version
                val cmd = ins.read()
                ins.read()  // reserved
                val targetHost = when (ins.read()) {  // address type
                    1 -> {  // IPv4
                        val b = ByteArray(4); readFully(ins, b)
                        InetAddress.getByAddress(b).hostAddress!!
                    }
                    3 -> {  // Domain name
                        val len = ins.read()
                        val b = ByteArray(len); readFully(ins, b)
                        String(b)
                    }
                    4 -> {  // IPv6
                        val b = ByteArray(16); readFully(ins, b)
                        InetAddress.getByAddress(b).hostAddress!!
                    }
                    else -> { socks5Reply(out, 8); return }
                }
                val portHi = ins.read(); val portLo = ins.read()
                val targetPort = (portHi shl 8) or portLo

                if (cmd != 1) { socks5Reply(out, 7); return }  // CONNECT only

                val channel = try {
                    sshClient.newDirectConnection(targetHost, targetPort)
                } catch (e: Exception) {
                    socks5Reply(out, 5); return
                }

                socks5Reply(out, 0)  // success
                sock.soTimeout = 0

                channel.use { ch ->
                    val chIn = ch.inputStream
                    val chOut = ch.outputStream
                    coroutineScope {
                        launch(Dispatchers.IO) {
                            val buf = ByteArray(8192)
                            try {
                                var n: Int
                                while (ins.read(buf).also { n = it } >= 0) {
                                    chOut.write(buf, 0, n); chOut.flush()
                                }
                            } finally { runCatching { ch.close() } }
                        }
                        launch(Dispatchers.IO) {
                            val buf = ByteArray(8192)
                            try {
                                var n: Int
                                while (chIn.read(buf).also { n = it } >= 0) {
                                    out.write(buf, 0, n); out.flush()
                                }
                            } finally { runCatching { s.close() } }
                        }
                    }
                }
            }
        }
    }

    private fun socks5Reply(out: OutputStream, rep: Int) {
        runCatching { out.write(byteArrayOf(5, rep.toByte(), 0, 1, 0, 0, 0, 0, 0, 0)) }
        runCatching { out.flush() }
    }

    private fun readFully(ins: java.io.InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = ins.read(buf, off, buf.size - off)
            if (n < 0) throw java.io.EOFException()
            off += n
        }
    }

    /** Called by a listener that ended on its own; never kills a newer tunnel. */
    private fun stopIfOwner(ruleId: Int, server: ServerSocket) {
        val mine = synchronized(lock) { active[ruleId]?.server === server }
        if (mine) stop(ruleId) else runCatching { server.close() }
    }

    fun stop(ruleId: Int) {
        val t = synchronized(lock) { active.remove(ruleId) } ?: return
        runCatching { t.server?.close() }
        if (t.remoteForward != null && t.clientRef != null) {
            runCatching { t.clientRef.remotePortForwarder.cancel(t.remoteForward) }
        }
        runCatching { t.job.cancel() }
        publish()
    }

    fun stopForProfile(profileId: Int) {
        val ids = synchronized(lock) {
            active.values.filter { it.profileId == profileId }.map { it.ruleId }
        }
        ids.forEach { stop(it) }
    }
}
