package com.example.sshclient.ui.agents

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Timelapse
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sshclient.ssh.agents.AgentProbe
import com.example.sshclient.ssh.agents.AgentQuestion
import com.example.sshclient.ssh.agents.AgentRequest
import com.example.sshclient.ssh.agents.AgentSession
import com.example.sshclient.ui.components.AppTopBar
import com.example.sshclient.ui.components.ConfirmDialog
import com.example.sshclient.ui.components.EmptyState
import com.example.sshclient.ui.components.HostKeyDialog
import com.example.sshclient.ui.components.LinkStatus
import com.example.sshclient.ui.components.PanelCard
import com.example.sshclient.ui.components.SectionLabel
import com.example.sshclient.ui.components.StatusLed
import com.example.sshclient.ui.components.Tag
import com.example.sshclient.ui.components.relativeTime
import com.example.sshclient.ui.theme.Amber
import com.example.sshclient.ui.theme.Ink3
import com.example.sshclient.ui.theme.LedBlue
import com.example.sshclient.ui.theme.LedGreen
import com.example.sshclient.ui.theme.Line
import com.example.sshclient.ui.theme.MonoBody
import com.example.sshclient.ui.theme.MonoSmall
import com.example.sshclient.ui.theme.TextLow

@Composable
fun AgentsScreen(
    onBack: () -> Unit,
    onOpenTerminal: () -> Unit,
    viewModel: AgentsViewModel = hiltViewModel()
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    var menu by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    // Poll only while this screen is actually in front.
    LifecycleResumeEffect(Unit) {
        viewModel.start()
        onPauseOrDispose { viewModel.stop() }
    }

    LaunchedEffect(ui.message) {
        ui.message?.let {
            viewModel.clearMessage()
            snack.showSnackbar(it)
        }
    }

    val probe = ui.probe
    val sessions = when (probe) {
        is AgentProbe.Ready -> probe.status.sessions
        is AgentProbe.Outdated -> probe.status.sessions
        else -> emptyList()
    }
    val installed = probe is AgentProbe.Ready || probe is AgentProbe.Outdated
    val live = sessions.count { it.status != "ended" }
    val waiting = sessions.count { it.needsYou }
    val opened = ui.openId?.let { id -> sessions.firstOrNull { it.id == id } }

    // Back from an opened agent returns to the list.
    BackHandler(enabled = ui.openId != null) { viewModel.close() }

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            AppTopBar(
                title = opened?.title?.ifBlank { "Agent" } ?: "Agents",
                subtitle = if (opened != null) statusLine(opened) else buildString {
                    append(ui.hostName.ifBlank { "host" })
                    if (installed) {
                        append(if (live == 0) ", none running" else ", $live running")
                        if (waiting > 0) append(if (waiting == 1) ", 1 needs you" else ", $waiting need you")
                    }
                },
                onBack = { if (ui.openId != null) viewModel.close() else onBack() },
                actions = {
                    IconButton(onClick = onOpenTerminal) { Icon(Icons.Default.Terminal, "Open terminal") }
                    if (installed && opened == null) {
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Remove monitoring from this host") },
                                    onClick = { menu = false; confirmRemove = true }
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            when {
                !ui.connected && ui.connectionError != null -> EmptyState(
                    icon = Icons.Outlined.CloudOff,
                    title = "Not connected to this host",
                    message = ui.connectionError.orEmpty(),
                    actionLabel = "Try again",
                    onAction = { viewModel.retryConnection() }
                )
                !ui.connected || probe == null -> Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(14.dp))
                    Text(
                        if (ui.connected) "Asking the host…" else "Connecting…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                probe is AgentProbe.NotInstalled -> SetupPanel(
                    python = probe.python, working = ui.working, onInstall = { viewModel.install() }
                )
                probe is AgentProbe.Failed -> EmptyState(
                    icon = Icons.Outlined.CloudOff,
                    title = "The host did not answer",
                    message = probe.message
                )
                opened != null -> AgentDetail(
                    session = opened,
                    conversation = ui.conversation,
                    outdated = probe is AgentProbe.Outdated,
                    updating = ui.working,
                    onUpdate = { viewModel.install() },
                    sendingMessage = ui.sendingMessage,
                    onSend = { viewModel.sendMessage(it) },
                    onInterrupt = { viewModel.interrupt() },
                    onOpenTerminal = onOpenTerminal,
                    pending = {
                        opened.pending?.let { req ->
                            if (req.kind == "question") {
                                QuestionPanel(req, req.id in ui.sending, { r, c -> viewModel.choose(r, c) },
                                    { viewModel.letAgentAskThere(it) }, onOpenTerminal)
                            } else {
                                PermissionPanel(req, req.id in ui.sending, { r, d -> viewModel.decide(r, d) },
                                    { viewModel.letAgentAskThere(it) }, onOpenTerminal)
                            }
                        }
                    }
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (probe is AgentProbe.Outdated) {
                        item(key = "update") {
                            NoteCard(
                                text = "The helper on the host is older than this app expects.",
                                action = if (ui.working) "Updating…" else "Update",
                                enabled = !ui.working,
                                onAction = { viewModel.install() }
                            )
                        }
                    }
                    if (sessions.isEmpty()) {
                        item(key = "empty") {
                            EmptyState(
                                icon = Icons.Outlined.SmartToy,
                                title = "No agents running",
                                message = "Start Claude Code on this host and it shows up here. " +
                                    "Sessions that were already open before setup need a restart to be seen.\n\n" +
                                    "Run it inside tmux (tmux new -s work) to keep it going after you disconnect.",
                                actionLabel = "Open terminal",
                                onAction = onOpenTerminal,
                                modifier = Modifier.height(420.dp)
                            )
                        }
                    } else {
                        items(sessions, key = { it.id }) { s ->
                            AgentCard(
                                session = s,
                                now = (probe as? AgentProbe.Ready)?.status?.now ?: (probe as AgentProbe.Outdated).status.now,
                                sending = s.pending?.id in ui.sending,
                                onDecide = { req, d -> viewModel.decide(req, d) },
                                onChoose = { req, c -> viewModel.choose(req, c) },
                                onAskThere = { viewModel.letAgentAskThere(it) },
                                onDismiss = { viewModel.dismiss(s) },
                                onOpenDetail = { viewModel.open(s.id) },
                                onOpen = onOpenTerminal,
                                onAttach = { if (viewModel.typeAttachCommand(s.tmux)) onOpenTerminal() },
                                modifier = Modifier.animateItem()
                            )
                        }
                        item(key = "foot") {
                            Text(
                                "While this screen is open, an agent that needs a decision waits for it here. " +
                                    "Leave the screen and it asks in its own window instead.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    ui.hostKeyPrompt?.let { prompt ->
        HostKeyDialog(
            prompt = prompt,
            onTrust = { viewModel.resolveHostKey(true) },
            onReject = { viewModel.resolveHostKey(false) },
            onForget = { viewModel.forgetHostKeyAndRetry() }
        )
    }

    if (confirmRemove) {
        ConfirmDialog(
            title = "Remove agent monitoring?",
            message = "Takes the helper back out of Claude Code's settings on this host. " +
                "Your other hooks and settings are left as they are.",
            confirmLabel = "Remove",
            onConfirm = { confirmRemove = false; viewModel.uninstall() },
            onDismiss = { confirmRemove = false }
        )
    }
}

/* ── First-time setup ──────────────────────────────────────────────── */

@Composable
private fun SetupPanel(python: Boolean, working: Boolean, onInstall: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(24.dp)) {
                Icon(Icons.Outlined.SmartToy, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
                Spacer(Modifier.height(16.dp))
                Text("Watch your agents from here", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    "See each Claude Code session on this host, what it is doing and how far along it is. " +
                        "Allow or deny what it asks permission for, and answer its questions, without opening the terminal.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(24.dp))
                Text("What setup changes on the host", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                Bullet("Copies one small script to ~/.agenthub/")
                Bullet("Adds it to Claude Code's hooks in ~/.claude/settings.json, keeping a backup of that file next to it")
                Bullet("Nothing else. It can be removed again from this screen")
                Spacer(Modifier.height(24.dp))
                if (python) {
                    Button(onClick = onInstall, enabled = !working, modifier = Modifier.fillMaxWidth()) {
                        if (working) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(10.dp))
                            Text("Setting up…")
                        } else Text("Set up on this host")
                    }
                } else {
                    Text(
                        "This host has no python3, which the script needs. Install it (for example " +
                            "apt install python3) and come back.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun Bullet(text: String) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp).size(16.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun NoteCard(text: String, action: String, enabled: Boolean, onAction: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onAction, enabled = enabled) { Text(action) }
        }
    }
}

/* ── One agent ─────────────────────────────────────────────────────── */

/** What an agent is doing, in a few words. */
internal fun statusLine(s: AgentSession): String = when (s.status) {
    "needs_permission" -> "Waiting for your permission"
    "needs_answer" -> "Waiting for your answer"
    "working" -> s.activity.ifBlank { "Working" }
    "idle" -> "Finished, waiting for you"
    else -> "Session closed"
}

/** What the agent is doing, as an icon: busy, finished its turn, waiting for the owner, or closed. */
@Composable
private fun StateIcon(status: String) {
    Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape), contentAlignment = Alignment.Center) {
        when (status) {
            "working" -> CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            "needs_permission" -> Icon(Icons.Outlined.Lock, null, tint = Amber, modifier = Modifier.size(22.dp))
            "needs_answer" -> Icon(Icons.AutoMirrored.Outlined.HelpOutline, null, tint = Amber, modifier = Modifier.size(22.dp))
            "idle" -> Icon(Icons.Outlined.CheckCircle, null, tint = LedGreen, modifier = Modifier.size(22.dp))
            else -> Icon(Icons.Outlined.SmartToy, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        }
    }
}

/** "Wants to run a command" reads better than the tool's internal name. */
private fun wantsTo(tool: String): String = when (tool) {
    "Bash" -> "Wants to run a command"
    "Edit", "MultiEdit", "Write", "NotebookEdit" -> "Wants to change a file"
    "Read" -> "Wants to read a file"
    "WebFetch", "WebSearch" -> "Wants to use the web"
    "" -> "Asks for permission"
    else -> "Wants to use $tool"
}

@Composable
private fun AgentCard(
    session: AgentSession,
    now: Long,
    sending: Boolean,
    onDecide: (AgentRequest, String) -> Unit,
    onChoose: (AgentRequest, List<List<String>>) -> Unit,
    onAskThere: (AgentRequest) -> Unit,
    onDismiss: () -> Unit,
    onOpenDetail: () -> Unit,
    onOpen: () -> Unit,
    onAttach: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable(session.id) { mutableStateOf(false) }
    val ended = session.status == "ended"
    val accent = when (session.status) {
        "needs_permission", "needs_answer" -> Amber
        "idle" -> LedGreen
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    PanelCard(
        modifier = modifier.fillMaxWidth(),
        onClick = onOpenDetail,
        borderColor = if (session.needsYou) Amber.copy(alpha = 0.6f) else Line
    ) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateIcon(session.status)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        session.title.ifBlank { "Agent" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        when (session.status) {
                            "needs_permission" -> "Waiting for your permission"
                            "needs_answer" -> "Waiting for your answer"
                            "working" -> session.activity.ifBlank { "Working" }
                            "idle" -> session.activity.ifBlank { "Finished, waiting for you" }
                            else -> "Session closed"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = accent,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, "Remove ${session.title} from the list", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Progress through its own task list.
            if (session.total > 0) {
                Row(
                    Modifier.padding(start = 56.dp, top = 12.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LinearProgressIndicator(
                        progress = { session.done.toFloat() / session.total.coerceAtLeast(1) },
                        modifier = Modifier.weight(1f),
                        color = if (ended) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "${session.done} of ${session.total} tasks",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                Modifier.padding(start = 56.dp, top = 12.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (session.cwd.isNotBlank()) Tag(session.cwd.trimEnd('/').substringAfterLast('/').ifBlank { "/" })
                if (session.tmux.isNotBlank()) Tag("tmux ${session.tmux}")
                if (session.updated > 0 && now > 0) {
                    Text(
                        relativeTime(session.updated * 1000, now * 1000),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            session.pending?.let { req ->
                Spacer(Modifier.height(12.dp))
                Box(Modifier.padding(end = 8.dp)) {
                    if (req.kind == "question") QuestionPanel(req, sending, onChoose, onAskThere, onOpen)
                    else PermissionPanel(req, sending, onDecide, onAskThere, onOpen)
                }
            }

            run {
                Row(
                    Modifier.fillMaxWidth().padding(start = 44.dp, top = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (session.todos.isNotEmpty()) {
                        TextButton(onClick = { expanded = !expanded }) {
                            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (expanded) "Hide tasks" else "Show tasks")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (session.tmux.isNotBlank() && !ended) {
                        TextButton(onClick = onAttach) { Text("Attach in terminal") }
                    }
                    TextButton(onClick = onOpenDetail) { Text("Open") }
                }
            }

            AnimatedVisibility(visible = expanded && session.todos.isNotEmpty()) {
                Column(Modifier.padding(start = 56.dp, end = 12.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    session.todos.forEach { t ->
                        Row(verticalAlignment = Alignment.Top) {
                            val (icon, tint) = when (t.state) {
                                "completed" -> Icons.Outlined.CheckCircle to LedGreen
                                "in_progress" -> Icons.Outlined.Timelapse to LedBlue
                                else -> Icons.Outlined.Circle to MaterialTheme.colorScheme.outline
                            }
                            Icon(icon, null, tint = tint, modifier = Modifier.padding(top = 2.dp).size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                t.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (t.state == "completed") MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PermissionPanel(
    req: AgentRequest,
    sending: Boolean,
    onDecide: (AgentRequest, String) -> Unit,
    onAskThere: (AgentRequest) -> Unit,
    onOpen: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(wantsTo(req.tool), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            Surface(shape = MaterialTheme.shapes.extraSmall, color = Color.Black, modifier = Modifier.fillMaxWidth()) {
                SelectionContainer {
                    Text(
                        req.detail.ifBlank { req.summary },
                        style = MonoBody, color = Color(0xFFD6DBE4),
                        modifier = Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState()).padding(12.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            if (req.answerable) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { onDecide(req, "allow") }, enabled = !sending) { Text("Allow") }
                    OutlinedButton(onClick = { onDecide(req, "deny") }, enabled = !sending) { Text("Deny") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { onAskThere(req) }, enabled = !sending) { Text("Ask there") }
                }
            } else {
                Text(
                    "It is asking in its own window. Open the session to answer.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = onOpen, contentPadding = PaddingValues(0.dp)) { Text("Open terminal") }
            }
        }
    }
}

@Composable
internal fun QuestionPanel(
    req: AgentRequest,
    sending: Boolean,
    onChoose: (AgentRequest, List<List<String>>) -> Unit,
    onAskThere: (AgentRequest) -> Unit,
    onOpen: () -> Unit
) {
    // question index -> chosen labels
    val picked = remember(req.id) { mutableStateMapOf<Int, List<String>>() }
    val complete = req.questions.isNotEmpty() && req.questions.indices.all { !picked[it].isNullOrEmpty() }

    Surface(
        shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            req.questions.forEachIndexed { i, q ->
                QuestionBlock(
                    q = q,
                    chosen = picked[i].orEmpty(),
                    enabled = req.answerable && !sending,
                    onToggle = { label ->
                        val cur = picked[i].orEmpty()
                        picked[i] = if (q.multi) {
                            if (label in cur) cur - label else cur + label
                        } else listOf(label)
                    }
                )
                if (i < req.questions.lastIndex) HorizontalDivider(color = Line)
            }
            if (req.questions.isEmpty()) Text(req.summary, style = MaterialTheme.typography.bodyMedium)

            if (req.answerable) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { onChoose(req, req.questions.indices.map { picked[it].orEmpty() }) },
                        enabled = complete && !sending
                    ) { Text("Send") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { onAskThere(req) }, enabled = !sending) { Text("Answer there") }
                }
            } else {
                Text(
                    "It is asking in its own window. Open the session to answer.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = onOpen, contentPadding = PaddingValues(0.dp)) { Text("Open terminal") }
            }
        }
    }
}

@Composable
private fun QuestionBlock(q: AgentQuestion, chosen: List<String>, enabled: Boolean, onToggle: (String) -> Unit) {
    Column {
        if (q.header.isNotBlank()) {
            Text(q.header, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
        }
        Text(q.question, style = MaterialTheme.typography.bodyLarge)
        if (q.multi) {
            Text("Pick any that apply", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        q.options.forEach { o ->
            val on = o.label in chosen
            Surface(
                shape = MaterialTheme.shapes.small,
                color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    .clickable(enabled = enabled) { onToggle(o.label) }
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        when {
                            q.multi && on -> Icons.Default.CheckBox
                            q.multi -> Icons.Default.CheckBoxOutlineBlank
                            on -> Icons.Default.RadioButtonChecked
                            else -> Icons.Default.RadioButtonUnchecked
                        },
                        null,
                        tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(o.label, style = MaterialTheme.typography.bodyMedium)
                        if (o.description.isNotBlank()) {
                            Text(o.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
