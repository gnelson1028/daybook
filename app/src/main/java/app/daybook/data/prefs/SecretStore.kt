package app.daybook.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * API keys, encrypted with a key held in the Android Keystore. Values are never logged and are
 * excluded from backups (allowBackup=false).
 */
@Suppress("DEPRECATION")
class SecretStore(context: Context) {
    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "secrets",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    private val _hasKeys = MutableStateFlow(snapshot())
    /** Which providers have a key saved. Never exposes the key itself. */
    val hasKeys: StateFlow<Map<AiProvider, Boolean>> = _hasKeys.asStateFlow()

    private fun snapshot() = AiProvider.entries.associateWith { !prefs.getString(it.prefKey, null).isNullOrBlank() }

    fun apiKey(provider: AiProvider): String? = prefs.getString(provider.prefKey, null)?.takeIf { it.isNotBlank() }

    fun setApiKey(provider: AiProvider, key: String?) {
        prefs.edit().apply {
            if (key.isNullOrBlank()) remove(provider.prefKey) else putString(provider.prefKey, key.trim())
        }.apply()
        _hasKeys.value = snapshot()
    }

    private val AiProvider.prefKey get() = "api_key_" + name.lowercase()
}
