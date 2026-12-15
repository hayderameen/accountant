package com.hayderameen.accountant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hayderameen.accountant.data.db.LedgerDao
import com.hayderameen.accountant.domain.GroupBy
import com.hayderameen.accountant.domain.IncomeExpenseStats
import com.hayderameen.accountant.domain.LoanFlows
import com.hayderameen.accountant.domain.LoanStats
import com.hayderameen.accountant.domain.Stats
import com.hayderameen.accountant.domain.StatsSource
import com.hayderameen.accountant.domain.computeStats
import com.hayderameen.accountant.domain.zone
import com.hayderameen.accountant.ui.components.BarChart
import com.hayderameen.accountant.ui.components.ChartColors
import com.hayderameen.accountant.ui.components.ChartSeries
import com.hayderameen.accountant.ui.components.DonutChart
import com.hayderameen.accountant.ui.components.EmptyText
import com.hayderameen.accountant.ui.components.GhostButton
import com.hayderameen.accountant.ui.components.LineChart
import com.hayderameen.accountant.ui.components.LocalContainer
import com.hayderameen.accountant.ui.components.PageTitle
import com.hayderameen.accountant.ui.components.Panel
import com.hayderameen.accountant.ui.components.Period
import com.hayderameen.accountant.ui.components.PeriodSelector
import com.hayderameen.accountant.ui.components.RangeMode
import com.hayderameen.accountant.ui.components.SectionLabel
import com.hayderameen.accountant.ui.components.SegmentChip
import com.hayderameen.accountant.ui.components.Slice
import com.hayderameen.accountant.ui.formatMoney
import com.hayderameen.accountant.ui.label
import com.hayderameen.accountant.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs

private enum class StatsTab { IncomeExpense, Loans }
private enum class StatsView { Range, Compare }

private val takenColor = Color(0xFFFF9F0A)
private val givenColor = Color(0xFF64D2FF)

fun LedgerDao.statsSourceFlow(): Flow<StatsSource> =
    combine(
        combine(allTransactions(), loans(), obligations(), paymentBacks(), parties()) { t, l, o, p, pa ->
            StatsSource(t, l, o, p, pa, emptyList())
        },
        categories(),
    ) { source, categories -> source.copy(categories = categories) }
        .flowOn(Dispatchers.Default)

private fun YearMonth.millisRange(): Pair<Long, Long> {
    val from = atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val to = plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
    return from to to
}

/** Day buckets suit one month; longer ranges read better by week or month. */
private fun defaultGroupBy(mode: RangeMode) = when (mode) {
    RangeMode.Month -> GroupBy.Day
    RangeMode.ThreeMonths, RangeMode.SixMonths -> GroupBy.Week
    RangeMode.Year, RangeMode.All -> GroupBy.Month
}

