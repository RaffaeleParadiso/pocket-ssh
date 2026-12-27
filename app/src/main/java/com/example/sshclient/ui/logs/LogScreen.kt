package com.example.sshclient.ui.logs

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sshclient.data.prefs.LogSource
import com.example.sshclient.ui.components.AppTopBar
import com.example.sshclient.ui.components.EmptyState
import com.example.sshclient.ui.components.PanelCard
import com.example.sshclient.ui.components.SectionLabel
import com.example.sshclient.ui.components.copyToClipboard
import com.example.sshclient.ui.theme.LedYellow
import com.example.sshclient.ui.theme.MonoBody
import com.example.sshclient.ui.theme.MonoSmall
import kotlinx.coroutines.launch

@Composable
fun LogScreen(
    onBack: () -> Unit,
    onOpenTerminal: () -> Unit,
    viewModel: LogViewModel = hiltViewModel()
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val feed = ui.feed
    val context = LocalContext.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }

    // Back closes the search first, then the log (to the list of sources),
    // and only then leaves the screen.
    BackHandler(enabled = feed.source != null) {
        if (searching) { searching = false; query = "" } else viewModel.close()
    }

    val shown = remember(feed.lines, query) {
        val q = query.trim()
        if (q.isEmpty()) feed.lines else feed.lines.filter { it.text.contains(q, ignoreCase = true) }
    }

    Scaffold(
        topBar = {
            Column {
                AppTopBar(
                    title = "Logs",
                    subtitle = feed.source?.title ?: ui.hostName.ifBlank { null },
                    onBack = { if (feed.source != null) { searching = false; query = ""; viewModel.close() } else onBack() },
                    actions = {
                        if (feed.source != null) {
                            if (!feed.ended && feed.error == null) {
                                IconButton(onClick = { viewModel.setPaused(!feed.paused) }) {
                                    Icon(
                                        if (feed.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                        if (feed.paused) "Resume" else "Pause"
                                    )
                                }
                            }
                            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                                Icon(
                                    if (searching) Icons.Default.Close else Icons.Default.Search,
                                    if (searching) "Close search" else "Search this log"
                                )
                            }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Copy what is shown") },
                                        onClick = {
                                            menu = false
                                            copyToClipboard(context, "Log", shown.joinToString("\n") { it.text }, "Log copied")
                                        }
                                    )
                                    DropdownMenuItem(text = { Text("Clear the screen") }, onClick = { menu = false; viewModel.clear() })
                                    DropdownMenuItem(
                                        text = { Text("Follow something else") },
                                        onClick = { menu = false; searching = false; query = ""; viewModel.close() }
                                    )
                                }
                            }
                        }
                    }
                )
                if (searching && feed.source != null) {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Show only lines containing…") },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus)
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize().imePadding()) {
            when {
                !ui.connected -> EmptyState(
                    icon = Icons.AutoMirrored.Outlined.Article,
                    title = "No session to this host",
                    message = "Logs are read through the host's open session. Connect first, then come back.",
                    actionLabel = "Open terminal",
                    onAction = onOpenTerminal
                )
                feed.source == null -> SourcePicker(
                    recents = ui.recents,
                    onOpen = { viewModel.open(it) },
                    onForget = { viewModel.forget(it) }
                )
                else -> LogList(
                    feed = feed,
                    shown = shown,
                    filtering = query.isNotBlank(),
                    onResume = { viewModel.setPaused(false) },
                    onRetry = { feed.source?.let { viewModel.open(it) } }
                )
            }
        }
    }
}

/* ── Choosing what to follow ───────────────────────────────────────── */

