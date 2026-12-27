package com.example.sshclient.data.prefs

import kotlinx.coroutines.flow.first
import com.example.sshclient.security.KeystoreHelper
import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "ssh_client_prefs")

enum class TerminalTheme { MATRIX, SOLARIZED_DARK, DRACULA, NORD }
enum class CursorStyle { BLOCK, UNDERLINE, BAR }

data class AppPrefs(
    val theme: TerminalTheme = TerminalTheme.MATRIX,
    val fontSize: Float = 14f,
    val cursorStyle: CursorStyle = CursorStyle.BLOCK,
    val cursorBlink: Boolean = true,
    val biometricEnabled: Boolean = false,
    val autoLockMs: Long = 0L, // 0 = never
    val lastUnlockAt: Long = 0L,
    val webDebugEnabled: Boolean = false,
    /** Ask Claude for suggestions too (needs the owner's API key). */
    val aiSuggestions: Boolean = false,
    /** An API key is stored (encrypted; the key itself is read with [AppPrefsRepository.aiApiKey]). */
    val aiHasKey: Boolean = false,
    val aiModel: String = "",
    /** Send the last lines on the terminal along with what is typed. */
    val aiSendScreen: Boolean = true,
    /** Offer commands and options above the keyboard while typing at a shell prompt. */
    val commandSuggestions: Boolean = true,
    /** Let the on-screen keyboard show its word suggestions in the terminal. */
    val keyboardSuggestions: Boolean = false,
    /** Notify when an agent on a connected host needs a decision. */
    val agentAlerts: Boolean = true,
    /** Hosts (profile ids) where agent monitoring has been set up. */
    val agentHosts: Set<Int> = emptySet()
)

