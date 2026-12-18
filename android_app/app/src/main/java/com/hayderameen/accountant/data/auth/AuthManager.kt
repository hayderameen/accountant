package com.hayderameen.accountant.data.auth

import com.hayderameen.accountant.data.Prefs
import com.hayderameen.accountant.data.api.ApiClient
import com.hayderameen.accountant.data.api.ApiException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** The refresh token is gone, expired or revoked: the user has to sign in again. */
class SessionExpiredException : Exception("Session expired. Sign in again to sync.")

/**
 * Hands out a valid access token, renewing it with the refresh token when it
 * is about to expire or the server rejects it. Only one refresh runs at a
 * time; concurrent callers wait for it and reuse the result, so a refresh
 * token is never sent twice.
 *
 * Network problems during a refresh are not a sign-out: the caller sees an
 * IOException and retries later. Only the server saying the refresh token is
 * no good (401) ends the session.
 */
class AuthManager(
    private val prefs: Prefs,
    private val api: ApiClient,
) {
    private val mutex = Mutex()

    /** Runs [block] with an access token, refreshing and retrying once on 401. */
    suspend fun <T> authorized(block: suspend (apiUrl: String, token: String) -> T): T {
        val apiUrl = prefs.currentSession()?.apiUrl ?: throw SessionExpiredException()
        val token = accessToken()
        return try {
            block(apiUrl, token)
        } catch (e: ApiException) {
            if (e.status != 401) throw e
            val renewed = accessToken(rejected = token)
            try {
                block(apiUrl, renewed)
            } catch (again: ApiException) {
                if (again.status == 401) expire()
                throw again
            }
        }
    }

    /**
     * A usable access token. Refreshes when it expires within a minute, or when
     * [rejected] is the token we hold (the server said it's no longer valid).
     */
    suspend fun accessToken(rejected: String? = null): String = mutex.withLock {
        val session = prefs.currentSession()
        if (session == null || session.expired) throw SessionExpiredException()
        val tokens = prefs.tokens() ?: expire()
        val now = System.currentTimeMillis()

        // Someone else refreshed while we waited for the lock.
        if (rejected != null && tokens.accessToken != rejected) return tokens.accessToken
        if (rejected == null && tokens.accessExpiresAt - now > EARLY_REFRESH_MS) return tokens.accessToken
        // No local check of the refresh expiry: a phone clock set ahead would sign
        // the user out early. The server decides.

        val renewed = try {
            api.refresh(session.apiUrl, tokens.refreshToken)
        } catch (e: ApiException) {
            if (e.status == 401 || e.status == 400) expire()
            // Anything else is temporary. Never surface it as an ApiException:
            // sync would mistake it for the server rejecting a queued change.
            throw IOException("Couldn't renew the session: ${e.message}", e)
        }
        prefs.saveTokens(renewed)
        renewed.accessToken
    }

    /**
     * Changes the password. The server ends every session and returns a new one
     * for this phone; holding the lock while that happens keeps a background
     * sync from refreshing with the old (now revoked) token and signing us out.
     */
    suspend fun changePassword(current: String, new: String) {
        val apiUrl = prefs.currentSession()?.apiUrl ?: throw SessionExpiredException()
        val token = accessToken()
        mutex.withLock {
            val result = api.changePassword(apiUrl, token, current, new)
            prefs.saveTokens(result.tokens)
            prefs.updateUser(result.user)
        }
    }

    /**
     * Best effort: tell the server this device's session is over. Runs in
     * [scope] so signing out never waits on a slow or missing network.
     */
    suspend fun revoke(scope: CoroutineScope) {
        val apiUrl = prefs.currentSession()?.apiUrl ?: return
        val tokens = prefs.tokens() ?: return
        scope.launch { runCatching { api.logout(apiUrl, tokens.refreshToken) } }
    }

    private suspend fun expire(): Nothing {
        prefs.markSessionExpired()
        throw SessionExpiredException()
    }

    private companion object {
        const val EARLY_REFRESH_MS = 60_000L
    }
}
