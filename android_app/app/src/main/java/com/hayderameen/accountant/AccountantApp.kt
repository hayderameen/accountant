package com.hayderameen.accountant

import android.app.Application
import android.content.Context
import com.hayderameen.accountant.data.ImportService
import com.hayderameen.accountant.data.LedgerRepository
import com.hayderameen.accountant.data.Prefs
import com.hayderameen.accountant.data.api.ApiClient
import com.hayderameen.accountant.data.api.AuthResult
import com.hayderameen.accountant.data.auth.AppLock
import com.hayderameen.accountant.data.auth.AuthManager
import com.hayderameen.accountant.data.db.AppDatabase
import com.hayderameen.accountant.sync.SyncManager
import com.hayderameen.accountant.widget.QuickAddWidgetBase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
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
        QuickAddWidgetBase.refreshAll(this)
    }
}

/** Manual dependency wiring; one instance per process. */
class AppContainer(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db: AppDatabase = AppDatabase.create(context)
    val prefs = Prefs(context)
    val api = ApiClient()
    val auth = AuthManager(prefs, api)
    val sync = SyncManager(context, db, prefs, api, auth)
    val repo = LedgerRepository(db) { sync.requestSync() }
    val imports = ImportService(api, auth) { sync.requestSync() }

    /** Biometric app lock for this session. */
    val lock = AppLock()

    /** Add type asked for from the home screen widget, until the Add screen takes it. */
    val addRequest = MutableStateFlow<String?>(null)

    fun start() {
        scope.launch {
            val session = prefs.currentSession()
            if (session != null && !session.expired) {
                sync.schedulePeriodicSync()
                sync.requestSync()
            }
        }
        // Writes made while a sync was already running would otherwise wait for
        // the next trigger: whenever changes are queued and nothing runs, sync.
        scope.launch {
            combine(db.dao().outboxCount(), sync.state, prefs.session) { pending, state, session ->
                pending > 0 && !state.running && session != null && !session.expired
            }.distinctUntilChanged().collect { needsSync ->
                if (needsSync) sync.requestSync()
            }
        }
    }

    /**
     * Signing in again as the same user (after the session expired) keeps the
     * local data and the queued changes, which are then sent.
     */
    suspend fun signIn(result: AuthResult) {
        // A different account must not see the previous user's cached data.
        val previous = prefs.currentSession()
        if (previous != null && previous.userId != result.user.id) clearLocalData()
        prefs.signIn(result.tokens, result.user)
        sync.schedulePeriodicSync()
        sync.requestSync()
    }

    suspend fun signOut() {
        lock.relock()
        sync.cancelAll()
        auth.revoke(scope)
        clearLocalData()
        prefs.signOut()
    }

    private suspend fun clearLocalData() {
        kotlinx.coroutines.withContext(Dispatchers.IO) { db.clearAllTables() }
    }
}
