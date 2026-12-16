package com.hayderameen.accountant.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hayderameen.accountant.data.CURRENCIES
import com.hayderameen.accountant.data.FALLBACK_CURRENCY
import com.hayderameen.accountant.data.ImportPreview
import com.hayderameen.accountant.data.ImportResult
import com.hayderameen.accountant.data.auth.SessionExpiredException
import com.hayderameen.accountant.data.db.AutomationRow
import com.hayderameen.accountant.domain.toLocalDate
import com.hayderameen.accountant.ui.components.EmptyText
import com.hayderameen.accountant.ui.components.ErrorBox
import com.hayderameen.accountant.ui.components.Field
import com.hayderameen.accountant.ui.components.GhostButton
import com.hayderameen.accountant.ui.components.LocalContainer
import com.hayderameen.accountant.ui.components.PageTitle
import com.hayderameen.accountant.ui.components.Panel
import com.hayderameen.accountant.ui.components.PrimaryButton
import com.hayderameen.accountant.ui.components.RowCard
import com.hayderameen.accountant.ui.components.SectionLabel
import com.hayderameen.accountant.ui.components.SegmentChip
import com.hayderameen.accountant.ui.formatMoney
import com.hayderameen.accountant.ui.mediumLabel
import com.hayderameen.accountant.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

private fun percentText(p: Double): String =
    if (p % 1.0 == 0.0) p.toLong().toString() else String.format(Locale.US, "%.2f", p).trimEnd('0').trimEnd('.')

