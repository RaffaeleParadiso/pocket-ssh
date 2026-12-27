package com.example.sshclient.ui.tunnels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sshclient.data.model.PortForward
import com.example.sshclient.ui.components.AppTopBar
import com.example.sshclient.ui.components.ConfirmDialog
import com.example.sshclient.ui.components.EmptyState
import com.example.sshclient.ui.components.PanelCard
import com.example.sshclient.ui.theme.LedGreen

private fun kindLabel(kind: String) = when (kind.uppercase()) {
    "LOCAL" -> "Local"
    "REMOTE" -> "Remote"
    "DYNAMIC" -> "SOCKS proxy"
    else -> kind
}

private fun routeText(r: PortForward) = when (r.kind.uppercase()) {
    "LOCAL" -> "phone:${r.listenPort} → ${r.targetHost}:${r.targetPort}"
    "REMOTE" -> "server:${r.listenPort} → ${r.targetHost}:${r.targetPort}"
    "DYNAMIC" -> "phone:${r.listenPort} → anywhere via server"
    else -> ""
}

@Composable
fun TunnelsScreen(
    onBack: () -> Unit,
    onOpenInBrowser: (host: String, port: Int) -> Unit = { _, _ -> },
    viewModel: TunnelsViewModel = hiltViewModel()
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val snackHost = remember { SnackbarHostState() }
    LaunchedEffect(ui.message) {
        ui.message?.let {
            viewModel.clearMessage()
            snackHost.showSnackbar(it)
        }
    }

    var editing by remember { mutableStateOf<PortForward?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<PortForward?>(null) }

    Scaffold(
        topBar = {
            AppTopBar(
                title = "Tunnels",
                subtitle = if (ui.connected) "Session connected" else "Session not connected",
                onBack = onBack
            )
        },
        snackbarHost = { SnackbarHost(snackHost) },
        floatingActionButton = {
            if (ui.rules.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { adding = true },
                    icon = { Icon(Icons.Default.Add, null) },
                    text = { Text("New tunnel") }
                )
            }
        }
    ) { padding ->
        if (ui.rules.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.SwapHoriz,
                title = "No tunnels for this host",
                message = "A tunnel lets this phone reach a port on the server's side, " +
                    "for example a web app that only listens on localhost.",
                actionLabel = "New tunnel",
                onAction = { adding = true },
                modifier = Modifier.padding(padding)
            )
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(ui.rules, key = { it.id }) { rule ->
                    TunnelCard(
                        rule = rule,
                        running = ui.running.contains(rule.id),
                        canStart = ui.connected,
                        onToggle = { viewModel.toggle(rule) },
                        onEdit = { editing = rule },
                        onDelete = { deleting = rule },
                        onOpenInBrowser = { viewModel.openInBrowser(rule) { host, port -> onOpenInBrowser(host, port) } }
                    )
                }
            }
        }
    }

    if (adding || editing != null) {
        TunnelEditorDialog(
            initial = editing,
            profileId = ui.profileId,
            onDismiss = { editing = null; adding = false },
            onSave = { r -> viewModel.save(r); editing = null; adding = false }
        )
    }

    deleting?.let { r ->
        ConfirmDialog(
            title = "Delete this tunnel?",
            message = routeText(r),
            confirmLabel = "Delete tunnel",
            onConfirm = { viewModel.delete(r.id); deleting = null },
            onDismiss = { deleting = null }
        )
    }
}

@Composable
private fun TunnelCard(
    rule: PortForward,
    running: Boolean,
    canStart: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onOpenInBrowser: () -> Unit
) {
    val isLocal = rule.kind.equals("LOCAL", ignoreCase = true)
    var menu by remember { mutableStateOf(false) }
    PanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        rule.label.ifBlank { "${kindLabel(rule.kind)} port ${rule.listenPort}" },
                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        routeText(rule),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        when {
                            running -> "${kindLabel(rule.kind)}, running"
                            canStart -> "${kindLabel(rule.kind)}, off"
                            else -> "${kindLabel(rule.kind)}, needs a connected session"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (running) LedGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = running, onCheckedChange = { onToggle() }, enabled = canStart || running)
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Default.MoreVert, "More", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Edit") },
                            leadingIcon = { Icon(Icons.Default.Edit, null) },
                            onClick = { menu = false; onEdit() }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; onDelete() }
                        )
                    }
                }
            }
            if (isLocal) {
                FilledTonalButton(
                    onClick = onOpenInBrowser,
                    enabled = canStart || running,
                    modifier = Modifier.padding(top = 12.dp)
                ) {
                    Icon(Icons.Default.Public, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open in browser")
                }
            }
        }
    }
}

