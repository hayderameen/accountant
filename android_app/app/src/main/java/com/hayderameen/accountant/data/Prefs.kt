package com.hayderameen.accountant.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hayderameen.accountant.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "accountant")

data class Session(
    val apiUrl: String,
    val token: String,
    val userId: String,
    val name: String,
    val email: String,
    val defaultCurrency: String,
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
        val token = stringPreferencesKey("token")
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

    suspend fun signIn(token: String, user: UserInfo) {
        store.edit {
            it[Keys.token] = token
            it[Keys.userId] = user.id
            it[Keys.name] = user.name
            it[Keys.email] = user.email
            it[Keys.defaultCurrency] = user.defaultCurrency
            it.remove(Keys.serverTime)
            it.remove(Keys.lastSyncedAt)
        }
    }

    suspend fun updateUser(user: UserInfo) {
        store.edit {
            it[Keys.name] = user.name
            it[Keys.email] = user.email
            it[Keys.defaultCurrency] = user.defaultCurrency
        }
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
        val token = this[Keys.token] ?: return null
        return Session(
            apiUrl = this[Keys.apiUrl] ?: BuildConfig.DEFAULT_API_URL,
            token = token,
            userId = this[Keys.userId].orEmpty(),
            name = this[Keys.name].orEmpty(),
            email = this[Keys.email].orEmpty(),
            defaultCurrency = this[Keys.defaultCurrency] ?: FALLBACK_CURRENCY,
        )
    }
}

data class UserInfo(
    val id: String,
    val name: String,
    val email: String,
    val defaultCurrency: String,
)

const val FALLBACK_CURRENCY = "PKR"

val CURRENCIES = listOf("USD", "EUR", "GBP", "PKR", "INR", "AED", "SAR", "CAD", "AUD", "JPY")
