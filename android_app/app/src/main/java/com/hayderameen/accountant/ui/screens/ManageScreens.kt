package com.hayderameen.accountant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.LocalActivity
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hayderameen.accountant.data.auth.Biometrics
import com.hayderameen.accountant.data.auth.SessionExpiredException
import com.hayderameen.accountant.data.CURRENCIES
import com.hayderameen.accountant.data.FALLBACK_CURRENCY
import com.hayderameen.accountant.data.db.AccountRow
import com.hayderameen.accountant.data.db.CategoryRow
import com.hayderameen.accountant.ui.agoLabel
import com.hayderameen.accountant.ui.centsToInput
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
import com.hayderameen.accountant.ui.theme.Palette
import kotlinx.coroutines.launch

@Composable
fun MoreScreen(
    openAccounts: () -> Unit,
    openCategories: () -> Unit,
    openSearch: () -> Unit,
    openSettings: () -> Unit,
    openStats: () -> Unit,
    openAutomations: () -> Unit,
    openImport: () -> Unit,
    openChangePassword: () -> Unit,
) {
    ScreenList {
        item { PageTitle("More") }
        listOf(
            "Stats" to openStats,
            "Accounts" to openAccounts,
            "Categories" to openCategories,
            "Automations" to openAutomations,
            "Search transactions" to openSearch,
            "Import Money Manager" to openImport,
            "Settings & sync" to openSettings,
            "Change password" to openChangePassword,
        ).forEach { (label, open) ->
            item(key = label) {
                Column(Modifier.padding(bottom = 8.dp)) {
                    RowCard(onClick = open) {
                        Text(label, color = Palette.paper, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Palette.mist)
                    }
                }
            }
        }
        item(key = "app-lock") { AppLockPanel() }
    }
}

