package me.avinas.tempo.data.remote.lastfm

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.avinas.tempo.data.security.SecurePrefs
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores the user-supplied Last.fm API key sealed in Android Keystore via [SecurePrefs].
 *
 * The key is never persisted to Room, WorkManager input data, or backup exports, and is never logged.
 */
@Singleton
class LastFmApiKeyStorage internal constructor(
    prefsProvider: () -> SharedPreferences,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this({ SecurePrefs.open(context, PREFS_NAME, KEY_ALIAS) })

    companion object {
        private const val PREFS_NAME = "lastfm_api_key_prefs"
        private const val KEY_ALIAS = "lastfm_user_api_key"
        private const val KEY_API_KEY = "api_key"
        private const val MAX_API_KEY_LENGTH = 128

        const val CREATE_API_KEY_URL = "https://www.last.fm/api/account/create"

        fun sanitizeApiKey(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.length > MAX_API_KEY_LENGTH) return null
            if (
                trimmed.any {
                    it.isISOControl() || it.isWhitespace() || it == '&' || it == '?' || it == '#' || it == '/'
                }
            ) {
                return null
            }
            return trimmed
        }

        fun forTesting(prefs: SharedPreferences): LastFmApiKeyStorage = LastFmApiKeyStorage { prefs }
    }

    private val encryptedPrefs: SharedPreferences by lazy(prefsProvider)
    private val _hasApiKeyFlow by lazy { MutableStateFlow(hasApiKey()) }
    val hasApiKeyFlow: StateFlow<Boolean>
        get() = _hasApiKeyFlow.asStateFlow()

    fun saveApiKey(rawKey: String): Boolean {
        val sanitized = sanitizeApiKey(rawKey) ?: return false
        encryptedPrefs.edit().putString(KEY_API_KEY, sanitized).commit()
        val saved = getApiKey() == sanitized
        _hasApiKeyFlow.value = hasApiKey()
        return saved
    }

    fun getApiKey(): String? =
        encryptedPrefs.getString(KEY_API_KEY, null)?.let { sanitizeApiKey(it) }

    fun hasApiKey(): Boolean = getApiKey() != null

    fun clearApiKey() {
        encryptedPrefs.edit().remove(KEY_API_KEY).apply()
        _hasApiKeyFlow.value = false
    }
}