// ── Automations ─────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutomationsScreen(onBack: () -> Unit) {
    val container = LocalContainer.current
    val dao = container.db.dao()
    val scope = rememberCoroutineScope()
    val session by container.prefs.session.collectAsStateWithLifecycle(null)
    val defaultCurrency = session?.defaultCurrency ?: FALLBACK_CURRENCY
    val automations by remember { dao.automations() }.collectAsStateWithLifecycle(emptyList())
    val allParties by remember { dao.parties() }.collectAsStateWithLifecycle(emptyList())
    val partyById = allParties.associateBy { it.id }
    val parties = allParties.filter { it.deletedAt == null }

    var name by remember { mutableStateOf("") }
    var percentage by remember { mutableStateOf("") }
    var useNew by remember { mutableStateOf(true) }
    var newPartyName by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(defaultCurrency) }
    var targetId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<AutomationRow?>(null) }
    var deleting by remember { mutableStateOf<AutomationRow?>(null) }

    LaunchedEffect(defaultCurrency) { currency = defaultCurrency }

    ScreenList {
        item { BackHeader("More", onBack) }
        item { PageTitle("Automations") }
        item {
            Text(
                "On each income, create a pending loan obligation as a % of that income.",
                color = Palette.paperMuted,
                fontSize = 14.sp,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        item {
            Column(Modifier.padding(bottom = 16.dp)) {
                Panel {
                    SectionLabel("New automation")
                    Field(name, { name = it }, "Rule name, e.g. Charity 10%")
                    Field(percentage, { percentage = it }, "Percentage of income", keyboardType = KeyboardType.Decimal)
                    SectionLabel("Money goes to")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SegmentChip("New pending loan", useNew, { useNew = true })
                        SegmentChip("Existing", !useNew, { useNew = false })
                    }
                    if (useNew) {
                        Field(newPartyName, { newPartyName = it }, "Pending loan name (defaults to rule name)")
                        CurrencyChips(CURRENCIES, currency) { currency = it }
                    } else if (parties.isEmpty()) {
                        EmptyText("No people or entities yet. Add one under Loans, or create a new pending loan here.")
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            parties.forEach { p ->
                                SegmentChip("${p.name} · ${p.currency}", targetId == p.id, { targetId = p.id })
                            }
                        }
                    }
                    error?.let { ErrorBox(it) }
                    PrimaryButton(
                        "Create automation",
                        enabled = name.isNotBlank() && percentage.isNotBlank() && (useNew || targetId != null),
                        onClick = {
                            error = null
                            val pct = percentage.replace(',', '.').toDoubleOrNull()
                            if (pct == null || pct <= 0 || pct > 100) {
                                error = "Enter a percentage between 0 and 100"
                                return@PrimaryButton
                            }
                            scope.launch {
                                try {
                                    container.repo.createAutomation(
                                        name = name,
                                        percentage = pct,
                                        targetEntityId = if (useNew) null else targetId,
                                        newPartyName = if (useNew) newPartyName else null,
                                        newPartyCurrency = currency,
                                    )
                                    name = ""; percentage = ""; newPartyName = ""; targetId = null
                                } catch (e: Exception) {
                                    error = e.message ?: "Could not create the automation"
                                }
                            }
                        },
                    )
                }
            }
        }
        if (automations.isEmpty()) item { EmptyText("No automations yet.") }
        items(automations.sortedBy { it.name.lowercase() }, key = { it.id }) { rule ->
            val party = partyById[rule.targetEntityId]
            Column(Modifier.padding(bottom = 8.dp)) {
                RowCard(onClick = { editing = rule }) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${rule.name} · ${percentText(rule.percentage)}%",
                            color = if (rule.active) Palette.paper else Palette.mist,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            "→ ${party?.let { "${it.name} (${it.currency})" } ?: "Unknown"}",
                            color = Palette.mist,
                            fontSize = 12.sp,
                        )
                    }
                    Switch(
                        checked = rule.active,
                        onCheckedChange = { on -> scope.launch { runCatching { container.repo.setAutomationActive(rule.id, on) } } },
                        colors = SwitchDefaults.colors(checkedTrackColor = Palette.green),
                    )
                    IconButton(onClick = { deleting = rule }) {
                        Icon(Icons.Filled.Close, "Delete ${rule.name}", tint = Palette.red)
                    }
                }
            }
        }
    }

    editing?.let { rule ->
        var editName by remember(rule.id) { mutableStateOf(rule.name) }
        var editPct by remember(rule.id) { mutableStateOf(percentText(rule.percentage)) }
        var editError by remember(rule.id) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit automation") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(editName, { editName = it }, "Rule name")
                    Field(editPct, { editPct = it }, "Percentage of income", keyboardType = KeyboardType.Decimal)
                    Text("Changes apply to future income only.", color = Palette.mist, fontSize = 12.sp)
                    editError?.let { ErrorBox(it) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val pct = editPct.replace(',', '.').toDoubleOrNull() ?: Double.NaN
                    scope.launch {
                        try {
                            container.repo.updateAutomation(rule.id, editName, pct)
                            editing = null
                        } catch (e: Exception) {
                            editError = e.message
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }

    deleting?.let { rule ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${rule.name}?") },
            text = { Text("Loans it already created stay as they are.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch { runCatching { container.repo.deleteAutomation(rule.id) } }
                }) { Text("Delete", color = Palette.red) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

// ── Money Manager import ────────────────────────────────────────────────

private const val MAX_IMPORT_BYTES = 50L * 1024 * 1024

@Composable
fun ImportScreen(onBack: () -> Unit, onDone: () -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session by container.prefs.session.collectAsStateWithLifecycle(null)
    val currency = session?.defaultCurrency ?: FALLBACK_CURRENCY

    var fileName by remember { mutableStateOf<String?>(null) }
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    var preview by remember { mutableStateOf<ImportPreview?>(null) }
    var result by remember { mutableStateOf<ImportResult?>(null) }
    var runAutomations by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(session?.runAutomationsOnImport) { runAutomations = session?.runAutomationsOnImport ?: false }

    fun describe(e: Exception): String = when (e) {
        is SessionExpiredException -> "Your session expired. Sign in again, then import."
        is IOException -> "No connection to the server. Importing needs the internet."
        else -> e.message ?: "Import failed"
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        error = null; preview = null; result = null; bytes = null
        scope.launch {
            try {
                val (name, size) = withContext(Dispatchers.IO) {
                    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val nameCol = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeCol = c.getColumnIndex(OpenableColumns.SIZE)
                        if (c.moveToFirst()) {
                            (if (nameCol >= 0) c.getString(nameCol) else null) to (if (sizeCol >= 0) c.getLong(sizeCol) else -1L)
                        } else null to -1L
                    } ?: (null to -1L)
                }
                if (size > MAX_IMPORT_BYTES) {
                    error = "That file is larger than 50 MB."
                    return@launch
                }
                bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                } ?: throw IOException("Could not read the file")
                fileName = name ?: "money_android.sqlite"
            } catch (e: Exception) {
                error = e.message ?: "Could not read the file"
            }
        }
    }

    ScreenList {
        item { BackHeader("More", onBack) }
        item { PageTitle("Import Money Manager") }
        item {
            Text(
                "Pick money_android.sqlite (email backup) or a .mmbak device backup. The server reads the file, so this needs a connection; the imported data then syncs to this phone.",
                color = Palette.paperMuted,
                fontSize = 14.sp,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        if (result == null) {
            item {
                Column(Modifier.padding(bottom = 12.dp)) {
                    Panel {
                        GhostButton(
                            fileName?.let { "File: $it" } ?: "Choose backup file",
                            onClick = { picker.launch(arrayOf("*/*")) },
                            enabled = !busy,
                            color = Palette.blueBright,
                        )
                        PrimaryButton(
                            "Preview import",
                            enabled = bytes != null && preview == null,
                            loading = busy && preview == null,
                            onClick = {
                                val data = bytes ?: return@PrimaryButton
                                busy = true; error = null
                                scope.launch {
                                    try {
                                        preview = container.imports.preview(fileName ?: "backup.sqlite", data)
                                    } catch (e: Exception) {
                                        error = describe(e)
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
        preview?.let { p ->
            if (result != null) return@let
            item {
                Column(Modifier.padding(bottom = 12.dp)) {
                    Panel {
                        SectionLabel("Found in the backup")
                        Text("${p.accounts} accounts", color = Palette.paper)
                        Text("${p.categories} categories", color = Palette.paper)
                        Text("${p.transactions} transactions", color = Palette.paper)
                        Text("Income: ${formatMoney(p.incomeTotal, currency)}", color = Palette.green)
                        Text("Expense: ${formatMoney(p.expenseTotal, currency)}", color = Palette.red)
                        if (p.dateFrom != null && p.dateTo != null) {
                            Text(
                                "${p.dateFrom.toLocalDate().mediumLabel()} – ${p.dateTo.toLocalDate().mediumLabel()}",
                                color = Palette.mist,
                                fontSize = 13.sp,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = runAutomations,
                                onCheckedChange = { runAutomations = it },
                                colors = CheckboxDefaults.colors(checkedColor = Palette.blue),
                            )
                            Text("Run automations on imported income", color = Palette.paperMuted, fontSize = 14.sp)
                        }
                        PrimaryButton(
                            "Confirm import",
                            loading = busy,
                            onClick = {
                                busy = true; error = null
                                scope.launch {
                                    try {
                                        result = container.imports.confirm(p.jobId, runAutomations)
                                        preview = null; bytes = null
                                    } catch (e: Exception) {
                                        error = describe(e)
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
        result?.let { r ->
            item {
                Panel {
                    Text("Import complete", color = Palette.green, fontWeight = FontWeight.SemiBold)
                    Text("${r.imported} transactions imported", color = Palette.paper)
                    Text("${r.skipped} duplicates skipped", color = Palette.paper)
                    Text("They'll appear on this phone after the next sync, within a few seconds.", color = Palette.mist, fontSize = 13.sp)
                    PrimaryButton("Go to dashboard", onClick = onDone)
                }
            }
        }
        error?.let { item { ErrorBox(it) } }
    }
}
