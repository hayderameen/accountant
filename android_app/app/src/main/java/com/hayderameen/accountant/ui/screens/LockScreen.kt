package com.hayderameen.accountant.ui.screens

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.hayderameen.accountant.data.auth.Biometrics
import com.hayderameen.accountant.ui.components.PrimaryButton
import com.hayderameen.accountant.ui.theme.Palette

/** Shown instead of the app until the user unlocks; asks right away. */
@Composable
fun LockScreen(onUnlocked: () -> Unit) {
    val activity = LocalActivity.current as FragmentActivity
    var message by remember { mutableStateOf<String?>(null) }

    fun ask() {
        // No screen lock on the phone any more: nothing to check against, so don't lock the user out.
        if (!Biometrics.available(activity)) {
            onUnlocked()
            return
        }
        Biometrics.prompt(activity, "Unlock Accountant") { ok, error ->
            if (ok) onUnlocked() else message = error
        }
    }

    LaunchedEffect(Unit) { ask() }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.Lock, contentDescription = null, tint = Palette.blueBright, modifier = Modifier.size(48.dp))
        Text("Accountant is locked", color = Palette.paper, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(
            message ?: "Use your fingerprint, face or screen lock to open it.",
            color = if (message != null) Palette.orange else Palette.paperMuted,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
        PrimaryButton("Unlock", onClick = { message = null; ask() })
    }
}
