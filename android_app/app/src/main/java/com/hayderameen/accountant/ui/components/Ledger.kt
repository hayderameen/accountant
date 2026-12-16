package com.hayderameen.accountant.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hayderameen.accountant.domain.CurrencyTotals
import com.hayderameen.accountant.domain.LedgerItem
import com.hayderameen.accountant.domain.LoanTotals
import com.hayderameen.accountant.domain.MonthGroup
import com.hayderameen.accountant.domain.zone
import com.hayderameen.accountant.ui.agoLabel
import com.hayderameen.accountant.ui.dayLabel
import com.hayderameen.accountant.ui.formatMoney
import com.hayderameen.accountant.ui.label
import com.hayderameen.accountant.ui.theme.Palette
import java.time.YearMonth

enum class RangeMode(val label: String, val months: Long) {
    Month("Month", 1), ThreeMonths("3 mo", 3), SixMonths("6 mo", 6), Year("Year", 12), All("All", 0)
}

@Immutable
data class Period(val mode: RangeMode = RangeMode.Month, val month: YearMonth = YearMonth.now()) {
    /** Inclusive epoch-millis range for queries. */
    fun range(): Pair<Long, Long> {
        val now = YearMonth.now()
        val (first, last) = when (mode) {
            RangeMode.Month -> month to month
            RangeMode.All -> return Long.MIN_VALUE to Long.MAX_VALUE
            else -> now.minusMonths(mode.months - 1) to now
        }
        val from = first.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = last.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        return from to to
    }

    val combinedTitle: String
        get() = when (mode) {
            RangeMode.ThreeMonths -> "Last 3 months"
            RangeMode.SixMonths -> "Last 6 months"
            RangeMode.Year -> "Last 12 months"
            RangeMode.All -> "All time"
            RangeMode.Month -> month.label()
        }

    companion object {
        val saver = Saver<Period, String>(
            save = { "${it.mode.name}|${it.month}" },
            restore = { s ->
                val (mode, month) = s.split("|")
                Period(RangeMode.valueOf(mode), YearMonth.parse(month))
            },
        )
    }
}

@Composable
fun PeriodSelector(period: Period, onChange: (Period) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RangeMode.entries.forEach { mode ->
                SegmentChip(mode.label, period.mode == mode, onClick = { onChange(period.copy(mode = mode)) })
            }
        }
        if (period.mode == RangeMode.Month) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onChange(period.copy(month = period.month.minusMonths(1))) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month", tint = Palette.paperMuted)
                }
                Text(
                    period.month.label(),
                    color = Palette.paper,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                IconButton(
                    onClick = { onChange(period.copy(month = period.month.plusMonths(1))) },
                    enabled = period.month < YearMonth.now(),
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month", tint = Palette.paperMuted)
                }
            }
        }
    }
}

@Composable
private fun IncomeExpenseLine(t: CurrencyTotals) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SectionLabel(t.currency)
        if (t.income > 0) Text("+${formatMoney(t.income, t.currency)}", color = Palette.green, fontSize = 13.5.sp)
        if (t.expense > 0) Text("−${formatMoney(t.expense, t.currency)}", color = Palette.red, fontSize = 13.5.sp)
        Text(
            "Net ${if (t.net >= 0) "+" else "−"}${formatMoney(kotlin.math.abs(t.net), t.currency)}",
            color = (if (t.net >= 0) Palette.green else Palette.red).copy(alpha = 0.75f),
            fontSize = 12.5.sp,
        )
    }
}

/** One tinted box per loan figure: its label on top, the amount below. */
@Composable
private fun LoanTotalsBlock(t: LoanTotals) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(t.currency)
        listOf(
            Triple("Taken", t.borrowed, Palette.orange),
            Triple("Owed to me", t.lent, Palette.cyan),
            Triple("Paid back", t.borrowedRepaid, Palette.red),
            Triple("Repaid to me", t.lentRepaid, Palette.green),
        ).filter { it.second > 0 }.forEach { (label, amount, color) ->
            val shape = RoundedCornerShape(10.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(color.copy(alpha = 0.08f))
                    .border(1.dp, color.copy(alpha = 0.22f), shape)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(label, color = color.copy(alpha = 0.85f), fontSize = 12.sp)
                Text(formatMoney(amount, t.currency), color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Month header boxes: income/expense and loan flows, side by side. */
@Composable
fun SummaryBoxes(
    title: String,
    totals: List<CurrencyTotals>,
    loanTotals: List<LoanTotals>,
    accent: Boolean = false,
) {
    if (totals.isEmpty() && loanTotals.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
        if (totals.isNotEmpty()) {
            Panel(Modifier.weight(1f), accent = accent) {
                SectionLabel(title, color = if (accent) Palette.blueBright else Palette.mist)
                totals.forEach { IncomeExpenseLine(it) }
            }
        }
        if (loanTotals.isNotEmpty()) {
            Panel(Modifier.weight(1f), accent = accent) {
                SectionLabel("Loans", color = if (accent) Palette.blueBright else Palette.mist)
                loanTotals.forEach { LoanTotalsBlock(it) }
            }
        }
    }
}

/** Ledger body: per month a summary, then day headers with rows. */
fun LazyListScope.ledgerMonths(months: List<MonthGroup>, lookups: Lookups) {
    months.forEach { month ->
        item(key = "m-${month.month}") {
            Column(Modifier.padding(top = 10.dp)) {
                SummaryBoxes(month.month.label(), month.totals, month.loanTotals)
            }
        }
        month.days.forEach { day ->
            item(key = "d-${day.date}") {
                SectionLabel(day.date.dayLabel(), Modifier.padding(top = 8.dp, bottom = 6.dp))
            }
            items(day.items, key = { it.id }) { item ->
                Column(Modifier.padding(bottom = 8.dp)) {
                    when (item) {
                        is LedgerItem.Txn -> TransactionRow(item.txn, lookups)
                        is LedgerItem.Loan -> LoanEntryRow(item.loan, lookups)
                    }
                }
            }
        }
    }
}

@Composable
fun SyncBanner(
    running: Boolean,
    pending: Int,
    lastSyncedAt: Long?,
    error: String?,
    signedOut: Boolean,
    onSyncNow: () -> Unit,
) {
    val (text, color) = when {
        signedOut && pending > 0 -> "Signed out · $pending change${if (pending == 1) "" else "s"} waiting" to Palette.red
        signedOut -> "Signed out · sync paused" to Palette.red
        running -> "Syncing…" to Palette.blueBright
        pending > 0 && error != null -> "$pending change${if (pending == 1) "" else "s"} waiting · offline" to Palette.orange
        pending > 0 -> "$pending change${if (pending == 1) "" else "s"} waiting to sync" to Palette.orange
        error != null -> "Couldn't reach server · showing saved data" to Palette.orange
        lastSyncedAt != null -> "Synced ${lastSyncedAt.agoLabel()}" to Palette.mist
        else -> "Not synced yet" to Palette.mist
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("●", color = color, fontSize = 9.sp, modifier = Modifier.padding(end = 6.dp))
        Text(text, color = color, fontSize = 12.sp, modifier = Modifier.weight(1f))
        if (!running) {
            Text(
                if (signedOut) "Sign in" else "Sync now",
                color = Palette.blueBright,
                fontSize = 12.sp,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onSyncNow,
                    )
                    .padding(4.dp),
            )
        }
    }
}
