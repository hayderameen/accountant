package com.hayderameen.accountant.domain

import com.hayderameen.accountant.data.db.CategoryRow
import com.hayderameen.accountant.data.db.LoanRow
import com.hayderameen.accountant.data.db.ObligationRow
import com.hayderameen.accountant.data.db.PartyRow
import com.hayderameen.accountant.data.db.PaymentBackRow
import com.hayderameen.accountant.data.db.TxnRow
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields

/*
 * Port of server/src/services/statsService.ts, computed from the local database
 * so Stats works offline. Same rules: transfers and loan-linked transactions
 * are not income/expense; loans count taken, given and both kinds of repayment.
 */

enum class GroupBy(val label: String) { Day("Day"), Week("Week"), Month("Month") }

data class Bucket(val key: String, val label: String)

data class CategoryTotal(val categoryId: String?, val name: String, val amount: Long)

data class IncomeExpensePoint(val bucket: Bucket, val income: Long, val expense: Long)

data class IncomeExpenseStats(
    val currency: String,
    val income: Long,
    val expense: Long,
    val incomeCategories: List<CategoryTotal>,
    val expenseCategories: List<CategoryTotal>,
    val series: List<IncomeExpensePoint>,
) {
    val net: Long get() = income - expense
}

data class LoanFlows(
    val taken: Long = 0,
    val given: Long = 0,
    val repaymentsMade: Long = 0,
    val repaymentsReceived: Long = 0,
) {
    val total: Long get() = taken + given + repaymentsMade + repaymentsReceived

    fun add(metric: LoanMetric, amount: Long) = when (metric) {
        LoanMetric.Taken -> copy(taken = taken + amount)
        LoanMetric.Given -> copy(given = given + amount)
        LoanMetric.RepaymentsMade -> copy(repaymentsMade = repaymentsMade + amount)
        LoanMetric.RepaymentsReceived -> copy(repaymentsReceived = repaymentsReceived + amount)
    }
}

enum class LoanMetric { Taken, Given, RepaymentsMade, RepaymentsReceived }

data class LoanPoint(val bucket: Bucket, val flows: LoanFlows)

data class LoanEntityTotal(
    val entityId: String,
    val name: String,
    /** "i_owe" | "they_owe_me" */
    val direction: String,
    val flows: LoanFlows,
)

data class LoanStats(
    val currency: String,
    val flows: LoanFlows,
    val byEntity: List<LoanEntityTotal>,
    val series: List<LoanPoint>,
)

data class Stats(
    val incomeExpense: List<IncomeExpenseStats>,
    val loans: List<LoanStats>,
)

/** Everything stats needs, read once from the database. */
data class StatsSource(
    val transactions: List<TxnRow>,
    val loans: List<LoanRow>,
    val obligations: List<ObligationRow>,
    val paymentBacks: List<PaymentBackRow>,
    val parties: List<PartyRow>,
    val categories: List<CategoryRow>,
) {
    val transactionDates: Map<String, Long> by lazy { transactions.associate { it.id to it.date } }

    /** Oldest dated record, for "All time". */
    val earliest: Long? by lazy {
        (transactions.map { it.date } + loans.map { it.date } + obligations.map { it.createdAt } +
            paymentBacks.map { it.date }).filter { it > 0 }.minOrNull()
    }
}

private val dayLabel = DateTimeFormatter.ofPattern("MMM d")
private val monthLabel = DateTimeFormatter.ofPattern("MMM yyyy")

fun bucketFor(date: LocalDate, groupBy: GroupBy): Bucket = when (groupBy) {
    GroupBy.Day -> Bucket(date.toString(), date.format(dayLabel))
    GroupBy.Week -> {
        val year = date.get(IsoFields.WEEK_BASED_YEAR)
        val week = date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
        Bucket("$year-W${week.toString().padStart(2, '0')}", "Week $week")
    }
    GroupBy.Month -> {
        val month = YearMonth.from(date)
        Bucket(month.toString(), month.format(monthLabel))
    }
}

/** Every bucket between the two dates, so empty days/weeks still show up on charts. */
fun bucketSequence(from: LocalDate, to: LocalDate, groupBy: GroupBy): List<Bucket> {
    val seen = LinkedHashMap<String, Bucket>()
    var cursor = from
    while (!cursor.isAfter(to)) {
        val bucket = bucketFor(cursor, groupBy)
        seen.putIfAbsent(bucket.key, bucket)
        cursor = when (groupBy) {
            GroupBy.Month -> cursor.withDayOfMonth(1).plusMonths(1)
            else -> cursor.plusDays(1)
        }
    }
    val last = bucketFor(to, groupBy)
    seen.putIfAbsent(last.key, last)
    return seen.values.sortedBy { it.key }
}

private class IncomeExpenseAcc {
    var income = 0L
    var expense = 0L
    val incomeCategories = LinkedHashMap<String, CategoryTotal>()
    val expenseCategories = LinkedHashMap<String, CategoryTotal>()
    val series = HashMap<String, Pair<Long, Long>>()
}

