package com.example.sshclient.ui.snippets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.sshclient.data.model.CommandSnippet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnippetEditorSheet(
    initial: CommandSnippet?,
    onSave: (CommandSnippet) -> Unit,
    onDismiss: () -> Unit
) {
    var label by remember { mutableStateOf(initial?.label ?: "") }
    var command by remember { mutableStateOf(initial?.command ?: "") }
    var description by remember { mutableStateOf(initial?.description ?: "") }
    var tags by remember { mutableStateOf(initial?.tags ?: "") }

    val detectedVars = remember(command) {
        Regex("""\{(\w+)\}""").findAll(command).map { it.groupValues[1] }.distinct().toList()
    }
    val isValid = label.isNotBlank() && command.isNotBlank()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (initial == null) "New snippet" else "Edit snippet",
                    style = MaterialTheme.typography.titleLarge)
                Button(onClick = {
                    onSave((initial ?: CommandSnippet(label = "", command = "")).copy(
                        label = label.trim(), command = command.trim(),
                        description = description.trim(), tags = tags.trim()
                    ))
                }, enabled = isValid) { Text("Save") }
            }

            OutlinedTextField(value = label, onValueChange = { label = it },
                label = { Text("Label *") }, modifier = Modifier.fillMaxWidth(), singleLine = true)

            OutlinedTextField(value = command, onValueChange = { command = it },
                label = { Text("Command *") }, modifier = Modifier.fillMaxWidth(),
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace),
                minLines = 2, maxLines = 5,
                supportingText = { Text("Use {varname} for dynamic values") })

            AnimatedVisibility(visible = detectedVars.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        "Variables: ${detectedVars.joinToString(", ") { "{$it}" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            OutlinedTextField(value = description, onValueChange = { description = it },
                label = { Text("Description (optional)") }, modifier = Modifier.fillMaxWidth(), maxLines = 2)

            OutlinedTextField(value = tags, onValueChange = { tags = it },
                label = { Text("Tags (optional)") }, placeholder = { Text("docker, logs, system") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                supportingText = { Text("Comma-separated") })

            Spacer(Modifier.height(8.dp))
        }
    }
}
