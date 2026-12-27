package com.example.sshclient.ui.snippets

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.sshclient.data.model.CommandSnippet

@Composable
fun VariableInputDialog(
    snippet: CommandSnippet,
    values: Map<String, String>,
    onValueChange: (String, String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val isComplete = snippet.variables().all { values[it]?.isNotBlank() == true }
    val focusManager = LocalFocusManager.current
    val preview = snippet.resolve(values.filterValues { it.isNotEmpty() })

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(snippet.label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(8.dp)) {
                    Text(preview, fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                }
                snippet.variables().forEachIndexed { index, varName ->
                    val isLast = index == snippet.variables().lastIndex
                    OutlinedTextField(
                        value = values[varName] ?: "",
                        onValueChange = { onValueChange(varName, it) },
                        label = { Text(varName.replace("_", " ")) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = if (isLast) ImeAction.Done else ImeAction.Next),
                        keyboardActions = KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Down) },
                            onDone = { if (isComplete) onConfirm() }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = { Button(onClick = onConfirm, enabled = isComplete) { Text("Run") } },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
