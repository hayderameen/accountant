package com.hayderameen.accountant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hayderameen.accountant.data.CURRENCIES
import com.hayderameen.accountant.data.FALLBACK_CURRENCY
import com.hayderameen.accountant.domain.PartySummary
import com.hayderameen.accountant.ui.centsToInput
import com.hayderameen.accountant.ui.components.ErrorBox
import com.hayderameen.accountant.ui.components.Field
import com.hayderameen.accountant.ui.components.LocalContainer
import com.hayderameen.accountant.ui.components.OptionTile
import com.hayderameen.accountant.ui.components.PageTitle
import com.hayderameen.accountant.ui.components.Panel
import com.hayderameen.accountant.ui.components.PrimaryButton
import com.hayderameen.accountant.ui.components.SectionLabel
import com.hayderameen.accountant.ui.components.SegmentChip
import com.hayderameen.accountant.ui.formatMoney
import com.hayderameen.accountant.ui.parseCents
import com.hayderameen.accountant.ui.rememberPartySummaries
import com.hayderameen.accountant.ui.theme.Palette
import kotlinx.coroutines.launch

private enum class AddType(val label: String, val hint: String, val color: Color) {
    Expense("Expense", "Money going out", Palette.red),
    Income("Income", "Money coming in", Palette.green),
    Transfer("Transfer", "Between your accounts", Palette.blueBright),
    Repayment("Repayment", "Someone paid you back", Palette.orange),
}

private enum class Step(val title: String, val prompt: String) {
    Type("Type", "What are you adding?"),
    Account("Account", "Which account?"),
    ToAccount("To account", "Transfer to which account?"),
    Category("Category", "Pick a category"),
    Currency("Currency", "Which currency?"),
    Loan("Pending loan", "Is this paying back a loan?"),
    Entity("Who repaid", "Who repaid you?"),
    Amount("Amount", "How much?"),
    Details("Memo", "Add a memo (optional)"),
}

private fun PartySummary.owed(currency: String) =
    iOweBalances.firstOrNull { it.first == currency }?.second ?: 0L

private fun PartySummary.owedToMe(currency: String) =
    theyOweBalances.firstOrNull { it.first == currency }?.second ?: 0L

/**
 * Step-by-step entry: tap a choice and the wizard moves on. Finished steps
 * collapse into summary rows that can be tapped to change.
 */
