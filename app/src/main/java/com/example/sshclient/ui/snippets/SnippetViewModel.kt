package com.example.sshclient.ui.snippets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sshclient.data.model.CommandSnippet
import com.example.sshclient.data.repository.SnippetRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SnippetUiState(
    val searchQuery: String = "",
    val selectedTag: String = "",
    val pendingSnippet: CommandSnippet? = null,
    val varInputs: Map<String, String> = emptyMap()
)

@HiltViewModel
class SnippetViewModel @Inject constructor(
    private val repository: SnippetRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SnippetUiState())
    val uiState: StateFlow<SnippetUiState> = _uiState.asStateFlow()

    val snippets: StateFlow<List<CommandSnippet>> = _uiState
        .map { it.searchQuery to it.selectedTag }
        .distinctUntilChanged()
        .flatMapLatest { (q, tag) -> repository.observe(q, tag) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tags: StateFlow<List<String>> = repository.observeAllTags()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _commandToSend = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val commandToSend: SharedFlow<String> = _commandToSend

    init {
        viewModelScope.launch { repository.seedDefaultsIfEmpty() }
    }

    fun onSearch(q: String) { _uiState.update { it.copy(searchQuery = q) } }

    fun onTagSelected(tag: String) {
        _uiState.update { it.copy(selectedTag = if (it.selectedTag == tag) "" else tag) }
    }

    fun onSnippetTapped(snippet: CommandSnippet) {
        if (snippet.hasVariables()) {
            _uiState.update {
                it.copy(pendingSnippet = snippet, varInputs = snippet.variables().associateWith { "" })
            }
        } else {
            dispatch(snippet, snippet.command)
        }
    }

    fun onVarChanged(key: String, value: String) {
        _uiState.update { it.copy(varInputs = it.varInputs + (key to value)) }
    }

    fun onVarsConfirmed() {
        val snippet = _uiState.value.pendingSnippet ?: return
        val resolved = snippet.resolve(_uiState.value.varInputs)
        dispatch(snippet, resolved)
        _uiState.update { it.copy(pendingSnippet = null, varInputs = emptyMap()) }
    }

    fun onVarsDismissed() {
        _uiState.update { it.copy(pendingSnippet = null, varInputs = emptyMap()) }
    }

    private fun dispatch(snippet: CommandSnippet, resolved: String) {
        viewModelScope.launch {
            repository.recordUsage(snippet.id)
            _commandToSend.emit(resolved + "\n")
        }
    }

    fun toggleFavorite(snippet: CommandSnippet) =
        viewModelScope.launch { repository.toggleFavorite(snippet) }

    fun deleteSnippet(id: Int) = viewModelScope.launch { repository.delete(id) }

    fun saveSnippet(snippet: CommandSnippet) = viewModelScope.launch { repository.save(snippet) }
}
