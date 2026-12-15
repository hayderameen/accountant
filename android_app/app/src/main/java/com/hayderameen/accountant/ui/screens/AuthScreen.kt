package com.hayderameen.accountant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hayderameen.accountant.data.Session
import com.hayderameen.accountant.ui.components.ErrorBox
import com.hayderameen.accountant.ui.components.GhostButton
import com.hayderameen.accountant.ui.components.Field
import com.hayderameen.accountant.ui.components.LocalContainer
import com.hayderameen.accountant.ui.components.PageTitle
import com.hayderameen.accountant.ui.components.PrimaryButton
import com.hayderameen.accountant.ui.components.SegmentChip
import com.hayderameen.accountant.ui.rememberLocalNetworkGate
import com.hayderameen.accountant.ui.theme.Palette
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Sign in or create an account. Needs the network once; everything after works offline.
 *
 * With [expired] set, this is "sign in again": the login ran out (7 days without
 * reaching the server) or was revoked. The account is fixed, local data and
 * queued changes are kept, and the user may keep working offline instead.
 */
@Composable
fun AuthScreen(
    expired: Session? = null,
    pendingChanges: Int = 0,
    onContinueOffline: () -> Unit = {},
    onSignOut: () -> Unit = {},
) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val reauth = expired != null
    var signup by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf(expired?.email.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var apiUrl by remember { mutableStateOf("") }
    var showServer by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    var confirmSignOut by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { apiUrl = container.prefs.apiUrl.first() }
    val localNetworkGate = rememberLocalNetworkGate()

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PageTitle(
            when {
                reauth -> "Sign in again"
                signup -> "Create account"
                else -> "Sign in"
            },
            eyebrow = "Accountant",
            modifier = Modifier.padding(top = 32.dp),
        )
        Text(
            if (reauth) {
                "Your session ended, so syncing is paused. Everything on this phone is safe" +
                    (if (pendingChanges > 0) ", including $pendingChanges change${if (pendingChanges == 1) "" else "s"} not yet sent" else "") +
                    ". Sign in to continue syncing."
            } else {
                "Your data is stored on this phone and syncs to the server in the background."
            },
            color = Palette.paperMuted,
            fontSize = 14.sp,
        )
        if (!reauth) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SegmentChip("Sign in", !signup, onClick = { signup = false; error = null })
                SegmentChip("Sign up", signup, onClick = { signup = true; error = null })
            }
        }
        if (signup) Field(name, { name = it }, "Name (optional)")
        if (reauth) {
            Text(email, color = Palette.paper, fontSize = 16.sp)
        } else {
            Field(email, { email = it.trim() }, "Email", keyboardType = KeyboardType.Email)
        }
        Field(password, { password = it }, "Password", keyboardType = KeyboardType.Password, isPassword = true)

        if (reauth) {
            // Same server as before.
        } else if (showServer) {
            Field(apiUrl, { apiUrl = it }, "Server API URL", keyboardType = KeyboardType.Uri)
        } else {
            TextButton(onClick = { showServer = true }) {
                Text("Server: $apiUrl", color = Palette.mist, fontSize = 12.sp)
            }
        }

        error?.let { ErrorBox(it) }

        PrimaryButton(
            text = if (signup) "Create account" else "Sign in",
            loading = busy,
            enabled = email.isNotBlank() && password.length >= 8,
            onClick = {
                busy = true
                error = null
                localNetworkGate(apiUrl) { scope.launch {
                    try {
                        val url = apiUrl.trim().trimEnd('/')
                        container.prefs.setApiUrl(url)
                        val result = if (signup) {
                            container.api.signup(url, name, email, password)
                        } else {
                            container.api.login(url, email, password)
                        }
                        if (expired != null && result.user.id != expired.userId) {
                            runCatching { container.api.logout(url, result.tokens.refreshToken) }
                            error = "That's a different account. Sign in as ${expired.email}, or sign out first."
                            return@launch
                        }
                        container.signIn(result)
                    } catch (e: Exception) {
                        error = e.message ?: "Could not reach the server"
                    } finally {
                        busy = false
                    }
                } }
            },
        )
        if (password.isNotEmpty() && password.length < 8) {
            Text("Password must be at least 8 characters", color = Palette.mist, fontSize = 12.sp)
        }
        if (reauth) {
            GhostButton("Continue offline", onClick = onContinueOffline, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = { confirmSignOut = true }) {
                Text("Sign out of ${expired?.email}", color = Palette.red, fontSize = 13.sp)
            }
        }
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out?") },
            text = {
                Text(
                    if (pendingChanges > 0) "$pendingChanges change${if (pendingChanges == 1) " has" else "s have"} not reached the server and will be lost."
                    else "This phone's copy of your data will be removed. It stays on the server.",
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmSignOut = false; onSignOut() }) { Text("Sign out", color = Palette.red) }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } },
        )
    }
}
