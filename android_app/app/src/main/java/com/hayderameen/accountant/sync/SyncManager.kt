package com.hayderameen.accountant.sync

import android.content.Context
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.hayderameen.accountant.data.Prefs
import com.hayderameen.accountant.data.api.ApiClient
import com.hayderameen.accountant.data.api.ApiException
import com.hayderameen.accountant.data.auth.AuthManager
import com.hayderameen.accountant.data.auth.SessionExpiredException
import com.hayderameen.accountant.data.db.AccountRow
import com.hayderameen.accountant.data.db.AppDatabase
import com.hayderameen.accountant.data.db.AutomationRow
import com.hayderameen.accountant.data.db.CategoryRow
import com.hayderameen.accountant.data.db.LoanRow
import com.hayderameen.accountant.data.db.ObligationRow
import com.hayderameen.accountant.data.db.PartyRow
import com.hayderameen.accountant.data.db.PaymentBackRow
import com.hayderameen.accountant.data.db.TxnRow
import com.hayderameen.accountant.data.FALLBACK_CURRENCY
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

data class SyncState(
    val running: Boolean = false,
    /** Last transient problem (offline, server down); cleared on success */
    val error: String? = null,
    /** Changes the server refused; they were dropped and the server's data kept */
    val rejected: List<String> = emptyList(),
)

enum class SyncOutcome { Done, Retry, Skipped }

/**
 * Push-then-pull sync:
 *  1. Send outbox entries to the API one by one, oldest first.
 *  2. Pull everything changed since the last pull and merge it, but only while
 *     the outbox is empty, so the server copy never overwrites unsent changes.
 * The UI only reads Room, so none of this blocks the user.
 */
