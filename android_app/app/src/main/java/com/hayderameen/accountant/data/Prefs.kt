package com.hayderameen.accountant.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hayderameen.accountant.BuildConfig
import com.hayderameen.accountant.data.auth.TokenCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "accountant")

/** Who is signed in on this phone. Survives an expired login, so unsynced data is kept. */
data class Session(
    val apiUrl: String,
    val userId: String,
    val name: String,
    val email: String,
    val defaultCurrency: String,
    val runAutomationsOnImport: Boolean,
    /** The refresh token ran out or was revoked: sync is paused until the user signs in again. */
    val expired: Boolean,
    /** Ask for fingerprint / face / screen lock once per app session. */
    val appLock: Boolean = false,
    /** With [appLock]: widget buttons open Add without unlocking (other screens still ask). */
    val widgetSkipsLock: Boolean = true,
)

/** Expiry times are device clock millis, computed from the server's "expires in" seconds. */
data class AuthTokens(
    val accessToken: String,
    val accessExpiresAt: Long,
    val refreshToken: String,
    val refreshExpiresAt: Long,
)

data class SyncMeta(
    /** Server clock of the last applied pull, sent back as `since` */
    val serverTime: String?,
    /** Device time of the last successful sync */
    val lastSyncedAt: Long?,
)

class Prefs(private val context: Context) {
    private object Keys {
        val apiUrl = stringPreferencesKey("api_url")
        val accessToken = stringPreferencesKey("access_token_enc")
        val accessExpiresAt = longPreferencesKey("access_expires_at")
        val refreshToken = stringPreferencesKey("refresh_token_enc")
        val refreshExpiresAt = longPreferencesKey("refresh_expires_at")
        val sessionExpired = booleanPreferencesKey("session_expired")
        val runAutomationsOnImport = booleanPreferencesKey("run_automations_on_import")
        val appLock = booleanPreferencesKey("app_lock")
        val widgetSkipsLock = booleanPreferencesKey("widget_skips_lock")
        /** Plain bearer token written by version 0.1; removed on the next sign-in. */
        val legacyToken = stringPreferencesKey("token")
        val userId = stringPreferencesKey("user_id")
        val name = stringPreferencesKey("user_name")
        val email = stringPreferencesKey("user_email")
        val defaultCurrency = stringPreferencesKey("default_currency")
        val serverTime = stringPreferencesKey("sync_server_time")
        val lastSyncedAt = longPreferencesKey("sync_last_at")
    }

    private val store get() = context.dataStore

    val apiUrl: Flow<String> =
        store.data.map { it[Keys.apiUrl] ?: BuildConfig.DEFAULT_API_URL }

    val session: Flow<Session?> = store.data.map { it.toSession() }

    val syncMeta: Flow<SyncMeta> = store.data.map {
        SyncMeta(it[Keys.serverTime], it[Keys.lastSyncedAt])
    }

    suspend fun currentSession(): Session? = session.first()
    suspend fun currentSyncMeta(): SyncMeta = syncMeta.first()

    suspend fun setApiUrl(url: String) {
        store.edit { it[Keys.apiUrl] = url.trim().trimEnd('/') }
    }

    suspend fun signIn(tokens: AuthTokens, user: UserInfo) {
        store.edit {
            it.writeTokens(tokens)
            it.remove(Keys.legacyToken)
            it[Keys.sessionExpired] = false
            it[Keys.userId] = user.id
            it.writeUser(user)
            it.remove(Keys.serverTime)
            it.remove(Keys.lastSyncedAt)
        }
    }

    suspend fun tokens(): AuthTokens? {
        val p = store.data.first()
        val access = p[Keys.accessToken]?.let(TokenCipher::decrypt) ?: return null
        val refresh = p[Keys.refreshToken]?.let(TokenCipher::decrypt) ?: return null
        return AuthTokens(access, p[Keys.accessExpiresAt] ?: 0L, refresh, p[Keys.refreshExpiresAt] ?: 0L)
    }

    suspend fun saveTokens(tokens: AuthTokens) {
        store.edit { it.writeTokens(tokens) }
    }

    /** Keep the user and their local data, drop the tokens: they must sign in again. */
    suspend fun markSessionExpired() {
        store.edit {
            if (it[Keys.userId] == null) return@edit
            it[Keys.sessionExpired] = true
            it.remove(Keys.accessToken)
            it.remove(Keys.refreshToken)
            it.remove(Keys.accessExpiresAt)
            it.remove(Keys.refreshExpiresAt)
            it.remove(Keys.legacyToken)
        }
    }

    suspend fun updateUser(user: UserInfo) {
        store.edit { it.writeUser(user) }
    }

    suspend fun setAppLock(value: Boolean) {
        store.edit { it[Keys.appLock] = value }
    }

    suspend fun setWidgetSkipsLock(value: Boolean) {
        store.edit { it[Keys.widgetSkipsLock] = value }
    }

    suspend fun setRunAutomationsOnImport(value: Boolean) {
        store.edit { it[Keys.runAutomationsOnImport] = value }
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.writeTokens(t: AuthTokens) {
        this[Keys.accessToken] = TokenCipher.encrypt(t.accessToken)
        this[Keys.accessExpiresAt] = t.accessExpiresAt
        this[Keys.refreshToken] = TokenCipher.encrypt(t.refreshToken)
        this[Keys.refreshExpiresAt] = t.refreshExpiresAt
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.writeUser(user: UserInfo) {
        this[Keys.name] = user.name
        this[Keys.email] = user.email
        this[Keys.defaultCurrency] = user.defaultCurrency
        this[Keys.runAutomationsOnImport] = user.runAutomationsOnImport
    }

    suspend fun setDefaultCurrency(currency: String) {
        store.edit { it[Keys.defaultCurrency] = currency }
    }

    suspend fun recordSync(serverTime: String) {
        store.edit {
            it[Keys.serverTime] = serverTime
            it[Keys.lastSyncedAt] = System.currentTimeMillis()
        }
    }

    suspend fun signOut() {
        store.edit {
            val url = it[Keys.apiUrl]
            it.clear()
            if (url != null) it[Keys.apiUrl] = url
        }
    }

    private fun Preferences.toSession(): Session? {
        val userId = this[Keys.userId] ?: return null
        return Session(
            apiUrl = this[Keys.apiUrl] ?: BuildConfig.DEFAULT_API_URL,
            userId = userId,
            name = this[Keys.name].orEmpty(),
            email = this[Keys.email].orEmpty(),
            defaultCurrency = this[Keys.defaultCurrency] ?: FALLBACK_CURRENCY,
            runAutomationsOnImport = this[Keys.runAutomationsOnImport] ?: false,
            // Version 0.1 stored a single long-lived token and no refresh token.
            expired = this[Keys.sessionExpired] == true || this[Keys.refreshToken] == null,
            appLock = this[Keys.appLock] == true,
            widgetSkipsLock = this[Keys.widgetSkipsLock] ?: true,
        )
    }
}

data class UserInfo(
    val id: String,
    val name: String,
    val email: String,
    val defaultCurrency: String,
    val runAutomationsOnImport: Boolean = false,
)

const val FALLBACK_CURRENCY = "PKR"

val CURRENCIES = listOf("USD", "EUR", "GBP", "PKR", "INR", "AED", "SAR", "CAD", "AUD", "JPY")