@Composable
fun StatsScreen(onBack: () -> Unit) {
    val dao = LocalContainer.current.db.dao()
    val source by remember { dao.statsSourceFlow() }.collectAsStateWithLifecycle(null)

    var tab by rememberSaveable { mutableStateOf(StatsTab.IncomeExpense) }
    var view by rememberSaveable { mutableStateOf(StatsView.Range) }
    var period by rememberSaveable(stateSaver = Period.saver) { mutableStateOf(Period()) }
    var groupBy by rememberSaveable { mutableStateOf(GroupBy.Day) }
    var compareMonths by rememberSaveable {
        val now = YearMonth.now()
        mutableStateOf(listOf(now.minusMonths(1).toString(), now.toString()))
    }
    var pickMonth by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }

    val months = compareMonths.map(YearMonth::parse)
    val computed by produceState<Any?>(null, source, view, period, groupBy, compareMonths) {
        val src = source ?: return@produceState
        value = withContext(Dispatchers.Default) {
            if (view == StatsView.Range) {
                val (rawFrom, rawTo) = period.range()
                val from = if (rawFrom == Long.MIN_VALUE) {
                    src.earliest ?: YearMonth.now().millisRange().first
                } else rawFrom
                val to = if (rawTo == Long.MAX_VALUE) YearMonth.now().millisRange().second else rawTo
                computeStats(src, from, to, groupBy)
            } else {
                months.map { m ->
                    val (from, to) = m.millisRange()
                    m to computeStats(src, from, to, groupBy)
                }
            }
        }
    }

    ScreenList {
        item { BackHeader("More", onBack) }
        item { PageTitle("Stats", eyebrow = "Analysis") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                SegmentChip("Income & Expenses", tab == StatsTab.IncomeExpense, { tab = StatsTab.IncomeExpense }, Modifier.weight(1f))
                SegmentChip("Loans", tab == StatsTab.Loans, { tab = StatsTab.Loans }, Modifier.weight(1f))
            }
        }
        item {
            Column(Modifier.padding(bottom = 14.dp)) {
                Panel {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SegmentChip("Date range", view == StatsView.Range, { view = StatsView.Range }, Modifier.weight(1f))
                        SegmentChip("Compare months", view == StatsView.Compare, { view = StatsView.Compare }, Modifier.weight(1f))
                    }
                    if (view == StatsView.Range) {
                        PeriodSelector(period) { next ->
                            if (next.mode != period.mode) groupBy = defaultGroupBy(next.mode)
                            period = next
                        }
                    } else {
                        MonthPicker(
                            month = YearMonth.parse(pickMonth),
                            onChange = { pickMonth = it.toString() },
                            canAdd = pickMonth !in compareMonths,
                            onAdd = { compareMonths = (compareMonths + pickMonth).sorted() },
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            compareMonths.forEach { value ->
                                SegmentChip("${YearMonth.parse(value).label()}  ✕", true, {
                                    if (compareMonths.size > 1) compareMonths = compareMonths - value
                                })
                            }
                        }
                    }
                    SectionLabel(if (view == StatsView.Range) "Group by" else "Compare by")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GroupBy.entries.forEach { g -> SegmentChip(g.label, groupBy == g, { groupBy = g }) }
                    }
                }
            }
        }

        when (val result = computed) {
            null -> item { EmptyText("Calculating…") }
            is Stats -> {
                val rows = if (tab == StatsTab.IncomeExpense) result.incomeExpense else result.loans
                if (rows.isEmpty()) item { Panel { EmptyText("No activity in this period.") } }
                if (tab == StatsTab.IncomeExpense) {
                    result.incomeExpense.forEach { data -> item(key = "ie-${data.currency}") { IncomeExpenseSection(data) } }
                } else {
                    result.loans.forEach { data -> item(key = "loan-${data.currency}") { LoanSection(data) } }
                }
            }
            is List<*> -> {
                @Suppress("UNCHECKED_CAST")
                val periods = result as List<Pair<YearMonth, Stats>>
                val currencies = periods.flatMap { (_, s) ->
                    if (tab == StatsTab.IncomeExpense) s.incomeExpense.map { it.currency } else s.loans.map { it.currency }
                }.distinct().sorted()
                if (currencies.isEmpty()) item { Panel { EmptyText("No activity in these months.") } }
                currencies.forEach { currency ->
                    item(key = "cmp-$currency") { ComparisonSection(currency, periods, tab, groupBy) }
                }
            }
        }
    }
}

@Composable
private fun MonthPicker(month: YearMonth, onChange: (YearMonth) -> Unit, canAdd: Boolean, onAdd: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onChange(month.minusMonths(1)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month", tint = Palette.paperMuted)
        }
        Text(month.label(), color = Palette.paper, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        IconButton(onClick = { onChange(month.plusMonths(1)) }, enabled = month < YearMonth.now()) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month", tint = Palette.paperMuted)
        }
        GhostButton("Add", onClick = onAdd, enabled = canAdd, color = Palette.blueBright)
    }
}

