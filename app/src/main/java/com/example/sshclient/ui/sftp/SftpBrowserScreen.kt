package com.example.sshclient.ui.sftp

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SubdirectoryArrowLeft
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import com.example.sshclient.ssh.SftpEntry
import com.example.sshclient.ui.components.AppTopBar
import com.example.sshclient.ui.components.ConfirmDialog
import com.example.sshclient.ui.components.EmptyState
import com.example.sshclient.ui.components.HostKeyDialog
import com.example.sshclient.ui.theme.Amber
import com.example.sshclient.ui.theme.Ink1
import com.example.sshclient.ui.theme.Ink3
import com.example.sshclient.ui.theme.LedBlue
import com.example.sshclient.ui.theme.Line
import com.example.sshclient.ui.theme.LineSoft
import com.example.sshclient.ui.theme.MonoBody
import com.example.sshclient.ui.theme.MonoSmall
import com.example.sshclient.ui.theme.TextLow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SftpBrowserScreen(
    profileId: Int,
    viewModel: SftpBrowserViewModel = hiltViewModel(),
    onBack: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var creatingFolder by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<SftpEntry?>(null) }
    var chmodTarget by remember { mutableStateOf<SftpEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<SftpEntry?>(null) }
    var pendingDownload by remember { mutableStateOf<SftpEntry?>(null) }

    LaunchedEffect(profileId) { viewModel.connect() }

    val pickUpload = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.uploadFromUri(it) } }

    val pickDownload = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { target ->
        val entry = pendingDownload
        if (target != null && entry != null) viewModel.downloadToUri(entry, target)
        pendingDownload = null
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            viewModel.clearMessage()
            snackbar.showSnackbar(it)
        }
    }

    val startDownload: (SftpEntry) -> Unit = { entry ->
        pendingDownload = entry
        pickDownload.launch(entry.name)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                AppTopBar(
                    title = "Files",
                    subtitle = state.title,
                    onBack = onBack,
                    actions = {
                        IconButton(onClick = { viewModel.refresh() }, enabled = state.isConnected && !state.isBusy) {
                            Icon(Icons.Default.Refresh, "Refresh")
                        }
                        IconButton(onClick = { creatingFolder = true }, enabled = state.isConnected) {
                            Icon(Icons.Default.CreateNewFolder, "New folder")
                        }
                    }
                )
                if (state.isConnected) PathBar(state.cwd, onNavigate = { viewModel.cd(it) })
                val t = state.transfer
                when {
                    t != null && t.total > 0 -> {
                        val fraction = (t.transferred.toFloat() / t.total).coerceIn(0f, 1f)
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Row {
                                Text(t.label, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(
                                    "${formatSize(t.transferred)} of ${formatSize(t.total)} (${(fraction * 100).roundToInt()}%)",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    state.isBusy -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    else -> HorizontalDivider(color = LineSoft)
                }
            }
        },
        floatingActionButton = {
            if (state.isConnected) {
                ExtendedFloatingActionButton(
                    onClick = { pickUpload.launch(arrayOf("*/*")) },
                    icon = { Icon(Icons.Default.Upload, null) },
                    text = { Text("Upload") },
                )
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                state.isConnecting -> Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(14.dp))
                    Text("Opening files…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                state.connectError != null && !state.isConnected -> EmptyState(
                    icon = Icons.Outlined.CloudOff,
                    title = "Could not open files",
                    message = state.connectError.orEmpty(),
                    actionLabel = "Try again",
                    onAction = { viewModel.connect() }
                )
                state.isConnected -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 96.dp)
                ) {
                    if (viewModel.canGoUp) {
                        item(key = "..") {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { viewModel.up() }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.SubdirectoryArrowLeft, null, tint = TextLow, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(14.dp))
                                Text("Parent folder", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider(color = LineSoft)
                        }
                    }
                    if (state.entries.isEmpty() && !state.isBusy) {
                        item(key = "empty") {
                            EmptyState(
                                icon = Icons.Outlined.FolderOpen,
                                title = "This folder is empty",
                                message = "Upload a file or create a folder here.",
                                modifier = Modifier.height(300.dp)
                            )
                        }
                    }
                    items(state.entries, key = { it.path }) { entry ->
                        FileRow(
                            entry = entry,
                            onOpen = { if (entry.isDirectory) viewModel.cd(entry.path) else startDownload(entry) },
                            onDownload = { startDownload(entry) },
                            onRename = { renameTarget = entry },
                            onChmod = { chmodTarget = entry },
                            onDelete = { deleteTarget = entry }
                        )
                        HorizontalDivider(color = LineSoft)
                    }
                }
            }
        }
    }

    state.pendingPrompt?.let { prompt ->
        HostKeyDialog(
            prompt = prompt,
            onTrust = { viewModel.resolvePrompt(true) },
            onReject = { viewModel.resolvePrompt(false) },
            onForget = { viewModel.forgetHostKeyAndRetry() }
        )
    }

    if (creatingFolder) {
        NameDialog(
            title = "New folder", label = "Folder name", initial = "", confirm = "Create",
            onConfirm = { v -> viewModel.mkdir(v); creatingFolder = false },
            onDismiss = { creatingFolder = false }
        )
    }

    renameTarget?.let { entry ->
        NameDialog(
            title = "Rename", label = "New name", initial = entry.name, confirm = "Rename",
            onConfirm = { v -> viewModel.rename(entry, v); renameTarget = null },
            onDismiss = { renameTarget = null }
        )
    }

    chmodTarget?.let { entry ->
        ChmodDialog(
            entry = entry,
            onConfirm = { mode -> viewModel.chmod(entry, mode); chmodTarget = null },
            onDismiss = { chmodTarget = null }
        )
    }

    deleteTarget?.let { entry ->
        val folder = entry.isDirectory && !entry.isSymlink
        ConfirmDialog(
            title = "Delete ${entry.name}?",
            message = if (folder) "The folder and everything inside it are deleted from the server. This cannot be undone."
            else "The file is deleted from the server. This cannot be undone.",
            confirmLabel = if (folder) "Delete folder" else "Delete file",
            onConfirm = { viewModel.delete(entry); deleteTarget = null },
            onDismiss = { deleteTarget = null }
        )
    }
}

