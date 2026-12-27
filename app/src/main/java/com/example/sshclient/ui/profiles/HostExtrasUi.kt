package com.example.sshclient.ui.profiles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.filled.Search
import com.example.sshclient.data.model.CommandSnippet
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sshclient.data.prefs.HostAction
import com.example.sshclient.ssh.HostActionRunner
import com.example.sshclient.ssh.HostHealth
import com.example.sshclient.ui.components.ConfirmDialog
import com.example.sshclient.ui.components.copyToClipboard
import com.example.sshclient.ui.theme.LedGreen
import com.example.sshclient.ui.theme.LedYellow
import com.example.sshclient.ui.theme.MonoBody
import com.example.sshclient.ui.theme.MonoSmall
import java.util.UUID
import kotlin.math.roundToInt

/* ── Health ────────────────────────────────────────────────────────── */

/** Load, memory and disk of a connected host; a tap opens the full health screen. */
@Composable
internal fun HealthStrip(health: HostHealth, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val warn = LedYellow
    val bad = MaterialTheme.colorScheme.error
    val fine = MaterialTheme.colorScheme.onSurface

    // Load is judged against the number of cores: 1.0 per core is "busy".
    val perCore = health.load?.let { it / (health.cores ?: 1) }
    val loadColor = when {
        perCore == null -> fine
        perCore >= 2.0 -> bad
        perCore >= 1.0 -> warn
        else -> fine
    }
    fun level(v: Float?, warnAt: Float, badAt: Float) = when {
        v == null -> fine
        v >= badAt -> bad
        v >= warnAt -> warn
        else -> fine
    }

    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) {
            Figure("Load", health.load?.let { "%.2f".format(it) }, loadColor, Modifier.weight(1f))
            Figure("Memory", health.memory?.percent(), level(health.memory, 0.85f, 0.95f), Modifier.weight(1f))
            Figure("Disk", health.disk?.percent(), level(health.disk, 0.80f, 0.90f), Modifier.weight(1f))
        }
    }
}

private fun Float.percent() = "${(this * 100).roundToInt()}%"

@Composable
private fun Figure(label: String, value: String?, color: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value ?: "n/a", style = MaterialTheme.typography.titleSmall, color = color)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/* ── Pinned actions on the card ────────────────────────────────────── */

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActionChips(
    actions: List<HostAction>,
    runningId: String?,
    onRun: (HostAction) -> Unit,
    modifier: Modifier = Modifier
) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.forEach { action ->
            AssistChip(
                onClick = { onRun(action) },
                label = { Text(action.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = {
                    if (action.id == runningId) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                }
            )
        }
    }
}

/* ── Managing a host's actions ─────────────────────────────────────── */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ManageActionsSheet(
    hostName: String,
    actions: List<HostAction>,
    saved: List<CommandSnippet>,
    onSave: (List<HostAction>) -> Unit,
    onDismiss: () -> Unit
) {
    var editing by remember { mutableStateOf<HostAction?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<HostAction?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp)
        ) {
            Text("Actions for $hostName", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(
                "A command you pin here shows on the host's card and runs with one tap, without opening the terminal.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            actions.forEachIndexed { i, a ->
                if (i > 0) HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            a.command.lineSequence().first(),
                            style = MonoSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { editing = a }) { Icon(Icons.Default.Edit, "Edit ${a.label}") }
                    IconButton(onClick = { deleting = a }) { Icon(Icons.Default.Delete, "Delete ${a.label}") }
                }
            }
            Spacer(Modifier.height(if (actions.isEmpty()) 0.dp else 16.dp))
            FilledTonalButton(onClick = { adding = true }) {
                Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("New action")
            }
        }
    }

    if (adding || editing != null) {
        ActionEditorDialog(
            initial = editing,
            saved = saved,
            onSave = { done ->
                onSave(if (actions.any { it.id == done.id }) actions.map { if (it.id == done.id) done else it } else actions + done)
                adding = false; editing = null
            },
            onDismiss = { adding = false; editing = null }
        )
    }
    deleting?.let { a ->
        ConfirmDialog(
            title = "Delete \"${a.label}\"?",
            message = "The action is removed from this host's card. Nothing changes on the server.",
            confirmLabel = "Delete action",
            onConfirm = { onSave(actions.filterNot { it.id == a.id }); deleting = null },
            onDismiss = { deleting = null }
        )
    }
}