@Composable
private fun CurrencyHeader(currency: String, delta: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            SectionLabel("Currency")
            Text(currency, color = Palette.paper, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        }
        delta()
    }
}

/** "↑ 12.5% vs previous"; green when the change is good (less spending, for [inverse]). */
@Composable
private fun DeltaText(current: Long, previous: Long, inverse: Boolean = false) {
    if (previous <= 0) return
    val delta = current - previous
    val percent = abs(delta * 100.0 / previous)
    val favorable = if (inverse) delta <= 0 else delta >= 0
    Text(
        "${if (delta >= 0) "↑" else "↓"} ${String.format(Locale.US, "%.1f", percent)}% vs previous",
        color = if (favorable) Palette.green else Palette.red,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
    )
}

@Composable
private fun MetricGrid(metrics: List<Triple<String, Long, Color>>, currency: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        metrics.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (label, value, color) ->
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(0.dp),
                    ) {
                        Panel {
                            Text(label.uppercase(), color = color, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            Text(formatMoney(value, currency), color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (pair.size == 1) Column(Modifier.weight(1f)) {}
            }
        }
    }
}

@Composable
private fun ChartPanel(title: String, subtitle: String? = null, content: @Composable () -> Unit) {
    Panel {
        Column {
            SectionLabel(title)
            subtitle?.let { Text(it, color = Palette.mist, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp)) }
        }
        content()
    }
}

@Composable
private fun IncomeExpenseSection(data: IncomeExpenseStats) {
    val previous = data.series.getOrNull(data.series.size - 2)
    val current = data.series.lastOrNull()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 28.dp)) {
        CurrencyHeader(data.currency) {
            if (current != null && previous != null) DeltaText(current.expense, previous.expense, inverse = true)
        }
        MetricGrid(
            listOf(
                Triple("Income", data.income, Palette.green),
                Triple("Expenses", data.expense, Palette.red),
                Triple("Net", abs(data.net), if (data.net >= 0) Palette.blueBright else Palette.red),
            ),
            data.currency,
        )
        ChartPanel("Income vs expenses", "Activity over the selected period") {
            BarChart(
                labels = data.series.map { it.bucket.label },
                series = listOf(
                    ChartSeries("Income", Palette.green, data.series.map { it.income }),
                    ChartSeries("Expenses", Palette.red, data.series.map { it.expense }),
                ),
                currency = data.currency,
            )
        }
        ChartPanel("Where money was spent") {
            DonutChart(
                data.expenseCategories.mapIndexed { i, c -> Slice(c.name, c.amount, ChartColors[i % ChartColors.size]) },
                data.currency,
            )
        }
        ChartPanel("Where income came from") {
            DonutChart(
                data.incomeCategories.mapIndexed { i, c -> Slice(c.name, c.amount, ChartColors[i % ChartColors.size]) },
                data.currency,
            )
        }
    }
}

