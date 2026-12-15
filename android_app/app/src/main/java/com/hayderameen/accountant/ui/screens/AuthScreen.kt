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
import com.hayderameen.accountant.ui.components.ErrorBox
import com.hayderameen.accountant.ui.components.Field
import com.hayderameen.accountant.ui.components.LocalContainer
import com.hayderameen.accountant.ui.components.PageTitle
import com.hayderameen.accountant.ui.components.PrimaryButton
import com.hayderameen.accountant.ui.components.SegmentChip
import com.hayderameen.accountant.ui.rememberLocalNetworkGate
import com.hayderameen.accountant.ui.theme.Palette
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Sign in or create an account. Needs the network once; everything after works offline. */
@Composable
fun AuthScreen() {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    var signup by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var apiUrl by remember { mutableStateOf("") }
    var showServer by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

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
        PageTitle(if (signup) "Create account" else "Sign in", eyebrow = "Accountant", modifier = Modifier.padding(top = 32.dp))
        Text(
            "Your data is stored on this phone and syncs to the server in the background.",
            color = Palette.paperMuted,
            fontSize = 14.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SegmentChip("Sign in", !signup, onClick = { signup = false; error = null })
            SegmentChip("Sign up", signup, onClick = { signup = true; error = null })
        }
        if (signup) Field(name, { name = it }, "Name (optional)")
        Field(email, { email = it.trim() }, "Email", keyboardType = KeyboardType.Email)
        Field(password, { password = it }, "Password", keyboardType = KeyboardType.Password, isPassword = true)

        if (showServer) {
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
                        val (token, user) = if (signup) {
                            container.api.signup(url, name, email, password)
                        } else {
                            container.api.login(url, email, password)
                        }
                        container.signIn(token, user)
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
    }
}
