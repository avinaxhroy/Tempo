package me.avinas.tempo.data.remote.listenbrainz

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import me.avinas.tempo.data.security.SecurePrefs
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores the optional ListenBrainz user token sealed in Android Keystore via [SecurePrefs].
 *
 * The token is never persisted to Room or WorkManager input data, and is never logged.
 */
@Singleton
class ListenBrainzTokenStorage
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        companion object {
            private const val PREFS_NAME = "listenbrainz_auth_prefs"
            private const val KEY_ALIAS = "listenbrainz_auth_token"
            private const val KEY_USER_TOKEN = "user_token"
        }

        private val encryptedPrefs: SharedPreferences by lazy {
            SecurePrefs.open(context, PREFS_NAME, KEY_ALIAS)
        }

        fun saveToken(token: String) {
            val sanitized = ListenBrainzSanitizer.sanitizeToken(token) ?: return
            encryptedPrefs.edit().putString(KEY_USER_TOKEN, sanitized).apply()
        }

        fun getToken(): String? =
            encryptedPrefs.getString(KEY_USER_TOKEN, null)?.let { ListenBrainzSanitizer.sanitizeToken(it) }

        fun hasToken(): Boolean = getToken() != null

        fun clearToken() {
            encryptedPrefs.edit().remove(KEY_USER_TOKEN).apply()
        }
    }
