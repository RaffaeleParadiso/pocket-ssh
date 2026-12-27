package com.example.sshclient.ui.palette

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sshclient.data.model.CommandHistory
import com.example.sshclient.data.model.CommandSnippet
import com.example.sshclient.data.model.SshProfile
import com.example.sshclient.data.repository.CommandHistoryRepository
import com.example.sshclient.data.repository.ProfileRepository
import com.example.sshclient.data.repository.SnippetRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Returns a positive score when [query] is a subsequence of [target], or -1.
 * Consecutive matched characters earn extra points, so "git" scores higher
 * against "git status" than against "get last item".
 */
private fun fuzzyScore(query: String, target: String): Int {
    if (query.isEmpty()) return 0
    var qi = 0
    var score = 0
    var consecutive = 0
    for (c in target) {
        if (c == query[qi]) {
            consecutive++
            score += consecutive
            qi++
            if (qi == query.length) return score
        } else {
            consecutive = 0
        }
    }
    return -1
}

data class PaletteItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: String,
    val payload: Any
)

data class PaletteUi(
    val query: String = "",
    val items: List<PaletteItem> = emptyList()
)

@HiltViewModel
class CommandPaletteViewModel @Inject constructor(
    profileRepo: ProfileRepository,
    snippetRepo: SnippetRepository,
    historyRepo: CommandHistoryRepository
) : ViewModel() {

    private val _query = MutableStateFlow("")
    fun setQuery(q: String) { _query.value = q }

    val ui: StateFlow<PaletteUi> = combine(
        profileRepo.profiles,
        snippetRepo.observe(),
        historyRepo.recent(150),
        _query
    ) { profiles, snippets, history, q ->
        val all = mutableListOf<PaletteItem>()
        profiles.forEach {
            all += PaletteItem(
                id = "host/${it.id}",
                title = it.label,
                subtitle = "${it.username}@${it.host}:${it.port}",
                kind = "profile",
                payload = it
            )
        }
        snippets.forEach { sn: CommandSnippet ->
            all += PaletteItem(
                id = "snippet/${sn.id}",
                title = sn.label.ifBlank { sn.command.take(30) },
                subtitle = sn.command,
                kind = "snippet",
                payload = sn
            )
        }
        history.distinctBy { it.command }.forEach {
            all += PaletteItem(
                id = "history/${it.id}",
                title = it.command,
                subtitle = "Recent command",
                kind = "history",
                payload = it
            )
        }
        val filtered = if (q.isBlank()) all else {
            val ql = q.lowercase()
            all.mapNotNull { item ->
                val s = maxOf(
                    fuzzyScore(ql, item.title.lowercase()),
                    fuzzyScore(ql, item.subtitle.lowercase())
                )
                if (s >= 0) item to s else null
            }.sortedByDescending { it.second }.map { it.first }
        }
        PaletteUi(query = q, items = filtered.take(60))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PaletteUi())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommandPaletteSheet(
    onDismiss: () -> Unit,
    onPickProfile: (SshProfile) -> Unit,
    onPickSnippet: (CommandSnippet) -> Unit,
    onPickHistory: (CommandHistory) -> Unit,
    viewModel: CommandPaletteViewModel = hiltViewModel()
) {
    val ui by viewModel.ui.collectAsState(initial = PaletteUi())
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text("Search", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = ui.query,
                onValueChange = { viewModel.setQuery(it) },
                placeholder = { Text("Hosts, snippets, recent commands") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(ui.items, key = { it.id }) { item ->
                    ListItem(
                        leadingContent = {
                            Icon(
                                when (item.kind) {
                                    "profile" -> Icons.Default.Terminal
                                    "snippet" -> Icons.Default.Code
                                    else -> Icons.Default.History
                                },
                                null
                            )
                        },
                        headlineContent = { Text(item.title, maxLines = 1) },
                        supportingContent = { Text(item.subtitle, maxLines = 1) },
                        modifier = Modifier.clickable {
                            when (item.kind) {
                                "profile" -> onPickProfile(item.payload as SshProfile)
                                "snippet" -> onPickSnippet(item.payload as CommandSnippet)
                                "history" -> onPickHistory(item.payload as CommandHistory)
                            }
                        }
                    )
                    HorizontalDivider(color = Color.Transparent)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
