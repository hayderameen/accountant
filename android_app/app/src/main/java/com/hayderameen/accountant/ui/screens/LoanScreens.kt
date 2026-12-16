package com.hayderameen.accountant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hayderameen.accountant.data.CURRENCIES
import com.hayderameen.accountant.data.FALLBACK_CURRENCY
import com.hayderameen.accountant.data.db.PartyRow
import com.hayderameen.accountant.domain.ActivityItem
import com.hayderameen.accountant.domain.partyActivity
import com.hayderameen.accountant.domain.netBalances
import com.hayderameen.accountant.domain.sumByCurrency
import com.hayderameen.accountant.domain.toLocalDate
import com.hayderameen.accountant.ui.components.ActivityRow
import com.hayderameen.accountant.ui.components.BalanceLines
import com.hayderameen.accountant.ui.components.EmptyText
import com.hayderameen.accountant.ui.components.ErrorBox
import com.hayderameen.accountant.ui.components.GhostButton
import com.hayderameen.accountant.ui.components.Field
import com.hayderameen.accountant.ui.components.LocalContainer
import com.hayderameen.accountant.ui.components.PageTitle
import com.hayderameen.accountant.ui.components.Panel
import com.hayderameen.accountant.ui.components.PrimaryButton
import com.hayderameen.accountant.ui.components.RowCard
import com.hayderameen.accountant.ui.components.SectionLabel
import com.hayderameen.accountant.ui.components.SegmentChip
import com.hayderameen.accountant.ui.dayLabel
import com.hayderameen.accountant.ui.formatMoney
import com.hayderameen.accountant.ui.label
import com.hayderameen.accountant.ui.parseCents
import com.hayderameen.accountant.ui.rememberPartySummaries
import com.hayderameen.accountant.ui.theme.Palette
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.YearMonth

@Composable
fun LoansScreen(openLoan: (String) -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val session by container.prefs.session.collectAsStateWithLifecycle(null)
    val defaultCurrency = session?.defaultCurrency ?: FALLBACK_CURRENCY
    val summaries = rememberPartySummaries()

    var pendingTab by rememberSaveable { mutableStateOf(true) }
    var direction by remember { mutableStateOf("i_owe") }
    var name by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(defaultCurrency) }
    var amount by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<PartyRow?>(null) }

    LaunchedEffect(pendingTab) { direction = if (pendingTab) "i_owe" else "they_owe_me" }
    LaunchedEffect(defaultCurrency) { currency = defaultCurrency }

    val tabDirection = if (pendingTab) "i_owe" else "they_owe_me"
    // Active on this side, or fully settled and created on this side.
    val list = summaries.filter { s ->
        val active = if (pendingTab) s.iOweBalances.isNotEmpty() else s.theyOweBalances.isNotEmpty()
        active || (s.isSettled && s.party.direction == tabDirection)
    }
    val pendingTotals = sumByCurrency(summaries.flatMap { it.iOweBalances })
    val takeBackTotals = sumByCurrency(summaries.flatMap { it.theyOweBalances })

    ScreenList {
        item { PageTitle("Loans") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                SegmentChip("Pending Loans", pendingTab, onClick = { pendingTab = true })
                SegmentChip("Money to Take Back", !pendingTab, onClick = { pendingTab = false })
            }
        }
        item { CurrencyTotalsPanel("Total remaining", pendingTotals, Palette.red) }
        item { CurrencyTotalsPanel("Total owed to you", takeBackTotals, Palette.green) }

        item {
            Column(Modifier.padding(bottom = 12.dp)) {
                Panel {
                    SectionLabel("Add new loan")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SegmentChip("Loan taken", direction == "i_owe", onClick = { direction = "i_owe" }, modifier = Modifier.weight(1f))
                        SegmentChip("Loan given", direction == "they_owe_me", onClick = { direction = "they_owe_me" }, modifier = Modifier.weight(1f))
                    }
                    Field(name, { name = it; error = null }, "Person or entity name")
                    CurrencyChips(CURRENCIES, currency) { currency = it }
                    Field(amount, { amount = it }, "Initial loan amount", keyboardType = KeyboardType.Decimal)
                    error?.let { ErrorBox(it) }
                    PrimaryButton(
                        text = if (direction == "i_owe") "Add loan taken" else "Add loan given",
                        loading = saving,
                        enabled = name.isNotBlank() && parseCents(amount) != null,
                        onClick = {
                            saving = true
                            scope.launch {
                                try {
                                    container.repo.createParty(name, direction, currency, parseCents(amount) ?: 0)
                                    name = ""
                                    amount = ""
                                    pendingTab = direction == "i_owe"
                                } catch (e: Exception) {
                                    error = e.message
                                } finally {
                                    saving = false
                                }
                            }
                        },
                    )
                }
            }
        }

        if (list.isEmpty()) item { EmptyText("No entries yet.") }
        items(list, key = { it.party.id }) { s ->
            Column(Modifier.padding(bottom = 8.dp)) {
                RowCard(onClick = { openLoan(s.party.id) }) {
                    Text(s.party.name, color = Palette.paper, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    if (s.canDelete) {
                        Text("Settled", color = Palette.mist, fontSize = 12.sp)
                        IconButton(onClick = { deleting = s.party }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Filled.Close, "Delete ${s.party.name}", tint = Palette.red)
                        }
                    } else {
                        BalanceLines(
                            if (pendingTab) s.iOweBalances else s.theyOweBalances,
                            if (pendingTab) Palette.red else Palette.green,
                        )
                    }
                }
            }
        }
    }

    DeletePartyDialog(deleting, onDismiss = { deleting = null })
}

