package com.example.sshclient.ssh

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import androidx.core.content.ContextCompat
import com.example.sshclient.data.model.SshProfile
import com.example.sshclient.data.repository.CommandHistoryRepository
import com.example.sshclient.data.repository.ProfileRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.schmizz.sshj.connection.channel.direct.DirectConnection
import net.schmizz.sshj.userauth.UserAuthException
import java.io.FileNotFoundException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Application-scoped owner of every live SSH session.
 *
 * Each connection attempt gets a generation number. Callbacks from an
 * older generation (a shell that was replaced, a connect that was
 * cancelled) are ignored, so a stale socket can never overwrite the
 * state of the session that superseded it.
 */
@Singleton
class SshSessionManager @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val knownHostsManager: KnownHostsManager,
    private val commandHistoryRepository: CommandHistoryRepository,
    private val tunnelManager: TunnelManager,
    @ApplicationContext private val appContext: Context
) {
    data class SessionState(
        val profileId: Int = -1,
        /** The name the user gave the host. */
        val title: String = "",
        /** `user@host` */
        val profileLabel: String = "",
        val host: String = "",
        val port: Int = 22,
        val username: String = "",
        val isConnecting: Boolean = false,
        val isConnected: Boolean = false,
        /** A dropped session is being re-established automatically. */
        val isReconnecting: Boolean = false,
        val reconnectAttempt: Int = 0,
        /** Wall-clock time the session came up; null while it is not connected. */
        val connectedAt: Long? = null,
        val error: String? = null,
        /** The remote shell exited normally (the user typed `exit`). */
        val ended: Boolean = false,
        val pendingPrompt: HostKeyPrompt? = null
    ) {
        val isActive: Boolean get() = isConnecting || isConnected || isReconnecting
    }

    private class LineTracker {
        val text = StringBuilder()
        var echoed = false
        var dirty = false
        fun reset() { text.setLength(0); echoed = false; dirty = false }
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val lock = Any()

    private val states = mutableMapOf<Int, MutableStateFlow<SessionState>>()
    private val buffers = mutableMapOf<Int, OutputBuffer>()
    private val generations = mutableMapOf<Int, Int>()
    private val clients = mutableMapOf<Int, SshClientWrapper>()
    private val jumpClients = mutableMapOf<Int, SshClientWrapper>()
    private val shells = mutableMapOf<Int, ShellSession>()
    private val inFlight = mutableMapOf<Int, MutableList<SshClientWrapper>>()
    private val connectJobs = mutableMapOf<Int, Job>()
    private val reconnectJobs = mutableMapOf<Int, Job>()
    private val lineTrackers = mutableMapOf<Int, LineTracker>()
    private val sizes = mutableMapOf<Int, Pair<Int, Int>>()
    private val oneShotCommands = mutableMapOf<Int, String>()
    private val fatalFailure = mutableSetOf<Int>()
    /** Sessions that were up and went down without the user asking. */
    private val dropped = mutableSetOf<Int>()

    /** Blocking queues used to hand user decisions back to sshj's IO thread. */
    private val promptDecisions = mutableMapOf<Int, LinkedBlockingQueue<Boolean>>()

    private val _active = MutableStateFlow<Map<Int, SessionState>>(emptyMap())
    val active: StateFlow<Map<Int, SessionState>> = _active.asStateFlow()

    init {
        registerConnectivityWatcher()
        startHealthWatchdog()
    }

    // ── Public observers ─────────────────────────────────────────────────

    fun stateOf(profileId: Int): StateFlow<SessionState> = stateFlow(profileId).asStateFlow()

    /** Scrollback so far, followed by live output. */
    fun outputOf(profileId: Int): Flow<ByteArray> = bufferOf(profileId).stream()

    /** Returns the raw sshj client for a connected session, or null. */
    fun rawClient(profileId: Int): net.schmizz.sshj.SSHClient? =
        synchronized(lock) { clients[profileId]?.rawClient }

    /**
     * Runs a non-interactive command against the session, or over a
     * short-lived connection when the session is not up.
     */
    suspend fun execOneShot(profileId: Int, command: String, timeoutMs: Long = 30_000): CommandResult {
        val wrapper = synchronized(lock) { clients[profileId] }
        if (wrapper != null && isLive(wrapper)) return wrapper.exec(command, timeoutMs)

        val profile = profileRepository.getProfile(profileId)
            ?: return CommandResult(-1, "", "This host no longer exists")
        val auth = profileRepository.resolveAuth(profile)
        val verifier = InteractiveHostKeyVerifier(
            knownHostsFile = knownHostsManager.knownHostsFile,
            profileId = profileId,
            onUnknown = { _ -> false },
            onMismatch = { _ -> }
        )
        val c = SshClientWrapper()
        return try {
            c.connect(profile, auth, verifier)
            c.exec(command, timeoutMs)
        } finally {
            c.disconnect()
        }
    }

    /**
     * Follows a command that keeps printing (a log) over the live session.
     * The flow fails straight away when the host is not connected.
     */
    fun follow(profileId: Int, command: String): Flow<List<String>> {
        val wrapper = synchronized(lock) { clients[profileId] }
        return if (wrapper != null && isLive(wrapper)) wrapper.follow(command)
        else flow { throw IllegalStateException("This host is not connected.") }
    }

    /** A command to run once, right after the next successful connect. */
    fun queueOneShotCommand(profileId: Int, command: String) {
        synchronized(lock) { oneShotCommands[profileId] = command }
    }

    // ── Internal helpers ─────────────────────────────────────────────────

    private fun stateFlow(profileId: Int): MutableStateFlow<SessionState> =
        synchronized(lock) {
            states.getOrPut(profileId) { MutableStateFlow(SessionState(profileId = profileId)) }
        }

    private fun bufferOf(profileId: Int): OutputBuffer =
        synchronized(lock) { buffers.getOrPut(profileId) { OutputBuffer() } }

    private fun isCurrent(profileId: Int, gen: Int): Boolean =
        synchronized(lock) { generations[profileId] == gen }

    private fun bumpGeneration(profileId: Int): Int = synchronized(lock) {
        val g = (generations[profileId] ?: 0) + 1
        generations[profileId] = g
        g
    }

    private fun isLive(w: SshClientWrapper): Boolean =
        runCatching { w.rawClient.isConnected && w.rawClient.isAuthenticated }.getOrDefault(false)

    private fun setState(profileId: Int, block: (SessionState) -> SessionState) {
        stateFlow(profileId).update(block)
        refreshActive()
    }

    private fun refreshActive() {
        val snapshot = synchronized(lock) {
            states.mapValues { it.value.value }.filterValues { it.isActive }
        }
        if (_active.value != snapshot) {
            _active.value = snapshot
            pushWidgetUpdate(snapshot.size)
        }
    }

    private fun pushWidgetUpdate(count: Int) {
        scope.launch(Dispatchers.Main) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(appContext)
                val ids = mgr.getAppWidgetIds(
                    ComponentName(appContext, com.example.sshclient.widget.SshWidgetProvider::class.java)
                )
                if (ids.isNotEmpty()) {
                    val views = com.example.sshclient.widget.SshWidgetProvider.buildViews(appContext, count)
                    mgr.updateAppWidget(ids, views)
                }
            }
        }
    }

    // ── Host-key prompt resolution ───────────────────────────────────────

    fun resolveHostKeyPrompt(profileId: Int, trust: Boolean) {
        val queue = synchronized(lock) { promptDecisions[profileId] }
        setState(profileId) { it.copy(pendingPrompt = null) }
        queue?.offer(trust)
    }

    suspend fun forgetHostKey(profileId: Int) {
        val p = profileRepository.getProfile(profileId) ?: return
        knownHostsManager.forget(p.host, p.port)
    }

    // ── Session control ──────────────────────────────────────────────────

    /** Connects if the session is not already up or on its way up. */
    fun connect(profileId: Int) {
        if (profileId < 0) return
        synchronized(lock) {
            val cur = stateFlow(profileId).value
            if (cur.isConnecting) return
            if (cur.isConnected) {
                val live = clients[profileId]?.let { isLive(it) } == true
                if (live) return
            }
            reconnectJobs.remove(profileId)?.cancel()
            startConnect(profileId, attempt = 0)
        }
    }

    private fun startConnect(profileId: Int, attempt: Int): Job {
        val gen = bumpGeneration(profileId)
        releaseResources(profileId)
        synchronized(lock) { fatalFailure.remove(profileId) }
        setState(profileId) {
            it.copy(
                isConnecting = true,
                isConnected = false,
                connectedAt = null,
                isReconnecting = attempt > 0,
                reconnectAttempt = attempt,
                error = null,
                ended = false,
                pendingPrompt = null
            )
        }
        ensureForegroundService()
        val job = scope.launch { runConnect(profileId, gen) }
        synchronized(lock) { connectJobs[profileId] = job }
        return job
    }

    private fun verifierFor(profileId: Int, gen: Int, queue: LinkedBlockingQueue<Boolean>) =
        InteractiveHostKeyVerifier(
            knownHostsFile = knownHostsManager.knownHostsFile,
            profileId = profileId,
            onUnknown = { prompt ->
                if (!isCurrent(profileId, gen)) false
                else {
                    setState(profileId) { it.copy(pendingPrompt = prompt) }
                    val trust = queue.poll(90, TimeUnit.SECONDS) ?: false
                    if (isCurrent(profileId, gen)) setState(profileId) { it.copy(pendingPrompt = null) }
                    trust
                }
            },
            onMismatch = { prompt ->
                if (isCurrent(profileId, gen)) setState(profileId) { it.copy(pendingPrompt = prompt) }
            }
        )

    private fun track(profileId: Int, c: SshClientWrapper) {
        synchronized(lock) { inFlight.getOrPut(profileId) { mutableListOf() }.add(c) }
    }

    private suspend fun runConnect(profileId: Int, gen: Int) {
        val queue = LinkedBlockingQueue<Boolean>(1)
        synchronized(lock) { promptDecisions[profileId] = queue }

        var client: SshClientWrapper? = null
        var jump: SshClientWrapper? = null
        var shell: ShellSession? = null
        try {
            val profile = profileRepository.getProfile(profileId)
                ?: throw IllegalStateException("This host no longer exists")
            val auth = profileRepository.resolveAuth(profile)
            if (isCurrent(profileId, gen)) {
                setState(profileId) {
                    it.copy(
                        title = profile.label,
                        profileLabel = "${profile.username}@${profile.host}",
                        host = profile.host,
                        port = profile.port,
                        username = profile.username
                    )
                }
            }

            // If a jump host is configured, bring up the bastion first and
            // open a direct-tcpip channel to the real target through it.
            var proxyConn: DirectConnection? = null
            val jumpProfile = profile.jumpHostId?.let { profileRepository.getProfile(it) }
            if (jumpProfile != null) {
                val jumpAuth = profileRepository.resolveAuth(jumpProfile)
                val jw = SshClientWrapper()
                jump = jw
                track(profileId, jw)
                jw.connect(jumpProfile, jumpAuth, verifierFor(profileId, gen, queue))
                proxyConn = jw.rawClient.newDirectConnection(profile.host, profile.port)
            }

            val c = SshClientWrapper()
            client = c
            track(profileId, c)
            c.connect(
                profile, auth, verifierFor(profileId, gen, queue),
                keepAliveSec = profile.keepAliveSec, proxyConn = proxyConn
            )
            if (!isCurrent(profileId, gen)) throw CancellationException("superseded")

            val buffer = bufferOf(profileId)
            if (!buffer.isEmpty) buffer.append(RECONNECT_BANNER)

            val sh = ShellSession(
                c.rawClient,
                onOutput = { bytes -> onShellOutput(profileId, gen, bytes) },
                onClosed = { failure -> onShellClosed(profileId, gen, failure) }
            )
            shell = sh
            val (cols, rows) = synchronized(lock) { sizes[profileId] } ?: (80 to 24)
            sh.start(cols = cols, rows = rows)

            val installed = synchronized(lock) {
                if (generations[profileId] != gen) false
                else {
                    clients[profileId] = c
                    jump?.let { jumpClients[profileId] = it }
                    shells[profileId] = sh
                    inFlight.remove(profileId)
                    dropped.remove(profileId)
                    true
                }
            }
            if (!installed) throw CancellationException("superseded")

            runCatching { profileRepository.markConnected(profileId) }
            setState(profileId) {
                it.copy(
                    isConnecting = false,
                    isConnected = true,
                    isReconnecting = false,
                    reconnectAttempt = 0,
                    connectedAt = System.currentTimeMillis(),
                    error = null,
                    pendingPrompt = null
                )
            }
            // The terminal may have been resized while we were connecting.
            synchronized(lock) { sizes[profileId] }?.let { (c2, r2) ->
                if (c2 != cols || r2 != rows) sh.resize(c2, r2)
            }

            runAutoSetup(profileId, profile, sh)
        } catch (ce: CancellationException) {
            closeQuietly(shell, client, jump)
            throw ce
        } catch (e: Throwable) {
            closeQuietly(shell, client, jump)
            if (isCurrent(profileId, gen)) {
                synchronized(lock) {
                    inFlight.remove(profileId)
                    if (isFatal(e)) fatalFailure.add(profileId)
                }
                val host = stateFlow(profileId).value.let { s ->
                    if (s.host.isBlank()) "the host" else "${s.host}:${s.port}"
                }
                setState(profileId) {
                    it.copy(
                        isConnecting = false,
                        isConnected = false,
                        error = describe(e, host),
                        pendingPrompt = if (it.pendingPrompt is HostKeyPrompt.Mismatch) it.pendingPrompt else null
                    )
                }
            }
        } finally {
            synchronized(lock) {
                if (promptDecisions[profileId] === queue) promptDecisions.remove(profileId)
            }
        }
    }

    private fun closeQuietly(shell: ShellSession?, client: SshClientWrapper?, jump: SshClientWrapper?) {
        runCatching { shell?.close() }
        runCatching { client?.disconnect() }
        runCatching { jump?.disconnect() }
    }

    private fun isFatal(e: Throwable): Boolean {
        val msg = e.message.orEmpty()
        return e is UserAuthException ||
            e is IllegalStateException ||
            e is FileNotFoundException ||
            msg.contains("HOST_KEY_NOT_VERIFIABLE", ignoreCase = true) ||
            msg.contains("Could not verify", ignoreCase = true)
    }

    private fun describe(e: Throwable, host: String): String {
        val msg = e.message?.takeIf { it.isNotBlank() }
        return when {
            e is UserAuthException ->
                "Authentication failed. Check the username and the password or key for this host."
            msg != null && (msg.contains("HOST_KEY_NOT_VERIFIABLE", true) || msg.contains("Could not verify", true)) ->
                "The host key was not trusted, so the connection was closed."
            e is UnknownHostException -> "Could not resolve $host. Check the address and your network."
            e is SocketTimeoutException -> "Timed out reaching $host."
            e is NoRouteToHostException -> "No route to $host. Is this device on the right network?"
            e is ConnectException -> "Could not reach $host (${msg ?: "connection refused"})."
            e is FileNotFoundException -> "Private key file not found: ${msg ?: ""}".trim()
            else -> msg ?: e.javaClass.simpleName
        }
    }

    private suspend fun runAutoSetup(profileId: Int, profile: SshProfile, sh: ShellSession) {
        // Give the remote shell a beat to print its MOTD / prompt.
        delay(400)

        val envLines = profile.envVars
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && !it.startsWith("#") }
            ?.toList().orEmpty()
        for (line in envLines) {
            val kv = if (line.startsWith("export ")) line else "export $line"
            sh.write("$kv\n")
        }

        val startDir = profile.startingDir?.trim().orEmpty()
        if (startDir.isNotEmpty()) {
            sh.write("cd '${startDir.replace("'", "'\\''")}'\n")
        }

        val autoRun = profile.autoRunCommands
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && !it.startsWith("#") }
            ?.toList().orEmpty()
        for (line in autoRun) sh.write("$line\n")

        synchronized(lock) { oneShotCommands.remove(profileId) }?.let { sh.write("$it\n") }
    }

    // ── Shell callbacks ──────────────────────────────────────────────────

    private fun onShellOutput(profileId: Int, gen: Int, bytes: ByteArray) {
        if (!isCurrent(profileId, gen)) return
        bufferOf(profileId).append(bytes)
        val tracker = synchronized(lock) { lineTrackers[profileId] } ?: return
        synchronized(tracker) { if (tracker.text.isNotEmpty()) tracker.echoed = true }
    }

    private fun onShellClosed(profileId: Int, gen: Int, failure: Throwable?) {
        if (!isCurrent(profileId, gen)) return
        if (failure != null) android.util.Log.w(TAG, "Shell for host $profileId closed with an error", failure)
        val transportAlive = synchronized(lock) { clients[profileId] }?.let { isLive(it) } == true
        if (failure == null && transportAlive) {
            // The remote shell exited on its own: a normal end of session.
            bumpGeneration(profileId)
            releaseResources(profileId)
            setState(profileId) {
                it.copy(
                    isConnected = false, isConnecting = false, isReconnecting = false,
                    reconnectAttempt = 0, error = null, ended = true, pendingPrompt = null
                )
            }
        } else {
            handleDrop(profileId, gen, "Connection lost")
        }
    }

    private fun handleDrop(profileId: Int, gen: Int, reason: String) {
        synchronized(lock) {
            if (generations[profileId] != gen) return
            bumpGeneration(profileId)
            dropped.add(profileId)
        }
        releaseResources(profileId)
        setState(profileId) {
            it.copy(
                isConnected = false, isConnecting = false, isReconnecting = true,
                reconnectAttempt = 1, error = reason, ended = false, pendingPrompt = null
            )
        }
        startReconnectLoop(profileId)
    }

    /**
     * Re-establishes a dropped session with growing pauses. Stops early
     * on failures that retrying cannot fix (wrong credentials, untrusted
     * host key) so a server is never hammered with bad logins.
     */
    private fun startReconnectLoop(profileId: Int) {
        val job = scope.launch {
            for ((index, pause) in RECONNECT_DELAYS_MS.withIndex()) {
                setState(profileId) { it.copy(isReconnecting = true, reconnectAttempt = index + 1) }
                delay(pause)
                startConnect(profileId, attempt = index + 1).join()
                if (stateFlow(profileId).value.isConnected) return@launch
                if (synchronized(lock) { profileId in fatalFailure }) break
            }
            setState(profileId) {
                it.copy(
                    isReconnecting = false, isConnecting = false, reconnectAttempt = 0,
                    error = it.error ?: "Connection lost"
                )
            }
        }
        synchronized(lock) { reconnectJobs.put(profileId, job) }?.cancel()
    }

    // ── Input ────────────────────────────────────────────────────────────

    fun write(profileId: Int, data: String) {
        if (data.isEmpty()) return
        val sh = synchronized(lock) { shells[profileId] } ?: return
        recordInput(profileId, data)
        sh.write(data)
    }

    /**
     * Rebuilds typed command lines for the history list.
     *
     * A line is only kept when the server echoed what was typed. Password
     * prompts do not echo, so secrets typed at `sudo` never reach the
     * history. Lines edited with cursor keys or completed with Tab are
     * skipped too, because the keystrokes no longer describe the command.
     */
    private fun recordInput(profileId: Int, data: String) {
        val tracker = synchronized(lock) { lineTrackers.getOrPut(profileId) { LineTracker() } }
        val bulk = data.length > 1
        val commands = ArrayList<String>(1)
        synchronized(tracker) {
            if (data[0] == '\u001b') {
                // Cursor keys, history recall, function keys.
                if (data.length > 1) tracker.dirty = true else tracker.reset()
                return@synchronized
            }
            for (ch in data) {
                when (ch) {
                    '\r', '\n' -> {
                        val line = tracker.text.toString().trim()
                        val keep = !tracker.dirty && (tracker.echoed || bulk)
                        tracker.reset()
                        if (keep && line.isNotEmpty() && line.length <= 500) commands.add(line)
                    }
                    '\u0003', '\u0004', '\u0015' -> tracker.reset()
                    '\u007f', '\b' -> if (tracker.text.isNotEmpty()) tracker.text.deleteCharAt(tracker.text.length - 1)
                    '\t' -> tracker.dirty = true
                    else -> if (ch.code >= 0x20) tracker.text.append(ch) else tracker.dirty = true
                }
            }
        }
        for (line in commands) {
            scope.launch { runCatching { commandHistoryRepository.record(profileId, line) } }
        }
    }

    fun resize(profileId: Int, cols: Int, rows: Int) {
        if (cols < 2 || rows < 2) return
        val sh = synchronized(lock) {
            sizes[profileId] = cols to rows
            shells[profileId]
        }
        sh?.resize(cols, rows)
    }

    fun disconnect(profileId: Int) {
        synchronized(lock) {
            reconnectJobs.remove(profileId)?.cancel()
            promptDecisions[profileId]?.offer(false)
            bumpGeneration(profileId)
            connectJobs.remove(profileId)?.cancel()
            dropped.remove(profileId)
            fatalFailure.remove(profileId)
            lineTrackers.remove(profileId)
            oneShotCommands.remove(profileId)
            buffers[profileId]?.clear()
        }
        releaseResources(profileId)
        setState(profileId) {
            SessionState(
                profileId = profileId, title = it.title, profileLabel = it.profileLabel,
                host = it.host, port = it.port, username = it.username
            )
        }
    }

    fun disconnectAll() {
        val ids = synchronized(lock) { (states.keys + clients.keys + shells.keys).toSet() }
        ids.forEach { disconnect(it) }
    }

    /** Detaches everything owned by the session and closes it off-thread. */
    private fun releaseResources(profileId: Int) {
        val shell: ShellSession?
        val client: SshClientWrapper?
        val jump: SshClientWrapper?
        val pending: List<SshClientWrapper>
        synchronized(lock) {
            shell = shells.remove(profileId)
            client = clients.remove(profileId)
            jump = jumpClients.remove(profileId)
            pending = inFlight.remove(profileId).orEmpty()
        }
        if (shell == null && client == null && jump == null && pending.isEmpty()) {
            tunnelManager.stopForProfile(profileId)
            return
        }
        scope.launch {
            runCatching { tunnelManager.stopForProfile(profileId) }
            runCatching { shell?.close() }
            runCatching { client?.disconnect() }
            pending.forEach { p -> if (p !== client && p !== jump) runCatching { p.disconnect() } }
            runCatching { jump?.disconnect() } // close the bastion after the session it carries
        }
    }

    // ── Health ───────────────────────────────────────────────────────────

    /**
     * Every 15 s, checks that each session shown as connected still has a
     * live transport. A session whose socket died silently is flipped to
     * the dropped state so the UI is honest and auto-reconnect can run.
     */
    private fun startHealthWatchdog() {
        scope.launch {
            while (true) {
                delay(15_000)
                val suspects = synchronized(lock) {
                    states.filterValues { it.value.isConnected }.keys.mapNotNull { id ->
                        val live = clients[id]?.let { isLive(it) } == true
                        if (live) null else id to (generations[id] ?: 0)
                    }
                }
                for ((id, gen) in suspects) handleDrop(id, gen, "Connection lost")
            }
        }
    }

    private fun registerConnectivityWatcher() {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                retryDroppedSessions()
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
    }

    /** The network came back: give sessions that had given up another go. */
    private fun retryDroppedSessions() {
        val candidates = synchronized(lock) {
            dropped.filter { id ->
                val s = states[id]?.value
                s != null && !s.isActive && s.error != null &&
                    id !in fatalFailure && reconnectJobs[id]?.isActive != true
            }
        }
        candidates.forEach { startReconnectLoop(it) }
    }

    // ── Foreground service plumbing ──────────────────────────────────────

    private fun ensureForegroundService() {
        if (SshForegroundService.isRunning) return
        val intent = Intent(appContext, SshForegroundService::class.java).apply {
            action = SshForegroundService.ACTION_START
        }
        // Not allowed while the app is in the background on Android 12+;
        // the session still works, it just is not protected from the OS.
        runCatching { ContextCompat.startForegroundService(appContext, intent) }
    }

    private companion object {
        const val TAG = "SshSessionManager"
        val RECONNECT_DELAYS_MS = longArrayOf(1_500, 3_000, 6_000, 12_000, 20_000, 30_000)

        /** Leaves any full-screen app, restores the cursor, prints a divider. */
        val RECONNECT_BANNER: ByteArray =
            ("\u001b[?47l\u001b[?1000l\u001b[?1002l\u001b[?1003l\u001b[?1006l\u001b[?2004l\u001b[?25h\u001b[0m" +
                "\r\n\u001b[2m── reconnected ──\u001b[0m\r\n").toByteArray(Charsets.UTF_8)
    }
}