private class LoanAcc {
    var flows = LoanFlows()
    val byEntity = LinkedHashMap<String, LoanEntityTotal>()
    val series = HashMap<String, LoanFlows>()
}

/** Stats for [from]..[to] (epoch millis, inclusive). */
fun computeStats(source: StatsSource, from: Long, to: Long, groupBy: GroupBy): Stats {
    val inRange = { t: Long -> t in from..to }
    val parties = source.parties.associateBy { it.id }
    val categories = source.categories.associateBy { it.id }
    val incomeExpense = sortedMapOf<String, IncomeExpenseAcc>()
    val loans = sortedMapOf<String, LoanAcc>()

    fun recordLoan(currency: String, date: Long, entityId: String?, metric: LoanMetric, amount: Long) {
        val acc = loans.getOrPut(currency) { LoanAcc() }
        acc.flows = acc.flows.add(metric, amount)
        val key = bucketFor(date.toLocalDate(), groupBy).key
        acc.series[key] = (acc.series[key] ?: LoanFlows()).add(metric, amount)
        if (entityId.isNullOrEmpty()) return
        val party = parties[entityId]
        val direction = party?.direction
            ?: if (metric == LoanMetric.Given || metric == LoanMetric.RepaymentsReceived) "they_owe_me" else "i_owe"
        val current = acc.byEntity[entityId] ?: LoanEntityTotal(entityId, party?.name ?: "Unknown", direction, LoanFlows())
        acc.byEntity[entityId] = current.copy(flows = current.flows.add(metric, amount))
    }

    val paymentTransactionIds = source.paymentBacks.filter { inRange(it.date) }.map { it.transactionId }.toSet()

    for (t in source.transactions) {
        if (!inRange(t.date)) continue
        if (t.type != "transfer" && t.entityId == null) {
            val acc = incomeExpense.getOrPut(t.currency) { IncomeExpenseAcc() }
            val isIncome = t.type == "income"
            if (isIncome) acc.income += t.amount else acc.expense += t.amount
            val category = t.categoryId?.let { categories[it] }
            val key = t.categoryId ?: "uncategorized"
            val map = if (isIncome) acc.incomeCategories else acc.expenseCategories
            val existing = map[key] ?: CategoryTotal(t.categoryId, category?.name?.trim().takeUnless { it.isNullOrEmpty() } ?: "Uncategorized", 0)
            map[key] = existing.copy(amount = existing.amount + t.amount)
            val bucket = bucketFor(t.date.toLocalDate(), groupBy).key
            val (inc, exp) = acc.series[bucket] ?: (0L to 0L)
            acc.series[bucket] = if (isIncome) (inc + t.amount) to exp else inc to (exp + t.amount)
        }
        if (t.entityId == null) continue
        if (t.type == "income") {
            recordLoan(t.currency, t.date, t.entityId, LoanMetric.Taken, t.amount)
        } else if (t.type == "expense" && t.id !in paymentTransactionIds) {
            recordLoan(t.currency, t.date, t.entityId, LoanMetric.RepaymentsMade, t.amount)
        }
    }

    for (o in source.obligations) {
        val date = o.sourceTransactionId?.let { source.transactionDates[it] } ?: o.createdAt
        if (!inRange(date)) continue
        recordLoan(o.currency, date, o.entityId, LoanMetric.Taken, o.totalDue)
    }

    for (l in source.loans) {
        if (!inRange(l.date)) continue
        val metric = when (l.type) {
            "loan_given" -> LoanMetric.Given
            "loan_received" -> LoanMetric.Taken
            "repayment_made" -> LoanMetric.RepaymentsMade
            else -> LoanMetric.RepaymentsReceived
        }
        recordLoan(l.currency, l.date, l.entityId, metric, l.amount)
    }

    for (p in source.paymentBacks) {
        if (!inRange(p.date)) continue
        recordLoan(p.currency, p.date, p.entityId, LoanMetric.RepaymentsMade, p.totalAmount)
    }

    val buckets = bucketSequence(from.toLocalDate(), to.toLocalDate(), groupBy)

    return Stats(
        incomeExpense = incomeExpense.map { (currency, acc) ->
            IncomeExpenseStats(
                currency = currency,
                income = acc.income,
                expense = acc.expense,
                incomeCategories = acc.incomeCategories.values.sortedByDescending { it.amount },
                expenseCategories = acc.expenseCategories.values.sortedByDescending { it.amount },
                series = buckets.map { b ->
                    val (inc, exp) = acc.series[b.key] ?: (0L to 0L)
                    IncomeExpensePoint(b, inc, exp)
                },
            )
        },
        loans = loans.map { (currency, acc) ->
            LoanStats(
                currency = currency,
                flows = acc.flows,
                byEntity = acc.byEntity.values.sortedByDescending { it.flows.total },
                series = buckets.map { b -> LoanPoint(b, acc.series[b.key] ?: LoanFlows()) },
            )
        },
    )
}
