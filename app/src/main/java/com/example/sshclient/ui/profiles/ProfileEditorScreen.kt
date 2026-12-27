package com.example.sshclient.ui.profiles

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sshclient.data.model.AuthType
import com.example.sshclient.ui.components.AppTopBar
import com.example.sshclient.ui.components.PanelCard
import com.example.sshclient.ui.components.SecretField
import com.example.sshclient.ui.components.SectionLabel
import com.example.sshclient.ui.theme.LedGreen
import com.example.sshclient.ui.theme.MonoBody

private val MachineText = KeyboardOptions(
    capitalization = KeyboardCapitalization.None,
    autoCorrectEnabled = false,
    keyboardType = KeyboardType.Uri,
    imeAction = ImeAction.Next
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditorScreen(
    viewModel: ProfileEditorViewModel = hiltViewModel(),
    onSaved: () -> Unit,
    onBack: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    val showAdvanced = advancedOpen || state.hasAdvanced
    val mono = MonoBody.copy(color = MaterialTheme.colorScheme.onSurface)

    Scaffold(
        topBar = {
            AppTopBar(
                title = if (state.isNew) "New host" else "Edit host",
                onBack = onBack,
                actions = {
                    Button(
                        onClick = { viewModel.save(onSaved) },
                        enabled = state.isValid && !state.isSaving && state.loaded,
                        modifier = Modifier.padding(end = 12.dp)
                    ) { Text("Save") }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp)
        ) {
            SectionLabel("Server")
            FormCard {
                OutlinedTextField(
                    value = state.host,
                    onValueChange = { v -> viewModel.update { copy(host = v) } },
                    label = { Text("Address") },
                    placeholder = { Text("192.168.1.10 or example.com") },
                    keyboardOptions = MachineText,
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = state.username,
                        onValueChange = { v -> viewModel.update { copy(username = v) } },
                        label = { Text("User") },
                        keyboardOptions = MachineText.copy(keyboardType = KeyboardType.Ascii),
                        modifier = Modifier.weight(1f), singleLine = true
                    )
                    OutlinedTextField(
                        value = state.port,
                        onValueChange = { v -> viewModel.update { copy(port = v.filter { c -> c.isDigit() }.take(5)) } },
                        label = { Text("Port") },
                        isError = state.portError,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                        modifier = Modifier.width(104.dp), singleLine = true
                    )
                }
                OutlinedTextField(
                    value = state.label,
                    onValueChange = { v -> viewModel.update { copy(label = v) } },
                    label = { Text("Name") },
                    placeholder = { Text("Studio PC") },
                    supportingText = { Text("Optional. Shown in the host list.") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
            }

            SectionLabel("Sign in", Modifier.padding(top = 12.dp))
            FormCard {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = state.authType == AuthType.PASSWORD,
                        onClick = { viewModel.update { copy(authType = AuthType.PASSWORD) } },
                        shape = SegmentedButtonDefaults.itemShape(0, 2)
                    ) { Text("Password") }
                    SegmentedButton(
                        selected = state.authType == AuthType.KEY,
                        onClick = { viewModel.update { copy(authType = AuthType.KEY) } },
                        shape = SegmentedButtonDefaults.itemShape(1, 2)
                    ) { Text("SSH key") }
                }

                if (state.authType == AuthType.PASSWORD) {
                    SecretField(
                        value = state.secret,
                        onValueChange = { v -> viewModel.update { copy(secret = v) } },
                        label = "Password",
                        supportingText = "Stored encrypted on this device.",
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    val selected = state.availableKeys.find { it.id == state.managedKeyId }
                    Picker(
                        label = "Key",
                        value = selected?.let { "${it.label} (${it.keyType})" } ?: "Key file on this device",
                        options = listOf<Pair<Int?, String>>(null to "Key file on this device") +
                            state.availableKeys.map { it.id to "${it.label} (${it.keyType})" },
                        onPick = { id -> viewModel.update { copy(managedKeyId = id) } }
                    )
                    if (state.availableKeys.isEmpty()) {
                        Text(
                            "Keys generated or imported under Settings › SSH keys appear here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.managedKeyId == null) {
                        OutlinedTextField(
                            value = state.keyPath,
                            onValueChange = { v -> viewModel.update { copy(keyPath = v) } },
                            label = { Text("Path to private key") },
                            placeholder = { Text("/sdcard/id_ed25519") },
                            textStyle = mono,
                            keyboardOptions = MachineText,
                            modifier = Modifier.fillMaxWidth(), singleLine = true
                        )
                        SecretField(
                            value = state.secret,
                            onValueChange = { v -> viewModel.update { copy(secret = v) } },
                            label = "Key passphrase",
                            supportingText = "Leave empty if the key has none.",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                OutlinedButton(
                    onClick = { viewModel.testConnection() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = state.isValid && !state.isTesting
                ) {
                    if (state.isTesting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Testing…")
                    } else {
                        Icon(Icons.Default.NetworkCheck, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Test login")
                    }
                }

                state.testResult?.let { r ->
                    val tint = if (r.ok) LedGreen else MaterialTheme.colorScheme.error
                    Surface(
                        color = tint.copy(alpha = 0.10f),
                        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                            Icon(
                                if (r.ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                null, tint = tint, modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(r.message, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clickable { advancedOpen = !showAdvanced }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionLabel("Advanced", Modifier.weight(1f))
                Icon(
                    if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    if (showAdvanced) "Hide advanced options" else "Show advanced options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = showAdvanced) {
                FormCard {
                    val jump = state.availableProfiles.find { it.id == state.jumpHostId }
                    Picker(
                        label = "Connect through",
                        value = jump?.let { "${it.label} (${it.username}@${it.host})" } ?: "Nothing, connect directly",
                        options = listOf<Pair<Int?, String>>(null to "Nothing, connect directly") +
                            state.availableProfiles.map { it.id to "${it.label} (${it.username}@${it.host})" },
                        onPick = { id -> viewModel.update { copy(jumpHostId = id) } }
                    )
                    OutlinedTextField(
                        value = state.keepAliveSec,
                        onValueChange = { v -> viewModel.update { copy(keepAliveSec = v.filter { c -> c.isDigit() }.take(4)) } },
                        label = { Text("Keep-alive interval (seconds)") },
                        supportingText = { Text("0 turns keep-alive off.") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = state.startingDir,
                        onValueChange = { v -> viewModel.update { copy(startingDir = v) } },
                        label = { Text("Start in folder") },
                        placeholder = { Text("/srv/app") },
                        textStyle = mono,
                        keyboardOptions = MachineText,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = state.envVars,
                        onValueChange = { v -> viewModel.update { copy(envVars = v) } },
                        label = { Text("Environment variables") },
                        placeholder = { Text("KEY=value") },
                        supportingText = { Text("One per line.") },
                        textStyle = mono,
                        keyboardOptions = MachineText.copy(imeAction = ImeAction.Default),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp),
                        maxLines = 6
                    )
                    OutlinedTextField(
                        value = state.autoRunCommands,
                        onValueChange = { v -> viewModel.update { copy(autoRunCommands = v) } },
                        label = { Text("Run after connecting") },
                        placeholder = { Text("tmux attach || tmux new -s main") },
                        supportingText = { Text("One command per line.") },
                        textStyle = mono,
                        keyboardOptions = MachineText.copy(imeAction = ImeAction.Default),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp),
                        maxLines = 6
                    )
                }
            }
        }
    }
}

@Composable
private fun FormCard(content: @Composable ColumnScope.() -> Unit) {
    PanelCard(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Picker(
    label: String,
    value: String,
    options: List<Pair<Int?, String>>,
    onPick: (Int?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            readOnly = true,
            value = value,
            onValueChange = {},
            label = { Text(label) },
            singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = { onPick(id); expanded = false }
                )
            }
        }
    }
}
