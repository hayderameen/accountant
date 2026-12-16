package com.hayderameen.accountant.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Local mirror of the server collections. Amounts are integer cents,
 * dates are epoch milliseconds. Ids are MongoDB ObjectId hex strings.
 */

@Entity(tableName = "accounts")
data class AccountRow(
    @PrimaryKey val id: String,
    val name: String,
    val balance: Long,
    val currency: String,
)

@Entity(tableName = "categories")
data class CategoryRow(
    @PrimaryKey val id: String,
    val name: String,
    /** "income" | "expense" */
    val type: String,
)

/** A person or organisation you lend to / borrow from ("entity" on the server). */
@Entity(tableName = "parties")
data class PartyRow(
    @PrimaryKey val id: String,
    val name: String,
    /** Side the party was created on: "i_owe" | "they_owe_me" */
    val direction: String,
    val currency: String,
    /** Deleted once settled: hidden from lists and pickers, kept for history. */
    val deletedAt: Long? = null,
)

@Entity(
    tableName = "transactions",
    indices = [Index("date"), Index("accountId"), Index("toAccountId"), Index("categoryId"), Index("entityId")],
)
data class TxnRow(
    @PrimaryKey val id: String,
    /** "income" | "expense" | "transfer" */
    val type: String,
    val amount: Long,
    val date: Long,
    val accountId: String,
    val categoryId: String?,
    val toAccountId: String?,
    val entityId: String?,
    val currency: String,
    val memo: String?,
)

@Entity(tableName = "loans", indices = [Index("entityId"), Index("date")])
data class LoanRow(
    @PrimaryKey val id: String,
    val entityId: String,
    /** "loan_given" | "loan_received" | "repayment_made" | "repayment_received" */
    val type: String,
    val amount: Long,
    val currency: String,
    val date: Long,
    val memo: String?,
)

/** Money you owe a party (loan taken, or created by an automation from income). */
@Entity(tableName = "obligations", indices = [Index("entityId"), Index("sourceTransactionId")])
data class ObligationRow(
    @PrimaryKey val id: String,
    val entityId: String,
    val sourceTransactionId: String?,
    val automationId: String?,
    val totalDue: Long,
    val paid: Long,
    val currency: String,
    /** "pending" | "partial" | "fulfilled" */
    val status: String,
    val memo: String?,
    val createdAt: Long,
)

val ObligationRow.remaining: Long get() = totalDue - paid
val ObligationRow.isOpen: Boolean get() = status == "pending" || status == "partial"

/** An expense that paid back obligations, with the per-obligation split as JSON. */
@Entity(tableName = "payment_backs", indices = [Index("entityId"), Index("transactionId")])
data class PaymentBackRow(
    @PrimaryKey val id: String,
    val entityId: String,
    val transactionId: String,
    val totalAmount: Long,
    val currency: String,
    val date: Long,
    /** JSON array of {"obligationId": String, "amountApplied": Long} */
    val allocations: String,
)

@Entity(tableName = "automations")
data class AutomationRow(
    @PrimaryKey val id: String,
    val name: String,
    val percentage: Double,
    val targetEntityId: String,
    val active: Boolean,
)

/** A change made on the device that still has to be sent to the server, in order. */
@Entity(tableName = "outbox")
data class OutboxOp(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val method: String,
    val path: String,
    val body: String?,
    /** Short human description, shown if the server rejects it */
    val label: String,
    val createdAt: Long,
    val attempts: Int = 0,
    val lastError: String? = null,
)
