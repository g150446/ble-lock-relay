package io.github.blelockrelay.relay.storage

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Settings changed on the relay's own screen. Unlock is off until the user turns it on there. */
class RelaySettings(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _unlockEnabled = MutableStateFlow(prefs.getBoolean(KEY_UNLOCK_ENABLED, false))
    val unlockEnabled: StateFlow<Boolean> = _unlockEnabled.asStateFlow()

    fun setUnlockEnabled(enabled: Boolean) {
        // commit, not apply: the value must be on disk before a command can rely on it.
        prefs.edit(commit = true) { putBoolean(KEY_UNLOCK_ENABLED, enabled) }
        _unlockEnabled.value = enabled
    }

    private companion object {
        const val PREFS = "relay_settings"
        const val KEY_UNLOCK_ENABLED = "unlock_enabled"
    }
}
