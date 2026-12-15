package com.hayderameen.accountant.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hayderameen.accountant.domain.LedgerItem
import com.hayderameen.accountant.domain.MonthGroup
import com.hayderameen.accountant.domain.sumByCurrency
import com.hayderameen.accountant.domain.totalsByCurrency
import com.hayderameen.accountant.ui.accountLedgerFlow
import com.hayderameen.accountant.ui.categoryLedgerFlow
import com.hayderameen.accountant.ui.components.BalanceLines
import com.hayderameen.accountant.ui.components.EmptyText
import com.hayderameen.accountant.ui.components.Field
import com.hayderameen.accountant.ui.components.LoanEntryRow
import com.hayderameen.accountant.ui.components.LocalContainer
import com.hayderameen.accountant.ui.components.PageTitle
import com.hayderameen.accountant.ui.components.Panel
import com.hayderameen.accountant.ui.components.Period
import com.hayderameen.accountant.ui.components.PeriodSelector
import com.hayderameen.accountant.ui.components.RangeMode
import com.hayderameen.accountant.ui.components.RowCard
import com.hayderameen.accountant.ui.components.SectionLabel
import com.hayderameen.accountant.ui.components.SummaryBoxes
import com.hayderameen.accountant.ui.components.TransactionRow
import com.hayderameen.accountant.ui.components.ledgerMonths
import com.hayderameen.accountant.ui.components.rememberLookups
import com.hayderameen.accountant.ui.formatMoney
import com.hayderameen.accountant.ui.ledgerFlow
import com.hayderameen.accountant.ui.rememberPartySummaries
import com.hayderameen.accountant.ui.searchFlow
import com.hayderameen.accountant.ui.theme.Palette

val screenPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)

@Composable
fun ScreenList(content: LazyListScope.() -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = screenPadding, content = content)
}

@Composable
fun BackHeader(label: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = label, tint = Palette.paperMuted)
        }
        Text(label, color = Palette.paperMuted, fontSize = 14.sp)
    }
}

// ── Dashboard ───────────────────────────────────────────────────────────