/**
 * Confirms deleting a settled person/entity, then shows why if it can't be
 * deleted (e.g. an automation still sends money to them).
 */
@Composable
private fun DeletePartyDialog(party: PartyRow?, onDismiss: () -> Unit, onDeleted: () -> Unit = {}) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    if (party != null && problem == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Delete ${party.name}?") },
            text = { Text("Nothing is owed either way. Their past loans stay in your ledger and stats.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            container.repo.deleteParty(party.id)
                            onDismiss()
                            onDeleted()
                        } catch (e: Exception) {
                            problem = e.message ?: "Could not delete"
                        }
                    }
                }) { Text("Delete", color = Palette.red) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )
    }
    problem?.let { message ->
        AlertDialog(
            onDismissRequest = { problem = null; onDismiss() },
            title = { Text("Can't delete") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { problem = null; onDismiss() }) { Text("OK") } },
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CurrencyChips(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { c -> SegmentChip(c, c == selected, onClick = { onSelect(c) }) }
    }
}

private enum class LoanAction(val label: String) {
    Receive("They repaid"), PayBack("I paid back"), Give("I lent more"), Take("I borrowed")
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun LoanDetailScreen(partyId: String, onBack: () -> Unit) {
    val container = LocalContainer.current
    val dao = container.db.dao()
    val scope = rememberCoroutineScope()
    val parties by remember { dao.parties() }.collectAsStateWithLifecycle(emptyList())
    val accounts by remember { dao.accounts() }.collectAsStateWithLifecycle(emptyList())
    val party = parties.firstOrNull { it.id == partyId }

    data class Detail(val net: List<com.hayderameen.accountant.domain.NetBalance>, val activity: List<ActivityItem>)

    val detail by remember(partyId) {
        combine(
            dao.obligations(),
            dao.paymentBacks(),
            dao.loans(),
            dao.transactionsLinkedToParty(partyId),
            dao.automations(),
        ) { obligations, paymentBacks, loans, linked, automations ->
            val o = obligations.filter { it.entityId == partyId }
            val l = loans.filter { it.entityId == partyId }
            Detail(
                net = netBalances(l, o),
                activity = partyActivity(
                    o,
                    paymentBacks.filter { it.entityId == partyId },
                    l,
                    linked.associateBy { it.id },
                    automations.associate { it.id to (it.name to it.percentage) },
                ),
            )
        }
    }.collectAsStateWithLifecycle(Detail(emptyList(), emptyList()))

    val net = detail.net.filter { it.balance != 0L }
    val canReceive = net.any { it.balance > 0 }
    val canPayBack = net.any { it.balance < 0 }
    val actions = listOfNotNull(
        LoanAction.Receive.takeIf { canReceive },
        LoanAction.PayBack.takeIf { canPayBack },
        LoanAction.Give,
        LoanAction.Take,
    )

    var action by remember { mutableStateOf(LoanAction.Receive) }
    var currency by remember { mutableStateOf(party?.currency ?: FALLBACK_CURRENCY) }
    var accountId by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var memo by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val canDelete = party != null && party.deletedAt == null &&
        detail.net.all { it.theyOweMe == 0L && it.iOwe == 0L }

    // Default to the first action that applies (e.g. "I paid back" when you owe them).
    if (action !in actions) action = actions.first()
    LaunchedEffect(party?.currency) { party?.currency?.let { currency = it } }

    val currencyOptions = when (action) {
        LoanAction.PayBack -> net.filter { it.balance < 0 }.map { it.currency }
        LoanAction.Receive -> net.filter { it.balance > 0 }.map { it.currency }
        else -> CURRENCIES
    }
    if (currencyOptions.isNotEmpty() && currency !in currencyOptions) currency = currencyOptions.first()
    val netForCurrency = net.firstOrNull { it.currency == currency }?.balance ?: 0L
    val maxRepay = when (action) {
        LoanAction.PayBack -> if (netForCurrency < 0) -netForCurrency else 0L
        LoanAction.Receive -> if (netForCurrency > 0) netForCurrency else 0L
        else -> null
    }
    val needsAccount = action == LoanAction.PayBack || action == LoanAction.Receive
    if (accountId.isEmpty() && needsAccount && accounts.isNotEmpty()) accountId = accounts.first().id

    val months = remember(detail.activity) {
        detail.activity.groupBy { YearMonth.from(it.date.toLocalDate()) }.toSortedMap(compareByDescending { it })
    }

    ScreenList {
        item { BackHeader("Loans", onBack) }
        if (party == null) {
            item { EmptyText("Not found.") }
            return@ScreenList
        }
        item {
            Row(verticalAlignment = Alignment.Top) {
                PageTitle(party.name, modifier = Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    val label = when {
                        net.isEmpty() -> "Settled"
                        net.all { it.balance < 0 } -> "You owe"
                        net.all { it.balance > 0 } -> "They owe you"
                        else -> "Net balance"
                    }
                    SectionLabel(label)
                    if (net.isEmpty()) Text("—", color = Palette.mist)
                    net.forEach { b ->
                        Text(
                            formatMoney(kotlin.math.abs(b.balance), b.currency),
                            color = if (b.balance < 0) Palette.red else Palette.green,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        item {
            Column(Modifier.padding(bottom = 14.dp)) {
                Panel {
                    SectionLabel("Record activity")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        actions.forEach { a -> SegmentChip(a.label, a == action, onClick = { action = a; error = null }) }
                    }
                    SectionLabel("Currency")
                    CurrencyChips(currencyOptions, currency) { currency = it }
                    if (needsAccount || action == LoanAction.Give) {
                        SectionLabel(if (needsAccount) "Account" else "Account (optional)")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (!needsAccount) SegmentChip("None", accountId.isEmpty(), onClick = { accountId = "" })
                            accounts.forEach { a -> SegmentChip(a.name, a.id == accountId, onClick = { accountId = a.id }) }
                        }
                    }
                    Field(amount, { amount = it; error = null }, "Amount", keyboardType = KeyboardType.Decimal)
                    if (maxRepay != null && maxRepay > 0) {
                        Text("Max ${formatMoney(maxRepay, currency)}", color = Palette.mist, fontSize = 12.sp)
                    }
                    Field(memo, { memo = it }, "Memo (optional)")
                    error?.let { ErrorBox(it) }
                    PrimaryButton("Save", loading = saving, onClick = {
                        val cents = parseCents(amount)
                        when {
                            cents == null -> error = "Enter a valid amount"
                            needsAccount && accountId.isEmpty() -> error = "Select an account"
                            maxRepay != null && cents > maxRepay ->
                                error = "Cannot ${if (action == LoanAction.PayBack) "pay" else "receive"} more than ${formatMoney(maxRepay, currency)}"
                            else -> {
                                saving = true
                                scope.launch {
                                    try {
                                        when (action) {
                                            LoanAction.Give -> container.repo.createLoanEntry(partyId, "loan_given", cents, currency, accountId.ifEmpty { null }, memo)
                                            LoanAction.Receive -> container.repo.createLoanEntry(partyId, "repayment_received", cents, currency, accountId, memo)
                                            LoanAction.Take -> container.repo.createObligation(partyId, cents, currency, memo)
                                            LoanAction.PayBack -> container.repo.createTransaction(
                                                type = "expense",
                                                amount = cents,
                                                accountId = accountId,
                                                currency = currency,
                                                entityId = partyId,
                                                memo = memo,
                                            )
                                        }
                                        amount = ""
                                        memo = ""
                                    } catch (e: Exception) {
                                        error = e.message
                                    } finally {
                                        saving = false
                                    }
                                }
                            }
                        }
                    })
                }
            }
        }

        months.forEach { (month, monthItems) ->
            item(key = "m-$month") { SectionLabel(month.label(), Modifier.padding(top = 10.dp, bottom = 4.dp), color = Palette.paperMuted) }
            monthItems.groupBy { it.date.toLocalDate() }.toSortedMap(compareByDescending { it }).forEach { (day, dayItems) ->
                item(key = "d-$day") { SectionLabel(day.dayLabel(), Modifier.padding(top = 6.dp, bottom = 6.dp)) }
                items(dayItems, key = { it.id }) { item ->
                    Column(Modifier.padding(bottom = 8.dp)) { ActivityRow(item) }
                }
            }
        }
        if (canDelete) {
            item {
                GhostButton(
                    "Delete ${party.name}",
                    onClick = { confirmDelete = true },
                    color = Palette.red,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
            }
        }
    }

    DeletePartyDialog(party.takeIf { confirmDelete }, onDismiss = { confirmDelete = false }, onDeleted = onBack)
}