class SyncManager(
    private val context: Context,
    private val db: AppDatabase,
    private val prefs: Prefs,
    private val api: ApiClient,
    private val auth: AuthManager,
) {
    private val dao = db.dao()
    private val mutex = Mutex()
    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    /** Ask WorkManager to sync as soon as there is a network connection. */
    fun requestSync() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(networkConstraint)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(ONE_TIME_WORK, ExistingWorkPolicy.KEEP, request)
    }

    /** Background safety net: pull remote changes and retry stuck pushes periodically. */
    fun schedulePeriodicSync() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(networkConstraint)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun cancelAll() {
        WorkManager.getInstance(context).cancelUniqueWork(ONE_TIME_WORK)
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
    }

    fun dismissRejected() = _state.update { it.copy(rejected = emptyList()) }

    suspend fun syncNow(): SyncOutcome = mutex.withLock {
        val session = prefs.currentSession() ?: return SyncOutcome.Skipped
        // Expired login: keep every queued change and wait for the user to sign in again.
        if (session.expired) return SyncOutcome.Skipped
        _state.update { it.copy(running = true) }
        try {
            // A write can land while we pull; loop until a pull applies cleanly.
            repeat(4) {
                if (!pushOutbox()) return SyncOutcome.Retry
                if (pull()) {
                    _state.update { it.copy(error = null) }
                    return SyncOutcome.Done
                }
            }
            SyncOutcome.Retry
        } catch (e: SessionExpiredException) {
            _state.update { it.copy(error = null) }
            SyncOutcome.Skipped
        } catch (e: ApiException) {
            _state.update { it.copy(error = e.message) }
            SyncOutcome.Retry
        } catch (e: IOException) {
            _state.update { it.copy(error = offlineMessage(e)) }
            SyncOutcome.Retry
        } finally {
            _state.update { it.copy(running = false) }
        }
    }

    /** @return false when a transient failure stopped the push (retry later). */
    private suspend fun pushOutbox(): Boolean {
        while (true) {
            val op = dao.firstOutboxOp() ?: return true
            try {
                auth.authorized { url, token -> api.request(url, op.method, op.path, op.body, token) }
                dao.deleteOutbox(op.seq)
            } catch (e: ApiException) {
                when {
                    e.status == 401 -> throw e
                    // Already gone on the server: nothing left to do.
                    e.status == 404 && op.method == "DELETE" -> dao.deleteOutbox(op.seq)
                    e.isPermanent -> {
                        // The server refused it; keep its data and tell the user.
                        dao.deleteOutbox(op.seq)
                        _state.update { it.copy(rejected = it.rejected + "${op.label}: ${e.message}") }
                    }
                    else -> {
                        dao.markOutboxFailed(op.seq, e.message ?: "Server error")
                        _state.update { it.copy(error = e.message) }
                        return false
                    }
                }
            } catch (e: IOException) {
                dao.markOutboxFailed(op.seq, offlineMessage(e))
                _state.update { it.copy(error = offlineMessage(e)) }
                return false
            }
        }
    }

    /** @return false if local changes appeared meanwhile, so the merge was skipped. */
    private suspend fun pull(): Boolean {
        val since = prefs.currentSyncMeta().serverTime
        val query = since?.let { "?since=" + URLEncoder.encode(it, "UTF-8") } ?: ""
        val response = JSONObject(
            auth.authorized { url, token -> api.request(url, "GET", "/sync$query", null, token) },
        )
        val changes = response.getJSONObject("changes")
        val ids = response.getJSONObject("ids")

        val applied = db.withTransaction {
            if (dao.outboxCountOnce() > 0) return@withTransaction false
            merge(changes, ids)
            true
        }
        if (applied) {
            prefs.recordSync(response.getString("serverTime"))
            prefs.updateUser(ApiClient.parseUser(response.getJSONObject("user")))
        }
        return applied
    }

    private suspend fun merge(changes: JSONObject, ids: JSONObject) {
        val parties = changes.rows("entities") { o ->
            PartyRow(
                id = o.getString("_id"),
                name = o.optString("name"),
                direction = o.optString("direction", "i_owe"),
                currency = o.str("currency") ?: FALLBACK_CURRENCY,
                deletedAt = o.str("deletedAt")?.let { o.date("deletedAt") },
            )
        }
        dao.upsertParties(parties)
        val partyCurrency = dao.partiesOnce().associate { it.id to it.currency }

        dao.upsertAccounts(
            changes.rows("accounts") { o ->
                AccountRow(o.getString("_id"), o.optString("name"), o.cents("balance"), o.str("currency") ?: FALLBACK_CURRENCY)
            },
        )
        dao.upsertCategories(
            changes.rows("categories") { o ->
                CategoryRow(o.getString("_id"), o.optString("name"), o.optString("type", "expense"))
            },
        )
        dao.upsertTransactions(
            changes.rows("transactions") { o ->
                TxnRow(
                    id = o.getString("_id"),
                    type = o.optString("type"),
                    amount = o.cents("amount"),
                    date = o.date("date"),
                    accountId = o.optString("accountId"),
                    categoryId = o.str("categoryId"),
                    toAccountId = o.str("toAccountId"),
                    entityId = o.str("entityId"),
                    currency = o.str("currency") ?: FALLBACK_CURRENCY,
                    memo = o.str("memo"),
                )
            },
        )
        dao.upsertLoans(
            changes.rows("loans") { o ->
                val entityId = o.optString("entityId")
                LoanRow(
                    id = o.getString("_id"),
                    entityId = entityId,
                    type = o.optString("type"),
                    amount = o.cents("amount"),
                    currency = o.str("currency") ?: partyCurrency[entityId] ?: FALLBACK_CURRENCY,
                    date = o.date("date"),
                    memo = o.str("memo"),
                )
            },
        )
        dao.upsertObligations(
            changes.rows("obligations") { o ->
                val entityId = o.optString("entityId")
                ObligationRow(
                    id = o.getString("_id"),
                    entityId = entityId,
                    sourceTransactionId = o.str("sourceTransactionId"),
                    automationId = o.str("automationId"),
                    totalDue = o.cents("totalDue"),
                    paid = o.cents("paid"),
                    currency = o.str("currency") ?: partyCurrency[entityId] ?: FALLBACK_CURRENCY,
                    status = o.optString("status", "pending"),
                    memo = o.str("memo"),
                    createdAt = o.date("createdAt"),
                )
            },
        )
        dao.upsertPaymentBacks(
            changes.rows("paymentBacks") { o ->
                val entityId = o.optString("entityId")
                val split = JSONArray()
                val source = o.optJSONArray("allocations") ?: JSONArray()
                for (i in 0 until source.length()) {
                    val line = source.getJSONObject(i)
                    split.put(
                        JSONObject()
                            .put("obligationId", line.optString("obligationId"))
                            .put("amountApplied", line.cents("amountApplied")),
                    )
                }
                PaymentBackRow(
                    id = o.getString("_id"),
                    entityId = entityId,
                    transactionId = o.optString("transactionId"),
                    totalAmount = o.cents("totalAmount"),
                    currency = o.str("currency") ?: partyCurrency[entityId] ?: FALLBACK_CURRENCY,
                    date = o.date("date"),
                    allocations = split.toString(),
                )
            },
        )
        dao.upsertAutomations(
            changes.rows("automations") { o ->
                AutomationRow(
                    id = o.getString("_id"),
                    name = o.optString("name"),
                    percentage = o.optDouble("percentage", 0.0),
                    targetEntityId = o.optString("targetEntityId"),
                    active = o.optBoolean("active", true),
                )
            },
        )

        // Drop anything the server no longer has (deleted elsewhere).
        prune(ids, "accounts", dao.accountIds()) { dao.deleteAccounts(it) }
        prune(ids, "categories", dao.categoryIds()) { dao.deleteCategories(it) }
        prune(ids, "entities", dao.partyIds()) { dao.deleteParties(it) }
        prune(ids, "transactions", dao.transactionIds()) { dao.deleteTransactions(it) }
        prune(ids, "loans", dao.loanIds()) { dao.deleteLoans(it) }
        prune(ids, "obligations", dao.obligationIds()) { dao.deleteObligations(it) }
        prune(ids, "paymentBacks", dao.paymentBackIds()) { dao.deletePaymentBacks(it) }
        prune(ids, "automations", dao.automationIds()) { dao.deleteAutomations(it) }
    }

    private suspend fun prune(
        ids: JSONObject,
        name: String,
        local: List<String>,
        delete: suspend (List<String>) -> Unit,
    ) {
        val remote = ids.optJSONArray(name) ?: return
        val keep = HashSet<String>(remote.length())
        for (i in 0 until remote.length()) keep += remote.getString(i)
        // Chunked: older SQLite builds allow at most 999 bound variables.
        local.filterNot { it in keep }.chunked(500).forEach { delete(it) }
    }

    private fun offlineMessage(e: IOException) =
        "Offline: changes are saved on this phone and will sync later" +
            (e.message?.let { " ($it)" } ?: "")

    companion object {
        private const val ONE_TIME_WORK = "sync-now"
        private const val PERIODIC_WORK = "sync-periodic"
        private val networkConstraint = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
    }
}

// ── JSON helpers ────────────────────────────────────────────────────────

private inline fun <T> JSONObject.rows(name: String, map: (JSONObject) -> T): List<T> {
    val array = optJSONArray(name) ?: return emptyList()
    return (0 until array.length()).map { map(array.getJSONObject(it)) }
}

/** String value, or null when missing / JSON null / blank. */
private fun JSONObject.str(name: String): String? {
    if (!has(name) || isNull(name)) return null
    return optString(name).takeIf { it.isNotBlank() }
}

/** Amounts are stored as numbers (cents); tolerate doubles. */
private fun JSONObject.cents(name: String): Long = optDouble(name, 0.0).roundToLong()

private fun JSONObject.date(name: String): Long =
    str(name)?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
