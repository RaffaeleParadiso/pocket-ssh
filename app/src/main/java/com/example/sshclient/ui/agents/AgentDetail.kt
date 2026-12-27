package com.example.sshclient.ui.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sshclient.ssh.agents.AgentConversation
import com.example.sshclient.ssh.agents.AgentLine
import com.example.sshclient.ssh.agents.AgentSession
import kotlinx.coroutines.launch

/**
 * One agent, opened: what was said so far, anything it is waiting on,
 * and a box to write to it.
 */
@Composable
internal fun AgentDetail(
    session: AgentSession,
    conversation: AgentConversation?,
    outdated: Boolean,
    updating: Boolean,
    onUpdate: () -> Unit,
    sendingMessage: Boolean,
    onSend: (String) -> Unit,
    onInterrupt: () -> Unit,
    onOpenTerminal: () -> Unit,
    pending: @Composable () -> Unit
) {
    val items = conversation?.items.orEmpty()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Stays at the newest message until the reader scrolls away from it.
    var stick by remember { mutableStateOf(true) }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }
            .collect { (scrolling, more) -> if (scrolling) stick = !more }
    }
    // What the agent is waiting on is the last thing in the list, so it
    // scrolls with the conversation. Given a fixed place of its own it took
    // all the room left above the keyboard and pushed the message box out
    // of sight.
    val hasPending = session.pending != null
    val showsList = !outdated && conversation != null && (items.isNotEmpty() || hasPending)
    val lastIndex = items.size + (if (hasPending) 1 else 0) - 1
    LaunchedEffect(items.lastOrNull()?.k, items.size, session.pending?.id) {
        if (stick && lastIndex >= 0) listState.scrollToItem(lastIndex)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                outdated -> Notice(
                    "The helper on the host is older than this app expects, so it cannot show conversations yet.",
                    if (updating) "Updating…" else "Update", enabled = !updating, onAction = onUpdate
                )
                conversation == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
                }
                !showsList -> Notice(
                    if (conversation.found) "Nothing has been said in this session yet."
                    else "The host has no record of this session's conversation.",
                    null, enabled = false, onAction = {}
                )
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(items, key = { it.k }) { line -> Line(line) }
                    if (hasPending) item(key = "pending") { pending() }
                }
            }
            if (!stick && showsList) {
                SmallFloatingActionButton(
                    onClick = { stick = true; scope.launch { listState.scrollToItem(lastIndex.coerceAtLeast(0)) } },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
                ) { Icon(Icons.Default.KeyboardArrowDown, "Jump to the newest message") }
            }
        }

        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            when {
                session.status == "ended" -> Hint("This session has ended.", null, {})
                !session.reachable -> Hint(
                    "This agent runs in a terminal the app cannot type into. " +
                        "Start it from this app's terminal, or inside tmux, to write to it from here.",
                    "Open terminal", onOpenTerminal
                )
                else -> MessageBox(
                    working = session.status == "working",
                    sending = sendingMessage,
                    onSend = onSend,
                    onInterrupt = onInterrupt
                )
            }
        }
    }
}

@Composable
private fun Line(line: AgentLine) {
    when (line.role) {
        // What the owner wrote: a bubble on the right, as in any chat.
        "you" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.widthIn(max = 320.dp)
            ) {
                SelectionContainer {
                    Text(
                        line.text, style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }
        }
        // One quiet line per thing the agent ran or changed.
        "tool" -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Build, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                line.text, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        else -> SelectionContainer {
            Text(line.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun MessageBox(working: Boolean, sending: Boolean, onSend: (String) -> Unit, onInterrupt: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val canSend = text.isNotBlank() && !sending
    Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(if (working) "Add to what it is doing" else "Message the agent") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            maxLines = 5,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        if (working) {
            FilledTonalIconButton(onClick = onInterrupt, modifier = Modifier.padding(bottom = 4.dp)) {
                Icon(Icons.Default.Stop, "Stop what it is doing")
            }
        }
        FilledIconButton(
            onClick = { onSend(text); text = "" },
            enabled = canSend,
            modifier = Modifier.padding(bottom = 4.dp)
        ) {
            if (sending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(Icons.AutoMirrored.Filled.Send, "Send")
        }
    }
}

@Composable
private fun Hint(text: String, action: String?, onAction: () -> Unit) {
    Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp)
        )
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun Notice(text: String, action: String?, enabled: Boolean, onAction: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        if (action != null) {
            Spacer(Modifier.size(16.dp))
            androidx.compose.material3.Button(onClick = onAction, enabled = enabled) { Text(action) }
        }
    }
}
