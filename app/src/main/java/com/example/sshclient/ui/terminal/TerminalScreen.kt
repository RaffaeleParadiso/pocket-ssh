package com.example.sshclient.ui.terminal

import com.example.sshclient.ui.components.AiSettingsDialog
import com.example.sshclient.ai.AiModel
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Link
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sshclient.ssh.CommandResult
import com.example.sshclient.ui.IncomingUriRouter
import com.example.sshclient.ui.components.HostKeyDialog
import com.example.sshclient.ui.components.LinkStatus
import com.example.sshclient.ui.components.StatusLed
import com.example.sshclient.ui.components.copyToClipboard
import com.example.sshclient.ui.palette.CommandPaletteSheet
import com.example.sshclient.ui.snippets.SnippetsSheet
import com.example.sshclient.ui.theme.Ink1
import com.example.sshclient.ui.theme.Ink2
import com.example.sshclient.ui.theme.Ink3
import com.example.sshclient.ui.theme.Ink4
import com.example.sshclient.ui.theme.LedBlue
import com.example.sshclient.ui.theme.LedGreen
import com.example.sshclient.ui.theme.Line
import com.example.sshclient.ui.theme.Mono
import com.example.sshclient.ui.theme.MonoSmall
import com.example.sshclient.ui.theme.TerminalTokens
import com.example.sshclient.ui.theme.TextLow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun toCtrlCode(c: Char): String? {
    val upper = c.uppercaseChar()
    return when {
        upper in 'A'..'Z' -> (upper.code - 'A'.code + 1).toChar().toString()
        c == '@' || c == ' ' -> "\u0000"
        c == '[' -> "\u001B"
        c == '\\' -> "\u001C"
        c == ']' -> "\u001D"
        c == '^' -> "\u001E"
        c == '_' -> "\u001F"
        c == '?' -> "\u007F"
        else -> null
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TerminalScreen(
    profileId: Int,
    viewModel: TerminalViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onOpenSftp: () -> Unit = {},
    onOpenTunnels: () -> Unit = {},
    onOpenAgents: () -> Unit = {},
    onSwitchSession: (Int) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val aiBusy by viewModel.aiBusy.collectAsStateWithLifecycle()
    val aiProblem by viewModel.aiProblem.collectAsStateWithLifecycle()
    var showAi by remember { mutableStateOf(false) }
    // One tap turns the AI on or off; the first time it asks for the key.
    val toggleAi: () -> Unit = {
        if (!prefs.aiHasKey) showAi = true else viewModel.setAiSuggestions(!prefs.aiSuggestions)
    }
    val toastContext = LocalContext.current
    LaunchedEffect(aiProblem) {
        aiProblem?.let {
            Toast.makeText(toastContext, "AI suggestions: $it", Toast.LENGTH_LONG).show()
            viewModel.clearAiProblem()
        }
    }
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val execBusy by viewModel.execBusy.collectAsStateWithLifecycle()
    val execResult by viewModel.execResult.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // A tapped web address, and the list behind "Links on screen".
    var linkToOpen by remember { mutableStateOf<String?>(null) }
    var linkList by remember { mutableStateOf<List<String>?>(null) }
    var showSnippets by remember { mutableStateOf(false) }
    var showPalette by remember { mutableStateOf(false) }
    var showCtrlPicker by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showExec by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    var showSymbols by rememberSaveable { mutableStateOf(false) }
    var ctrlArmed by remember { mutableStateOf(false) }
    var altArmed by remember { mutableStateOf(false) }
    var selectionText by remember { mutableStateOf("") }
    // Screen row the selection starts on (-1 when unknown).
    var selectionTopRow by remember { mutableStateOf(-1) }
    var atBottom by remember { mutableStateOf(true) }

    val controller = remember { TerminalWebViewController() }

    val saveTranscript = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            controller.getTranscript { text ->
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                }.isSuccess
                Toast.makeText(context, if (ok) "Transcript saved" else "Could not save transcript", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val pickScript = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.runScript(uri)
            showExec = true
        }
    }

    LaunchedEffect(profileId) { viewModel.connect() }

    androidx.lifecycle.compose.LifecycleResumeEffect(profileId) {
        viewModel.setInFront(true)
        onPauseOrDispose { viewModel.setInFront(false) }
    }

    LaunchedEffect(prefs, controller) {
        controller.awaitReady()
        controller.applyPrefs(prefs)
    }

    // Nothing can be typed into a session that is not up; get the
    // keyboard out of the way of the message.
    val interactive = state.isConnected
    LaunchedEffect(interactive) {
        if (!interactive) controller.hideKeyboard()
    }

    // Typed input, with the sticky CTRL / ALT modifiers applied to the
    // next single key.
    val sendTyped: (String) -> Unit = { data ->
        // Like any terminal: typing while scrolled back returns to the prompt.
        if (!atBottom) controller.scrollToBottom()
        var out = data
        if (data.length == 1) {
            if (ctrlArmed) { out = toCtrlCode(data[0]) ?: data; ctrlArmed = false }
            if (altArmed) { out = "\u001b$out"; altArmed = false }
        }
        viewModel.send(out)
    }

    val paste: () -> Unit = {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        val text = (0 until (clip?.itemCount ?: 0))
            .mapNotNull { clip?.getItemAt(it)?.coerceToText(context)?.toString() }
            .joinToString("")
        if (text.isNotEmpty()) viewModel.send(text)
        else Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
    }

    val status = when {
        state.isConnected -> LinkStatus.Connected
        state.isReconnecting -> LinkStatus.Reconnecting
        state.isConnecting -> LinkStatus.Connecting
        state.error != null -> LinkStatus.Failed
        else -> LinkStatus.Idle
    }
    val title = state.title.ifBlank { state.profileLabel.ifBlank { "Terminal" } }

    Surface(color = Ink1, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            // Make room for the keyboard in one step, at the size it will
            // have when its slide ends, instead of following the slide frame
            // by frame. Following it resized the terminal page on every
            // frame, which is what made opening and closing the keyboard
            // crawl.
            .windowInsetsPadding(WindowInsets.imeAnimationTarget)
    ) {
        // ── Toolbar ─────────────────────────────────────────────────────
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to hosts", tint = TerminalTokens.ToolbarIcon)
            }
            Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sub = when {
                    state.isReconnecting -> "Reconnecting…"
                    state.isConnecting -> "Connecting…"
                    state.isConnected || state.profileLabel.isNotBlank() ->
                        state.profileLabel + if (state.port != 22) ":${state.port}" else ""
                    else -> ""
                }
                if (sub.isNotEmpty()) {
                    Text(
                        sub, style = MaterialTheme.typography.bodySmall,
                        color = if (status == LinkStatus.Connected) MaterialTheme.colorScheme.onSurfaceVariant else status.color,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (sessions.size > 1) {
                SessionSwitcher(sessions = sessions, currentId = profileId, onPick = onSwitchSession)
            }
            // Always one tap away, keyboard open or not.
            IconButton(onClick = paste, enabled = interactive) {
                Icon(Icons.Default.ContentPaste, "Paste", tint = TerminalTokens.ToolbarIcon)
            }
            Box {
                var menu by remember { mutableStateOf(false) }
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Default.MoreVert, "More", tint = TerminalTokens.ToolbarIcon)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    MenuItem("Snippets", Icons.Default.Code) { menu = false; showSnippets = true }
                    MenuItem("Search commands", Icons.Default.Search) { menu = false; showPalette = true }
                    MenuItem("Run a command…", Icons.Default.PlayArrow) { menu = false; showExec = true }
                    MenuItem("Run a script from this device…", Icons.Default.UploadFile) {
                        menu = false
                        pickScript.launch(arrayOf("*/*"))
                    }
                    MenuItem("Find in output", Icons.Default.Search) { menu = false; showSearch = true }
                    MenuItem(
                        if (prefs.aiSuggestions) "AI suggestions: on" else "AI suggestions: off",
                        Icons.Outlined.Psychology
                    ) { menu = false; toggleAi() }
                    MenuItem("AI suggestion settings", Icons.Default.Tune) { menu = false; showAi = true }
                    MenuItem("Links on screen", Icons.Default.Link) {
                        menu = false
                        controller.getLinks { linkList = it }
                    }
                    HorizontalDivider()
                    MenuItem("Files (SFTP)", Icons.Default.Folder) { menu = false; onOpenSftp() }
                    MenuItem("Tunnels", Icons.Default.SwapHoriz) { menu = false; onOpenTunnels() }
                    MenuItem("Agents", Icons.Outlined.SmartToy) { menu = false; onOpenAgents() }
                    HorizontalDivider()
                    MenuItem("Appearance", Icons.Default.Tune) { menu = false; showSettings = true }
                    MenuItem(if (showSymbols) "Hide more keys" else "Show more keys", Icons.Default.Keyboard) {
                        menu = false; showSymbols = !showSymbols
                    }
                    HorizontalDivider()
                    MenuItem("Share session…", Icons.Default.GroupAdd) { menu = false; showShare = true }
                    MenuItem("Save transcript…", Icons.Default.Save) {
                        menu = false
                        saveTranscript.launch("ssh-${title.replace(Regex("[^A-Za-z0-9._-]"), "_")}.txt")
                    }
                    MenuItem("Share transcript", Icons.Default.Share) {
                        menu = false
                        controller.getTranscript { text ->
                            // Intents cannot carry unlimited text; keep the most recent part.
                            val body = if (text.length > 200_000) text.takeLast(200_000) else text
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, body)
                            }
                            runCatching { context.startActivity(Intent.createChooser(intent, "Share transcript")) }
                        }
                    }
                    HorizontalDivider()
                    MenuItem("Disconnect", Icons.Default.PowerSettingsNew, MaterialTheme.colorScheme.error) {
                        menu = false
                        viewModel.disconnect()
                        onBack()
                    }
                }
            }
        }

        if (showSearch) {
            FindBar(
                onPrev = { controller.findPrev(it) },
                onNext = { controller.findNext(it) },
                onClose = {
                    showSearch = false
                    controller.clearSearch()
                    controller.scrollToBottom()
                }
            )
        }

        // ── Terminal + overlays ─────────────────────────────────────────
        Box(modifier = Modifier.weight(1f).fillMaxWidth().background(TerminalTokens.Background)) {
            TerminalWebView(
                output = viewModel.output,
                onInput = sendTyped,
                onResize = { cols, rows -> viewModel.onResize(cols, rows) },
                controller = controller,
                onSelectionChange = { text, topRow -> selectionText = text; selectionTopRow = topRow },
                onFontSizeChange = { viewModel.setFontSize(it) },
                onOpenUrl = { url -> linkToOpen = url },
                onScrollStateChange = { atBottom = it },
                onCursorLine = { viewModel.onCursorLine(it) },
                onScreenTail = { viewModel.onScreenTail(it) },
                modifier = Modifier.fillMaxSize()
            )

            // Reconnecting: keep the scrollback readable, say what is going on.
            androidx.compose.animation.AnimatedVisibility(
                visible = state.isReconnecting,
                enter = fadeIn(), exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Banner(
                    text = "Connection lost. Reconnecting" +
                        (if (state.reconnectAttempt > 1) " (attempt ${state.reconnectAttempt})" else "") + "…",
                    action = "Stop",
                    onAction = { viewModel.disconnect(); onBack() }
                )
            }

            // Selection actions.
            androidx.compose.animation.AnimatedVisibility(
                visible = selectionText.isNotEmpty() && !showSearch,
                enter = fadeIn() + scaleIn(initialScale = 0.9f),
                exit = fadeOut() + scaleOut(targetScale = 0.9f),
                // At the top, away from the most recent lines people usually
                // select; at the bottom when the selection itself is up there.
                modifier = if (selectionTopRow in 0..3) Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)
                else Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
            ) {
                Surface(
                    shape = CircleShape, color = Ink3, border = BorderStroke(1.dp, Line),
                    shadowElevation = 6.dp
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                        TextButton(onClick = {
                            copyToClipboard(context, "terminal", selectionText, "Copied")
                            controller.clearSelection()
                        }) {
                            Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy")
                        }
                        TextButton(onClick = { controller.clearSelection(); paste() }) { Text("Paste") }
                        TextButton(onClick = { controller.selectAll() }) { Text("Select all") }
                        IconButton(onClick = { controller.clearSelection() }) {
                            Icon(Icons.Default.Close, "Clear selection", Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Jump back to the live prompt after scrolling up.
            androidx.compose.animation.AnimatedVisibility(
                visible = !atBottom && selectionText.isEmpty() && !showSearch,
                enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut(),
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)
            ) {
                Surface(
                    onClick = { controller.scrollToBottom() },
                    shape = CircleShape, color = Ink3, border = BorderStroke(1.dp, Line),
                    shadowElevation = 6.dp
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowDown, "Jump to latest output",
                        modifier = Modifier.padding(8.dp).size(24.dp)
                    )
                }
            }

            when {
                state.isReconnecting -> Unit
                state.isConnecting -> StatusOverlay {
                    CircularProgressIndicator(strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(16.dp))
                    Text("Connecting to $title", style = MaterialTheme.typography.titleMedium)
                    if (state.profileLabel.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(state.profileLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(16.dp))
                    TextButton(onClick = { viewModel.disconnect(); onBack() }) { Text("Cancel") }
                }
                state.ended -> StatusOverlay {
                    Icon(Icons.Outlined.TaskAlt, null, tint = LedGreen, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("Session ended", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "The remote shell closed.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { viewModel.disconnect(); onBack() }) { Text("Close") }
                        Button(onClick = { viewModel.connect() }) { Text("Connect again") }
                    }
                }
                state.error != null && !state.isConnected -> StatusOverlay {
                    Icon(Icons.Outlined.CloudOff, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("Not connected", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    SelectionContainer {
                        Text(
                            state.error.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { viewModel.disconnect(); onBack() }) { Text("Close") }
                        Button(onClick = { viewModel.connect() }) { Text("Try again") }
                    }
                }
            }
        }

        // ── Suggestions for the command being typed ─────────────────────
        if ((suggestions.isNotEmpty() || aiBusy) && interactive) {
            HorizontalDivider(color = Line)
            SuggestionStrip(
                suggestions = suggestions,
                aiOn = prefs.aiSuggestions,
                aiBusy = aiBusy,
                onToggleAi = toggleAi,
                onAiSettings = { showAi = true }
            ) { s ->
                if (!atBottom) controller.scrollToBottom()
                viewModel.acceptSuggestion(s)
            }
        }

        // ── Extra keys ──────────────────────────────────────────────────
        HorizontalDivider(color = Line)
        KeyPad(
            ctrlArmed = ctrlArmed,
            altArmed = altArmed,
            moreOpen = showSymbols,
            onToggleCtrl = { ctrlArmed = !ctrlArmed },
            onCtrlPicker = { showCtrlPicker = true },
            onToggleAlt = { altArmed = !altArmed },
            onToggleMore = { showSymbols = !showSymbols },
            onPaste = paste,
            onKey = { seq ->
                if (!atBottom) controller.scrollToBottom()
                // Named keys ignore sticky CTRL; ALT prefixes them the way
                // a hardware Alt would.
                if (altArmed) { viewModel.send("\u001b$seq"); altArmed = false } else viewModel.send(seq)
                ctrlArmed = false
            },
            onChar = sendTyped
        )
    }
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

    linkToOpen?.let { url ->
        LinkDialog(
            url = url,
            onOpen = {
                linkToOpen = null
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            },
            onCopy = { copyToClipboard(context, "Link", url, "Link copied"); linkToOpen = null },
            onDismiss = { linkToOpen = null }
        )
    }

    linkList?.let { links ->
        LinkListDialog(
            links = links,
            onPick = { linkList = null; linkToOpen = it },
            onDismiss = { linkList = null }
        )
    }

    if (showSnippets) {
        SnippetsSheet(
            onDismiss = { showSnippets = false },
            onCommandReady = { cmd ->
                viewModel.send(cmd)
                showSnippets = false
            }
        )
    }

    if (showPalette) {
        CommandPaletteSheet(
            onDismiss = { showPalette = false },
            onPickProfile = { p -> showPalette = false; onSwitchSession(p.id) },
            // Inserted without pressing Enter, so it can be edited first.
            onPickSnippet = { s -> showPalette = false; viewModel.send(s.command) },
            onPickHistory = { h -> showPalette = false; viewModel.send(h.command) }
        )
    }

    if (showCtrlPicker) {
        CtrlPickerDialog(
            onDismiss = { showCtrlPicker = false },
            onPick = { seq ->
                viewModel.send(seq)
                ctrlArmed = false
                showCtrlPicker = false
            }
        )
    }

    state.pendingPrompt?.let { prompt ->
        HostKeyDialog(
            prompt = prompt,
            onTrust = { viewModel.resolvePrompt(true) },
            onReject = { viewModel.resolvePrompt(false) },
            onForget = { viewModel.forgetHostKeyAndRetry() }
        )
    }

    if (showSettings) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { showSettings = false }, sheetState = sheetState) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
                Text("Appearance", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                TerminalAppearanceControls(
                    prefs = prefs,
                    onTheme = { viewModel.setTheme(it) },
                    onFontSize = { viewModel.setFontSize(it) },
                    onCursorStyle = { viewModel.setCursorStyle(it) },
                    onCursorBlink = { viewModel.setCursorBlink(it) }
                )
            }
        }
    }

    if (showExec) {
        ExecDialog(
            busy = execBusy,
            result = execResult,
            onRun = { viewModel.runExec(it) },
            onClose = {
                viewModel.cancelExec()
                showExec = false
            }
        )
    }

    if (showShare && state.host.isNotBlank()) {
        ShareSessionDialog(
            host = state.host, port = state.port, username = state.username,
            onDismiss = { showShare = false }
        )
    }
}

