package com.hayderameen.accountant.data

import androidx.room.withTransaction
import com.hayderameen.accountant.data.db.AccountRow
import com.hayderameen.accountant.data.db.AppDatabase
import com.hayderameen.accountant.data.db.AutomationRow
import com.hayderameen.accountant.data.db.CategoryRow
import com.hayderameen.accountant.data.db.LoanRow
import com.hayderameen.accountant.data.db.ObligationRow
import com.hayderameen.accountant.data.db.OutboxOp
import com.hayderameen.accountant.data.db.PartyRow
import com.hayderameen.accountant.data.db.PaymentBackRow
import com.hayderameen.accountant.data.db.TxnRow
import com.hayderameen.accountant.domain.allocateFifo
import com.hayderameen.accountant.domain.iOweByCurrency
import com.hayderameen.accountant.domain.obligationStatus
import com.hayderameen.accountant.domain.theyOweMeByCurrency
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import kotlin.math.roundToLong

/** A change the app refused locally (same rules the server enforces). */
class ValidationException(message: String) : Exception(message)

/**
 * All writes go through here. Each one updates the local database the same
 * way the server would and queues the matching API request in the outbox,
 * inside a single database transaction. Sync sends the outbox later.
 */
class LedgerRepository(
    private val db: AppDatabase,
    private val requestSync: () -> Unit,
) {
    private val dao = db.dao()

    private suspend fun <T> write(block: suspend () -> T): T {
        val result = db.withTransaction { block() }
        requestSync()
        return result
    }

    private suspend fun enqueue(method: String, path: String, body: JSONObject?, label: String) {
        dao.insertOutbox(
            OutboxOp(
                method = method,
                path = path,
                body = body?.toString(),
                label = label,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    private fun iso(millis: Long): String = Instant.ofEpochMilli(millis).toString()

    private fun fail(message: String): Nothing = throw ValidationException(message)

    private fun money(cents: Long, currency: String) =
        "${"%.2f".format(cents / 100.0)} $currency"

    // ── Transactions ────────────────────────────────────────────────────

    suspend fun createTransaction(
        type: String,
        amount: Long,
        accountId: String,
        currency: String,
        date: Long = System.currentTimeMillis(),
        categoryId: String? = null,
        toAccountId: String? = null,
        entityId: String? = null,
        memo: String? = null,
    ): String = write {
        if (amount <= 0) fail("Enter a valid amount")
        val account = dao.account(accountId) ?: fail("Account not found")
        val toAccount = if (type == "transfer") {
            if (toAccountId == null) fail("Choose the account to transfer to")
            dao.account(toAccountId) ?: fail("Destination account not found")
        } else null

        var openObligations = emptyList<ObligationRow>()
        var remaining = 0L
        if (type == "expense" && entityId != null) {
            dao.party(entityId) ?: fail("Entity not found")
            openObligations = dao.obligationsForParty(entityId)
            remaining = iOweByCurrency(openObligations)[currency] ?: 0L
            if (remaining in 1 until amount) {
                fail("Payment cannot exceed ${money(remaining, currency)} remaining")
            }
        }

        val id = ObjectIds.next()
        val cleanMemo = memo?.trim()?.takeIf { it.isNotEmpty() }

        when (type) {
            "transfer" -> {
                dao.upsertAccounts(
                    listOf(
                        account.copy(balance = account.balance - amount),
                        toAccount!!.copy(balance = toAccount.balance + amount),
                    ),
                )
            }
            "income" -> dao.upsertAccounts(listOf(account.copy(balance = account.balance + amount)))
            "expense" -> dao.upsertAccounts(listOf(account.copy(balance = account.balance - amount)))
        }

        dao.upsertTransactions(
            listOf(
                TxnRow(
                    id = id,
                    type = type,
                    amount = amount,
                    date = date,
                    accountId = accountId,
                    categoryId = categoryId,
                    toAccountId = if (type == "transfer") toAccountId else null,
                    entityId = if (type == "expense") entityId else null,
                    currency = currency,
                    memo = cleanMemo,
                ),
            ),
        )

        // Income automations: the server does the same when it receives the income.
        if (type == "income") {
            val now = System.currentTimeMillis()
            val generated = dao.activeAutomations().map { rule ->
                ObligationRow(
                    id = ObjectIds.next(),
                    entityId = rule.targetEntityId,
                    sourceTransactionId = id,
                    automationId = rule.id,
                    totalDue = (amount * rule.percentage / 100.0).roundToLong(),
                    paid = 0,
                    currency = currency,
                    status = "pending",
                    memo = null,
                    createdAt = now,
                )
            }
            if (generated.isNotEmpty()) dao.upsertObligations(generated)
        }

        // Loan repayment: apply oldest-first to open obligations.
        if (type == "expense" && entityId != null && remaining > 0) {
            val (allocations, updated) = allocateFifo(openObligations, amount, currency)
            dao.upsertObligations(updated)
            val split = JSONArray()
            allocations.forEach {
                split.put(JSONObject().put("obligationId", it.obligationId).put("amountApplied", it.amountApplied))
            }
            dao.upsertPaymentBacks(
                listOf(
                    PaymentBackRow(
                        id = ObjectIds.next(),
                        entityId = entityId,
                        transactionId = id,
                        totalAmount = amount,
                        currency = currency,
                        date = date,
                        allocations = split.toString(),
                    ),
                ),
            )
        }

        val body = JSONObject()
            .put("_id", id)
            .put("type", type)
            .put("amount", amount)
            .put("date", iso(date))
            .put("accountId", accountId)
            .put("currency", currency)
        categoryId?.let { body.put("categoryId", it) }
        if (type == "transfer") body.put("toAccountId", toAccountId)
        if (type == "expense" && entityId != null) body.put("entityId", entityId)
        cleanMemo?.let { body.put("memo", it) }
        enqueue("POST", "/transactions", body, "Add $type of ${money(amount, currency)}")
        id
    }

    /** Memo always; amount and date only for plain expenses (no loan link). */
    suspend fun updateTransaction(id: String, memo: String, amount: Long?, date: Long?) = write {
        val txn = dao.transaction(id) ?: fail("Transaction not found")
        val changesAmountOrDate = (amount != null && amount != txn.amount) || (date != null && date != txn.date)
        if (changesAmountOrDate) {
            val linked = txn.entityId != null || dao.paymentBackForTransaction(id) != null
            if (txn.type != "expense" || linked) {
                fail("Only the memo can be edited: amount and date are editable for plain expenses only")
            }
        }
        if (amount != null && amount <= 0) fail("Enter a valid amount")

        val body = JSONObject()
        var updated = txn
        val cleanMemo = memo.trim()
        if (cleanMemo != txn.memo.orEmpty()) {
            updated = updated.copy(memo = cleanMemo.ifEmpty { null })
            body.put("memo", cleanMemo)
        }
        if (amount != null && amount != txn.amount) {
            val delta = amount - txn.amount
            dao.account(txn.accountId)?.let { dao.upsertAccounts(listOf(it.copy(balance = it.balance - delta))) }
            updated = updated.copy(amount = amount)
            body.put("amount", amount)
        }
        if (date != null && date != txn.date) {
            updated = updated.copy(date = date)
            body.put("date", iso(date))
        }
        if (body.length() == 0) return@write
        dao.upsertTransactions(listOf(updated))
        enqueue("PATCH", "/transactions/$id", body, "Edit ${txn.type}")
    }

    suspend fun deleteTransaction(id: String) = write {
        val txn = dao.transaction(id) ?: fail("Transaction not found")

        if (txn.type == "income") {
            val fromIncome = dao.obligationsFromTransaction(id)
            if (fromIncome.any { it.paid > 0 }) {
                fail(
                    "Cannot delete this income: payments were already applied to pending loans from it. " +
                        "Delete those expense payments first.",
                )
            }
            dao.deleteObligations(fromIncome.map { it.id })
        }

        if (txn.type == "expense") {
            dao.paymentBackForTransaction(id)?.let { pb ->
                val split = JSONArray(pb.allocations)
                val reversed = mutableListOf<ObligationRow>()
                for (i in 0 until split.length()) {
                    val line = split.getJSONObject(i)
                    val obligation = dao.obligation(line.getString("obligationId")) ?: continue
                    val paid = maxOf(0L, obligation.paid - line.getLong("amountApplied"))
                    reversed += obligation.copy(paid = paid, status = obligationStatus(paid, obligation.totalDue))
                }
                dao.upsertObligations(reversed)
                dao.deletePaymentBacks(listOf(pb.id))
            }
        }

        val accounts = mutableListOf<AccountRow>()
        dao.account(txn.accountId)?.let {
            val delta = when (txn.type) {
                "income" -> -txn.amount
                else -> txn.amount // expense and transfer-out both come back
            }
            accounts += it.copy(balance = it.balance + delta)
        }
        if (txn.type == "transfer") {
            txn.toAccountId?.let { dao.account(it) }?.let { accounts += it.copy(balance = it.balance - txn.amount) }
        }
        dao.upsertAccounts(accounts)
        dao.deleteTransactions(listOf(id))
        enqueue("DELETE", "/transactions/$id", null, "Delete ${txn.type}")
    }

    // ── Loans (parties, loan entries, obligations) ───────────────────────

    suspend fun createParty(
        name: String,
        direction: String,
        currency: String,
        initialAmount: Long,
    ): String = write {
        val clean = name.trim()
        if (clean.isEmpty()) fail("Enter a name")
        if (initialAmount <= 0) fail("Enter a valid amount")
        if (dao.partiesOnce().any { it.deletedAt == null && it.name.trim().equals(clean, ignoreCase = true) }) {
            fail("An entity with this name already exists")
        }
        val id = ObjectIds.next()
        val childId = ObjectIds.next()
        val now = System.currentTimeMillis()
        dao.upsertParties(listOf(PartyRow(id, clean, direction, currency)))
        if (direction == "i_owe") {
            dao.upsertObligations(
                listOf(ObligationRow(childId, id, null, null, initialAmount, 0, currency, "pending", null, now)),
            )
        } else {
            dao.upsertLoans(listOf(LoanRow(childId, id, "loan_given", initialAmount, currency, now, null)))
        }
        enqueue(
            "POST",
            "/entities",
            JSONObject()
                .put("_id", id)
                .put("initialRecordId", childId)
                .put("name", clean)
                .put("direction", direction)
                .put("currency", currency)
                .put("initialAmount", initialAmount),
            "Add loan for $clean",
        )
        id
    }

    /** loan_given / repayment_received (and the rarer loan_received / repayment_made). */
    /** Only when nothing is owed either way and no automation sends money to it (as on the server). */
    suspend fun deleteParty(id: String) = write {
        val party = dao.party(id) ?: fail("Entity not found")
        if (party.deletedAt != null) return@write
        val loans = dao.loansForParty(id)
        val obligations = dao.obligationsForParty(id)
        if (theyOweMeByCurrency(loans).values.any { it != 0L } || iOweByCurrency(obligations).values.any { it != 0L }) {
            fail("${party.name} still has an open balance")
        }
        dao.automationsForParty(id).firstOrNull()?.let {
            fail("The automation \"${it.name}\" sends money to ${party.name}. Delete it first.")
        }
        dao.upsertParties(listOf(party.copy(deletedAt = System.currentTimeMillis())))
        enqueue("DELETE", "/entities/$id", null, "Delete ${party.name}")
    }

    suspend fun createLoanEntry(
        entityId: String,
        type: String,
        amount: Long,
        currency: String,
        accountId: String?,
        memo: String?,
    ) = write {
        if (amount <= 0) fail("Enter a valid amount")
        val party = dao.party(entityId) ?: fail("Entity not found")
        if (type == "repayment_received" || type == "repayment_made") {
            val owed = theyOweMeByCurrency(dao.loansForParty(entityId))[currency] ?: 0L
            if (amount > owed) fail("Repayment cannot exceed ${money(owed, currency)} owed")
        }
        val account = accountId?.let { dao.account(it) ?: fail("Account not found") }
        if (account != null) {
            val delta = if (type == "repayment_received" || type == "loan_received") amount else -amount
            dao.upsertAccounts(listOf(account.copy(balance = account.balance + delta)))
        }
        val id = ObjectIds.next()
        val cleanMemo = memo?.trim()?.takeIf { it.isNotEmpty() }
        dao.upsertLoans(listOf(LoanRow(id, entityId, type, amount, currency, System.currentTimeMillis(), cleanMemo)))
        val body = JSONObject()
            .put("_id", id)
            .put("entityId", entityId)
            .put("type", type)
            .put("amount", amount)
            .put("currency", currency)
        accountId?.let { body.put("accountId", it) }
        cleanMemo?.let { body.put("memo", it) }
        enqueue("POST", "/loans", body, "Record ${type.replace('_', ' ')} for ${party.name}")
    }

    /** "I borrowed more" – a manual obligation. */
    suspend fun createObligation(entityId: String, amount: Long, currency: String, memo: String?) = write {
        if (amount <= 0) fail("Enter a valid amount")
        val party = dao.party(entityId) ?: fail("Entity not found")
        val id = ObjectIds.next()
        val cleanMemo = memo?.trim()?.takeIf { it.isNotEmpty() }
        dao.upsertObligations(
            listOf(
                ObligationRow(id, entityId, null, null, amount, 0, currency, "pending", cleanMemo, System.currentTimeMillis()),
            ),
        )
        val body = JSONObject().put("_id", id).put("totalDue", amount).put("currency", currency)
        cleanMemo?.let { body.put("memo", it) }
        enqueue("POST", "/entities/$entityId/obligations", body, "Record loan taken from ${party.name}")
    }

    suspend fun updateLoanMemo(id: String, memo: String) = write {
        val loan = dao.loan(id) ?: fail("Loan entry not found")
        val clean = memo.trim()
        dao.upsertLoans(listOf(loan.copy(memo = clean.ifEmpty { null })))
        enqueue("PATCH", "/loans/$id", JSONObject().put("memo", clean), "Edit loan memo")
    }

    suspend fun updateObligationMemo(id: String, memo: String) = write {
        val obligation = dao.obligation(id) ?: fail("Loan entry not found")
        val clean = memo.trim()
        dao.upsertObligations(listOf(obligation.copy(memo = clean.ifEmpty { null })))
        enqueue("PATCH", "/entities/obligations/$id", JSONObject().put("memo", clean), "Edit loan memo")
    }

    // ── Accounts & categories ───────────────────────────────────────────

    suspend fun createAccount(name: String, balance: Long, currency: String): String = write {
        val clean = name.trim()
        if (clean.isEmpty()) fail("Enter a name")
        val id = ObjectIds.next()
        dao.upsertAccounts(listOf(AccountRow(id, clean, balance, currency)))
        enqueue(
            "POST",
            "/accounts",
            JSONObject().put("_id", id).put("name", clean).put("balance", balance).put("currency", currency),
            "Add account $clean",
        )
        id
    }

    suspend fun updateAccount(id: String, name: String, balance: Long, currency: String) = write {
        val account = dao.account(id) ?: fail("Account not found")
        val clean = name.trim()
        if (clean.isEmpty()) fail("Enter a name")
        dao.upsertAccounts(listOf(account.copy(name = clean, balance = balance, currency = currency)))
        enqueue(
            "PATCH",
            "/accounts/$id",
            JSONObject().put("name", clean).put("balance", balance).put("currency", currency),
            "Edit account $clean",
        )
    }

    suspend fun deleteAccount(id: String) = write {
        val account = dao.account(id) ?: fail("Account not found")
        dao.deleteAccounts(listOf(id))
        enqueue("DELETE", "/accounts/$id", null, "Delete account ${account.name}")
    }

    suspend fun createCategory(name: String, type: String): String = write {
        val clean = name.trim()
        if (clean.isEmpty()) fail("Enter a name")
        val id = ObjectIds.next()
        dao.upsertCategories(listOf(CategoryRow(id, clean, type)))
        enqueue(
            "POST",
            "/categories",
            JSONObject().put("_id", id).put("name", clean).put("type", type),
            "Add category $clean",
        )
        id
    }

    suspend fun renameCategory(id: String, name: String) = write {
        val category = dao.category(id) ?: fail("Category not found")
        val clean = name.trim()
        if (clean.isEmpty()) fail("Enter a name")
        dao.upsertCategories(listOf(category.copy(name = clean)))
        enqueue("PATCH", "/categories/$id", JSONObject().put("name", clean), "Rename category $clean")
    }

    suspend fun deleteCategory(id: String) = write {
        val category = dao.category(id) ?: fail("Category not found")
        dao.deleteCategories(listOf(id))
        enqueue("DELETE", "/categories/$id", null, "Delete category ${category.name}")
    }

    // ── Automations ─────────────────────────────────────────────────────

    /**
     * New income rule. Either targets an existing party or creates a new
     * "I owe" party named [newPartyName] (the server does the same).
     */
    suspend fun createAutomation(
        name: String,
        percentage: Double,
        targetEntityId: String?,
        newPartyName: String?,
        newPartyCurrency: String,
    ): String = write {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) fail("Enter a rule name")
        if (percentage.isNaN() || percentage <= 0 || percentage > 100) fail("Enter a percentage between 0 and 100")
        val id = ObjectIds.next()
        val body = JSONObject().put("_id", id).put("name", cleanName).put("percentage", percentage)
        val target: String
        if (newPartyName != null) {
            val partyName = newPartyName.trim().ifEmpty { cleanName }
            if (dao.partiesOnce().any { it.deletedAt == null && it.name.trim().equals(partyName, ignoreCase = true) }) {
                fail("An entity with this name already exists")
            }
            target = ObjectIds.next()
            dao.upsertParties(listOf(PartyRow(target, partyName, "i_owe", newPartyCurrency)))
            body.put("newEntityId", target)
                .put("newEntityName", partyName)
                .put("entityCurrency", newPartyCurrency)
        } else {
            if (targetEntityId == null) fail("Choose who the money goes to")
            dao.party(targetEntityId) ?: fail("Entity not found")
            target = targetEntityId
            body.put("targetEntityId", target)
        }
        dao.upsertAutomations(listOf(AutomationRow(id, cleanName, percentage, target, active = true)))
        enqueue("POST", "/automations", body, "Add automation $cleanName")
        id
    }

    suspend fun setAutomationActive(id: String, active: Boolean) = write {
        val rule = dao.automation(id) ?: fail("Automation not found")
        dao.upsertAutomations(listOf(rule.copy(active = active)))
        enqueue("PATCH", "/automations/$id", JSONObject().put("active", active), "${if (active) "Turn on" else "Turn off"} ${rule.name}")
    }

    suspend fun updateAutomation(id: String, name: String, percentage: Double) = write {
        val rule = dao.automation(id) ?: fail("Automation not found")
        val clean = name.trim()
        if (clean.isEmpty()) fail("Enter a rule name")
        if (percentage.isNaN() || percentage <= 0 || percentage > 100) fail("Enter a percentage between 0 and 100")
        dao.upsertAutomations(listOf(rule.copy(name = clean, percentage = percentage)))
        enqueue(
            "PATCH",
            "/automations/$id",
            JSONObject().put("name", clean).put("percentage", percentage),
            "Edit automation $clean",
        )
    }

    suspend fun deleteAutomation(id: String) = write {
        val rule = dao.automation(id) ?: fail("Automation not found")
        dao.deleteAutomations(listOf(id))
        enqueue("DELETE", "/automations/$id", null, "Delete automation ${rule.name}")
    }

    // ── Settings ────────────────────────────────────────────────────────

    suspend fun setDefaultCurrency(prefs: Prefs, currency: String) {
        write {
            enqueue("PATCH", "/settings", JSONObject().put("defaultCurrency", currency), "Change default currency")
        }
        prefs.setDefaultCurrency(currency)
    }

    suspend fun setRunAutomationsOnImport(prefs: Prefs, value: Boolean) {
        write {
            enqueue(
                "PATCH",
                "/settings",
                JSONObject().put("runAutomationsOnImport", value),
                "Change import automation setting",
            )
        }
        prefs.setRunAutomationsOnImport(value)
    }
}
