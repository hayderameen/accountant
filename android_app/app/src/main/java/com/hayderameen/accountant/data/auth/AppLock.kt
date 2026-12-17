package com.hayderameen.accountant.data.auth

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-memory lock state for one app session. Unlocking lasts until the app is
 * closed (activity finished or process gone); it is never written to disk.
 */
class AppLock {
    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()

    /** Opened from a widget button: the Add screen may show before unlocking. */
    private val _widgetPass = MutableStateFlow(false)
    val widgetPass: StateFlow<Boolean> = _widgetPass.asStateFlow()

    fun unlock() {
        _unlocked.value = true
        _widgetPass.value = false
    }

    fun relock() {
        _unlocked.value = false
        _widgetPass.value = false
    }

    fun openedFromWidget() {
        if (!_unlocked.value) _widgetPass.value = true
    }
}

/** Fingerprint, face, or the phone's PIN / pattern / password as a fallback. */
object Biometrics {
    private const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    /** False when the phone has no screen lock at all, so there is nothing to check against. */
    fun available(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

    /**
     * Shows the system prompt. [onResult] gets true on success, or false with a
     * message (null when the user simply cancelled).
     */
    fun prompt(
        activity: FragmentActivity,
        title: String,
        subtitle: String? = null,
        onResult: (success: Boolean, message: String?) -> Unit,
    ) {
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onResult(true, null)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val cancelled = errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                onResult(false, if (cancelled) null else errString.toString())
            }
            // onAuthenticationFailed (finger not recognised) is not final: the prompt stays up.
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .apply { if (subtitle != null) setSubtitle(subtitle) }
            .setAllowedAuthenticators(AUTHENTICATORS)
            .build()
        BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback).authenticate(info)
    }
}