/* ── Toolbar pieces ────────────────────────────────────────────────── */

@Composable
private fun MenuItem(
    label: String,
    icon: ImageVector,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(label, color = tint) },
        leadingIcon = {
            Icon(icon, null, tint = if (tint == MaterialTheme.colorScheme.onSurface) MaterialTheme.colorScheme.onSurfaceVariant else tint)
        },
        onClick = onClick
    )
}

@Composable
private fun SessionSwitcher(sessions: List<SessionTab>, currentId: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { open = true },
            shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Outlined.Layers, "Switch session", Modifier.size(16.dp), tint = TerminalTokens.ToolbarIcon)
                Spacer(Modifier.width(6.dp))
                Text("${sessions.size}", style = MaterialTheme.typography.labelLarge)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            sessions.forEach { s ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!s.isConnected) {
                                Text(
                                    "Connecting…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    trailingIcon = {
                        if (s.profileId == currentId) Icon(Icons.Default.Check, null, Modifier.size(18.dp))
                    },
                    onClick = { open = false; onPick(s.profileId) }
                )
            }
        }
    }
}

@Composable
private fun Banner(text: String, action: String, onAction: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.small,
        modifier = Modifier.padding(12.dp).fillMaxWidth(), shadowElevation = 6.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp)) {
            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
private fun StatusOverlay(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = MaterialTheme.shapes.large, color = Ink2, border = BorderStroke(1.dp, Line),
            modifier = Modifier.padding(24.dp).widthIn(max = 420.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 24.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = content
            )
        }
    }
}

