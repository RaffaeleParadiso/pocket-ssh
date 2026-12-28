package com.example.sshclient.ui.security

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.sshclient.data.prefs.AppPrefsRepository
import com.example.sshclient.ui.theme.Ink2
import com.example.sshclient.ui.theme.Line
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * App-wide lock state. `null` means "not decided yet" (preferences are
 * still loading); nothing is shown until it resolves, so protected
 * content can never flash on screen before the lock engages.
 */
@HiltViewModel
class AppLockViewModel @Inject constructor(
    private val prefsRepository: AppPrefsRepository
) : ViewModel() {

    private val _locked = MutableStateFlow<Boolean?>(null)
    val locked: StateFlow<Boolean?> = _locked.asStateFlow()

    private var backgroundedAt = 0L

    init {
        // Decided once per process, not per composition: rotating the
        // screen must not lock the app again.
        viewModelScope.launch {
            _locked.value = prefsRepository.prefs.first().biometricEnabled
        }
    }

    /** The app left the foreground (not a rotation). */
    fun onBackground() {
        backgroundedAt = System.currentTimeMillis()
    }

    /** The app came back: lock again if it was away longer than allowed. */
    fun onForeground() {
        val since = backgroundedAt
        if (since == 0L || _locked.value != false) return
        viewModelScope.launch {
            val prefs = prefsRepository.prefs.first()
            if (!prefs.biometricEnabled || prefs.autoLockMs <= 0L) return@launch
            if (System.currentTimeMillis() - since >= prefs.autoLockMs) _locked.value = true
        }
    }

    fun onUnlockSuccess() {
        backgroundedAt = 0L
        _locked.value = false
        viewModelScope.launch { prefsRepository.markUnlocked() }
    }
}

/**
 * Gates [content] behind the device's biometric / screen-lock prompt.
 *
 * After the first unlock the content stays composed underneath the lock
 * screen, so re-locking keeps the current screen and terminal scrollback
 * instead of throwing the user back to the host list.
 */
@Composable
fun AppLockGate(content: @Composable () -> Unit) {
    val vm: AppLockViewModel = hiltViewModel()
    val locked by vm.locked.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val focusManager = LocalFocusManager.current
    var everUnlocked by rememberSaveable { mutableStateOf(false) }
    if (locked == false) everUnlocked = true

    val prompt: () -> Unit = {
        (context as? FragmentActivity)?.let { activity ->
            showBiometricPrompt(
                activity = activity,
                onSuccess = { vm.onUnlockSuccess() },
                onUnavailable = { vm.onUnlockSuccess() } // no screen lock set up: do not brick the app
            )
        }
    }

    LaunchedEffect(locked) {
        if (locked == true) {
            // Take input away from whatever was focused (the terminal).
            focusManager.clearFocus(force = true)
            view.rootView.findFocus()?.clearFocus()
            (context as? Activity)?.window?.let { w ->
                WindowCompat.getInsetsController(w, view).hide(WindowInsetsCompat.Type.ime())
            }
            prompt()
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (everUnlocked) content()
        if (locked != false) {
            BackHandler { (context as? Activity)?.moveTaskToBack(true) }
            LockScreen(showControls = locked == true, onUnlock = prompt)
        }
    }
}

@Composable
private fun LockScreen(showControls: Boolean, onUnlock: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (!showControls) return@Surface
        Column(
            modifier = Modifier.fillMaxSize().systemBarsPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(shape = CircleShape, color = Ink2, border = BorderStroke(1.dp, Line)) {
                Icon(
                    Icons.Outlined.Lock, null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(22.dp).size(32.dp)
                )
            }
            Spacer(Modifier.height(20.dp))
            Text("Pocket SSH is locked", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Text(
                "Your sessions keep running in the background.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(28.dp))
            Button(onClick = onUnlock) {
                Icon(Icons.Default.Fingerprint, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Unlock")
            }
        }
    }
}

// ── BiometricPrompt glue ────────────────────────────────────────────────

private const val AUTHENTICATORS =
    BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

fun biometricAvailable(ctx: android.content.Context): Boolean =
    BiometricManager.from(ctx).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

internal fun showBiometricPrompt(
    activity: FragmentActivity,
    onSuccess: () -> Unit,
    onUnavailable: () -> Unit,
    title: String = "Unlock Pocket SSH",
    subtitle: String = "Confirm it's you to see your hosts and sessions"
) {
    if (!biometricAvailable(activity)) {
        onUnavailable()
        return
    }
    val callback = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            onSuccess()
        }
    }
    val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setAllowedAuthenticators(AUTHENTICATORS)
        .build()
    runCatching { prompt.authenticate(info) }
}