@Composable
private fun TunnelEditorDialog(
    initial: PortForward?,
    profileId: Int,
    onDismiss: () -> Unit,
    onSave: (PortForward) -> Unit
) {
    var kind by remember { mutableStateOf(initial?.kind?.uppercase() ?: "LOCAL") }
    var label by remember { mutableStateOf(initial?.label ?: "") }
    var listenHost by remember { mutableStateOf(initial?.listenHost ?: "127.0.0.1") }
    var listenPort by remember { mutableStateOf(initial?.listenPort?.toString() ?: "") }
    var targetHost by remember { mutableStateOf(initial?.targetHost ?: "127.0.0.1") }
    var targetPort by remember { mutableStateOf(initial?.targetPort?.takeIf { it > 0 }?.toString() ?: "") }

    fun port(s: String) = s.toIntOrNull()?.takeIf { it in 1..65535 }
    val listenOk = port(listenPort) != null
    val targetOk = kind == "DYNAMIC" || (port(targetPort) != null && targetHost.isNotBlank())
    val remote = kind == "REMOTE"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New tunnel" else "Edit tunnel") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("LOCAL" to "Local", "REMOTE" to "Remote", "DYNAMIC" to "SOCKS").forEachIndexed { i, (k, text) ->
                        SegmentedButton(
                            selected = kind == k,
                            onClick = { kind = k },
                            shape = SegmentedButtonDefaults.itemShape(i, 3),
                            icon = {}
                        ) { Text(text) }
                    }
                }
                Text(
                    when (kind) {
                        "LOCAL" -> "Opens a port on this phone and sends it to an address the server can reach. " +
                            "Same as ssh -L."
                        "REMOTE" -> "Opens a port on the server and sends it back to an address this phone can reach. " +
                            "Same as ssh -R."
                        else -> "Opens a SOCKS5 proxy on this phone. Apps that use it go out through the server. " +
                            "Same as ssh -D."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = label, onValueChange = { label = it },
                    label = { Text("Name (optional)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = listenHost, onValueChange = { listenHost = it },
                        label = { Text(if (remote) "Listen on server" else "Listen on phone") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                        modifier = Modifier.weight(1f), singleLine = true
                    )
                    OutlinedTextField(
                        value = listenPort, onValueChange = { listenPort = it.filter { c -> c.isDigit() }.take(5) },
                        label = { Text("Port") },
                        isError = listenPort.isNotEmpty() && !listenOk,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(96.dp), singleLine = true
                    )
                }
                if (kind != "DYNAMIC") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = targetHost, onValueChange = { targetHost = it },
                            label = { Text(if (remote) "Send to (from phone)" else "Send to (from server)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                            modifier = Modifier.weight(1f), singleLine = true
                        )
                        OutlinedTextField(
                            value = targetPort, onValueChange = { targetPort = it.filter { c -> c.isDigit() }.take(5) },
                            label = { Text("Port") },
                            isError = targetPort.isNotEmpty() && port(targetPort) == null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(96.dp), singleLine = true
                        )
                    }
                }
                if (!remote && (port(listenPort) ?: 1024) < 1024) {
                    Text(
                        "Android does not let apps listen on ports below 1024. Use a higher port on the phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = listenOk && targetOk,
                onClick = {
                    onSave(
                        PortForward(
                            id = initial?.id ?: 0,
                            profileId = profileId,
                            kind = kind,
                            label = label.trim(),
                            listenHost = listenHost.trim().ifBlank { "127.0.0.1" },
                            listenPort = port(listenPort) ?: 0,
                            targetHost = targetHost.trim().ifBlank { "127.0.0.1" },
                            targetPort = port(targetPort) ?: 0,
                            autoStart = initial?.autoStart ?: false
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