@Composable
fun AddScreen(
    onSaved: () -> Unit,
    /** From the home screen widget: start with this type chosen ("Expense", ...). */
    requestedType: String? = null,
    onRequestHandled: () -> Unit = {},
    /** Locked widget launch: don't show account balances before the user unlocks. */
    hideBalances: Boolean = false,
) {
    val container = LocalContainer.current
    val dao = container.db.dao()
    val scope = rememberCoroutineScope()
    val session by container.prefs.session.collectAsStateWithLifecycle(null)
    val defaultCurrency = session?.defaultCurrency ?: FALLBACK_CURRENCY
    val accounts by remember { dao.accounts() }.collectAsStateWithLifecycle(emptyList())
    val allCategories by remember { dao.categories() }.collectAsStateWithLifecycle(emptyList())
    val summaries = rememberPartySummaries()

    var type by remember { mutableStateOf(AddType.Expense) }
    var step by remember { mutableStateOf(Step.Type) }
    var reached by remember { mutableStateOf(setOf<Step>()) }
    var accountId by remember { mutableStateOf("") }
    var toAccountId by remember { mutableStateOf("") }
    var categoryId by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(defaultCurrency) }
    var entityId by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var memo by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var newAccountName by remember { mutableStateOf("") }

    LaunchedEffect(defaultCurrency) { if (reached.isEmpty()) currency = defaultCurrency }

    /** Start over. [typeChosen] keeps the type step done (when the user just picked a type). */
    fun reset(newType: AddType, typeChosen: Boolean = false) {
        type = newType
        step = if (typeChosen) Step.Account else Step.Type
        reached = if (typeChosen) setOf(Step.Type) else emptySet()
        toAccountId = ""
        categoryId = ""
        entityId = ""
        amountText = ""
        memo = ""
        error = null
        currency = defaultCurrency
    }

    // Derived from current state; called from click handlers too (state writes are immediate).
    val categories = allCategories.filter { it.type == if (type == AddType.Income) "income" else "expense" }
    fun pendingFor(c: String) = summaries.filter { it.owed(c) > 0 }
    fun takeBackFor(c: String) = summaries.filter { it.owedToMe(c) > 0 }
    fun currencyOptions(): List<String> =
        if (type == AddType.Repayment) summaries.flatMap { s -> s.theyOweBalances.map { it.first } }.distinct().sorted()
        else listOf(defaultCurrency) + CURRENCIES.filter { it != defaultCurrency }

    fun steps(): List<Step> = when (type) {
        AddType.Transfer -> listOf(Step.Type, Step.Account, Step.ToAccount, Step.Currency, Step.Amount, Step.Details)
        AddType.Repayment -> listOf(Step.Type, Step.Account, Step.Currency, Step.Entity, Step.Amount, Step.Details)
        AddType.Income -> listOf(Step.Type, Step.Account, Step.Category, Step.Currency, Step.Amount, Step.Details)
        AddType.Expense -> listOfNotNull(
            Step.Type, Step.Account, Step.Category, Step.Currency,
            Step.Loan.takeIf { pendingFor(currency).isNotEmpty() },
            Step.Amount, Step.Details,
        )
    }

    fun maxAmount(): Long? = when {
        type == AddType.Repayment && entityId.isNotEmpty() ->
            summaries.firstOrNull { it.party.id == entityId }?.owedToMe(currency)
        type == AddType.Expense && entityId.isNotEmpty() ->
            summaries.firstOrNull { it.party.id == entityId }?.owed(currency)
        else -> null
    }

    fun amountError(): String? {
        val cents = parseCents(amountText) ?: return "Enter a valid amount"
        val max = maxAmount()
        if (max != null && cents > max) {
            return if (type == AddType.Repayment) "Cannot repay more than ${formatMoney(max, currency)} owed"
            else "Cannot pay more than ${formatMoney(max, currency)} remaining"
        }
        return null
    }

    fun isValid(s: Step): Boolean = when (s) {
        Step.Type -> true
        Step.Account -> accounts.any { it.id == accountId }
        Step.ToAccount -> toAccountId.isNotEmpty() && toAccountId != accountId
        Step.Category -> categoryId.isEmpty() || categories.any { it.id == categoryId }
        Step.Currency -> currency in currencyOptions()
        Step.Loan -> entityId.isEmpty() || pendingFor(currency).any { it.party.id == entityId }
        Step.Entity -> takeBackFor(currency).any { it.party.id == entityId }
        Step.Amount -> amountError() == null
        Step.Details -> true
    }

    /** Mark [s] done and jump to the first later step that still needs input. */
    fun complete(s: Step) {
        error = null
        val done = reached + s
        reached = done
        val list = steps()
        val from = list.indexOf(s)
        step = list.drop(from + 1).firstOrNull { it == Step.Details || it !in done || !isValid(it) } ?: Step.Details
    }

    fun save() {
        val invalid = steps().firstOrNull { it != Step.Details && !isValid(it) }
        if (invalid != null) {
            error = if (invalid == Step.Amount) amountError() else "Choose ${invalid.title.lowercase()}"
            step = invalid
            return
        }
        val cents = parseCents(amountText) ?: return
        saving = true
        scope.launch {
            try {
                if (type == AddType.Repayment) {
                    container.repo.createLoanEntry(entityId, "repayment_received", cents, currency, accountId, memo)
                } else {
                    container.repo.createTransaction(
                        type = type.name.lowercase(),
                        amount = cents,
                        accountId = accountId,
                        currency = currency,
                        categoryId = categoryId.ifEmpty { null },
                        toAccountId = toAccountId.ifEmpty { null },
                        entityId = entityId.ifEmpty { null },
                        memo = memo,
                    )
                }
                reset(type)
                onSaved()
            } catch (e: Exception) {
                error = e.message ?: "Failed to save"
            } finally {
                saving = false
            }
        }
    }

    // Widget button: start over with that type picked, so the next step is the account.
    LaunchedEffect(requestedType) {
        val requested = AddType.entries.firstOrNull { it.name == requestedType } ?: return@LaunchedEffect
        reset(requested, typeChosen = true)
        onRequestHandled()
    }

    val summaryScroll = rememberScrollState()
    val list = steps()
    val current = if (step in list) step else list.first { it !in reached || !isValid(it) }
    val index = list.indexOf(current)

    // Choices live at the bottom of the screen, within thumb reach. Long lists
    // scroll inside at most half the screen height.
    val density = LocalDensity.current
    val optionsMaxHeight = with(density) { (LocalWindowInfo.current.containerSize.height * 0.5f).toDp() }

    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 8.dp)) {
            PageTitle("Add")
            if (accounts.isNotEmpty() || current == Step.Type) {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    list.forEachIndexed { i, _ ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (i <= index) Palette.blue else Color(0x1AFFFFFF)),
                        )
                    }
                }
            }
        }

        // Finished steps, stacked from the bottom up against the active step.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val available = maxHeight
            // Newest answers sit right above the active step: keep them in view,
            // also when the keyboard opens and this area shrinks.
            LaunchedEffect(current, reached.size, available) { summaryScroll.animateScrollTo(summaryScroll.maxValue) }
            Column(Modifier.fillMaxSize().verticalScroll(summaryScroll)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = available)
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
                ) {
                    if (accounts.isNotEmpty() || current == Step.Type) {
                        list.filter { it != current && it in reached }.forEach { s ->
                            StepSummary(
                                s.title,
                                if (s == Step.Type) type.label else summaryValue(s, accounts, categories, currency, summaries, entityId, accountId, toAccountId, categoryId, amountText),
                                valueColor = if (s == Step.Type) type.color else Palette.paper,
                            ) {
                                error = null
                                step = s
                            }
                        }
                        if (type == AddType.Repayment && Step.Type in reached) {
                            Text("Repayments don't count as income.", color = Palette.mist, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        Column(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 8.dp)) {
            if (accounts.isEmpty() && current != Step.Type) {
                Panel {
                    SectionLabel("Create your first account")
                    Field(newAccountName, { newAccountName = it }, "e.g. Cash")
                    PrimaryButton("Add account", enabled = newAccountName.isNotBlank(), onClick = {
                        scope.launch {
                            runCatching { container.repo.createAccount(newAccountName, 0, defaultCurrency) }
                                .onSuccess { accountId = it; newAccountName = "" }
                                .onFailure { error = it.message }
                        }
                    })
                }
            } else {
                val s = current
                Panel {
                    SectionLabel("Step ${index + 1} of ${list.size} · ${s.prompt}")
                    Column(
                        Modifier.heightIn(max = optionsMaxHeight).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        when (s) {
                            Step.Type -> TileGrid(AddType.entries, columns = 2) { t ->
                                OptionTile(t.label, meta = t.hint, accent = t.color, selected = Step.Type in reached && t == type) {
                                    if (t != type || Step.Type !in reached) reset(t, typeChosen = true) else complete(Step.Type)
                                }
                            }
                            Step.Account -> TileGrid(accounts, columns = 2) { a ->
                                OptionTile(a.name, meta = if (hideBalances) null else formatMoney(a.balance, a.currency), selected = a.id == accountId) {
                                    accountId = a.id
                                    if (toAccountId == a.id) toAccountId = ""
                                    complete(Step.Account)
                                }
                            }
                            Step.ToAccount -> {
                                val options = accounts.filter { it.id != accountId }
                                if (options.isEmpty()) Text("Add another account to make a transfer.", color = Palette.mist)
                                TileGrid(options, columns = 2) { a ->
                                    OptionTile(a.name, meta = if (hideBalances) null else formatMoney(a.balance, a.currency), selected = a.id == toAccountId) {
                                        toAccountId = a.id
                                        complete(Step.ToAccount)
                                    }
                                }
                            }
                            Step.Category -> TileGrid(categories.map { it.id to it.name } + ("" to "No category"), columns = 2) { (id, name) ->
                                OptionTile(
                                    name,
                                    meta = if (id.isEmpty()) "Skip" else null,
                                    selected = if (id.isEmpty()) Step.Category in reached && categoryId.isEmpty() else id == categoryId,
                                ) {
                                    categoryId = id
                                    complete(Step.Category)
                                }
                            }
                            Step.Currency -> {
                                val options = currencyOptions()
                                if (options.isEmpty()) Text("Nobody owes you money right now.", color = Palette.mist)
                                TileGrid(options, columns = 3) { c ->
                                    OptionTile(c, selected = c == currency) {
                                        if (c != currency) {
                                            currency = c
                                            entityId = ""
                                            reached = reached - Step.Loan - Step.Entity
                                        }
                                        complete(Step.Currency)
                                    }
                                }
                            }
                            Step.Loan -> {
                                Text("Pick who you're paying back, or continue below for a regular expense.", color = Palette.mist, fontSize = 13.sp)
                                TileGrid(pendingFor(currency), columns = 2) { p ->
                                    OptionTile(p.party.name, meta = "${formatMoney(p.owed(currency), currency)} left", selected = p.party.id == entityId) {
                                        entityId = p.party.id
                                        complete(Step.Loan)
                                    }
                                }
                            }
                            Step.Entity -> {
                                val options = takeBackFor(currency)
                                if (options.isEmpty()) Text("Nobody owes you $currency.", color = Palette.mist)
                                TileGrid(options, columns = 2) { p ->
                                    OptionTile(p.party.name, meta = "${formatMoney(p.owedToMe(currency), currency)} owed", selected = p.party.id == entityId) {
                                        entityId = p.party.id
                                        complete(Step.Entity)
                                    }
                                }
                            }
                            Step.Amount -> AmountStep(
                                currency = currency,
                                value = amountText,
                                onValueChange = { amountText = it; error = null },
                                max = maxAmount(),
                                error = error,
                                onNext = {
                                    val message = amountError()
                                    if (message != null) error = message else complete(Step.Amount)
                                },
                            )
                            Step.Details -> {
                                val focus = remember { FocusRequester() }
                                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                                Field(memo, { memo = it }, "Memo", focusRequester = focus, onDone = { save() })
                                error?.let { ErrorBox(it) }
                                val cents = parseCents(amountText)
                                PrimaryButton(
                                    text = if (cents != null) "Save ${formatMoney(cents, currency)}" else "Save",
                                    loading = saving,
                                    onClick = { save() },
                                )
                            }
                        }
                    }
                    if (error != null && s != Step.Amount && s != Step.Details) ErrorBox(error!!)
                }
            }
        }

        // Steps with a default answer: continue with it from a button above the tab bar.
        if (accounts.isNotEmpty()) when (current) {
            Step.Currency -> BottomAction(
                text = "Continue with $currency",
                enabled = currency in currencyOptions(),
                onClick = { complete(Step.Currency) },
            )
            Step.Loan -> BottomAction(
                text = "Continue without a loan repayment",
                onClick = {
                    entityId = ""
                    complete(Step.Loan)
                },
            )
            else -> {}
        }
    }
}

@Composable
private fun BottomAction(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Palette.ink)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        PrimaryButton(text, onClick = onClick, enabled = enabled)
    }
}