@Composable
private fun ActionEditorDialog(
    initial: HostAction?,
    saved: List<CommandSnippet>,
    onSave: (HostAction) -> Unit,
    onDismiss: () -> Unit
) {
    var label by remember { mutableStateOf(initial?.label.orEmpty()) }
    var command by remember { mutableStateOf(initial?.command.orEmpty()) }
    var confirm by remember { mutableStateOf(initial?.confirm ?: true) }
    var picking by remember { mutableStateOf(false) }

    if (picking) {
        SavedCommandPicker(
            saved = saved,
            onPick = { s ->
                command = s.command
                if (label.isBlank()) label = s.label.take(40)
                picking = false
            },
            onDismiss = { picking = false }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New action" else "Edit action") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (saved.isNotEmpty()) {
                    FilledTonalButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Choose from saved commands")
                    }
                }
                OutlinedTextField(
                    value = label, onValueChange = { label = it.take(40) },
                    label = { Text("Name") },
                    placeholder = { Text("Restart web server") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = command, onValueChange = { command = it },
                    label = { Text("Command") },
                    placeholder = { Text("systemctl restart nginx") },
                    supportingText = { Text("Runs without a terminal, so it cannot answer a prompt such as a sudo password.") },
                    textStyle = MonoBody.copy(color = MaterialTheme.colorScheme.onSurface),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
                    minLines = 2, maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Ask before running", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "For anything that restarts, deletes or deploys.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = confirm, onCheckedChange = { confirm = it })
                }
            }
        },
        confirmButton = {
            Button(
                enabled = label.isNotBlank() && command.isNotBlank(),
                onClick = {
                    onSave(HostAction(initial?.id ?: UUID.randomUUID().toString(), label.trim(), command.trim(), confirm))
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** The owner's saved commands, searchable, to fill an action from. */
@Composable
private fun SavedCommandPicker(saved: List<CommandSnippet>, onPick: (CommandSnippet) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = remember(saved, query) {
        val q = query.trim()
        if (q.isEmpty()) saved
        else saved.filter {
            it.label.contains(q, true) || it.command.contains(q, true) || it.tags.contains(q, true)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Saved commands") },
        text = {
            Column {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    placeholder = { Text("Search ${saved.size} commands") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                if (shown.isEmpty()) {
                    Text(
                        "No saved command matches.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(shown, key = { it.id }) { s ->
                            Column(Modifier.fillMaxWidth().clickable { onPick(s) }.padding(vertical = 10.dp)) {
                                Text(
                                    s.label, style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    s.command.lineSequence().first(),
                                    style = MonoSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Back") } }
    )
}

/* ── Running an action ─────────────────────────────────────────────── */

/** "3 s", "1 min 20 s" */
private fun took(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return when {
        s < 1 -> "under a second"
        s < 60 -> "$s s"
        else -> "${s / 60} min ${s % 60} s"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActionRunSheet(run: HostActionRunner.Run, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val text = run.error ?: run.output

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            Text(run.action.label, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("On ${run.hostName}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    run.running -> {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("Running…", style = MaterialTheme.typography.bodyLarge)
                    }
                    run.succeeded -> {
                        Icon(Icons.Outlined.CheckCircle, null, tint = LedGreen, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "Finished in ${took((run.finishedAt ?: run.startedAt) - run.startedAt)}",
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    else -> {
                        Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            when {
                                run.error != null -> "Could not run"
                                run.exitCode == -1 -> "Did not finish"
                                else -> "Failed with exit code ${run.exitCode}"
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            if (!run.running) {
                Spacer(Modifier.height(16.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectionContainer {
                        Text(
                            text.ifBlank { "The command printed nothing." },
                            style = if (text.isBlank() || run.error != null) MaterialTheme.typography.bodyMedium else MonoSmall,
                            color = if (text.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(12.dp)
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))
                Text(
                    "You can leave this screen. The result is kept until you close it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (!run.running && text.isNotBlank()) {
                    TextButton(onClick = { copyToClipboard(context, "Output", text, "Output copied") }) { Text("Copy output") }
                    Spacer(Modifier.width(8.dp))
                }
                Button(onClick = onDismiss) { Text(if (run.running) "Hide" else "Close") }
            }
        }
    }
}
