package com.hayderameen.accountant.ui

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/**
 * Android 17 blocks apps from private-network addresses (LAN, the emulator's
 * 10.0.2.2 host alias) unless ACCESS_LOCAL_NETWORK is granted. A public HTTPS
 * server needs nothing; a dev server on the local network does.
 */
const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

fun isLocalAddress(url: String): Boolean {
    val host = runCatching { Uri.parse(url).host }.getOrNull()?.lowercase() ?: return false
    if (host == "localhost" || host.endsWith(".local")) return true
    val parts = host.split('.').mapNotNull { it.toIntOrNull() }
    if (parts.size != 4) return false
    val (a, b) = parts
    return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31) || (a == 169 && b == 254)
}

fun needsLocalNetworkPermission(context: Context, url: String): Boolean =
    Build.VERSION.SDK_INT >= 37 &&
        isLocalAddress(url) &&
        ContextCompat.checkSelfPermission(context, LOCAL_NETWORK_PERMISSION) != PackageManager.PERMISSION_GRANTED

/** Returns a function that asks for the permission (if needed) and then runs [then]. */
@Composable
fun rememberLocalNetworkGate(): (url: String, then: () -> Unit) -> Unit {
    val context = LocalContext.current
    // Survives recomposition while the system dialog is showing.
    val pending = remember { arrayOfNulls<() -> Unit>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Continue either way; a refusal surfaces as a connection error.
        pending[0]?.invoke()
        pending[0] = null
    }
    return { url, then ->
        if (needsLocalNetworkPermission(context, url)) {
            pending[0] = then
            launcher.launch(LOCAL_NETWORK_PERMISSION)
        } else {
            then()
        }
    }
}

/** Asks once on entering the app when the saved server is on the local network. */
@Composable
fun RequestLocalNetworkIfNeeded(url: String?) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(url) {
        if (url != null && needsLocalNetworkPermission(context, url)) launcher.launch(LOCAL_NETWORK_PERMISSION)
    }
}
