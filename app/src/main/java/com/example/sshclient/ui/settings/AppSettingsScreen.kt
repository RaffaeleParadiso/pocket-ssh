package com.example.sshclient.ui.settings

import com.example.sshclient.ui.components.AiSettingsDialog
import com.example.sshclient.ai.AiModel
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Keyboard
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.BatteryFull
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.sshclient.data.backup.ProfileBackupService
import com.example.sshclient.data.prefs.AppPrefs
import com.example.sshclient.data.prefs.AppPrefsRepository
import com.example.sshclient.data.prefs.CursorStyle
import com.example.sshclient.data.prefs.TerminalTheme
import com.example.sshclient.data.repository.CommandHistoryRepository
import com.example.sshclient.ui.components.AppTopBar
import com.example.sshclient.ui.components.ConfirmDialog
import com.example.sshclient.ui.components.PanelCard
import com.example.sshclient.ui.components.SecretField
import com.example.sshclient.ui.components.SectionLabel
import com.example.sshclient.ui.components.SettingsRow
import com.example.sshclient.ui.security.biometricAvailable
import com.example.sshclient.ui.terminal.TerminalAppearanceControls
import com.example.sshclient.ui.theme.LedGreen
import com.example.sshclient.ui.theme.LedYellow
import com.example.sshclient.ui.theme.Line
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class AppSettingsViewModel @Inject constructor(
    private val prefsRepository: AppPrefsRepository,
    private val backupService: ProfileBackupService,
    private val historyRepository: CommandHistoryRepository,
    @ApplicationContext private val ctx: Context
) : ViewModel() {
    val prefs: StateFlow<AppPrefs> = prefsRepository.prefs.stateIn(
        viewModelScope, SharingStarted.Eagerly, AppPrefs()
    )

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun setBiometric(enabled: Boolean) = viewModelScope.launch {
        prefsRepository.setBiometricEnabled(enabled)
        if (enabled) prefsRepository.markUnlocked()
    }

    fun setAutoLockMs(ms: Long) = viewModelScope.launch { prefsRepository.setAutoLockMs(ms) }
    fun setWebDebug(enabled: Boolean) = viewModelScope.launch { prefsRepository.setWebDebugEnabled(enabled) }
    fun setAgentAlerts(enabled: Boolean) = viewModelScope.launch { prefsRepository.setAgentAlerts(enabled) }
    fun setKeyboardSuggestions(on: Boolean) = viewModelScope.launch { prefsRepository.setKeyboardSuggestions(on) }
    fun setCommandSuggestions(on: Boolean) = viewModelScope.launch { prefsRepository.setCommandSuggestions(on) }
    fun setAiSuggestions(on: Boolean) = viewModelScope.launch { prefsRepository.setAiSuggestions(on) }
    fun saveAi(key: String?, model: AiModel, sendScreen: Boolean) = viewModelScope.launch {
        prefsRepository.saveAiSettings(key, model.id, sendScreen, enable = true)
    }
    fun removeAiKey() = viewModelScope.launch { prefsRepository.removeAiKey() }
    fun setTheme(t: TerminalTheme) = viewModelScope.launch { prefsRepository.setTheme(t) }
    fun setFontSize(v: Float) = viewModelScope.launch { prefsRepository.setFontSize(v) }
    fun setCursorStyle(s: CursorStyle) = viewModelScope.launch { prefsRepository.setCursorStyle(s) }
    fun setCursorBlink(b: Boolean) = viewModelScope.launch { prefsRepository.setCursorBlink(b) }

    fun exportTo(uri: Uri, passphrase: String) {
        viewModelScope.launch {
            runCatching {
                val json = backupService.export(passphrase)
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                        ?: error("could not open the file")
                }
                _message.value = if (passphrase.isEmpty())
                    "Hosts exported without passwords"
                else "Hosts exported. Keep the passphrase: it cannot be recovered."
            }.onFailure { _message.value = "Export failed: ${it.message}" }
        }
    }

    fun importFrom(uri: Uri, passphrase: String) {
        viewModelScope.launch {
            runCatching {
                val raw = withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                }
                val n = backupService.import(raw, passphrase)
                _message.value = if (n == 1) "Imported 1 host" else "Imported $n hosts"
            }.onFailure {
                _message.value = "Import failed. Check the file and the passphrase."
            }
        }
    }

    fun clearHistory() = viewModelScope.launch {
        historyRepository.clearAll()
        _message.value = "Command history cleared"
    }

    fun clearMessage() { _message.value = null }
}