@Composable
private fun FindBar(onPrev: (String) -> Unit, onNext: (String) -> Unit, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, bottom = 6.dp)
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Find in output") },
            singleLine = true,
            textStyle = MonoSmall.copy(color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) onPrev(query) }),
            modifier = Modifier.weight(1f).focusRequester(focus)
        )
        IconButton(onClick = { if (query.isNotBlank()) onPrev(query) }) {
            Icon(Icons.Default.KeyboardArrowUp, "Previous match")
        }
        IconButton(onClick = { if (query.isNotBlank()) onNext(query) }) {
            Icon(Icons.Default.KeyboardArrowDown, "Next match")
        }
        IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close find") }
    }
}

/* ── Extra keys ────────────────────────────────────────────────────── */

/*
 * The pad is a fixed grid, never a scrolling strip, so every key is
 * always in the same place under the thumb:
 *
 *   ESC   /    |    -    HOME   ↑    END   PGUP
 *   TAB  CTRL  ALT  ···   ←     ↓     →    PGDN
 *
 * Left half: what a phone keyboard lacks for a shell (escape, tab, the
 * modifiers, the three symbols typed most). Right half: navigation, with
 * the arrows in the usual inverted T. "···" opens a drawer above the pad
 * with paste, the common Ctrl shortcuts and the remaining symbols.
 */

