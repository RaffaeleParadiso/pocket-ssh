package com.example.sshclient.ui.snippets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sshclient.data.model.CommandSnippet
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnippetsSheet(
    onDismiss: () -> Unit,
    onCommandReady: (String) -> Unit,
    viewModel: SnippetViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snippets by viewModel.snippets.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    var showEditor by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<CommandSnippet?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    LaunchedEffect(viewModel) {
        viewModel.commandToSend.collect { cmd ->
            runCatching { onCommandReady(cmd) }
            runCatching { sheetState.hide() }
            runCatching { onDismiss() }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { scope.launch { runCatching { sheetState.hide() }; onDismiss() } },
        sheetState = sheetState
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                "Snippets",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            Button(
                onClick = { editTarget = null; showEditor = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("New snippet")
            }

            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = { viewModel.onSearch(it) },
                placeholder = { Text("Search snippets") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                singleLine = true
            )

            if (tags.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(tags) { tag ->
                        FilterChip(
                            selected = uiState.selectedTag == tag,
                            onClick = { viewModel.onTagSelected(tag) },
                            label = { Text(tag) }
                        )
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(top = 4.dp))

            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(snippets, key = { it.id }) { snippet ->
                    SnippetRow(
                        snippet = snippet,
                        onClick = { viewModel.onSnippetTapped(snippet) },
                        onFavorite = { viewModel.toggleFavorite(snippet) },
                        onEdit = { editTarget = snippet; showEditor = true },
                        onDelete = { viewModel.deleteSnippet(snippet.id) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
        }

        uiState.pendingSnippet?.let { snippet ->
            VariableInputDialog(
                snippet = snippet,
                values = uiState.varInputs,
                onValueChange = { k, v -> viewModel.onVarChanged(k, v) },
                onConfirm = { viewModel.onVarsConfirmed() },
                onDismiss = { viewModel.onVarsDismissed() }
            )
        }
    }

    if (showEditor) {
        SnippetEditorSheet(
            initial = editTarget,
            onSave = { viewModel.saveSnippet(it); showEditor = false },
            onDismiss = { showEditor = false }
        )
    }
}

@Composable
fun SnippetRow(
    snippet: CommandSnippet,
    onClick: () -> Unit,
    onFavorite: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable { onClick() },
        headlineContent = {
            Text(snippet.label, style = MaterialTheme.typography.bodyMedium)
        },
        supportingContent = {
            Column {
                Text(
                    snippet.command,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (snippet.description.isNotBlank()) {
                    Text(
                        snippet.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        leadingContent = {
            Icon(
                Icons.Default.Terminal, null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        },
        trailingContent = {
            Row {
                IconButton(onClick = onFavorite, modifier = Modifier.size(36.dp)) {
                    Icon(
                        if (snippet.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                        null,
                        tint = if (snippet.isFavorite) Color(0xFFFFC107)
                               else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = { showMenu = true }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.MoreVert, null, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(text = { Text("Edit") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                        onClick = { showMenu = false; onEdit() })
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { showMenu = false; onDelete() }
                    )
                }
            }
        }
    )
}
