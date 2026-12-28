package com.example.sshclient.ui.keys

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sshclient.data.model.ManagedKey
import com.example.sshclient.ssh.SshKeyTools
import com.example.sshclient.ui.components.AppTopBar
import com.example.sshclient.ui.components.EmptyState
import com.example.sshclient.ui.components.PanelCard
import com.example.sshclient.ui.components.SecretField
import com.example.sshclient.ui.security.showBiometricPrompt
import com.example.sshclient.ui.theme.MonoSmall
import androidx.compose.material.icons.outlined.Key

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagedKeysScreen(
    onBack: () -> Unit,
    viewModel: ManagedKeysViewModel = hiltViewModel()
) {
    val keys by viewModel.keys.collectAsStateWithLifecycle()
    val event by viewModel.events.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val snackHost = remember { SnackbarHostState() }
    val ctx = LocalContext.current

    LaunchedEffect(event) {
        event?.let {
            snackHost.showSnackbar(it)
            viewModel.clearEvent()
        }
    }

    var showGenerate by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var viewKey by remember { mutableStateOf<ManagedKey?>(null) }
    var deleteKey by remember { mutableStateOf<ManagedKey?>(null) }
    var confirmExport by remember { mutableStateOf<ManagedKey?>(null) }
    // Saved by id: the file picker is another app, and this screen may be rebuilt while it is open.
    var exportingId by rememberSaveable { mutableStateOf<Int?>(null) }

    val saveKeyFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val id = exportingId
        exportingId = null
        if (uri != null && id != null) viewModel.exportPrivateKey(id, uri)
    }

    Scaffold(
        topBar = {
            AppTopBar(title = "SSH keys", subtitle = "Stored encrypted on this device", onBack = onBack)
        },
        snackbarHost = { SnackbarHost(snackHost) },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallFloatingActionButton(onClick = { showImport = true }) {
                    Icon(Icons.Default.FileOpen, "Import")
                }
                ExtendedFloatingActionButton(
                    onClick = { showGenerate = true },
                    icon = { Icon(Icons.Default.Add, null) },
                    text = { Text("Generate") }
                )
            }
        }
    ) { padding ->
        if (keys.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.Key,
                title = "No keys yet",
                message = "Generate a key pair here, then add its public key to ~/.ssh/authorized_keys on your server.",
                modifier = Modifier.padding(padding)
            )
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 140.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(keys, key = { it.id }) { k ->
                    KeyCard(
                        key = k,
                        onView = { viewKey = k },
                        onCopyPublic = {
                            copyToClipboard(ctx, k.publicKeyOpenSsh, "Public key copied")
                        },
                        onDelete = { deleteKey = k }
                    )
                }
            }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }

    if (showGenerate) {
        GenerateKeyDialog(
            onDismiss = { showGenerate = false },
            onGenerate = { label, keyType, bits, comment ->
                if (keyType == "ed25519") viewModel.generateEd25519(label, comment)
                else viewModel.generateRsa(label, bits, comment)
                showGenerate = false
            }
        )
    }

    if (showImport) {
        ImportKeyDialog(
            onDismiss = { showImport = false },
            onImport = { label, pem, pass, pub, comment ->
                viewModel.import(label, pem, pass, pub, comment)
                showImport = false
            }
        )
    }

    viewKey?.let { k ->
        ViewKeyDialog(key = k, onDismiss = { viewKey = null }, onShare = {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, k.publicKeyOpenSsh)
            }
            ctx.startActivity(Intent.createChooser(intent, "Share public key"))
        }, onCopy = { copyToClipboard(ctx, k.publicKeyOpenSsh, "Public key copied") },
            onExportPrivate = {
                viewKey = null
                confirmExport = k
            })
    }

    confirmExport?.let { k ->
        AlertDialog(
            onDismissRequest = { confirmExport = null },
            title = { Text("Export private key?") },
            text = {
                Text(
                    if (k.encryptedPassphrase.isEmpty())
                        "The private key of ${k.label} is saved to a file that is not encrypted. " +
                            "Anyone who gets that file can sign in to your servers as you. " +
                            "Delete it once the other app has the key."
                    else
                        "The private key of ${k.label} is saved to a file, still protected by its passphrase. " +
                            "Delete the file once the other app has the key."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmExport = null
                    val pick = {
                        exportingId = k.id
                        saveKeyFile.launch(SshKeyTools.exportFileName(k.label, k.keyType))
                    }
                    val activity = ctx as? FragmentActivity
                    if (activity == null) pick() else showBiometricPrompt(
                        activity = activity,
                        onSuccess = pick,
                        onUnavailable = pick, // no screen lock on this phone: nothing to ask
                        title = "Export private key",
                        subtitle = "Confirm it's you to save ${k.label} to a file"
                    )
                }) { Text("Export") }
            },
            dismissButton = {
                TextButton(onClick = { confirmExport = null }) { Text("Cancel") }
            }
        )
    }

    deleteKey?.let { k ->
        AlertDialog(
            onDismissRequest = { deleteKey = null },
            title = { Text("Delete key?") },
            text = { Text("${k.label} is removed from this device. Hosts that sign in with it stop working until you pick another key.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(k.id)
                    deleteKey = null
                }) { Text("Delete key", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteKey = null }) { Text("Cancel") }
            }
        )
    }
}

