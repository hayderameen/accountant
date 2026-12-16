package com.hayderameen.accountant.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LedgerDao {

    // ── Observed reads (UI) ──────────────────────────────────────────────

    @Query("SELECT * FROM accounts ORDER BY name COLLATE NOCASE")
    fun accounts(): Flow<List<AccountRow>>

    @Query("SELECT * FROM categories ORDER BY name COLLATE NOCASE")
    fun categories(): Flow<List<CategoryRow>>

    @Query("SELECT * FROM parties ORDER BY name COLLATE NOCASE")
    fun parties(): Flow<List<PartyRow>>

    @Query("SELECT * FROM transactions")
    fun allTransactions(): Flow<List<TxnRow>>

    @Query("SELECT * FROM transactions WHERE date BETWEEN :from AND :to ORDER BY date DESC")
    fun transactionsBetween(from: Long, to: Long): Flow<List<TxnRow>>

    @Query(
        "SELECT * FROM transactions WHERE date BETWEEN :from AND :to " +
            "AND (accountId = :accountId OR toAccountId = :accountId) ORDER BY date DESC",
    )
    fun accountTransactions(accountId: String, from: Long, to: Long): Flow<List<TxnRow>>

    @Query(
        "SELECT * FROM transactions WHERE date BETWEEN :from AND :to " +
            "AND categoryId = :categoryId ORDER BY date DESC",
    )
    fun categoryTransactions(categoryId: String, from: Long, to: Long): Flow<List<TxnRow>>

    @Query("SELECT * FROM transactions ORDER BY date DESC LIMIT :limit")
    fun recentTransactions(limit: Int): Flow<List<TxnRow>>

    @Query(
        "SELECT * FROM transactions WHERE memo LIKE '%' || :q || '%' " +
            "OR type LIKE '%' || :q || '%' OR currency LIKE '%' || :q || '%' " +
            "OR categoryId IN (SELECT id FROM categories WHERE name LIKE '%' || :q || '%') " +
            "OR accountId IN (SELECT id FROM accounts WHERE name LIKE '%' || :q || '%') " +
            "OR toAccountId IN (SELECT id FROM accounts WHERE name LIKE '%' || :q || '%') " +
            "OR entityId IN (SELECT id FROM parties WHERE name LIKE '%' || :q || '%') " +
            "ORDER BY date DESC LIMIT 1000",
    )
    fun searchTransactions(q: String): Flow<List<TxnRow>>

    @Query("SELECT * FROM loans ORDER BY date DESC LIMIT :limit")
    fun recentLoans(limit: Int): Flow<List<LoanRow>>

    @Query("SELECT * FROM loans WHERE date BETWEEN :from AND :to ORDER BY date DESC")
    fun loansBetween(from: Long, to: Long): Flow<List<LoanRow>>

    @Query("SELECT * FROM loans")
    fun loans(): Flow<List<LoanRow>>

    @Query("SELECT * FROM obligations")
    fun obligations(): Flow<List<ObligationRow>>

    @Query("SELECT * FROM payment_backs")
    fun paymentBacks(): Flow<List<PaymentBackRow>>

    @Query("SELECT * FROM transactions WHERE id IN (SELECT transactionId FROM payment_backs WHERE entityId = :entityId) OR id IN (SELECT sourceTransactionId FROM obligations WHERE entityId = :entityId)")
    fun transactionsLinkedToParty(entityId: String): Flow<List<TxnRow>>

    @Query("SELECT * FROM automations")
    fun automations(): Flow<List<AutomationRow>>

    @Query("SELECT COUNT(*) FROM outbox")
    fun outboxCount(): Flow<Int>

    @Query("SELECT * FROM outbox WHERE lastError IS NOT NULL ORDER BY seq LIMIT 1")
    fun firstFailingOp(): Flow<OutboxOp?>

    // ── One-shot reads (business logic) ──────────────────────────────────

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun account(id: String): AccountRow?

    @Query("SELECT * FROM accounts ORDER BY name COLLATE NOCASE")
    suspend fun accountsOnce(): List<AccountRow>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun category(id: String): CategoryRow?

    @Query("SELECT * FROM parties WHERE id = :id")
    suspend fun party(id: String): PartyRow?

    @Query("SELECT * FROM parties")
    suspend fun partiesOnce(): List<PartyRow>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun transaction(id: String): TxnRow?

    @Query("SELECT * FROM loans WHERE id = :id")
    suspend fun loan(id: String): LoanRow?

    @Query("SELECT * FROM loans WHERE entityId = :entityId")
    suspend fun loansForParty(entityId: String): List<LoanRow>

    @Query("SELECT * FROM obligations WHERE id = :id")
    suspend fun obligation(id: String): ObligationRow?

    @Query("SELECT * FROM obligations WHERE entityId = :entityId ORDER BY createdAt ASC")
    suspend fun obligationsForParty(entityId: String): List<ObligationRow>

    @Query("SELECT * FROM obligations WHERE sourceTransactionId = :transactionId")
    suspend fun obligationsFromTransaction(transactionId: String): List<ObligationRow>

    @Query("SELECT * FROM payment_backs WHERE transactionId = :transactionId LIMIT 1")
    suspend fun paymentBackForTransaction(transactionId: String): PaymentBackRow?

    @Query("SELECT * FROM automations WHERE id = :id")
    suspend fun automation(id: String): AutomationRow?

    @Query("SELECT * FROM automations WHERE targetEntityId = :entityId")
    suspend fun automationsForParty(entityId: String): List<AutomationRow>

    @Query("SELECT * FROM automations WHERE active = 1")
    suspend fun activeAutomations(): List<AutomationRow>

    @Query("SELECT * FROM outbox ORDER BY seq LIMIT 1")
    suspend fun firstOutboxOp(): OutboxOp?

    @Query("SELECT COUNT(*) FROM outbox")
    suspend fun outboxCountOnce(): Int

    // ── Writes ───────────────────────────────────────────────────────────

    @Upsert suspend fun upsertAccounts(rows: List<AccountRow>)
    @Upsert suspend fun upsertCategories(rows: List<CategoryRow>)
    @Upsert suspend fun upsertParties(rows: List<PartyRow>)
    @Upsert suspend fun upsertTransactions(rows: List<TxnRow>)
    @Upsert suspend fun upsertLoans(rows: List<LoanRow>)
    @Upsert suspend fun upsertObligations(rows: List<ObligationRow>)
    @Upsert suspend fun upsertPaymentBacks(rows: List<PaymentBackRow>)
    @Upsert suspend fun upsertAutomations(rows: List<AutomationRow>)

    @Query("DELETE FROM accounts WHERE id IN (:ids)") suspend fun deleteAccounts(ids: List<String>)
    @Query("DELETE FROM categories WHERE id IN (:ids)") suspend fun deleteCategories(ids: List<String>)
    @Query("DELETE FROM parties WHERE id IN (:ids)") suspend fun deleteParties(ids: List<String>)
    @Query("DELETE FROM transactions WHERE id IN (:ids)") suspend fun deleteTransactions(ids: List<String>)
    @Query("DELETE FROM loans WHERE id IN (:ids)") suspend fun deleteLoans(ids: List<String>)
    @Query("DELETE FROM obligations WHERE id IN (:ids)") suspend fun deleteObligations(ids: List<String>)
    @Query("DELETE FROM payment_backs WHERE id IN (:ids)") suspend fun deletePaymentBacks(ids: List<String>)
    @Query("DELETE FROM automations WHERE id IN (:ids)") suspend fun deleteAutomations(ids: List<String>)

    @Query("SELECT id FROM accounts") suspend fun accountIds(): List<String>
    @Query("SELECT id FROM categories") suspend fun categoryIds(): List<String>
    @Query("SELECT id FROM parties") suspend fun partyIds(): List<String>
    @Query("SELECT id FROM transactions") suspend fun transactionIds(): List<String>
    @Query("SELECT id FROM loans") suspend fun loanIds(): List<String>
    @Query("SELECT id FROM obligations") suspend fun obligationIds(): List<String>
    @Query("SELECT id FROM payment_backs") suspend fun paymentBackIds(): List<String>
    @Query("SELECT id FROM automations") suspend fun automationIds(): List<String>

    @Insert suspend fun insertOutbox(op: OutboxOp)

    @Query("DELETE FROM outbox WHERE seq = :seq")
    suspend fun deleteOutbox(seq: Long)

    @Query("UPDATE outbox SET attempts = attempts + 1, lastError = :error WHERE seq = :seq")
    suspend fun markOutboxFailed(seq: Long, error: String)
}