private fun summaryValue(
    s: Step,
    accounts: List<com.hayderameen.accountant.data.db.AccountRow>,
    categories: List<com.hayderameen.accountant.data.db.CategoryRow>,
    currency: String,
    summaries: List<PartySummary>,
    entityId: String,
    accountId: String,
    toAccountId: String,
    categoryId: String,
    amountText: String,
): String = when (s) {
    Step.Account -> accounts.firstOrNull { it.id == accountId }?.name ?: "—"
    Step.ToAccount -> accounts.firstOrNull { it.id == toAccountId }?.name ?: "—"
    Step.Category -> categories.firstOrNull { it.id == categoryId }?.name ?: "No category"
    Step.Currency -> currency
    Step.Loan -> summaries.firstOrNull { it.party.id == entityId }?.party?.name ?: "Not a loan payment"
    Step.Entity -> summaries.firstOrNull { it.party.id == entityId }?.party?.name ?: "—"
    Step.Amount -> parseCents(amountText)?.let { formatMoney(it, currency) } ?: "—"
    Step.Details, Step.Type -> ""
}

@Composable
private fun AmountStep(
    currency: String,
    value: String,
    onValueChange: (String) -> Unit,
    max: Long?,
    error: String?,
    onNext: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Field(
        value = value,
        onValueChange = onValueChange,
        label = "Amount ($currency)",
        keyboardType = KeyboardType.Decimal,
        focusRequester = focus,
        onDone = onNext,
        textStyle = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Palette.paper),
    )
    if (max != null) {
        SegmentChip("Max ${formatMoney(max, currency)}", selected = false, onClick = { onValueChange(centsToInput(max)) })
    }
    error?.let { ErrorBox(it) }
    PrimaryButton("Next", onClick = onNext)
}

@Composable
private fun StepSummary(title: String, value: String, valueColor: Color = Palette.paper, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(Color(0x09FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionLabel(title, Modifier.weight(1f))
        Text(value, color = valueColor, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 1)
        Text("Change", color = Palette.blueBright, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Simple non-lazy grid (inside a scrolling column). */
@Composable
private fun <T> TileGrid(items: List<T>, columns: Int, tile: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { item -> Box(Modifier.weight(1f)) { tile(item) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