private fun keyTypeName(type: String): String = when (type.lowercase()) {
    "ed25519" -> "Ed25519"
    "rsa" -> "RSA"
    "ecdsa" -> "ECDSA"
    else -> type
}

@Composable
private fun KeyCard(
    key: ManagedKey,
    onView: () -> Unit,
    onCopyPublic: () -> Unit,
    onDelete: () -> Unit
) {
    PanelCard(Modifier.fillMaxWidth(), onClick = onView) {
        Column(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 12.dp, end = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.VpnKey, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(key.label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        keyTypeName(key.keyType) + if (key.comment.isBlank()) "" else ", ${key.comment}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onCopyPublic) { Icon(Icons.Default.ContentCopy, "Copy public key") }
                IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Delete") }
            }
            if (key.publicKeyOpenSsh.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    key.publicKeyOpenSsh.take(52) + if (key.publicKeyOpenSsh.length > 52) "…" else "",
                    style = MonoSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun GenerateKeyDialog(
    onDismiss: () -> Unit,
    onGenerate: (label: String, keyType: String, bits: Int, comment: String) -> Unit
) {
    var label   by remember { mutableStateOf("") }
    var comment by remember { mutableStateOf("") }
    var keyType by remember { mutableStateOf("ed25519") }
    var bits    by remember { mutableStateOf(3072) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Generate SSH key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = label, onValueChange = { label = it },
                    label = { Text("Label") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = comment, onValueChange = { comment = it },
                    label = { Text("Comment (shown in key)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Type", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ed25519" to "Ed25519", "rsa" to "RSA").forEach { (t, lbl) ->
                        FilterChip(
                            selected = keyType == t,
                            onClick = { keyType = t },
                            label = { Text(lbl) }
                        )
                    }
                }
                if (keyType == "rsa") {
                    Text("Bits", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2048, 3072, 4096).forEach { b ->
                            FilterChip(
                                selected = bits == b,
                                onClick = { bits = b },
                                label = { Text("$b") }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onGenerate(label, keyType, bits, comment) }) { Text("Generate") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ImportKeyDialog(
    onDismiss: () -> Unit,
    onImport: (label: String, pem: String, passphrase: String, publicKey: String, comment: String) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var pem by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var publicKey by remember { mutableStateOf("") }
    var comment by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import private key") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = label, onValueChange = { label = it },
                    label = { Text("Label") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pem, onValueChange = { pem = it },
                    label = { Text("Private key PEM") },
                    placeholder = { Text("-----BEGIN OPENSSH PRIVATE KEY-----\n…") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                    maxLines = 12
                )
                SecretField(
                    value = passphrase, onValueChange = { passphrase = it },
                    label = "Passphrase (if the key has one)", modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = publicKey, onValueChange = { publicKey = it },
                    label = { Text("Public key (OpenSSH, optional)") },
                    placeholder = { Text("ssh-ed25519 AAAA… user@host") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp),
                    maxLines = 4
                )
                OutlinedTextField(
                    value = comment, onValueChange = { comment = it },
                    label = { Text("Comment") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onImport(label, pem, passphrase, publicKey, comment) },
                enabled = pem.isNotBlank()
            ) { Text("Import") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ViewKeyDialog(
    key: ManagedKey,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onExportPrivate: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(key.label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Type: ${key.keyType}")
                if (key.comment.isNotBlank()) Text("Comment: ${key.comment}")
                Spacer(Modifier.height(8.dp))
                Text("Public key:", style = MaterialTheme.typography.labelMedium)
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                ) {
                    Text(
                        key.publicKeyOpenSsh.ifBlank { "(empty — import did not include a public key)" },
                        modifier = Modifier.padding(8.dp),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = onExportPrivate, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Export private key")
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onCopy) { Icon(Icons.Default.ContentCopy, null); Spacer(Modifier.width(4.dp)); Text("Copy") }
                TextButton(onClick = onShare) { Icon(Icons.Default.Share, null); Spacer(Modifier.width(4.dp)); Text("Share") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

private fun copyToClipboard(ctx: Context, text: String, @Suppress("UNUSED_PARAMETER") toast: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("ssh-public-key", text))
}
