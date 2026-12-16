package com.hayderameen.accountant.domain

import com.hayderameen.accountant.data.db.LoanRow
import com.hayderameen.accountant.data.db.ObligationRow
import com.hayderameen.accountant.data.db.PartyRow
import com.hayderameen.accountant.data.db.PaymentBackRow
import com.hayderameen.accountant.data.db.TxnRow
import com.hayderameen.accountant.data.db.isOpen
import com.hayderameen.accountant.data.db.remaining
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/*
 * Pure functions mirroring the server's balance rules, so the app shows the
 * same numbers offline as the web app shows online.
 */

/** Signed net per currency: positive = they owe you, negative = you owe them. */
data class NetBalance(
    val currency: String,
    val balance: Long,
    val theyOweMe: Long,
    val iOwe: Long,
)

data class PartySummary(
    val party: PartyRow,
    val net: List<NetBalance>,
) {
    /** What you owe them, per currency (positive amounts). */
    val iOweBalances: List<Pair<String, Long>>
        get() = net.filter { it.balance < 0 }.map { it.currency to -it.balance }

    /** What they owe you, per currency. */
    val theyOweBalances: List<Pair<String, Long>>
        get() = net.filter { it.balance > 0 }.map { it.currency to it.balance }

    val isSettled: Boolean get() = net.none { it.balance != 0L }

    /** Nothing owed either way, in any currency: the party may be deleted. */
    val canDelete: Boolean get() = net.all { it.theyOweMe == 0L && it.iOwe == 0L }
}

/** Loan-ledger side only: loan_given − repayment_received. */
fun theyOweMeByCurrency(loans: List<LoanRow>): Map<String, Long> {
    val map = sortedMapOf<String, Long>()
    for (loan in loans) {
        val delta = when (loan.type) {
            "loan_given" -> loan.amount
            "repayment_received" -> -loan.amount
            else -> 0L
        }
        if (delta != 0L) map[loan.currency] = (map[loan.currency] ?: 0L) + delta
    }
    return map.filterValues { it != 0L }
}

/** Open obligations: what you still owe, per currency. */
fun iOweByCurrency(obligations: List<ObligationRow>): Map<String, Long> {
    val map = sortedMapOf<String, Long>()
    for (o in obligations) {
        if (!o.isOpen) continue
        map[o.currency] = (map[o.currency] ?: 0L) + o.remaining
    }
    return map
}

fun netBalances(loans: List<LoanRow>, obligations: List<ObligationRow>): List<NetBalance> {
    val they = theyOweMeByCurrency(loans)
    val owe = iOweByCurrency(obligations)
    return (they.keys + owe.keys).toSortedSet().map { currency ->
        val t = they[currency] ?: 0L
        val i = owe[currency] ?: 0L
        NetBalance(currency, t - i, t, i)
    }.filter { it.balance != 0L || it.theyOweMe != 0L || it.iOwe != 0L }
}

fun partySummaries(
    parties: List<PartyRow>,
    loans: List<LoanRow>,
    obligations: List<ObligationRow>,
): List<PartySummary> {
    val loansByParty = loans.groupBy { it.entityId }
    val obligationsByParty = obligations.groupBy { it.entityId }
    return parties.map { party ->
        PartySummary(
            party,
            netBalances(
                loansByParty[party.id].orEmpty(),
                obligationsByParty[party.id].orEmpty(),
            ),
        )
    }
}

/** Sums (currency, amount) pairs into one total per currency. */
fun sumByCurrency(items: List<Pair<String, Long>>): List<Pair<String, Long>> =
    items.groupBy({ it.first }, { it.second })
        .mapValues { (_, v) -> v.sum() }
        .toSortedMap()
        .map { it.key to it.value }

/** One FIFO allocation line of a payment against an obligation. */
data class Allocation(val obligationId: String, val amountApplied: Long)

