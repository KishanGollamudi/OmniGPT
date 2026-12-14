package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AuthSession
import com.example.data.model.DEFAULT_SERVER_URL
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.omniGptDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "omnigpt_session_prefs"
)

class SessionStore(private val context: Context) {

    private object Keys {
        val AUTH_TOKEN = stringPreferencesKey("auth_token")
        val SERVER_URL = stringPreferencesKey("server_url")
        val USER_LABEL = stringPreferencesKey("user_label")
        val USER_ROLE = stringPreferencesKey("user_role")
        val SELECTED_PROVIDER = stringPreferencesKey("selected_provider")
    }

    val serverUrlFlow: Flow<String> = context.omniGptDataStore.data.map { prefs ->
        prefs[Keys.SERVER_URL]?.takeIf { it.isNotBlank() } ?: DEFAULT_SERVER_URL
    }

    val selectedProviderFlow: Flow<String> = context.omniGptDataStore.data.map { prefs ->
        prefs[Keys.SELECTED_PROVIDER]?.takeIf { it.isNotBlank() } ?: "auto"
    }

    suspend fun getSavedSession(): AuthSession? {
        val prefs = context.omniGptDataStore.data.first()
        val token = prefs[Keys.AUTH_TOKEN]?.takeIf { it.isNotBlank() } ?: return null
        val serverUrl = prefs[Keys.SERVER_URL]?.takeIf { it.isNotBlank() } ?: DEFAULT_SERVER_URL
        return AuthSession(
            token = token,
            serverUrl = serverUrl,
            userLabel = prefs[Keys.USER_LABEL].orEmpty(),
            role = prefs[Keys.USER_ROLE].orEmpty()
        )
    }

    suspend fun getSavedServerUrl(): String {
        val prefs = context.omniGptDataStore.data.first()
        return prefs[Keys.SERVER_URL]?.takeIf { it.isNotBlank() } ?: DEFAULT_SERVER_URL
    }

    suspend fun saveSession(session: AuthSession) {
        context.omniGptDataStore.edit { prefs ->
            prefs[Keys.AUTH_TOKEN] = session.token
            prefs[Keys.SERVER_URL] = session.serverUrl
            prefs[Keys.USER_LABEL] = session.userLabel
            prefs[Keys.USER_ROLE] = session.role
        }
    }

    suspend fun updateUserInfo(userLabel: String, role: String) {
        context.omniGptDataStore.edit { prefs ->
            if (userLabel.isNotBlank()) prefs[Keys.USER_LABEL] = userLabel
            if (role.isNotBlank()) prefs[Keys.USER_ROLE] = role
        }
    }

    suspend fun saveServerUrl(serverUrl: String) {
        context.omniGptDataStore.edit { prefs ->
            prefs[Keys.SERVER_URL] = serverUrl
        }
    }

    suspend fun saveSelectedProvider(providerId: String) {
        context.omniGptDataStore.edit { prefs ->
            prefs[Keys.SELECTED_PROVIDER] = providerId
        }
    }

    suspend fun clearToken() {
        context.omniGptDataStore.edit { prefs ->
            prefs.remove(Keys.AUTH_TOKEN)
            prefs.remove(Keys.USER_LABEL)
            prefs.remove(Keys.USER_ROLE)
        }
    }
}