/** Needs a connection. Other phones and browsers are signed out; this one stays in. */
@Composable
fun ChangePasswordScreen(onBack: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }

    ScreenList {
        item { BackHeader("More", onBack) }
        item { PageTitle("Change password") }
        item {
            Panel {
                if (done) {
                    Text("Password changed", color = Palette.green, fontWeight = FontWeight.SemiBold)
                    Text("Other phones and browsers have been signed out. This phone stays signed in.", color = Palette.paperMuted, fontSize = 14.sp)
                    PrimaryButton("Done", onClick = onBack)
                } else {
                    Field(current, { current = it; error = null }, "Current password", keyboardType = KeyboardType.Password, isPassword = true)
                    Field(next, { next = it; error = null }, "New password (8+ characters)", keyboardType = KeyboardType.Password, isPassword = true)
                    Field(confirm, { confirm = it; error = null }, "Confirm new password", keyboardType = KeyboardType.Password, isPassword = true)
                    Text("Other phones and browsers will be signed out.", color = Palette.mist, fontSize = 12.5.sp)
                    error?.let { ErrorBox(it) }
                    PrimaryButton(
                        "Change password",
                        loading = busy,
                        enabled = current.isNotEmpty() && next.length >= 8 && confirm.isNotEmpty(),
                        onClick = {
                            if (next != confirm) {
                                error = "The new passwords don't match"
                                return@PrimaryButton
                            }
                            busy = true
                            scope.launch {
                                try {
                                    container.auth.changePassword(current, next)
                                    done = true
                                } catch (e: SessionExpiredException) {
                                    error = "Your session ended. Sign in again first."
                                } catch (e: java.io.IOException) {
                                    error = "Couldn't reach the server. Changing your password needs a connection."
                                } catch (e: Exception) {
                                    error = e.message ?: "Couldn't change the password"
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
}

/** Biometric lock switches: on for the whole app, and whether widget buttons skip it. */
@Composable
private fun AppLockPanel() {
    val container = LocalContainer.current
    val activity = LocalActivity.current as FragmentActivity
    val scope = rememberCoroutineScope()
    val session by container.prefs.session.collectAsStateWithLifecycle(null)
    var message by remember { mutableStateOf<String?>(null) }
    val lockOn = session?.appLock == true

    Column(Modifier.padding(top = 12.dp)) {
        Panel {
            SectionLabel("App lock")
            SwitchRow(
                title = "Require fingerprint, face or screen lock",
                subtitle = "Asked once each time you open the app",
                checked = lockOn,
                onChange = { on ->
                    message = null
                    if (!on) {
                        scope.launch { container.prefs.setAppLock(false) }
                    } else if (!Biometrics.available(activity)) {
                        message = "Set up a fingerprint, face or screen lock in your phone's settings first."
                    } else {
                        // Check it works before turning it on, so nobody gets locked out.
                        Biometrics.prompt(activity, "Turn on app lock") { ok, error ->
                            if (ok) {
                                container.lock.unlock()
                                scope.launch { container.prefs.setAppLock(true) }
                            } else {
                                message = error
                            }
                        }
                    }
                },
            )
            if (lockOn) {
                SwitchRow(
                    title = "Widget buttons skip the lock",
                    subtitle = "Opens Add straight away; other screens still ask to unlock",
                    checked = session?.widgetSkipsLock != false,
                    onChange = { on -> scope.launch { container.prefs.setWidgetSkipsLock(on) } },
                )
            }
            message?.let { Text(it, color = Palette.orange, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Palette.paper, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Palette.mist, fontSize = 12.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Palette.green),
        )
    }
}

@Composable
private fun ConfirmDelete(what: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete $what?") },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text("Delete", color = Palette.red) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ── Accounts ────────────────────────────────────────────────────────────

@Composable
fun AccountsScreen(onBack: () -> Unit, openAccount: (String) -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val session by container.prefs.session.collectAsStateWithLifecycle(null)
    val defaultCurrency = session?.defaultCurrency ?: FALLBACK_CURRENCY
    val accounts by remember { container.db.dao().accounts() }.collectAsStateWithLifecycle(emptyList())

    var editing by remember { mutableStateOf<AccountRow?>(null) }
    var name by remember { mutableStateOf("") }
    var balance by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(defaultCurrency) }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<AccountRow?>(null) }

    LaunchedEffect(defaultCurrency) { if (editing == null) currency = defaultCurrency }

    fun reset() {
        editing = null; name = ""; balance = ""; currency = defaultCurrency; error = null
    }

    ScreenList {
        item { BackHeader("More", onBack) }
        item { PageTitle("Accounts") }
        item {
            Column(Modifier.padding(bottom = 12.dp)) {
                Panel {
                    SectionLabel(if (editing != null) "Edit account" else "New account")
                    Field(name, { name = it }, "Account name")
                    Field(balance, { balance = it }, "Balance", keyboardType = KeyboardType.Decimal)
                    CurrencyChips(CURRENCIES, currency) { currency = it }
                    error?.let { ErrorBox(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = if (editing != null) "Update" else "Add",
                            enabled = name.isNotBlank(),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val cents = balance.trim().ifEmpty { "0" }.replace(',', '.').toBigDecimalOrNull()
                                    ?.movePointRight(2)?.toLong()
                                if (cents == null) {
                                    error = "Enter a valid balance"
                                    return@PrimaryButton
                                }
                                scope.launch {
                                    try {
                                        val current = editing
                                        if (current != null) container.repo.updateAccount(current.id, name, cents, currency)
                                        else container.repo.createAccount(name, cents, currency)
                                        reset()
                                    } catch (e: Exception) {
                                        error = e.message
                                    }
                                }
                            },
                        )
                        if (editing != null) GhostButton("Cancel", onClick = { reset() })
                    }
                }
            }
        }
        if (accounts.isEmpty()) item { EmptyText("No accounts yet.") }
        items(accounts, key = { it.id }) { a ->
            Column(Modifier.padding(bottom = 8.dp)) {
                RowCard(onClick = { openAccount(a.id) }) {
                    Column(Modifier.weight(1f)) {
                        Text(a.name, color = Palette.paper, fontWeight = FontWeight.Medium)
                        Text("${formatMoney(a.balance, a.currency)} · ${a.currency}", color = Palette.mist, fontSize = 13.sp)
                    }
                    TextButton(onClick = {
                        editing = a; name = a.name; balance = centsToInput(a.balance); currency = a.currency; error = null
                    }) { Text("Edit", color = Palette.blueBright) }
                    TextButton(onClick = { deleting = a }) { Text("Delete", color = Palette.red) }
                }
            }
        }
    }

    deleting?.let { a ->
        ConfirmDelete("account ${a.name}", onConfirm = { scope.launch { runCatching { container.repo.deleteAccount(a.id) } } }, onDismiss = { deleting = null })
    }
}

// ── Categories ──────────────────────────────────────────────────────────

@Composable
fun CategoriesScreen(onBack: () -> Unit, openCategory: (String) -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val all by remember { container.db.dao().categories() }.collectAsStateWithLifecycle(emptyList())
    var type by rememberSaveable { mutableStateOf("expense") }
    var editing by remember { mutableStateOf<CategoryRow?>(null) }
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<CategoryRow?>(null) }
    val categories = all.filter { it.type == type }

    fun reset() { editing = null; name = ""; error = null }

    ScreenList {
        item { BackHeader("More", onBack) }
        item { PageTitle("Categories") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                SegmentChip("Expense", type == "expense", onClick = { type = "expense"; reset() })
                SegmentChip("Income", type == "income", onClick = { type = "income"; reset() })
            }
        }
        item {
            Column(Modifier.padding(bottom = 12.dp)) {
                Panel {
                    SectionLabel(if (editing != null) "Edit category" else "New $type category")
                    Field(name, { name = it }, "Category name")
                    error?.let { ErrorBox(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(
                            text = if (editing != null) "Update" else "Add",
                            enabled = name.isNotBlank(),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    try {
                                        val current = editing
                                        if (current != null) container.repo.renameCategory(current.id, name)
                                        else container.repo.createCategory(name, type)
                                        reset()
                                    } catch (e: Exception) {
                                        error = e.message
                                    }
                                }
                            },
                        )
                        if (editing != null) GhostButton("Cancel", onClick = { reset() })
                    }
                }
            }
        }
        if (categories.isEmpty()) item { EmptyText("No categories yet.") }
        items(categories, key = { it.id }) { c ->
            Column(Modifier.padding(bottom = 8.dp)) {
                RowCard(onClick = { openCategory(c.id) }) {
                    Text(c.name, color = Palette.paper, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { editing = c; name = c.name; error = null }) { Text("Edit", color = Palette.blueBright) }
                    TextButton(onClick = { deleting = c }) { Text("Delete", color = Palette.red) }
                }
            }
        }
    }

    deleting?.let { c ->
        ConfirmDelete("category ${c.name}", onConfirm = { scope.launch { runCatching { container.repo.deleteCategory(c.id) } } }, onDismiss = { deleting = null })
    }
}

// ── Settings ────────────────────────────────────────────────────────────

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val session by container.prefs.session.collectAsStateWithLifecycle(null)
    val meta by container.prefs.syncMeta.collectAsStateWithLifecycle(null)
    val syncState by container.sync.state.collectAsStateWithLifecycle()
    val pending by remember { container.db.dao().outboxCount() }.collectAsStateWithLifecycle(0)
    val failing by remember { container.db.dao().firstFailingOp() }.collectAsStateWithLifecycle(null)
    var confirmSignOut by remember { mutableStateOf(false) }

    ScreenList {
        item { BackHeader("More", onBack) }
        item { PageTitle("Settings") }
        item {
            Column(Modifier.padding(bottom = 12.dp)) {
                Panel {
                    SectionLabel("Signed in as")
                    Text(session?.name.orEmpty(), color = Palette.paper, fontWeight = FontWeight.SemiBold)
                    Text(session?.email.orEmpty(), color = Palette.mist, fontSize = 13.sp)
                    Text("Server: ${session?.apiUrl.orEmpty()}", color = Palette.mist, fontSize = 12.sp)
                    Text(
                        if (session?.expired == true) "Session ended · sign in again to sync"
                        else "Stays signed in: renews automatically while you use the app, ends after 7 days without connecting",
                        color = if (session?.expired == true) Palette.red else Palette.mist,
                        fontSize = 12.sp,
                    )
                }
            }
        }
        item {
            Column(Modifier.padding(bottom = 12.dp)) {
                Panel {
                    SectionLabel("Default currency")
                    CurrencyChips(CURRENCIES, session?.defaultCurrency ?: FALLBACK_CURRENCY) { c ->
                        scope.launch { container.repo.setDefaultCurrency(container.prefs, c) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Run income automations on imported Money Manager income",
                            color = Palette.paperMuted,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = session?.runAutomationsOnImport == true,
                            onCheckedChange = { on -> scope.launch { container.repo.setRunAutomationsOnImport(container.prefs, on) } },
                            colors = SwitchDefaults.colors(checkedTrackColor = Palette.green),
                        )
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(bottom = 12.dp)) {
                Panel {
                    SectionLabel("Sync")
                    Text(
                        when {
                            syncState.running -> "Syncing…"
                            pending > 0 -> "$pending change${if (pending == 1) "" else "s"} waiting to be sent"
                            else -> "All changes are on the server"
                        },
                        color = Palette.paper,
                    )
                    Text(
                        "Last synced: " + (meta?.lastSyncedAt?.agoLabel() ?: "never"),
                        color = Palette.mist,
                        fontSize = 13.sp,
                    )
                    syncState.error?.let { Text(it, color = Palette.orange, fontSize = 13.sp) }
                    failing?.let { op ->
                        Text("Retrying “${op.label}” (${op.attempts} attempt${if (op.attempts == 1) "" else "s"})", color = Palette.mist, fontSize = 12.sp)
                    }
                    if (syncState.rejected.isNotEmpty()) {
                        SectionLabel("Rejected by the server", color = Palette.red)
                        syncState.rejected.forEach { Text("• $it", color = Palette.red, fontSize = 13.sp) }
                        GhostButton("Dismiss", onClick = { container.sync.dismissRejected() })
                    }
                    PrimaryButton("Sync now", loading = syncState.running, onClick = {
                        scope.launch { container.sync.syncNow() }
                    })
                }
            }
        }
        item {
            GhostButton("Sign out", onClick = { confirmSignOut = true }, color = Palette.red, modifier = Modifier.padding(top = 4.dp))
        }
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out?") },
            text = {
                Text(
                    if (pending > 0) "$pending change${if (pending == 1) " has" else "s have"} not reached the server yet and will be lost. Sync first if you can."
                    else "Your data stays on the server. This phone's copy will be removed.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmSignOut = false
                    scope.launch { container.signOut() }
                }) { Text("Sign out", color = Palette.red) }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } },
        )
    }
}