/** Same order as the server: oldest open obligation in that currency first. */
fun allocateFifo(
    obligations: List<ObligationRow>,
    amount: Long,
    currency: String,
): Pair<List<Allocation>, List<ObligationRow>> {
    var left = amount
    val allocations = mutableListOf<Allocation>()
    val updated = mutableListOf<ObligationRow>()
    for (o in obligations.sortedBy { it.createdAt }) {
        if (left <= 0) break
        if (!o.isOpen || o.currency != currency) continue
        val owed = o.remaining
        if (owed <= 0) continue
        val applied = minOf(left, owed)
        val paid = o.paid + applied
        updated += o.copy(paid = paid, status = obligationStatus(paid, o.totalDue))
        allocations += Allocation(o.id, applied)
        left -= applied
    }
    return allocations to updated
}

fun obligationStatus(paid: Long, totalDue: Long): String = when {
    paid <= 0 -> "pending"
    paid >= totalDue -> "fulfilled"
    else -> "partial"
}

// ── Ledger grouping ─────────────────────────────────────────────────────

/** Either a regular transaction or a loan-ledger entry, for mixed lists. */
sealed interface LedgerItem {
    val id: String
    val date: Long

    data class Txn(val txn: TxnRow) : LedgerItem {
        override val id get() = txn.id
        override val date get() = txn.date
    }

    data class Loan(val loan: LoanRow) : LedgerItem {
        override val id get() = loan.id
        override val date get() = loan.date
    }
}

data class CurrencyTotals(val currency: String, val income: Long, val expense: Long) {
    val net: Long get() = income - expense
}

data class LoanTotals(
    val currency: String,
    val borrowed: Long,
    val lent: Long,
    val borrowedRepaid: Long,
    val lentRepaid: Long,
) {
    val isEmpty: Boolean get() = borrowed == 0L && lent == 0L && borrowedRepaid == 0L && lentRepaid == 0L
}

data class DayGroup(val date: LocalDate, val items: List<LedgerItem>)

data class MonthGroup(
    val month: YearMonth,
    val totals: List<CurrencyTotals>,
    val loanTotals: List<LoanTotals>,
    val days: List<DayGroup>,
)

val zone: ZoneId get() = ZoneId.systemDefault()

fun Long.toLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

/** Income/expense per currency, skipping loan-linked transactions (as on the web). */
fun totalsByCurrency(transactions: List<TxnRow>): List<CurrencyTotals> =
    transactions.filter { it.entityId == null && it.type != "transfer" }
        .groupBy { it.currency }
        .toSortedMap()
        .map { (currency, list) ->
            CurrencyTotals(
                currency,
                list.filter { it.type == "income" }.sumOf { it.amount },
                list.filter { it.type == "expense" }.sumOf { it.amount },
            )
        }

/** Loan flows per currency from loan entries, obligations and loan-linked transactions. */
fun loanTotals(
    loans: List<LoanRow>,
    obligations: List<ObligationRow>,
    transactions: List<TxnRow>,
): List<LoanTotals> {
    data class Acc(var borrowed: Long = 0, var lent: Long = 0, var borrowedRepaid: Long = 0, var lentRepaid: Long = 0)

    val map = sortedMapOf<String, Acc>()
    fun acc(c: String) = map.getOrPut(c) { Acc() }
    for (l in loans) {
        when (l.type) {
            "loan_received" -> acc(l.currency).borrowed += l.amount
            "loan_given" -> acc(l.currency).lent += l.amount
            "repayment_made" -> acc(l.currency).borrowedRepaid += l.amount
            "repayment_received" -> acc(l.currency).lentRepaid += l.amount
        }
    }
    for (o in obligations) acc(o.currency).borrowed += o.totalDue
    for (t in transactions) {
        if (t.entityId == null) continue
        if (t.type == "income") acc(t.currency).borrowed += t.amount
        if (t.type == "expense") acc(t.currency).borrowedRepaid += t.amount
    }
    return map.map { (c, a) -> LoanTotals(c, a.borrowed, a.lent, a.borrowedRepaid, a.lentRepaid) }
        .filterNot { it.isEmpty }
}

