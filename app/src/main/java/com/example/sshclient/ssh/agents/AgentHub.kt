package com.example.sshclient.ssh.agents

import android.content.Context
import com.example.sshclient.ssh.SftpSession
import com.example.sshclient.ssh.SshSessionManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/* ── What the companion script on the host reports ─────────────────── */

@Serializable
data class AgentTodo(val text: String = "", val state: String = "pending")

@Serializable
data class AgentOption(val label: String = "", val description: String = "")

@Serializable
data class AgentQuestion(
    val header: String = "",
    val question: String = "",
    val multi: Boolean = false,
    val options: List<AgentOption> = emptyList()
)

/** Something an agent is blocked on until the owner decides. */
@Serializable
data class AgentRequest(
    val id: String = "",
    /** "permission" or "question" */
    val kind: String = "permission",
    val tool: String = "",
    /** One line: the command, file or URL the agent wants to use. */
    val summary: String = "",
    val detail: String = "",
    val questions: List<AgentQuestion> = emptyList(),
    /** True while the agent is actually waiting for an answer from here. */
    val answerable: Boolean = false,
    val created: Long = 0
)

@Serializable
data class AgentSession(
    val id: String = "",
    val title: String = "",
    val cwd: String = "",
    /** working | needs_permission | needs_answer | idle | ended */
    val status: String = "idle",
    val activity: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val todos: List<AgentTodo> = emptyList(),
    val updated: Long = 0,
    val started: Long = 0,
    /** tmux session the agent runs in, when it runs in one. */
    val tmux: String = "",
    val pending: AgentRequest? = null,
    /**
     * How a typed message can get to this agent: "tmux" (through its tmux
     * window), "here" (it runs in this app's own terminal for the host),
     * or "" (it runs in some other terminal, out of reach).
     */
    val reach: String = ""
) {
    val needsYou: Boolean get() = status == "needs_permission" || status == "needs_answer"
    val reachable: Boolean get() = reach == "tmux" || reach == "here"
}

/** One thing said in an agent's conversation. */
@Serializable
data class AgentLine(
    /** Stable key for the list. */
    val k: String = "",
    /** "you", "agent" or "tool" (one line saying what it ran or changed). */
    val role: String = "agent",
    val text: String = ""
)

@Serializable
data class AgentConversation(
    val id: String = "",
    /** False when the host has no record of this conversation. */
    val found: Boolean = false,
    val items: List<AgentLine> = emptyList()
)

@Serializable
data class AgentHubStatus(
    val version: Int = 0,
    val hooks: Boolean = false,
    val tmux: Boolean = false,
    val now: Long = 0,
    val sessions: List<AgentSession> = emptyList()
)

/** Result of asking a host about agent monitoring. */
sealed class AgentProbe {
    data class Ready(val status: AgentHubStatus) : AgentProbe()
    /** The companion is not on the host yet. [python] says whether it can run there. */
    data class NotInstalled(val python: Boolean) : AgentProbe()
    /** Installed, but older than the copy bundled with this app. */
    data class Outdated(val status: AgentHubStatus) : AgentProbe()
    data class Failed(val message: String) : AgentProbe()
}

/**
 * Talks to the "agenthub" companion on a host over the session's exec
 * channel. Every command sent is a fixed string; the only variable parts
 * are ids, which are checked against [SAFE_ID] before they get near a
 * shell.
 */
