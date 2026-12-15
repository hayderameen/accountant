package com.hayderameen.accountant.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hayderameen.accountant.data.db.AccountRow
import com.hayderameen.accountant.data.db.CategoryRow
import com.hayderameen.accountant.data.db.LoanRow
import com.hayderameen.accountant.data.db.PartyRow
import com.hayderameen.accountant.data.db.TxnRow
import com.hayderameen.accountant.domain.ActivityItem
import com.hayderameen.accountant.domain.toLocalDate
import com.hayderameen.accountant.ui.formatMoney
import com.hayderameen.accountant.ui.mediumLabel
import com.hayderameen.accountant.ui.theme.Palette
import com.hayderameen.accountant.ui.timeLabel
import com.hayderameen.accountant.ui.weekdayShort
import kotlinx.coroutines.launch

/** Names for ids, so rows can show "Cash" instead of an ObjectId. */
data class Lookups(
    val accounts: Map<String, AccountRow> = emptyMap(),
    val categories: Map<String, CategoryRow> = emptyMap(),
    val parties: Map<String, PartyRow> = emptyMap(),
)

@Composable
fun rememberLookups(): Lookups {
    val dao = LocalContainer.current.db.dao()
    val accounts by remember { dao.accounts() }.collectAsState(emptyList())
    val categories by remember { dao.categories() }.collectAsState(emptyList())
    val parties by remember { dao.parties() }.collectAsState(emptyList())
    return remember(accounts, categories, parties) {
        Lookups(
            accounts.associateBy { it.id },
            categories.associateBy { it.id },
            parties.associateBy { it.id },
        )
    }
}

fun TxnRow.title(lookups: Lookups): String {
    memo?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    categoryId?.let { lookups.categories[it]?.name }?.let { return it }
    if (entityId != null) {
        if (type == "expense") return "Loan repayment"
        if (type == "income") return "Loan received"
    }
    return type.replaceFirstChar { it.uppercase() }
}

fun TxnRow.signedAmount(): String {
    val value = formatMoney(amount, currency)
    return when (type) {
        "income" -> "+$value"
        "expense" -> "−$value"
        else -> value
    }
}

private fun TxnRow.amountColor(): Color = when (type) {
    "income" -> Palette.green
    "expense" -> Palette.red
    else -> Palette.cyan
}

private fun TxnRow.subtitle(lookups: Lookups, hideDate: Boolean): String {
    val parts = mutableListOf<String>()
    if (!hideDate) parts += date.toLocalDate().mediumLabel()
    parts += date.timeLabel()
    categoryId?.let { lookups.categories[it]?.name }?.let { parts += it }
    val from = lookups.accounts[accountId]?.name
    val to = toAccountId?.let { lookups.accounts[it]?.name }
    when {
        type == "transfer" && from != null && to != null -> parts += "$from → $to"
        from != null -> parts += from
    }
    return parts.joinToString(" · ")
}

/** Tap to edit (memo; amount/date for plain expenses), ✕ to delete. */
@Composable
fun TransactionRow(txn: TxnRow, lookups: Lookups, hideDate: Boolean = true) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val isLoan = txn.entityId != null

    RowCard(onClick = { editing = true }, tint = if (isLoan) Palette.cyan else null) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    txn.title(lookups),
                    color = Palette.paper,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Tag(txn.date.weekdayShort())
                if (isLoan) Tag("loan", color = Palette.cyan, background = Color(0x1F64D2FF))
            }
            Text(
                txn.subtitle(lookups, hideDate),
                color = Palette.mist,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Text(txn.signedAmount(), color = txn.amountColor(), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        IconButton(onClick = { confirmDelete = true }, modifier = Modifier.padding(start = 0.dp)) {
            Icon(Icons.Filled.Close, contentDescription = "Delete transaction", tint = Palette.mist)
        }
    }

    if (editing) {
        val plainExpense = txn.type == "expense" && txn.entityId == null
        EditEntrySheet(
            title = "Edit ${txn.type}",
            subtitle = "${txn.signedAmount()} · ${txn.date.toLocalDate().mediumLabel()}",
            memo = txn.memo.orEmpty(),
            editAmountAndDate = plainExpense,
            amount = txn.amount,
            currency = txn.currency,
            date = txn.date,
            lockedNote = if (txn.entityId != null) "Amount and date are locked because this is linked to a loan."
            else "Only expenses can have their amount and date edited.",
            onDismiss = { editing = false },
            onSave = { values -> container.repo.updateTransaction(txn.id, values.memo, values.amount, values.date) },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this transaction?") },
            text = { Text("${txn.title(lookups)} · ${txn.signedAmount()}") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        try {
                            container.repo.deleteTransaction(txn.id)
                        } catch (e: Exception) {
                            deleteError = e.message
                        }
                    }
                }) { Text("Delete", color = Palette.red) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
    deleteError?.let { message ->
        AlertDialog(
            onDismissRequest = { deleteError = null },
            title = { Text("Can't delete") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { deleteError = null }) { Text("OK") } },
        )
    }
}