private const val K_ESC = "\u001b"
private const val K_TAB = "\t"
private const val K_UP = "\u001b[A"
private const val K_DOWN = "\u001b[B"
private const val K_RIGHT = "\u001b[C"
private const val K_LEFT = "\u001b[D"
private const val K_HOME = "\u001b[H"
private const val K_END = "\u001b[F"
private const val K_PGUP = "\u001b[5~"
private const val K_PGDN = "\u001b[6~"

private val DRAWER_KEYS = listOf(
    "^C" to "\u0003", "^D" to "\u0004", "^Z" to "\u001a", "^L" to "\u000c", "^R" to "\u0012",
    "DEL" to "\u001b[3~",
)
private val DRAWER_SYMBOLS = listOf(
    "~", "_", "\\", "$", "*", "&", "'", "\"", "`", "<", ">", "=", "+", "#", "@", "!", "?",
    "{", "}", "[", "]", "(", ")", ";", ":", "%", "^"
)

private enum class KeyTone { Plain, Nav }

@Composable
private fun KeyPad(
    ctrlArmed: Boolean,
    altArmed: Boolean,
    moreOpen: Boolean,
    onToggleCtrl: () -> Unit,
    onCtrlPicker: () -> Unit,
    onToggleAlt: () -> Unit,
    onToggleMore: () -> Unit,
    onPaste: () -> Unit,
    /** A named key: sends an escape sequence. */
    onKey: (String) -> Unit,
    /** A printable character: goes through the sticky CTRL / ALT like typed text. */
    onChar: (String) -> Unit
) {
    val gap = 5.dp
    Column(
        modifier = Modifier.fillMaxWidth().background(Ink1).padding(horizontal = gap, vertical = gap),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        AnimatedVisibility(visible = moreOpen) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                KeyCap("PASTE", Modifier.defaultMinSize(minWidth = 64.dp), onPress = onPaste)
                DRAWER_KEYS.forEach { (label, seq) ->
                    KeyCap(label, Modifier.defaultMinSize(minWidth = 46.dp)) { onKey(seq) }
                }
                DRAWER_SYMBOLS.forEach { s ->
                    KeyCap(s, Modifier.defaultMinSize(minWidth = 42.dp)) { onChar(s) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            val cell = Modifier.weight(1f)
            KeyCap("ESC", cell) { onKey(K_ESC) }
            KeyCap("/", cell) { onChar("/") }
            KeyCap("|", cell) { onChar("|") }
            KeyCap("-", cell) { onChar("-") }
            KeyCap("HOME", cell, tone = KeyTone.Nav) { onKey(K_HOME) }
            KeyCap("↑", cell, tone = KeyTone.Nav, repeat = true, icon = Icons.Default.KeyboardArrowUp) { onKey(K_UP) }
            KeyCap("END", cell, tone = KeyTone.Nav) { onKey(K_END) }
            KeyCap("PGUP", cell, tone = KeyTone.Nav, repeat = true) { onKey(K_PGUP) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            val cell = Modifier.weight(1f)
            KeyCap("TAB", cell) { onKey(K_TAB) }
            KeyCap("CTRL", cell, active = ctrlArmed, onLongPress = onCtrlPicker, onPress = onToggleCtrl)
            KeyCap("ALT", cell, active = altArmed, onPress = onToggleAlt)
            KeyCap("More keys", cell, active = moreOpen, icon = Icons.Default.MoreHoriz, onPress = onToggleMore)
            KeyCap("←", cell, tone = KeyTone.Nav, repeat = true, icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft) { onKey(K_LEFT) }
            KeyCap("↓", cell, tone = KeyTone.Nav, repeat = true, icon = Icons.Default.KeyboardArrowDown) { onKey(K_DOWN) }
            KeyCap("→", cell, tone = KeyTone.Nav, repeat = true, icon = Icons.AutoMirrored.Filled.KeyboardArrowRight) { onKey(K_RIGHT) }
            KeyCap("PGDN", cell, tone = KeyTone.Nav, repeat = true) { onKey(K_PGDN) }
        }
    }
}

/**
 * One key. A tap sends once; with [repeat] the key auto-repeats while
 * held; [onLongPress] gives a key a second function.
 */
@Composable
private fun KeyCap(
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    repeat: Boolean = false,
    tone: KeyTone = KeyTone.Plain,
    icon: ImageVector? = null,
    onLongPress: (() -> Unit)? = null,
    onPress: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val press by rememberUpdatedState(onPress)
    val longPress by rememberUpdatedState(onLongPress)
    var down by remember { mutableStateOf(false) }

    val bg = when {
        active -> MaterialTheme.colorScheme.primary
        down -> Ink4
        tone == KeyTone.Nav -> Ink3
        else -> TerminalTokens.KeyBg
    }
    val fg = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .pointerInput(repeat) {
                detectTapGestures(
                    onPress = {
                        down = true
                        var fired = false
                        val held = scope.launch {
                            if (repeat) {
                                delay(380)
                                while (true) {
                                    fired = true
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    press()
                                    delay(55)
                                }
                            } else if (longPress != null) {
                                delay(450)
                                fired = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                longPress?.invoke()
                            }
                        }
                        val released = tryAwaitRelease()
                        held.cancel()
                        down = false
                        if (released && !fired) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            press()
                        }
                    }
                )
            }
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(24.dp))
        } else {
            Text(
                label,
                fontFamily = Mono,
                fontSize = when {
                    label.length == 1 -> 18.sp
                    label.length >= 4 -> 11.5.sp
                    else -> 13.sp
                },
                fontWeight = FontWeight.SemiBold,
                letterSpacing = if (label.length >= 3) 0.3.sp else 0.sp,
                color = fg,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/* ── Command suggestions ───────────────────────────────────────────── */

/**
 * One row of things to type next; a tap types the rest of that one. The
 * button at its start turns AI suggestions on and off (hold it for the
 * settings), and turns into a spinner while the AI is being asked.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SuggestionStrip(
    suggestions: List<Suggestion>,
    aiOn: Boolean,
    aiBusy: Boolean,
    onToggleAi: () -> Unit,
    onAiSettings: () -> Unit,
    onPick: (Suggestion) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().background(TerminalTokens.ToolbarBg),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.padding(start = 4.dp).size(44.dp).clip(CircleShape)
                .combinedClickable(onClick = onToggleAi, onLongClick = onAiSettings),
            contentAlignment = Alignment.Center
        ) {
            if (aiBusy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(
                Icons.Outlined.Psychology,
                if (aiOn) "AI suggestions are on. Tap to turn off." else "AI suggestions are off. Tap to turn on.",
                tint = if (aiOn) MaterialTheme.colorScheme.primary else TerminalTokens.ToolbarIcon,
                modifier = Modifier.size(22.dp)
            )
        }
        LazyRow(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(suggestions, key = { it.insert }) { s ->
                Surface(
                    onClick = { onPick(s) },
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        if (s.fromAi) {
                            Icon(
                                Icons.Outlined.Psychology, "Suggested by the AI",
                                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            s.label,
                            style = MonoSmall.copy(fontSize = 14.sp),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 260.dp)
                        )
                    }
                }
            }
        }
    }
}

/* ── Dialogs ───────────────────────────────────────────────────────── */

/** A web address from the terminal, shown in full, to open or copy. */
@Composable
private fun LinkDialog(url: String, onOpen: () -> Unit, onCopy: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open this link?") },
        text = {
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                SelectionContainer {
                    Text(
                        url, style = MonoSmall, color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()).padding(12.dp)
                    )
                }
            }
        },
        confirmButton = { Button(onClick = onOpen) { Text("Open in browser") } },
        dismissButton = { TextButton(onClick = onCopy) { Text("Copy") } }
    )
}