fun groupLedger(
    transactions: List<TxnRow>,
    loans: List<LoanRow>,
    obligations: List<ObligationRow> = emptyList(),
): List<MonthGroup> {
    val items: List<LedgerItem> =
        transactions.map { LedgerItem.Txn(it) } + loans.map { LedgerItem.Loan(it) }
    val byMonth = items.groupBy { YearMonth.from(it.date.toLocalDate()) }
    val txnsByMonth = transactions.groupBy { YearMonth.from(it.date.toLocalDate()) }
    val loansByMonth = loans.groupBy { YearMonth.from(it.date.toLocalDate()) }
    val obligationsByMonth = obligations.groupBy { YearMonth.from(it.createdAt.toLocalDate()) }
    val months = (byMonth.keys + obligationsByMonth.keys).toSortedSet(compareByDescending { it })

    return months.map { month ->
        val monthItems = byMonth[month].orEmpty()
        val days = monthItems
            .groupBy { it.date.toLocalDate() }
            .toSortedMap(compareByDescending { it })
            .map { (day, list) -> DayGroup(day, list.sortedByDescending { it.date }) }
        val monthTxns = txnsByMonth[month].orEmpty()
        MonthGroup(
            month = month,
            totals = totalsByCurrency(monthTxns),
            loanTotals = loanTotals(
                loansByMonth[month].orEmpty(),
                obligationsByMonth[month].orEmpty(),
                monthTxns,
            ),
            days = days,
        )
    }
}

// ── Party activity ──────────────────────────────────────────────────────

data class ActivityItem(
    val id: String,
    val date: Long,
    /** "add" increases what is owed, "pay" reduces it */
    val kind: String,
    val side: String,
    val amount: Long,
    val currency: String,
    val label: String,
    val memo: String?,
    /** Record whose memo this item shows: "obligation" | "transaction" | "loan" */
    val source: String,
    val sourceId: String,
)

fun partyActivity(
    obligations: List<ObligationRow>,
    paymentBacks: List<PaymentBackRow>,
    loans: List<LoanRow>,
    linkedTransactions: Map<String, TxnRow>,
    automationNames: Map<String, Pair<String, Double>>,
): List<ActivityItem> {
    val items = mutableListOf<ActivityItem>()
    for (o in obligations) {
        val source = o.sourceTransactionId?.let { linkedTransactions[it] }
        val automation = o.automationId?.let { automationNames[it] }
        val label = when {
            automation != null -> "${automation.first} (${formatPercent(automation.second)}%)"
            o.sourceTransactionId != null -> "From income"
            else -> "Loan taken"
        }
        items += ActivityItem(
            id = o.id,
            date = source?.date ?: o.createdAt,
            kind = "add",
            side = "i_owe",
            amount = o.totalDue,
            currency = o.currency,
            label = label,
            memo = o.memo ?: source?.memo,
            source = "obligation",
            sourceId = o.id,
        )
    }
    for (pb in paymentBacks) {
        val txn = linkedTransactions[pb.transactionId]
        items += ActivityItem(
            id = pb.id,
            date = pb.date,
            kind = "pay",
            side = "i_owe",
            amount = pb.totalAmount,
            currency = pb.currency,
            label = "Paid back",
            memo = txn?.memo,
            source = "transaction",
            sourceId = pb.transactionId,
        )
    }
    for (l in loans) {
        val isAdd = l.type == "loan_given" || l.type == "loan_received"
        val side = if (l.type == "loan_given" || l.type == "repayment_received") "they_owe_me" else "i_owe"
        items += ActivityItem(
            id = l.id,
            date = l.date,
            kind = if (isAdd) "add" else "pay",
            side = side,
            amount = l.amount,
            currency = l.currency,
            label = loanLabel(l.type),
            memo = l.memo,
            source = "loan",
            sourceId = l.id,
        )
    }
    return items.sortedByDescending { it.date }
}

fun loanLabel(type: String): String = when (type) {
    "loan_given" -> "Loan given"
    "repayment_received" -> "Repayment received"
    "loan_received" -> "Loan taken"
    else -> "Paid back"
}

private fun formatPercent(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