private fun batteryUnrestricted(ctx: Context): Boolean {
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
    return pm.isIgnoringBatteryOptimizations(ctx.packageName)
}

private fun notificationsAllowed(ctx: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppSettingsScreen(
    onBack: () -> Unit,
    onManageKeys: () -> Unit,
    viewModel: AppSettingsViewModel = hiltViewModel()
) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val bioAvailable = remember(context) { biometricAvailable(context) }
    val snackHost = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        message?.let {
            viewModel.clearMessage()
            snackHost.showSnackbar(it)
        }
    }

    var pendingExportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var confirmClearHistory by remember { mutableStateOf(false) }

    // Both can be changed in Android's own settings; re-read on return.
    var unrestricted by remember { mutableStateOf(batteryUnrestricted(context)) }
    var notifications by remember { mutableStateOf(notificationsAllowed(context)) }
    LifecycleResumeEffect(Unit) {
        unrestricted = batteryUnrestricted(context)
        notifications = notificationsAllowed(context)
        onPauseOrDispose { }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) pendingExportUri = uri }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) pendingImportUri = uri }

    val version = remember(context) {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName} (build ${info.longVersionCode})"
        }.getOrDefault("unknown")
    }

    Scaffold(
        topBar = { AppTopBar(title = "Settings", subtitle = "version $version", onBack = onBack) },
        snackbarHost = { SnackbarHost(snackHost) }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp)
                .padding(top = 6.dp, bottom = 32.dp)
        ) {
            var showAi by remember { mutableStateOf(false) }
            SectionLabel("Background")
            PanelCard(Modifier.fillMaxWidth()) {
                SettingsRow(
                    icon = Icons.Outlined.CloudSync,
                    title = "Sessions stay connected",
                    subtitle = "Leaving or closing the app does not end a session. It ends when you " +
                        "disconnect it here or from its notification, or when the server closes it."
                )
                HorizontalDivider(color = Line)
                SettingsRow(
                    icon = if (unrestricted) Icons.Outlined.BatteryFull else Icons.Outlined.BatteryAlert,
                    iconTint = if (unrestricted) LedGreen else LedYellow,
                    title = if (unrestricted) "Battery: unrestricted" else "Battery: may be stopped",
                    subtitle = if (unrestricted) "Android will not stop sessions to save battery."
                    else "Android's battery saving can stop background sessions after a while. Allow " +
                        "unrestricted use to keep them up.",
                    trailing = if (unrestricted) null else ({
                        TextButton(onClick = {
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
                        }) { Text("Allow") }
                    })
                )
                HorizontalDivider(color = Line)
                SettingsRow(
                    icon = if (notifications) Icons.Outlined.Notifications else Icons.Outlined.NotificationsOff,
                    iconTint = if (notifications) LedGreen else LedYellow,
                    title = if (notifications) "Session notification: on" else "Session notification: off",
                    subtitle = if (notifications) "Shows what is connected, with a Disconnect button."
                    else "Turn it on to see and stop background sessions from the notification shade.",
                    trailing = if (notifications) null else ({
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                )
                            }
                        }) { Text("Turn on") }
                    })
                )
            }

            SectionLabel("Agents", Modifier.padding(top = 12.dp))
            PanelCard(Modifier.fillMaxWidth()) {
                SettingsRow(
                    icon = Icons.Outlined.SmartToy,
                    title = "Alert me when an agent needs me",
                    subtitle = "For hosts with agent monitoring set up, while their session is connected. " +
                        "A permission request can be allowed or denied from the notification.",
                    onClick = { viewModel.setAgentAlerts(!prefs.agentAlerts) },
                    trailing = { Switch(checked = prefs.agentAlerts, onCheckedChange = { viewModel.setAgentAlerts(it) }) }
                )
            }

            if (showAi) {
                AiSettingsDialog(
                    hasKey = prefs.aiHasKey,
                    model = AiModel.of(prefs.aiModel),
                    sendScreen = prefs.aiSendScreen,
                    onSave = { key, model, screen -> viewModel.saveAi(key, model, screen); showAi = false },
                    onRemoveKey = { viewModel.removeAiKey(); showAi = false },
                    onDismiss = { showAi = false }
                )
            }

            SectionLabel("Terminal", Modifier.padding(top = 12.dp))
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    TerminalAppearanceControls(
                        prefs = prefs,
                        onTheme = { viewModel.setTheme(it) },
                        onFontSize = { viewModel.setFontSize(it) },
                        onCursorStyle = { viewModel.setCursorStyle(it) },
                        onCursorBlink = { viewModel.setCursorBlink(it) }
                    )
                }
                HorizontalDivider()
                SettingsRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Command suggestions",
                    subtitle = "Offers commands, options and your own past commands above the keyboard " +
                        "while you type at a shell prompt. A tap types the rest.",
                    onClick = { viewModel.setCommandSuggestions(!prefs.commandSuggestions) },
                    trailing = {
                        Switch(checked = prefs.commandSuggestions, onCheckedChange = { viewModel.setCommandSuggestions(it) })
                    }
                )
                HorizontalDivider()
                SettingsRow(
                    icon = Icons.Outlined.Psychology,
                    title = "AI suggestions",
                    subtitle = when {
                        !prefs.aiHasKey -> "Let Claude suggest your next command. Needs your Anthropic API key."
                        prefs.aiSuggestions -> "On, with ${AiModel.of(prefs.aiModel).label}. Tap to change the key, model or what is shared."
                        else -> "Off. Tap to change the key, model or what is shared."
                    },
                    onClick = { showAi = true },
                    trailing = {
                        Switch(
                            checked = prefs.aiSuggestions,
                            onCheckedChange = { on -> if (on && !prefs.aiHasKey) showAi = true else viewModel.setAiSuggestions(on) }
                        )
                    }
                )
                HorizontalDivider()
                SettingsRow(
                    icon = Icons.Outlined.Keyboard,
                    title = "Keyboard suggestions",
                    subtitle = "Shows your keyboard's word suggestions while you type in the terminal. " +
                        "Nothing is corrected unless you tap a suggestion.",
                    onClick = { viewModel.setKeyboardSuggestions(!prefs.keyboardSuggestions) },
                    trailing = {
                        Switch(checked = prefs.keyboardSuggestions, onCheckedChange = { viewModel.setKeyboardSuggestions(it) })
                    }
                )
            }

            SectionLabel("Security", Modifier.padding(top = 12.dp))
            PanelCard(Modifier.fillMaxWidth()) {
                val lockOn = prefs.biometricEnabled && bioAvailable
                SettingsRow(
                    icon = Icons.Outlined.Fingerprint,
                    title = "Lock the app",
                    subtitle = if (bioAvailable) "Ask for fingerprint, face or screen lock when the app opens."
                    else "Set up a screen lock on this device to use this.",
                    onClick = if (bioAvailable) ({ viewModel.setBiometric(!lockOn) }) else null,
                    trailing = {
                        Switch(checked = lockOn, onCheckedChange = { viewModel.setBiometric(it) }, enabled = bioAvailable)
                    }
                )
                if (lockOn) {
                    HorizontalDivider(color = Line)
                    Column(Modifier.padding(16.dp)) {
                        Text("Lock again after being away for", style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                0L to "Only when reopened",
                                60_000L to "1 min",
                                5 * 60_000L to "5 min",
                                15 * 60_000L to "15 min",
                                60 * 60_000L to "1 hour"
                            ).forEach { (ms, label) ->
                                FilterChip(
                                    selected = ms == prefs.autoLockMs,
                                    onClick = { viewModel.setAutoLockMs(ms) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = Line)
                SettingsRow(
                    icon = Icons.Outlined.History,
                    title = "Clear command history",
                    subtitle = "Forget the commands remembered for search.",
                    onClick = { confirmClearHistory = true },
                    trailing = { Chevron() }
                )
            }

            SectionLabel("Keys and backup", Modifier.padding(top = 12.dp))
            PanelCard(Modifier.fillMaxWidth()) {
                SettingsRow(
                    Icons.Outlined.VpnKey, "SSH keys", "Create, import, share and export key pairs.",
                    onClick = onManageKeys, trailing = { Chevron() }
                )
                HorizontalDivider(color = Line)
                SettingsRow(
                    Icons.Outlined.Upload, "Export hosts", "Save your host list to a file.",
                    onClick = { exportLauncher.launch("ssh-hosts.json") }, trailing = { Chevron() }
                )
                HorizontalDivider(color = Line)
                SettingsRow(
                    Icons.Outlined.Download, "Import hosts", "Add hosts from an exported file.",
                    onClick = { importLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
                    trailing = { Chevron() }
                )
            }

            SectionLabel("Developer", Modifier.padding(top = 12.dp))
            PanelCard(Modifier.fillMaxWidth()) {
                SettingsRow(
                    icon = Icons.Outlined.BugReport,
                    title = "Inspect the tunnel browser",
                    subtitle = "Lets desktop Chrome (chrome://inspect) debug pages opened through a tunnel.",
                    onClick = { viewModel.setWebDebug(!prefs.webDebugEnabled) },
                    trailing = { Switch(checked = prefs.webDebugEnabled, onCheckedChange = { viewModel.setWebDebug(it) }) }
                )
                HorizontalDivider(color = Line)
                SettingsRow(
                    icon = Icons.Outlined.Info,
                    title = "Pocket SSH $version",
                    subtitle = "Hosts, keys and saved logins never leave this device unless you export them."
                )
            }
        }
    }

    if (confirmClearHistory) {
        ConfirmDialog(
            title = "Clear command history?",
            message = "Every remembered command is removed from this device. Snippets are kept.",
            confirmLabel = "Clear history",
            onConfirm = { viewModel.clearHistory(); confirmClearHistory = false },
            onDismiss = { confirmClearHistory = false }
        )
    }

    pendingExportUri?.let { uri ->
        PassphraseDialog(
            title = "Protect the export",
            help = "With a passphrase, saved passwords are included and encrypted. " +
                "Without one, only addresses and options are exported.",
            confirm = "Export",
            onDismiss = { pendingExportUri = null },
            onConfirm = { pass -> viewModel.exportTo(uri, pass); pendingExportUri = null }
        )
    }

    pendingImportUri?.let { uri ->
        PassphraseDialog(
            title = "Import hosts",
            help = "Enter the passphrase the file was exported with, or leave it empty if there was none.",
            confirm = "Import",
            onDismiss = { pendingImportUri = null },
            onConfirm = { pass -> viewModel.importFrom(uri, pass); pendingImportUri = null }
        )
    }
}

@Composable
private fun Chevron() {
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PassphraseDialog(
    title: String,
    help: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(help, style = MaterialTheme.typography.bodyMedium)
                SecretField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = "Passphrase (optional)",
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = { Button(onClick = { onConfirm(passphrase) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
