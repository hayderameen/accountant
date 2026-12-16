package com.hayderameen.accountant.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hayderameen.accountant.data.db.LedgerDao
import com.hayderameen.accountant.domain.MonthGroup
import com.hayderameen.accountant.domain.PartySummary
import com.hayderameen.accountant.domain.groupLedger
import com.hayderameen.accountant.domain.partySummaries
import com.hayderameen.accountant.ui.components.LocalContainer
import com.hayderameen.accountant.ui.components.Period
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/*
 * Derived, observed views of the local database. They recompute whenever a
 * table changes (local edit or merged sync), so screens never fetch.
 */

fun LedgerDao.partySummariesFlow(): Flow<List<PartySummary>> =
    combine(parties(), loans(), obligations()) { p, l, o ->
        partySummaries(p.filter { it.deletedAt == null }, l, o)
    }

@Composable
fun rememberPartySummaries(): List<PartySummary> {
    val dao = LocalContainer.current.db.dao()
    val summaries by remember { dao.partySummariesFlow() }.collectAsStateWithLifecycle(emptyList())
    return summaries
}

/** Main ledger: transactions + loan entries + obligations (for loan totals). */
fun LedgerDao.ledgerFlow(period: Period): Flow<List<MonthGroup>> {
    val (from, to) = period.range()
    return combine(transactionsBetween(from, to), loansBetween(from, to), obligations()) { t, l, o ->
        groupLedger(t, l, o.filter { it.createdAt in from..to })
    }
}

/** Ledger of one account (including transfers into it). */
fun LedgerDao.accountLedgerFlow(accountId: String, period: Period): Flow<List<MonthGroup>> {
    val (from, to) = period.range()
    return accountTransactions(accountId, from, to).map { groupLedger(it, emptyList()) }
}

fun LedgerDao.categoryLedgerFlow(categoryId: String, period: Period): Flow<List<MonthGroup>> {
    val (from, to) = period.range()
    return categoryTransactions(categoryId, from, to).map { groupLedger(it, emptyList()) }
}

fun LedgerDao.searchFlow(query: String): Flow<List<MonthGroup>> =
    if (query.isBlank()) flowOf(emptyList())
    else searchTransactions(query.trim()).map { groupLedger(it, emptyList()) }
