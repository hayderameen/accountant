package com.hayderameen.accountant

import android.app.Application
import android.content.Context
import com.hayderameen.accountant.data.LedgerRepository
import com.hayderameen.accountant.data.Prefs
import com.hayderameen.accountant.data.UserInfo
import com.hayderameen.accountant.data.api.ApiClient
import com.hayderameen.accountant.data.db.AppDatabase
import com.hayderameen.accountant.sync.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class AccountantApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.start()
    }
}

/** Manual dependency wiring; one instance per process. */
class AppContainer(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db: AppDatabase = AppDatabase.create(context)
    val prefs = Prefs(context)
    val api = ApiClient()
    val sync = SyncManager(context, db, prefs, api)
    val repo = LedgerRepository(db) { sync.requestSync() }

    fun start() {
        scope.launch {
            if (prefs.currentSession() != null) {
                sync.schedulePeriodicSync()
                sync.requestSync()
            }
        }
        // Writes made while a sync was already running would otherwise wait for
        // the next trigger: whenever changes are queued and nothing runs, sync.
        scope.launch {
            combine(db.dao().outboxCount(), sync.state) { pending, state ->
                pending > 0 && !state.running && !state.signedOut
            }.distinctUntilChanged().collect { needsSync ->
                if (needsSync) sync.requestSync()
            }
        }
    }

    suspend fun signIn(token: String, user: UserInfo) {
        // A different account must not see the previous user's cached data.
        val previous = prefs.currentSession()
        if (previous != null && previous.userId != user.id) clearLocalData()
        prefs.signIn(token, user)
        sync.schedulePeriodicSync()
        sync.requestSync()
    }

    suspend fun signOut() {
        sync.cancelAll()
        clearLocalData()
        prefs.signOut()
    }

    private suspend fun clearLocalData() {
        kotlinx.coroutines.withContext(Dispatchers.IO) { db.clearAllTables() }
    }
}