@Composable
fun DashboardScreen(openLoan: (String) -> Unit, openLoans: () -> Unit) {
    val dao = LocalContainer.current.db.dao()
    val lookups = rememberLookups()
    val summaries = rememberPartySummaries()
    val recentTxns by remember { dao.recentTransactions(5) }.collectAsStateWithLifecycle(emptyList())
    val recentLoans by remember { dao.recentLoans(5) }.collectAsStateWithLifecycle(emptyList())
    val recent = remember(recentTxns, recentLoans) {
        (recentTxns.map { LedgerItem.Txn(it) } + recentLoans.map { LedgerItem.Loan(it) })
            .sortedByDescending { it.date }
            .take(5)
    }
    val pending = summaries.filter { it.iOweBalances.isNotEmpty() }
    val takeBack = summaries.filter { it.theyOweBalances.isNotEmpty() }

    ScreenList {
        item { PageTitle("Dashboard", eyebrow = "Overview") }

        item { SectionHeader("Pending loans", "See all", openLoans) }
        item { CurrencyTotalsPanel("Total remaining", sumByCurrency(pending.flatMap { it.iOweBalances }), Palette.red) }
        if (pending.isEmpty()) item { EmptyText("Nothing owed yet.") }
        items(pending, key = { "p-" + it.party.id }) { s ->
            Column(Modifier.padding(bottom = 8.dp)) {
                RowCard(onClick = { openLoan(s.party.id) }) {
                    Text(s.party.name, color = Palette.paper, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    BalanceLines(s.iOweBalances, Palette.red)
                }
            }
        }

        item { SectionHeader("Money to take back", "See all", openLoans) }
        item { CurrencyTotalsPanel("Total owed to you", sumByCurrency(takeBack.flatMap { it.theyOweBalances }), Palette.green) }
        if (takeBack.isEmpty()) item { EmptyText("No one owes you yet.") }
        items(takeBack, key = { "t-" + it.party.id }) { s ->
            Column(Modifier.padding(bottom = 8.dp)) {
                RowCard(onClick = { openLoan(s.party.id) }) {
                    Text(s.party.name, color = Palette.paper, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    BalanceLines(s.theyOweBalances, Palette.green)
                }
            }
        }

        item { SectionHeader("Recent transactions") }
        if (recent.isEmpty()) item { EmptyText("No transactions yet.") }
        items(recent, key = { "r-" + it.id }) { item ->
            Column(Modifier.padding(bottom = 8.dp)) {
                when (item) {
                    is LedgerItem.Txn -> TransactionRow(item.txn, lookups, hideDate = false)
                    is LedgerItem.Loan -> LoanEntryRow(item.loan, lookups)
                }
            }
        }
    }
}

@Composable
fun SectionHeader(label: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        Modifier.padding(top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionLabel(label, Modifier.weight(1f))
        if (action != null && onAction != null) {
            Text(
                action,
                color = Palette.blueBright,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 8.dp).clickable(onClick = onAction),
            )
        }
    }
}

@Composable
fun CurrencyTotalsPanel(title: String, totals: List<Pair<String, Long>>, color: androidx.compose.ui.graphics.Color) {
    if (totals.isEmpty()) return
    Column(Modifier.padding(bottom = 10.dp)) {
        Panel {
            SectionLabel(title)
            totals.forEach { (currency, amount) ->
                Row {
                    Text(currency, color = Palette.paperMuted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(formatMoney(amount, currency), color = color, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                }
            }
        }
    }
}

// ── Ledger ──────────────────────────────────────────────────────────────

@Composable
fun LedgerScreen(openSearch: () -> Unit) {
    val dao = LocalContainer.current.db.dao()
    val lookups = rememberLookups()
    var period by rememberSaveable(stateSaver = Period.saver) { mutableStateOf(Period()) }
    val months by remember(period) { dao.ledgerFlow(period) }.collectAsStateWithLifecycle(emptyList())

    ScreenList {
        item {
            Row(verticalAlignment = Alignment.Top) {
                PageTitle("Transactions", modifier = Modifier.weight(1f))
                IconButton(onClick = openSearch) {
                    Icon(Icons.Filled.Search, contentDescription = "Search", tint = Palette.paperMuted)
                }
            }
        }
        item { PeriodSelector(period) { period = it } }
        combinedSummary(period, months)
        if (months.isEmpty()) item { EmptyText("No transactions in this period.") }
        ledgerMonths(months, lookups)
    }
}

private fun LazyListScope.combinedSummary(period: Period, months: List<MonthGroup>) {
    if (period.mode == RangeMode.Month || months.size < 2) return
    val txns = months.flatMap { m -> m.days.flatMap { d -> d.items.filterIsInstance<LedgerItem.Txn>().map { it.txn } } }
    val totals = totalsByCurrency(txns)
    val loanTotals = months.flatMap { it.loanTotals }.groupBy { it.currency }.map { (c, list) ->
        com.hayderameen.accountant.domain.LoanTotals(
            c,
            list.sumOf { it.borrowed },
            list.sumOf { it.lent },
            list.sumOf { it.borrowedRepaid },
            list.sumOf { it.lentRepaid },
        )
    }
    item(key = "combined") { SummaryBoxes(period.combinedTitle, totals, loanTotals, accent = true) }
}

/** Shared screen for one account's or one category's transactions. */
@Composable
fun FilteredLedgerScreen(
    title: String,
    eyebrow: String?,
    backLabel: String,
    onBack: () -> Unit,
    emptyText: String,
    flow: (Period) -> kotlinx.coroutines.flow.Flow<List<MonthGroup>>,
) {
    val lookups = rememberLookups()
    var period by rememberSaveable(stateSaver = Period.saver) { mutableStateOf(Period()) }
    val months by remember(period) { flow(period) }.collectAsStateWithLifecycle(emptyList())

    ScreenList {
        item { BackHeader(backLabel, onBack) }
        item { PageTitle(title, eyebrow = eyebrow) }
        item { PeriodSelector(period) { period = it } }
        combinedSummary(period, months)
        if (months.isEmpty()) item { EmptyText(emptyText) }
        ledgerMonths(months, lookups)
    }
}

@Composable
fun AccountLedgerScreen(accountId: String, onBack: () -> Unit) {
    val dao = LocalContainer.current.db.dao()
    val lookups = rememberLookups()
    val account = lookups.accounts[accountId]
    FilteredLedgerScreen(
        title = account?.name ?: "Account",
        eyebrow = account?.let { "Balance ${formatMoney(it.balance, it.currency)}" },
        backLabel = "Accounts",
        onBack = onBack,
        emptyText = "No transactions in this account for this period.",
        flow = { dao.accountLedgerFlow(accountId, it) },
    )
}

@Composable
fun CategoryLedgerScreen(categoryId: String, onBack: () -> Unit) {
    val dao = LocalContainer.current.db.dao()
    val lookups = rememberLookups()
    val category = lookups.categories[categoryId]
    FilteredLedgerScreen(
        title = category?.name ?: "Category",
        eyebrow = category?.let { "${it.type} category" },
        backLabel = "Categories",
        onBack = onBack,
        emptyText = "No transactions in this category for this period.",
        flow = { dao.categoryLedgerFlow(categoryId, it) },
    )
}

// ── Search ──────────────────────────────────────────────────────────────

@Composable
fun SearchScreen(onBack: () -> Unit) {
    val dao = LocalContainer.current.db.dao()
    val lookups = rememberLookups()
    var query by rememberSaveable { mutableStateOf("") }
    val months by remember(query) { dao.searchFlow(query) }.collectAsStateWithLifecycle(emptyList())
    val count = months.sumOf { m -> m.days.sumOf { it.items.size } }

    ScreenList {
        item { BackHeader("Transactions", onBack) }
        item { PageTitle("Search") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                Field(query, { query = it }, "Memo, category, account, person…")
                if (query.isNotBlank()) SectionLabel("$count result${if (count == 1) "" else "s"}")
            }
        }
        if (query.isNotBlank() && months.isEmpty()) item { EmptyText("No matches for “$query”") }
        ledgerMonths(months, lookups)
    }
}
