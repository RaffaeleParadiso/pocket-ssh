package com.example.sshclient.ui.profiles

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sshclient.data.model.SshProfile
import com.example.sshclient.data.prefs.HostAction
import com.example.sshclient.ssh.SshSessionManager
import com.example.sshclient.ui.components.AppTopBar
import com.example.sshclient.ui.components.ConfirmDialog
import com.example.sshclient.ui.components.EmptyState
import com.example.sshclient.ui.components.HostBadge
import com.example.sshclient.ui.components.LinkStatus
import com.example.sshclient.ui.components.PanelCard
import com.example.sshclient.ui.components.QuickAction
import com.example.sshclient.ui.components.SectionLabel
import com.example.sshclient.ui.components.Tag
import com.example.sshclient.ui.components.copyToClipboard
import com.example.sshclient.ui.components.relativeTime
import com.example.sshclient.ui.theme.LedBlue
import com.example.sshclient.ui.theme.LedGreen
import com.example.sshclient.ui.theme.LedYellow
import kotlinx.coroutines.delay

private fun statusOf(s: SshSessionManager.SessionState?): LinkStatus = when {
    s == null -> LinkStatus.Idle
    s.isConnected -> LinkStatus.Connected
    s.isReconnecting -> LinkStatus.Reconnecting
    s.isConnecting -> LinkStatus.Connecting
    else -> LinkStatus.Idle
}

/** "12 min", "3 h 05 min", "2 d 4 h" */
private fun duration(fromMs: Long, nowMs: Long): String {
    val min = ((nowMs - fromMs) / 60_000).coerceAtLeast(0)
    return when {
        min < 1 -> "less than a minute"
        min < 60 -> "$min min"
        min < 24 * 60 -> "${min / 60} h ${"%02d".format(min % 60)} min"
        else -> "${min / (24 * 60)} d ${(min / 60) % 24} h"
    }
}

/** True when Android is allowed to stop this app in the background to save battery. */
private fun batteryRestricted(ctx: Context): Boolean {
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return !pm.isIgnoringBatteryOptimizations(ctx.packageName)
}