@Composable
private fun LinkListDialog(links: List<String>, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Links on screen") },
        text = {
            if (links.isEmpty()) {
                Text("No web address in the recent output.")
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    links.forEachIndexed { i, link ->
                        if (i > 0) HorizontalDivider()
                        Text(
                            link, style = MonoSmall, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clickable { onPick(link) }.padding(vertical = 12.dp)
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun CtrlPickerDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Send Ctrl +") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "C interrupts, D ends input, Z suspends, R searches the history.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                val keys = ('A'..'Z').map { it.toString() } + listOf("@", "[", "\\", "]", "^", "_", "?")
                keys.chunked(7).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { k ->
                            Surface(
                                onClick = { onPick(toCtrlCode(k[0]) ?: k) },
                                color = Ink3, shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(k, fontFamily = Mono, fontSize = 14.sp)
                                }
                            }
                        }
                        repeat(7 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun ExecDialog(
    busy: Boolean,
    result: CommandResult?,
    onRun: (String) -> Unit,
    onClose: () -> Unit
) {
    var command by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Run a command") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Runs outside the terminal and shows the output here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it },
                    label = { Text("Command") },
                    placeholder = { Text("uptime") },
                    textStyle = MonoSmall.copy(color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { if (command.isNotBlank() && !busy) onRun(command) }),
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (result != null) {
                    val text = (result.stdout +
                        (if (result.stderr.isNotBlank()) "\n${result.stderr}" else "")).trim().ifBlank { "(no output)" }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (result.exitCode == 0) "Finished" else "Exit code ${result.exitCode}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (result.exitCode == 0) LedGreen else MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { copyToClipboard(context, "output", text) }) { Text("Copy output") }
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small, color = Color.Black,
                        border = BorderStroke(1.dp, Line),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)
                    ) {
                        SelectionContainer {
                            Text(
                                text, style = MonoSmall, color = Color(0xFFD6DBE4),
                                modifier = Modifier
                                    .verticalScroll(rememberScrollState())
                                    .horizontalScroll(rememberScrollState())
                                    .padding(10.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onRun(command) }, enabled = command.isNotBlank() && !busy) { Text("Run") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(if (busy) "Stop" else "Close") } }
    )
}

@Composable
private fun ShareSessionDialog(host: String, port: Int, username: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val portPart = if (port == 22) "" else ":$port"
    val display = "ssh://$username@$host$portPart"
    val joinUri = display + "?autorun=" + Uri.encode(IncomingUriRouter.SHARED_TMUX_COMMAND)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share session") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Opening this link on another device with this app connects to the same host " +
                        "and joins a shared tmux session. The other person still needs their own " +
                        "login for the host; no password is included.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(shape = MaterialTheme.shapes.small, color = Ink3, modifier = Modifier.fillMaxWidth()) {
                    Text(display, style = MonoSmall, modifier = Modifier.padding(10.dp))
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, joinUri)
                }
                runCatching { ctx.startActivity(Intent.createChooser(intent, "Share session link")) }
            }) { Text("Share link") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { copyToClipboard(ctx, "ssh link", joinUri, "Link copied") }) { Text("Copy") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}