@Singleton
class AppPrefsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val THEME = stringPreferencesKey("theme")
    private val FONT_SIZE = floatPreferencesKey("font_size")
    private val CURSOR_STYLE = stringPreferencesKey("cursor_style")
    private val CURSOR_BLINK = booleanPreferencesKey("cursor_blink")
    private val BIOMETRIC = booleanPreferencesKey("biometric_enabled")
    private val AUTO_LOCK_MS = longPreferencesKey("auto_lock_ms")
    private val LAST_UNLOCK = longPreferencesKey("last_unlock_at")
    private val WEB_DEBUG = booleanPreferencesKey("web_debug_enabled")
    private val AGENT_ALERTS = booleanPreferencesKey("agent_alerts")
    private val KEYBOARD_SUGGESTIONS = booleanPreferencesKey("keyboard_suggestions")
    private val COMMAND_SUGGESTIONS = booleanPreferencesKey("command_suggestions")
    private val AI_SUGGESTIONS = booleanPreferencesKey("ai_suggestions")
    private val AI_KEY = stringPreferencesKey("ai_key_encrypted")
    private val AI_MODEL = stringPreferencesKey("ai_model")
    private val AI_SEND_SCREEN = booleanPreferencesKey("ai_send_screen")
    private val AGENT_HOSTS = stringSetPreferencesKey("agent_hosts")
    private val HOST_ACTIONS = stringPreferencesKey("host_actions")
    private val LOG_SOURCES = stringPreferencesKey("log_sources")

    val prefs: Flow<AppPrefs> = context.dataStore.data.map { p ->
        AppPrefs(
            theme = runCatching {
                TerminalTheme.valueOf(p[THEME] ?: TerminalTheme.MATRIX.name)
            }.getOrDefault(TerminalTheme.MATRIX),
            fontSize = p[FONT_SIZE] ?: 14f,
            cursorStyle = runCatching {
                CursorStyle.valueOf(p[CURSOR_STYLE] ?: CursorStyle.BLOCK.name)
            }.getOrDefault(CursorStyle.BLOCK),
            cursorBlink = p[CURSOR_BLINK] ?: true,
            biometricEnabled = p[BIOMETRIC] ?: false,
            autoLockMs = p[AUTO_LOCK_MS] ?: 0L,
            lastUnlockAt = p[LAST_UNLOCK] ?: 0L,
            webDebugEnabled = p[WEB_DEBUG] ?: false,
            keyboardSuggestions = p[KEYBOARD_SUGGESTIONS] ?: false,
            commandSuggestions = p[COMMAND_SUGGESTIONS] ?: true,
            aiSuggestions = (p[AI_SUGGESTIONS] ?: false) && !p[AI_KEY].isNullOrEmpty(),
            aiHasKey = !p[AI_KEY].isNullOrEmpty(),
            aiModel = p[AI_MODEL] ?: "",
            aiSendScreen = p[AI_SEND_SCREEN] ?: true,
            agentAlerts = p[AGENT_ALERTS] ?: true,
            agentHosts = (p[AGENT_HOSTS] ?: emptySet()).mapNotNull { it.toIntOrNull() }.toSet()
        )
    }

    suspend fun setTheme(t: TerminalTheme) =
        context.dataStore.edit { it[THEME] = t.name }

    suspend fun setFontSize(v: Float) =
        context.dataStore.edit { it[FONT_SIZE] = v.coerceIn(8f, 28f) }

    suspend fun setCursorStyle(s: CursorStyle) =
        context.dataStore.edit { it[CURSOR_STYLE] = s.name }

    suspend fun setCursorBlink(b: Boolean) =
        context.dataStore.edit { it[CURSOR_BLINK] = b }

    suspend fun setBiometricEnabled(b: Boolean) =
        context.dataStore.edit { it[BIOMETRIC] = b }

    suspend fun setAutoLockMs(v: Long) =
        context.dataStore.edit { it[AUTO_LOCK_MS] = v }

    suspend fun markUnlocked(at: Long = System.currentTimeMillis()) =
        context.dataStore.edit { it[LAST_UNLOCK] = at }

    suspend fun setWebDebugEnabled(b: Boolean) =
        context.dataStore.edit { it[WEB_DEBUG] = b }

    // ── AI suggestions ──────────────────────────────────────────────────

    suspend fun setAiSuggestions(on: Boolean) =
        context.dataStore.edit { it[AI_SUGGESTIONS] = on }

    /** Saves the AI settings; a null [key] keeps the stored one. The key is kept encrypted. */
    suspend fun saveAiSettings(key: String?, model: String, sendScreen: Boolean, enable: Boolean) {
        val cipher = key?.takeIf { it.isNotBlank() }?.let { KeystoreHelper.encrypt(it) }
        context.dataStore.edit {
            if (cipher != null) it[AI_KEY] = cipher
            it[AI_MODEL] = model
            it[AI_SEND_SCREEN] = sendScreen
            if (enable) it[AI_SUGGESTIONS] = true
        }
    }

    suspend fun removeAiKey() =
        context.dataStore.edit { it.remove(AI_KEY); it[AI_SUGGESTIONS] = false }

    /** The stored API key in the clear, or "" when there is none. */
    suspend fun aiApiKey(): String {
        val cipher = context.dataStore.data.first()[AI_KEY].orEmpty()
        return runCatching { KeystoreHelper.decrypt(cipher) }.getOrDefault("")
    }

    suspend fun setCommandSuggestions(b: Boolean) =
        context.dataStore.edit { it[COMMAND_SUGGESTIONS] = b }

    suspend fun setKeyboardSuggestions(b: Boolean) =
        context.dataStore.edit { it[KEYBOARD_SUGGESTIONS] = b }

    suspend fun setAgentAlerts(b: Boolean) =
        context.dataStore.edit { it[AGENT_ALERTS] = b }

    // ── Per-host extras: pinned actions and recent log sources ───────────

    val hostActions: Flow<Map<Int, List<HostAction>>> =
        context.dataStore.data.map { HostExtrasJson.decodeActions(it[HOST_ACTIONS]) }.distinctUntilChanged()

    suspend fun setHostActions(profileId: Int, actions: List<HostAction>) {
        context.dataStore.edit {
            val all = HostExtrasJson.decodeActions(it[HOST_ACTIONS]).toMutableMap()
            if (actions.isEmpty()) all.remove(profileId) else all[profileId] = actions
            it[HOST_ACTIONS] = HostExtrasJson.encodeActions(all)
        }
    }

    val logSources: Flow<Map<Int, List<LogSource>>> =
        context.dataStore.data.map { HostExtrasJson.decodeSources(it[LOG_SOURCES]) }.distinctUntilChanged()

    /** Moves [source] to the front of the host's recent list (at most eight are kept). */
    suspend fun rememberLogSource(profileId: Int, source: LogSource) {
        context.dataStore.edit {
            val all = HostExtrasJson.decodeSources(it[LOG_SOURCES]).toMutableMap()
            all[profileId] = (listOf(source) + all[profileId].orEmpty().filter { s -> s != source }).take(8)
            it[LOG_SOURCES] = HostExtrasJson.encodeSources(all)
        }
    }

    suspend fun forgetLogSource(profileId: Int, source: LogSource) {
        context.dataStore.edit {
            val all = HostExtrasJson.decodeSources(it[LOG_SOURCES]).toMutableMap()
            val left = all[profileId].orEmpty().filter { s -> s != source }
            if (left.isEmpty()) all.remove(profileId) else all[profileId] = left
            it[LOG_SOURCES] = HostExtrasJson.encodeSources(all)
        }
    }

    /** Drops everything kept for a host that was deleted. */
    suspend fun forgetHost(profileId: Int) {
        context.dataStore.edit {
            val actions = HostExtrasJson.decodeActions(it[HOST_ACTIONS])
            if (profileId in actions) it[HOST_ACTIONS] = HostExtrasJson.encodeActions(actions - profileId)
            val sources = HostExtrasJson.decodeSources(it[LOG_SOURCES])
            if (profileId in sources) it[LOG_SOURCES] = HostExtrasJson.encodeSources(sources - profileId)
        }
    }

    suspend fun setAgentHost(profileId: Int, monitored: Boolean) {
        context.dataStore.edit {
            val cur = it[AGENT_HOSTS] ?: emptySet()
            val id = profileId.toString()
            if (monitored != (id in cur)) it[AGENT_HOSTS] = if (monitored) cur + id else cur - id
        }
    }
}