private fun plural(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"

@Composable
fun ProfileListScreen(
    viewModel: ProfileListViewModel = hiltViewModel(),
    onConnect: (Int) -> Unit,
    onAdd: () -> Unit,
    onEdit: (Int) -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenSftp: (Int) -> Unit = {},
    onOpenTunnels: (Int) -> Unit = {},
    onOpenDashboard: (Int) -> Unit = {},
    onOpenAgents: (Int) -> Unit = {},
    onOpenLogs: (Int) -> Unit = {}
) {
    val hosts by viewModel.hosts.collectAsStateWithLifecycle()
    val actionRun by viewModel.actionRun.collectAsStateWithLifecycle()
    val savedCommands by viewModel.savedCommands.collectAsStateWithLifecycle()
    // Host whose actions are being edited, an action waiting for "Run this?",
    // and whether the result sheet is up.
    var managingId by rememberSaveable { mutableStateOf<Int?>(null) }
    var confirmRun by remember { mutableStateOf<Pair<SshProfile, HostAction>?>(null) }
    var showRun by rememberSaveable { mutableStateOf(false) }
    // A run that was hidden while it worked comes back up when it finishes.
    LaunchedEffect(actionRun?.running) { if (actionRun?.running == false) showRun = true }
    val context = LocalContext.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<SshProfile?>(null) }

    // Keeps "connected for …" current without redrawing every second.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis(); delay(20_000) }
    }

    var restricted by remember { mutableStateOf(batteryRestricted(context)) }
    LifecycleResumeEffect(Unit) {
        restricted = batteryRestricted(context)
        viewModel.setVisible(true)
        onPauseOrDispose { viewModel.setVisible(false) }
    }

    val startAction: (SshProfile, HostAction) -> Unit = { profile, action ->
        when {
            actionRun?.running == true -> showRun = true          // one at a time: show the one in flight
            action.confirm -> confirmRun = profile to action
            else -> { viewModel.runAction(profile, action); showRun = true }
        }
    }

    val all = hosts
    val shown = remember(all, query) {
        val q = query.trim()
        if (all == null || q.isEmpty()) all
        else all.filter {
            it.profile.label.contains(q, true) || it.profile.host.contains(q, true) ||
                it.profile.username.contains(q, true)
        }
    }
    val liveCount = all?.count { it.isLive } ?: 0

    Scaffold(
        topBar = {
            Column {
                AppTopBar(
                    title = "Hosts",
                    subtitle = when {
                        all.isNullOrEmpty() -> null
                        liveCount > 0 -> "${plural(all.size, "host", "hosts")}, $liveCount connected"
                        else -> plural(all.size, "host", "hosts")
                    },
                    actions = {
                        if (!all.isNullOrEmpty()) {
                            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                                Icon(
                                    if (searching) Icons.Default.Close else Icons.Default.Search,
                                    if (searching) "Close search" else "Search hosts"
                                )
                            }
                        }
                        IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Settings") }
                    }
                )
                if (searching) {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Name, address or user") },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus)
                    )
                }
            }
        },
        floatingActionButton = {
            if (!all.isNullOrEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = onAdd,
                    icon = { Icon(Icons.Default.Add, null) },
                    text = { Text("New host") }
                )
            }
        }
    ) { padding ->
        when {
            all == null -> Box(Modifier.padding(padding).fillMaxSize())
            all.isEmpty() -> EmptyState(
                icon = Icons.Outlined.Dns,
                title = "Add your first host",
                message = "Save a server's address and login once, then connect with one tap.",
                actionLabel = "New host",
                onAction = onAdd,
                modifier = Modifier.padding(padding)
            )
            else -> LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val list = shown.orEmpty()
                val live = list.filter { it.isLive }
                val idle = list.filterNot { it.isLive }

                if (list.isEmpty()) {
                    item(key = "none") {
                        EmptyState(
                            icon = Icons.Outlined.SearchOff,
                            title = "No host matches \"${query.trim()}\"",
                            message = "Search looks at the name, address and user.",
                            modifier = Modifier.height(320.dp)
                        )
                    }
                }

                if (live.isNotEmpty()) {
                    item(key = "live-label") {
                        SectionLabel("Connected") {
                            if (live.size > 1) {
                                TextButton(onClick = { viewModel.disconnectAll() }) {
                                    Text("Disconnect all", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                    if (restricted) {
                        item(key = "background") {
                            BatteryNote(
                                onAllow = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                                Uri.parse("package:${context.packageName}")
                                            )
                                        )
                                    }.onFailure {
                                        runCatching {
                                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                        }
                                    }
                                }
                            )
                        }
                    }
                    items(live, key = { it.profile.id }) { row ->
                        HostCard(row, now, viewModel, onConnect, onEdit, onOpenSftp, onOpenTunnels, onOpenDashboard, onOpenAgents,
                            onOpenLogs = onOpenLogs,
                            onManageActions = { managingId = row.profile.id },
                            onRunAction = { startAction(row.profile, it) },
                            runningActionId = actionRun?.takeIf { it.running && it.profileId == row.profile.id }?.action?.id,
                            onDelete = { pendingDelete = row.profile }, modifier = Modifier.animateItem())
                    }
                }

                if (idle.isNotEmpty()) {
                    // With nothing connected the list needs no heading at all.
                    if (live.isNotEmpty()) item(key = "idle-label") { SectionLabel("Not connected") }
                    items(idle, key = { it.profile.id }) { row ->
                        HostCard(row, now, viewModel, onConnect, onEdit, onOpenSftp, onOpenTunnels, onOpenDashboard, onOpenAgents,
                            onOpenLogs = onOpenLogs,
                            onManageActions = { managingId = row.profile.id },
                            onRunAction = { startAction(row.profile, it) },
                            runningActionId = actionRun?.takeIf { it.running && it.profileId == row.profile.id }?.action?.id,
                            onDelete = { pendingDelete = row.profile }, modifier = Modifier.animateItem())
                    }
                }
            }
        }
    }

    managingId?.let { id ->
        val row = all?.firstOrNull { it.profile.id == id }
        if (row == null) managingId = null
        else ManageActionsSheet(
            hostName = row.profile.label,
            actions = row.actions,
            saved = savedCommands,
            onSave = { viewModel.saveActions(id, it) },
            onDismiss = { managingId = null }
        )
    }

    confirmRun?.let { (profile, action) ->
        ConfirmDialog(
            title = "Run \"${action.label}\"?",
            message = "On ${profile.label}:\n${action.command}",
            confirmLabel = "Run",
            destructive = false,
            onConfirm = { confirmRun = null; viewModel.runAction(profile, action); showRun = true },
            onDismiss = { confirmRun = null }
        )
    }

    actionRun?.let { run ->
        if (showRun) ActionRunSheet(run, onDismiss = { showRun = false; viewModel.dismissActionRun() })
    }

    pendingDelete?.let { p ->
        ConfirmDialog(
            title = "Delete ${p.label}?",
            message = "Its saved login, tunnels and command history are removed from this device. " +
                "Nothing changes on the server.",
            confirmLabel = "Delete host",
            onConfirm = { viewModel.deleteProfile(p.id); pendingDelete = null },
            onDismiss = { pendingDelete = null }
        )
    }
}