@Singleton
class AgentHubClient @Inject constructor(
    private val sessionManager: SshSessionManager,
    @ApplicationContext private val context: Context
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private fun py(args: String) = "python3 \"\$HOME/$REMOTE_DIR/$REMOTE_FILE\" $args"

    suspend fun probe(profileId: Int, watching: Boolean = true): AgentProbe = withContext(Dispatchers.IO) {
        val cmd = "if [ -f \"\$HOME/$REMOTE_DIR/$REMOTE_FILE\" ]; then " +
            py(if (watching) "status --watch" else "status") +
            "; else command -v python3 >/dev/null 2>&1 && echo $MISSING_PY || echo $MISSING_NOPY; fi"
        val r = runCatching { sessionManager.execOneShot(profileId, cmd, timeoutMs = 15_000) }
            .getOrElse { return@withContext AgentProbe.Failed(it.message ?: it.javaClass.simpleName) }
        val out = r.stdout.trim()
        when {
            out.contains(MISSING_NOPY) -> AgentProbe.NotInstalled(python = false)
            out.contains(MISSING_PY) -> AgentProbe.NotInstalled(python = true)
            out.startsWith("{") -> runCatching { json.decodeFromString<AgentHubStatus>(out) }
                .map { if (it.version < BUNDLED_VERSION) AgentProbe.Outdated(it) else AgentProbe.Ready(it) }
                .getOrElse { AgentProbe.Failed("Unreadable reply from the host") }
            else -> AgentProbe.Failed(
                (r.stderr.trim().lineSequence().lastOrNull { it.isNotBlank() } ?: out.take(200))
                    .ifBlank { "No reply from the host (exit ${r.exitCode})" }
            )
        }
    }

    /**
     * Copies the companion script to the host and registers it with Claude
     * Code's hooks. Returns a human-readable line describing what was done.
     */
    suspend fun install(profileId: Int): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val client = sessionManager.rawClient(profileId) ?: error("Connect to the host first")
            val mk = sessionManager.execOneShot(profileId, "mkdir -p \"\$HOME/$REMOTE_DIR\" && chmod 700 \"\$HOME/$REMOTE_DIR\"", 15_000)
            if (mk.exitCode != 0) error(mk.stderr.trim().ifBlank { "Could not create ~/$REMOTE_DIR" })

            val tmp = File(context.cacheDir, "agenthub-${System.currentTimeMillis()}.py")
            val sftp = SftpSession(client)
            try {
                context.assets.open(ASSET).use { input -> tmp.outputStream().use { input.copyTo(it) } }
                // SFTP paths are relative to the home directory.
                sftp.upload(tmp, "$REMOTE_DIR/$REMOTE_FILE")
            } finally {
                tmp.delete()
                sftp.close()
            }
            val r = sessionManager.execOneShot(profileId, py("install"), 20_000)
            if (r.exitCode != 0) error(r.stderr.trim().lineSequence().lastOrNull { it.isNotBlank() } ?: "Setup failed on the host")
            r.stdout.trim().lineSequence().lastOrNull { it.isNotBlank() } ?: "Installed"
        }
    }

    suspend fun uninstall(profileId: Int): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val r = sessionManager.execOneShot(profileId, py("uninstall"), 20_000)
            if (r.exitCode != 0) error(r.stderr.trim().ifBlank { "Could not remove it" })
            r.stdout.trim().lineSequence().lastOrNull { it.isNotBlank() } ?: "Removed"
        }
    }

    /** [decision] is "allow", "deny" or "pass" (let the agent ask on the host instead). */
    suspend fun answerPermission(profileId: Int, requestId: String, decision: String): Result<Unit> =
        run(profileId, "answer ${id(requestId)} ${word(decision)}")

    /** [choices] holds, per question, the chosen option labels. */
    suspend fun answerQuestion(profileId: Int, requestId: String, choices: List<List<String>>): Result<Unit> {
        // Sent as hex-encoded JSON so no quoting can go wrong in the shell.
        val payload = buildString {
            append('[')
            choices.forEachIndexed { i, labels ->
                if (i > 0) append(',')
                append('[')
                labels.forEachIndexed { j, l -> if (j > 0) append(','); append(org.json.JSONObject.quote(l)) }
                append(']')
            }
            append(']')
        }
        val hex = payload.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }
        return run(profileId, "answer ${id(requestId)} choose $hex")
    }

    suspend fun dismiss(profileId: Int, sessionId: String): Result<Unit> =
        run(profileId, "dismiss ${id(sessionId)}")

    /** The recent part of one agent's conversation. */
    suspend fun conversation(profileId: Int, sessionId: String): Result<AgentConversation> = withContext(Dispatchers.IO) {
        runCatching {
            val r = sessionManager.execOneShot(profileId, py("show ${id(sessionId)} 120"), 15_000)
            val out = r.stdout.trim()
            if (!out.startsWith("{")) error(r.stderr.trim().lineSequence().lastOrNull { it.isNotBlank() } ?: "No reply from the host")
            json.decodeFromString<AgentConversation>(out)
        }
    }

    /** Types [text] into the agent's tmux window and presses Enter. */
    suspend fun send(profileId: Int, sessionId: String, text: String): Result<Unit> {
        // Hex, so nothing in the message can be read by a shell on the way.
        val hex = text.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }
        return run(profileId, "send ${id(sessionId)} $hex")
    }

    /** Presses Esc in the agent's tmux window, which interrupts what it is doing. */
    suspend fun interrupt(profileId: Int, sessionId: String): Result<Unit> =
        run(profileId, "key ${id(sessionId)} esc")

    /** Tells the host nobody is watching from the phone any more, effective at once. */
    suspend fun unwatch(profileId: Int) { run(profileId, "unwatch") }

    private suspend fun run(profileId: Int, args: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val r = sessionManager.execOneShot(profileId, py(args), 15_000)
            if (r.exitCode != 0) error(r.stderr.trim().lineSequence().lastOrNull { it.isNotBlank() } ?: "The host refused the request")
        }
    }

    private fun id(s: String): String {
        require(SAFE_ID.matches(s)) { "Unexpected id from the host" }
        return s
    }

    private fun word(s: String): String {
        require(s == "allow" || s == "deny" || s == "pass") { "Unexpected decision" }
        return s
    }

    companion object {
        /** Must match VERSION in assets/agenthub.py. */
        const val BUNDLED_VERSION = 3
        const val ASSET = "agenthub.py"
        const val REMOTE_DIR = ".agenthub"
        const val REMOTE_FILE = "agenthub.py"
        private const val MISSING_PY = "__AGENTHUB_MISSING_PY__"
        private const val MISSING_NOPY = "__AGENTHUB_MISSING_NOPY__"
        val SAFE_ID = Regex("^[A-Za-z0-9._-]{1,128}$")

        /** A tmux session name is safe to put in a command only if it looks like this. */
        val SAFE_TMUX = Regex("^[A-Za-z0-9._-]{1,64}$")
    }
}
