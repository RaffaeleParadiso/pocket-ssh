package com.example.sshclient.ui.webview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sshclient.data.prefs.AppPrefsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class TunnelWebViewViewModel @Inject constructor(
    prefsRepository: AppPrefsRepository
) : ViewModel() {

    val webDebugEnabled: StateFlow<Boolean> = prefsRepository.prefs
        .map { it.webDebugEnabled }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
}