/** Shown only when Android's battery saving could stop a background session. */
@Composable
private fun BatteryNote(onAllow: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.BatteryAlert, null, tint = LedYellow, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(16.dp))
            Text(
                "Battery saving may stop sessions that run in the background.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onAllow) { Text("Allow") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HostCard(
    row: HostRow,
    now: Long,
    viewModel: ProfileListViewModel,
    onConnect: (Int) -> Unit,
    onEdit: (Int) -> Unit,
    onOpenSftp: (Int) -> Unit,
    onOpenTunnels: (Int) -> Unit,
    onOpenDashboard: (Int) -> Unit,
    onOpenAgents: (Int) -> Unit,
    onOpenLogs: (Int) -> Unit,
    onManageActions: () -> Unit,
    onRunAction: (HostAction) -> Unit,
    runningActionId: String?,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val profile = row.profile
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val status = statusOf(row.session)

    PanelCard(modifier = modifier.fillMaxWidth(), onClick = { onConnect(profile.id) }) {
        Column(Modifier.padding(top = 12.dp, bottom = 16.dp)) {
            // ── Who it is and what state it is in ───────────────────────
            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                HostBadge(status)
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        profile.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${profile.username}@${profile.host}" + if (profile.port != 22) ":${profile.port}" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        when (status) {
                            LinkStatus.Connected -> {
                                val since = row.session?.connectedAt
                                when {
                                    since == null -> "Connected"
                                    now - since < 60_000 -> "Connected just now"
                                    else -> "Connected for ${duration(since, now)}"
                                }
                            }
                            LinkStatus.Connecting -> "Connecting…"
                            LinkStatus.Reconnecting -> "Connection lost, reconnecting…"
                            else -> profile.lastConnected?.let { "Last used ${relativeTime(it, now)}" } ?: "Never connected"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = when (status) {
                            LinkStatus.Connected -> LedGreen
                            LinkStatus.Connecting, LinkStatus.Reconnecting -> LedBlue
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Default.MoreVert, "More for ${profile.label}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        MenuRow("Edit", Icons.Default.Edit) { menu = false; onEdit(profile.id) }
                        MenuRow("Actions", Icons.Outlined.Bolt) { menu = false; onManageActions() }
                        MenuRow("Duplicate", Icons.Outlined.FileCopy) { menu = false; viewModel.duplicateProfile(profile) }
                        MenuRow("Copy ssh command", Icons.Default.ContentCopy) {
                            menu = false
                            val cmd = if (profile.port == 22) "ssh ${profile.username}@${profile.host}"
                            else "ssh -p ${profile.port} ${profile.username}@${profile.host}"
                            copyToClipboard(context, "ssh command", cmd, "Command copied")
                        }
                        HorizontalDivider()
                        if (row.isLive) {
                            MenuRow("Disconnect", Icons.Default.PowerSettingsNew, MaterialTheme.colorScheme.error) {
                                menu = false; viewModel.disconnect(profile.id)
                            }
                        }
                        MenuRow("Delete", Icons.Default.Delete, MaterialTheme.colorScheme.error) { menu = false; onDelete() }
                    }
                }
            }

            // ── A few facts, only the ones that apply ───────────────────
            val facts = buildList {
                add(
                    when {
                        profile.authType != "key" -> "Password"
                        row.keyName != null -> "Key: ${row.keyName}"
                        else -> "Key file"
                    }
                )
                row.jumpName?.let { add("Via $it") }
                if (row.tunnels > 0) {
                    add(
                        if (row.tunnelsRunning > 0) "${row.tunnelsRunning} of ${plural(row.tunnels, "tunnel", "tunnels")} on"
                        else plural(row.tunnels, "tunnel", "tunnels")
                    )
                }
                if (!profile.autoRunCommands.isNullOrBlank()) add("Runs commands on connect")
            }
            FlowRow(
                modifier = Modifier.padding(start = 72.dp, top = 10.dp, end = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                facts.forEach { Tag(it) }
            }

            // ── How it is doing, while connected ────────────────────────
            row.health?.let { h ->
                HealthStrip(h, onClick = { onOpenDashboard(profile.id) },
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
            }

            // ── The owner's own one-tap commands ────────────────────────
            if (row.actions.isNotEmpty()) {
                ActionChips(row.actions, runningActionId, onRunAction,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
            }

            // ── What you can do with it ─────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                val cell = Modifier.weight(1f)
                QuickAction("Terminal", Icons.Outlined.Terminal, { onConnect(profile.id) }, cell, primary = true)
                QuickAction("Files", Icons.Outlined.Folder, { onOpenSftp(profile.id) }, cell)
                QuickAction("Tunnels", Icons.Outlined.SwapHoriz, { onOpenTunnels(profile.id) }, cell)
                QuickAction("Health", Icons.Outlined.MonitorHeart, { onOpenDashboard(profile.id) }, cell)
                QuickAction("Logs", Icons.AutoMirrored.Outlined.Article, { onOpenLogs(profile.id) }, cell)
                QuickAction("Agents", Icons.Outlined.SmartToy, { onOpenAgents(profile.id) }, cell)
            }
        }
    }
}

@Composable
private fun MenuRow(label: String, icon: ImageVector, tint: Color? = null, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, color = tint ?: MaterialTheme.colorScheme.onSurface) },
        leadingIcon = { Icon(icon, null, tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant) },
        onClick = onClick
    )
}