@Composable
private fun SourcePicker(recents: List<LogSource>, onOpen: (LogSource) -> Unit, onForget: (LogSource) -> Unit) {
    var kind by rememberSaveable { mutableStateOf(LogSource.Kind.FILE) }
    var value by rememberSaveable { mutableStateOf("") }
    val canOpen = kind == LogSource.Kind.SERVICE || value.isNotBlank()
    val submit = { if (canOpen) onOpen(LogSource(kind, value.trim())) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    val kinds = listOf(
                        LogSource.Kind.FILE to "File",
                        LogSource.Kind.SERVICE to "Service",
                        LogSource.Kind.COMMAND to "Command"
                    )
                    kinds.forEachIndexed { i, (k, label) ->
                        SegmentedButton(
                            selected = kind == k,
                            onClick = { kind = k },
                            shape = SegmentedButtonDefaults.itemShape(i, kinds.size),
                            icon = {}
                        ) { Text(label) }
                    }
                }
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = {
                        Text(
                            when (kind) {
                                LogSource.Kind.FILE -> "Path of the log file"
                                LogSource.Kind.SERVICE -> "Service name"
                                LogSource.Kind.COMMAND -> "Command that keeps printing"
                            }
                        )
                    },
                    placeholder = {
                        Text(
                            when (kind) {
                                LogSource.Kind.FILE -> "/var/log/syslog"
                                LogSource.Kind.SERVICE -> "nginx"
                                LogSource.Kind.COMMAND -> "docker logs -f --tail 200 web"
                            }
                        )
                    },
                    supportingText = {
                        Text(
                            when (kind) {
                                LogSource.Kind.FILE -> "Shows the last 200 lines, then new ones as they are written."
                                LogSource.Kind.SERVICE -> "Reads the systemd journal. Leave empty for the whole system."
                                LogSource.Kind.COMMAND -> "Runs on the host until you leave this screen."
                            }
                        )
                    },
                    textStyle = MonoBody.copy(color = MaterialTheme.colorScheme.onSurface),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Go, autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None
                    ),
                    keyboardActions = KeyboardActions(onGo = { submit() }),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(onClick = submit, enabled = canOpen, modifier = Modifier.fillMaxWidth()) { Text("Follow") }
            }
        }

        if (recents.isNotEmpty()) {
            SectionLabel("Recent", Modifier.padding(top = 12.dp))
            PanelCard(Modifier.fillMaxWidth()) {
                recents.forEachIndexed { i, s ->
                    if (i > 0) HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(s) }.padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                            Text(s.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                when (s.kind) {
                                    LogSource.Kind.FILE -> "File"
                                    LogSource.Kind.SERVICE -> "Service"
                                    LogSource.Kind.COMMAND -> "Command"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onForget(s) }) {
                            Icon(Icons.Default.Close, "Remove ${s.title} from recent", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/* ── The log itself ────────────────────────────────────────────────── */

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LogList(
    feed: LogFeed,
    shown: List<LogLine>,
    filtering: Boolean,
    onResume: () -> Unit,
    onRetry: () -> Unit
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Stays glued to the newest line until the reader scrolls away from it.
    var stick by remember { mutableStateOf(true) }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }
            .collect { (scrolling, more) -> if (scrolling) stick = !more }
    }
    LaunchedEffect(shown.lastOrNull()?.id, shown.size) {
        if (stick && shown.isNotEmpty()) listState.scrollToItem(shown.lastIndex)
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (shown.isEmpty()) {
                Text(
                    when {
                        filtering -> "No line contains that text."
                        feed.error != null || feed.ended -> "Nothing was printed."
                        else -> "Waiting for the first line…"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp)
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    items(shown, key = { it.id }) { line ->
                        Text(
                            line.text.ifEmpty { " " },
                            style = MonoSmall,
                            color = when (line.level) {
                                LogLine.Level.ERROR -> MaterialTheme.colorScheme.error
                                LogLine.Level.WARNING -> LedYellow
                                LogLine.Level.NORMAL -> MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.fillMaxWidth().combinedClickable(
                                onClick = {},
                                onLongClick = { copyToClipboard(context, "Log line", line.text, "Line copied") }
                            ).padding(vertical = 1.dp)
                        )
                    }
                }
            }
            if (!stick && shown.isNotEmpty()) {
                SmallFloatingActionButton(
                    onClick = { stick = true; scope.launch { listState.scrollToItem(shown.lastIndex) } },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
                ) { Icon(Icons.Default.KeyboardArrowDown, "Jump to the newest line") }
            }
        }

        // One line that says where things stand.
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.padding(start = 16.dp, end = 4.dp).height(48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val count = if (filtering) "${shown.size} of ${feed.lines.size} lines" else lines(feed.lines.size)
                Text(
                    when {
                        feed.error != null -> "Stopped: ${feed.error}"
                        feed.ended -> "The log ended, $count"
                        feed.paused && feed.held > 0 -> "Paused, ${lines(feed.held)} waiting"
                        feed.paused -> "Paused"
                        else -> "Following, $count"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (feed.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                when {
                    feed.error != null || feed.ended -> androidx.compose.material3.TextButton(onClick = onRetry) { Text("Follow again") }
                    feed.paused -> androidx.compose.material3.TextButton(onClick = onResume) { Text("Resume") }
                }
            }
        }
    }
}

private fun lines(n: Int) = if (n == 1) "1 line" else "%,d lines".format(n)