private val loanRowLabels = mapOf(
    "loan_given" to "Loan given",
    "loan_received" to "Loan received",
    "repayment_made" to "Loan repayment",
    "repayment_received" to "Repayment received",
)

private val loanPrefixes = mapOf(
    "loan_given" to "Lent to",
    "repayment_received" to "Repayment from",
    "loan_received" to "Borrowed from",
    "repayment_made" to "Repaid to",
)

/** Loan-ledger entry in the ledger; tap to edit its memo. */
@Composable
fun LoanEntryRow(loan: LoanRow, lookups: Lookups) {
    val container = LocalContainer.current
    var editing by remember { mutableStateOf(false) }
    val incoming = loan.type == "repayment_received" || loan.type == "loan_received"
    val amountText = (if (incoming) "+" else "−") + formatMoney(loan.amount, loan.currency)
    val partyName = lookups.parties[loan.entityId]?.name

    RowCard(onClick = { editing = true }, tint = Palette.cyan) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(loanRowLabels[loan.type] ?: loan.type, color = Palette.paper, fontWeight = FontWeight.Medium)
                Tag(loan.date.weekdayShort())
                Tag("loan", color = Palette.cyan, background = Color(0x1F64D2FF))
            }
            if (partyName != null) {
                DetailLine(loanPrefixes[loan.type] ?: "With", partyName, Palette.blueBright)
            }
            loan.memo?.takeIf { it.isNotBlank() }?.let { DetailLine("Memo", it, Palette.paper) }
            Text(loan.date.timeLabel(), color = Palette.mist, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Text(amountText, color = if (incoming) Palette.green else Palette.red, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }

    if (editing) {
        EditEntrySheet(
            title = "Edit ${(loanRowLabels[loan.type] ?: "loan").lowercase()}",
            subtitle = "$amountText · ${loan.date.toLocalDate().mediumLabel()}",
            memo = loan.memo.orEmpty(),
            lockedNote = "Only the memo can be edited on loan entries.",
            onDismiss = { editing = false },
            onSave = { container.repo.updateLoanMemo(loan.id, it.memo) },
        )
    }
}

@Composable
private fun DetailLine(label: String, value: String, valueColor: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 3.dp)) {
        Text(label.uppercase(), color = Palette.mist, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
        Text(value, color = valueColor, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One entry on a loan's detail page; tap to edit its memo. */
@Composable
fun ActivityRow(item: ActivityItem) {
    val container = LocalContainer.current
    var editing by remember { mutableStateOf(false) }
    val sign = if (item.kind == "add") "+" else "−"
    val debtIncrease = item.side == "i_owe" && item.kind == "add"
    val color = if (debtIncrease) Palette.red else Palette.green
    val title = item.memo?.trim()?.takeIf { it.isNotEmpty() } ?: item.label

    RowCard(onClick = { editing = true }) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, color = Palette.paper, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (item.side == "i_owe") Tag("You owe", color = Palette.red, background = Color(0x1AFF453A))
                else Tag("They owe", color = Palette.blueBright, background = Color(0x1F64D2FF))
            }
            if (title != item.label) Text(item.label, color = Palette.mist, fontSize = 12.5.sp)
        }
        Text("$sign${formatMoney(item.amount, item.currency)}", color = color, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }

    if (editing) {
        EditEntrySheet(
            title = "Edit ${item.label.lowercase()}",
            subtitle = "$sign${formatMoney(item.amount, item.currency)} · ${item.date.toLocalDate().mediumLabel()}",
            memo = item.memo.orEmpty(),
            lockedNote = "Only the memo can be edited on loan entries.",
            onDismiss = { editing = false },
            onSave = { values ->
                when (item.source) {
                    "obligation" -> container.repo.updateObligationMemo(item.sourceId, values.memo)
                    "loan" -> container.repo.updateLoanMemo(item.sourceId, values.memo)
                    else -> container.repo.updateTransaction(item.sourceId, values.memo, null, null)
                }
            },
        )
    }
}

/** Per-currency balance lines, right aligned. */
@Composable
fun BalanceLines(balances: List<Pair<String, Long>>, color: Color) {
    if (balances.isEmpty()) {
        Text("—", color = Palette.mist, fontSize = 14.sp)
        return
    }
    Column(horizontalAlignment = Alignment.End) {
        balances.forEach { (currency, amount) ->
            Text(formatMoney(amount, currency), color = color, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
    }
}
