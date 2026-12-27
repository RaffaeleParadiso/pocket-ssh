package com.example.sshclient.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.sshclient.ai.AiModel

/**
 * Everything about AI command suggestions in one place: what it sends,
 * the owner's API key, the model, and whether the screen is shared.
 *
 * @param onSave key is null when the saved key should be kept as it is
 */
@Composable
fun AiSettingsDialog(
    hasKey: Boolean,
    model: AiModel,
    sendScreen: Boolean,
    onSave: (key: String?, model: AiModel, sendScreen: Boolean) -> Unit,
    onRemoveKey: () -> Unit,
    onDismiss: () -> Unit
) {
    var key by remember { mutableStateOf("") }
    var pickedModel by remember { mutableStateOf(model) }
    var screen by remember { mutableStateOf(sendScreen) }
    val canSave = hasKey || key.trim().isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI suggestions") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    "Claude suggests the command you most likely want next. To do that the app sends Anthropic " +
                        "the line you are typing and your recent commands on this host. It uses your own API key " +
                        "(from console.anthropic.com), and each suggestion is billed to it.",
                    style = MaterialTheme.typography.bodyMedium
                )
                SecretField(
                    value = key,
                    onValueChange = { key = it },
                    label = "Anthropic API key",
                    supportingText = if (hasKey) "A key is saved. Leave this empty to keep it." else "Stored encrypted on this device.",
                    modifier = Modifier.fillMaxWidth()
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Model", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AiModel.entries.forEach { m ->
                            FilterChip(selected = pickedModel == m, onClick = { pickedModel = m }, label = { Text(m.label) })
                        }
                    }
                    Text(
                        pickedModel.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Share what is on screen", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Also sends the last lines shown in the terminal, output included, so suggestions " +
                                "fit what you are doing. Anything visible at that moment leaves the phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = screen, onCheckedChange = { screen = it })
                }
                if (hasKey) {
                    TextButton(onClick = onRemoveKey) {
                        Text("Remove the saved key", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = canSave, onClick = { onSave(key.trim().ifEmpty { null }, pickedModel, screen) }) {
                Text("Save and turn on")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
