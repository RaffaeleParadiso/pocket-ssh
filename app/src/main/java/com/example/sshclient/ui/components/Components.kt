package com.example.sshclient.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.sshclient.ssh.HostKeyPrompt
import com.example.sshclient.ui.theme.LedBlue
import com.example.sshclient.ui.theme.LedGreen
import com.example.sshclient.ui.theme.LedGreenDim
import com.example.sshclient.ui.theme.LedOff
import com.example.sshclient.ui.theme.LedRed
import com.example.sshclient.ui.theme.Line
import com.example.sshclient.ui.theme.MonoSmall

/*
 * Shared building blocks. The rules they encode, so screens stay alike:
 *
 *  - Text follows the Material 3 type scale on the phone's own font, in
 *    sentence case. Monospace is kept for text that really is machine
 *    text: the terminal, commands, file paths, key fingerprints.
 *  - State is said in words (and colour), not with decorative dots.
 *  - One filled button for the main action of a context; tonal, outlined
 *    and text buttons for the rest, in that order of importance.
 */

/* ── Link status ───────────────────────────────────────────────────── */

enum class LinkStatus(val label: String, val color: Color) {
    Connected("Connected", LedGreen),
    Connecting("Connecting", LedBlue),
    Reconnecting("Reconnecting", LedBlue),
    Failed("Failed", LedRed),
    Idle("Offline", LedOff)
}

/** A small plain indicator for the few places a status has no room for words. */
@Composable
fun StatusLed(status: LinkStatus, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    if (status == LinkStatus.Connecting || status == LinkStatus.Reconnecting) {
        CircularProgressIndicator(modifier.size(size + 6.dp), strokeWidth = 2.dp, color = status.color)
    } else {
        Box(modifier.size(size).background(status.color, CircleShape))
    }
}

/** The round leading badge of a host: shows a spinner while connecting, turns green once connected. */
@Composable
fun HostBadge(status: LinkStatus, modifier: Modifier = Modifier, icon: ImageVector = Icons.Outlined.Dns) {
    val connected = status == LinkStatus.Connected
    Box(
        modifier = modifier
            .size(40.dp)
            .background(
                if (connected) LedGreenDim else MaterialTheme.colorScheme.surfaceContainerHighest,
                CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (status == LinkStatus.Connecting || status == LinkStatus.Reconnecting) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                icon, null,
                tint = if (connected) LedGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/* ── Structure ─────────────────────────────────────────────────────── */

/** List subheader: Material's "title small", sentence case. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

/**
 * The app's card: a filled Material card. It only gets an outline when a
 * caller passes a colour that means something (for example an agent that
 * is waiting for the owner).
 */
@Composable
fun PanelCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    borderColor: Color = Line,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = MaterialTheme.shapes.medium
    val color = MaterialTheme.colorScheme.surfaceContainer
    val border = if (borderColor == Line) null else BorderStroke(1.dp, borderColor)
    if (onClick != null) {
        Surface(onClick = onClick, modifier = modifier, shape = shape, color = color, border = border) {
            Column(content = content)
        }
    } else {
        Surface(modifier = modifier, shape = shape, color = color, border = border) {
            Column(content = content)
        }
    }
}

/** A short fact about an item, as a quiet label. */
@Composable
fun Tag(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant, modifier: Modifier = Modifier) {
    val neutral = color == MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = if (neutral) MaterialTheme.colorScheme.surfaceContainerHighest else color.copy(alpha = 0.16f)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(24.dp))
                Button(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    title: String,
    subtitle: String? = null,
    @Suppress("UNUSED_PARAMETER") subtitleMono: Boolean = false,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {}
) {
    TopAppBar(
        title = {
            Column {
                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            }
        },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    )
}

/**
 * One entry of an action row: a round Material icon button with its name
 * underneath (the pattern Android's own Contacts and Phone apps use).
 * [primary] marks the row's main action with the filled style.
 */
@Composable
fun QuickAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (primary) {
            FilledIconButton(onClick = onClick, modifier = Modifier.size(44.dp)) {
                Icon(icon, null, Modifier.size(22.dp))
            }
        } else {
            FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(44.dp)) {
                Icon(icon, null, Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

/** One line of a settings panel: icon, title, explanation, optional control. */
@Composable
fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = iconTint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

/* ── Inputs ────────────────────────────────────────────────────────── */

/** Password / passphrase field with a show-hide toggle. */
@Composable
fun SecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        modifier = modifier,
        supportingText = supportingText?.let { { Text(it) } },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    if (visible) "Hide" else "Show"
                )
            }
        }
    )
}

/* ── Dialogs ───────────────────────────────────────────────────────── */

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = true
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = if (destructive) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                else ButtonDefaults.textButtonColors()
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Shared first-contact / changed-key dialog used by terminal, files and agents. */
@Composable
fun HostKeyDialog(
    prompt: HostKeyPrompt,
    onTrust: () -> Unit,
    onReject: () -> Unit,
    onForget: () -> Unit
) {
    val mismatch = prompt is HostKeyPrompt.Mismatch
    val tint = if (mismatch) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    AlertDialog(
        onDismissRequest = onReject,
        icon = { Icon(if (mismatch) Icons.Outlined.GppMaybe else Icons.Outlined.Shield, null, tint = tint) },
        title = { Text(if (mismatch) "Host key has changed" else "Trust this host?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (mismatch)
                        "The key this server presented is not the one you trusted before. " +
                            "That happens after a reinstall, but it is also what an intercepted " +
                            "connection looks like. Only continue if you expected the change."
                    else
                        "First connection to this host. Compare the fingerprint with the one " +
                            "shown on the server (ssh-keygen -lf) before trusting it.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                    SelectionContainer {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            KeyLine("Host", "${prompt.host}:${prompt.port}")
                            KeyLine("Key type", prompt.keyType)
                            KeyLine("SHA-256", prompt.sha256.removePrefix("SHA256:"))
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (mismatch) TextButton(onClick = onForget) { Text("Forget old key") }
            else Button(onClick = onTrust) { Text("Trust host") }
        },
        dismissButton = { TextButton(onClick = onReject) { Text(if (mismatch) "Close" else "Cancel") } }
    )
}

@Composable
private fun KeyLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MonoSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

/* ── Helpers ───────────────────────────────────────────────────────── */

fun copyToClipboard(ctx: Context, label: String, text: String, confirmation: String? = "Copied") {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    // Android 13+ shows its own clipboard confirmation.
    if (confirmation != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(ctx, confirmation, Toast.LENGTH_SHORT).show()
    }
}

fun relativeTime(thenMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val s = ((nowMs - thenMs) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60} min ago"
        s < 86_400 -> "${s / 3600} h ago"
        s < 7 * 86_400 -> "${s / 86_400} d ago"
        else -> java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(thenMs))
    }
}