@Composable
private fun LoanSection(data: LoanStats) {
    val previous = data.series.getOrNull(data.series.size - 2)
    val current = data.series.lastOrNull()
    val f = data.flows
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 28.dp)) {
        CurrencyHeader(data.currency) {
            if (current != null && previous != null) DeltaText(current.flows.total, previous.flows.total)
        }
        MetricGrid(
            listOf(
                Triple("Taken", f.taken, takenColor),
                Triple("Given", f.given, Palette.blueBright),
                Triple("Paid back", f.repaymentsMade, Palette.red),
                Triple("Repaid to me", f.repaymentsReceived, Palette.green),
            ),
            data.currency,
        )
        ChartPanel("Loan activity split") {
            DonutChart(
                listOf(
                    Slice("Taken", f.taken, takenColor),
                    Slice("Given", f.given, givenColor),
                    Slice("Paid back", f.repaymentsMade, Palette.red),
                    Slice("Repaid to me", f.repaymentsReceived, Palette.green),
                ),
                data.currency,
            )
        }
        ChartPanel("Loan trend", "Taken, given, and repayments over time") {
            val pick = { sel: (LoanFlows) -> Long -> data.series.map { sel(it.flows) } }
            LineChart(
                labels = data.series.map { it.bucket.label },
                series = listOf(
                    ChartSeries("Taken", takenColor, pick { it.taken }),
                    ChartSeries("Given", givenColor, pick { it.given }),
                    ChartSeries("Paid back", Palette.red, pick { it.repaymentsMade }),
                    ChartSeries("Repaid", Palette.green, pick { it.repaymentsReceived }),
                ),
                currency = data.currency,
            )
        }
        ChartPanel("By person or entity") {
            if (data.byEntity.isEmpty()) EmptyText("No entity activity.")
            data.byEntity.forEach { e ->
                val iOwe = e.direction == "i_owe"
                Column {
                    Text(e.name, color = Palette.paper, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(
                            "${if (iOwe) "Taken" else "Given"} ${formatMoney(if (iOwe) e.flows.taken else e.flows.given, data.currency)}",
                            color = if (iOwe) takenColor else givenColor,
                            fontSize = 12.sp,
                        )
                        Text(
                            "${if (iOwe) "Paid back" else "Repaid"} ${formatMoney(if (iOwe) e.flows.repaymentsMade else e.flows.repaymentsReceived, data.currency)}",
                            color = if (iOwe) Palette.red else Palette.green,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

/** X position shared across months: day of month, week number within the month, or one total. */
private fun comparisonKey(bucketKey: String, index: Int, groupBy: GroupBy): Int = when (groupBy) {
    GroupBy.Day -> bucketKey.takeLast(2).toInt()
    GroupBy.Week -> index + 1
    GroupBy.Month -> 1
}

@Composable
private fun ComparisonSection(currency: String, periods: List<Pair<YearMonth, Stats>>, tab: StatsTab, groupBy: GroupBy) {
    val perPeriod = periods.map { (month, stats) ->
        val points: Map<Int, Long>
        val total: Long
        if (tab == StatsTab.IncomeExpense) {
            val row = stats.incomeExpense.firstOrNull { it.currency == currency }
            points = row?.series?.mapIndexed { i, p -> comparisonKey(p.bucket.key, i, groupBy) to p.expense }?.toMap().orEmpty()
            total = row?.expense ?: 0
        } else {
            val row = stats.loans.firstOrNull { it.currency == currency }
            points = row?.series?.mapIndexed { i, p -> comparisonKey(p.bucket.key, i, groupBy) to p.flows.total }?.toMap().orEmpty()
            total = row?.flows?.total ?: 0
        }
        Triple(month, points, total)
    }
    val xs = perPeriod.flatMap { it.second.keys }.distinct().sorted()
    val labels = xs.map { x -> if (groupBy == GroupBy.Month) "Total" else if (groupBy == GroupBy.Week) "W$x" else x.toString() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 28.dp)) {
        CurrencyHeader(currency)
        ChartPanel(
            if (tab == StatsTab.IncomeExpense) "Expense comparison" else "Loan activity comparison",
            "Compared by ${groupBy.label.lowercase()}",
        ) {
            val series = perPeriod.mapIndexed { i, (month, points, _) ->
                ChartSeries(month.label(), ChartColors[i % ChartColors.size], xs.map { points[it] })
            }
            if (groupBy == GroupBy.Month) BarChart(labels, series, currency)
            else LineChart(labels, series, currency)
        }
        Panel {
            perPeriod.forEachIndexed { i, (month, _, total) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(month.label(), color = Palette.paper, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        if (i > 0) DeltaText(total, perPeriod[i - 1].third, inverse = tab == StatsTab.IncomeExpense)
                    }
                    Text(formatMoney(total, currency), color = Palette.paper, fontSize = 14.sp)
                }
            }
        }
    }
}