/** Tappable breadcrumb for the current remote folder. */
@Composable
private fun PathBar(cwd: String, onNavigate: (String) -> Unit) {
    val parts = remember(cwd) { cwd.split('/').filter { it.isNotEmpty() } }
    val scroll = rememberScrollState()
    LaunchedEffect(cwd) { scroll.scrollTo(scroll.maxValue) }
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Crumb("/", last = parts.isEmpty()) { onNavigate("/") }
        parts.forEachIndexed { i, name ->
            if (i > 0) Text("/", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
            Crumb(name, last = i == parts.lastIndex) { onNavigate("/" + parts.take(i + 1).joinToString("/")) }
        }
    }
}

@Composable
private fun Crumb(text: String, last: Boolean, onClick: () -> Unit) {
    Text(
        text,
        style = if (last) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
        color = if (last) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.clickable(enabled = !last, onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp)
    )
}

private val DATE_FORMAT = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault())

@Composable
private fun FileRow(
    entry: SftpEntry,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onChmod: () -> Unit,
    onDelete: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val (icon, tint) = when {
            entry.isSymlink -> Icons.Default.Link to LedBlue
            entry.isDirectory -> Icons.Default.Folder to Amber
            else -> Icons.AutoMirrored.Filled.InsertDriveFile to MaterialTheme.colorScheme.onSurfaceVariant
        }
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val date = remember(entry) { DATE_FORMAT.format(Date(entry.mtime * 1000)) }
            Text(
                date, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        if (!entry.isDirectory) {
            Text(
                formatSize(entry.size), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp)
            )
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Default.MoreVert, "More for ${entry.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (!entry.isDirectory) {
                    DropdownMenuItem(
                        text = { Text("Download") },
                        leadingIcon = { Icon(Icons.Default.Download, null) },
                        onClick = { menu = false; onDownload() }
                    )
                }
                DropdownMenuItem(
                    text = { Text("Rename") },
                    leadingIcon = { Icon(Icons.Default.Edit, null) },
                    onClick = { menu = false; onRename() }
                )
                DropdownMenuItem(
                    text = { Text("Permissions") },
                    leadingIcon = { Icon(Icons.Default.Lock, null) },
                    onClick = { menu = false; onChmod() }
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                    onClick = { menu = false; onDelete() }
                )
            }
        }
    }
}

@Composable
private fun NameDialog(
    title: String,
    label: String,
    initial: String,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var value by remember { mutableStateOf(initial) }
    val valid = value.isNotBlank() && !value.contains('/')
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                isError = value.contains('/'),
                supportingText = if (value.contains('/')) ({ Text("A name cannot contain /") }) else null,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                singleLine = true
            )
        },
        confirmButton = { Button(onClick = { onConfirm(value.trim()) }, enabled = valid) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun ChmodDialog(entry: SftpEntry, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf(String.format(Locale.US, "%03o", entry.mode and 0x1FF)) }
    val parsed = value.takeIf { it.length in 3..4 }?.toIntOrNull(radix = 8)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Permissions") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(entry.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.filter { c -> c in '0'..'7' }.take(4) },
                    label = { Text("Octal mode") },
                    supportingText = { Text("644 for files, 755 for folders and scripts") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = MonoBody.copy(color = MaterialTheme.colorScheme.onSurface),
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("644", "600", "755", "700").forEach { preset ->
                        Surface(
                            onClick = { value = preset },
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) { Text(preset, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { parsed?.let(onConfirm) }, enabled = parsed != null) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun formatSize(size: Long): String {
    if (size < 0) return "—"
    val kb = 1024.0
    return when {
        size < kb -> "$size B"
        size < kb * kb -> String.format(Locale.US, "%.1f KB", size / kb)
        size < kb * kb * kb -> String.format(Locale.US, "%.1f MB", size / (kb * kb))
        else -> String.format(Locale.US, "%.2f GB", size / (kb * kb * kb))
    }
}
