package com.hayderameen.accountant.data.api

import com.hayderameen.accountant.data.AuthTokens
import com.hayderameen.accountant.data.UserInfo
import com.hayderameen.accountant.data.FALLBACK_CURRENCY
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The server answered with a non-2xx status. */
class ApiException(val status: Int, message: String) : Exception(message) {
    /** The request itself is wrong; retrying will not help. */
    val isPermanent: Boolean get() = status in 400..499 && status != 401 && status != 408 && status != 429
}

/** Signed in: the tokens and who they belong to. */
data class AuthResult(val tokens: AuthTokens, val user: UserInfo)

class ApiClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = "application/json; charset=utf-8".toMediaType()

    /** Performs a request and returns the raw response body. Throws [ApiException] or [IOException]. */
    suspend fun request(
        baseUrl: String,
        method: String,
        path: String,
        body: String? = null,
        token: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val requestBody = when {
            body != null -> body.toRequestBody(json)
            method == "GET" || method == "DELETE" -> null
            else -> "{}".toRequestBody(json)
        }
        execute(baseUrl, method, path, requestBody, token)
    }

    /** Uploads one file as multipart form data (field name [field]). */
    suspend fun upload(
        baseUrl: String,
        path: String,
        field: String,
        fileName: String,
        bytes: ByteArray,
        token: String,
    ): String = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(field, fileName, bytes.toRequestBody("application/octet-stream".toMediaType()))
            .build()
        execute(baseUrl, "POST", path, body, token)
    }

    private fun execute(
        baseUrl: String,
        method: String,
        path: String,
        body: okhttp3.RequestBody?,
        token: String?,
    ): String {
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + path)
            .method(method, body)
            .header("Accept", "application/json")
            .header("X-Auth-Mode", "token")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()

        return http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ApiException(response.code, errorMessage(text, response.code))
            }
            text
        }
    }

    suspend fun login(baseUrl: String, email: String, password: String): AuthResult =
        authenticate(baseUrl, "/auth/login", JSONObject().put("email", email).put("password", password))

    suspend fun signup(baseUrl: String, name: String, email: String, password: String): AuthResult {
        val body = JSONObject().put("email", email).put("password", password)
        if (name.isNotBlank()) body.put("name", name)
        return authenticate(baseUrl, "/auth/signup", body)
    }

    private suspend fun authenticate(baseUrl: String, path: String, body: JSONObject): AuthResult {
        val response = JSONObject(request(baseUrl, "POST", path, body.toString()))
        return AuthResult(parseTokens(response), parseUser(response))
    }

    /** Emails a 6-digit reset code (the server answers the same for unknown emails). */
    suspend fun forgotPassword(baseUrl: String, email: String) {
        request(baseUrl, "POST", "/auth/forgot-password", JSONObject().put("email", email).toString())
    }

    /** Sets a new password with the emailed code; signs in (other sessions end). */
    suspend fun resetPassword(baseUrl: String, email: String, code: String, password: String): AuthResult =
        authenticate(
            baseUrl,
            "/auth/reset-password",
            JSONObject().put("email", email).put("code", code).put("password", password),
        )

    /** Signed in: returns a fresh session; every other session ends. */
    suspend fun changePassword(baseUrl: String, token: String, current: String, new: String): AuthResult {
        val body = JSONObject().put("currentPassword", current).put("newPassword", new).toString()
        val response = JSONObject(request(baseUrl, "POST", "/auth/change-password", body, token))
        return AuthResult(parseTokens(response), parseUser(response))
    }

    /** Swaps the refresh token for a new pair. A 401 means the session is over. */
    suspend fun refresh(baseUrl: String, refreshToken: String): AuthTokens {
        val body = JSONObject().put("refreshToken", refreshToken).toString()
        return parseTokens(JSONObject(request(baseUrl, "POST", "/auth/refresh", body)))
    }

    /** Ends this device's session on the server. */
    suspend fun logout(baseUrl: String, refreshToken: String) {
        request(baseUrl, "POST", "/auth/logout", JSONObject().put("refreshToken", refreshToken).toString())
    }

    private fun parseTokens(o: JSONObject): AuthTokens {
        val access = o.optString("accessToken")
        val refresh = o.optString("refreshToken")
        if (access.isBlank() || refresh.isBlank()) {
            throw IOException("Server did not return a session; update the server to the latest version")
        }
        // Use "expires in" with the phone's own clock, so a wrong phone clock doesn't matter.
        val now = System.currentTimeMillis()
        return AuthTokens(
            accessToken = access,
            accessExpiresAt = now + o.optLong("accessTokenExpiresIn", 900) * 1000,
            refreshToken = refresh,
            refreshExpiresAt = now + o.optLong("refreshTokenExpiresIn", 7 * 24 * 3600L) * 1000,
        )
    }

    companion object {
        fun parseUser(o: JSONObject): UserInfo = UserInfo(
            id = o.optString("_id"),
            name = o.optString("name"),
            email = o.optString("email"),
            defaultCurrency = o.optJSONObject("settings")
                ?.optString("defaultCurrency")
                ?.takeIf { it.isNotBlank() }
                ?: FALLBACK_CURRENCY,
            runAutomationsOnImport = o.optJSONObject("settings")
                ?.optBoolean("runAutomationsOnImport", false) ?: false,
        )

        /** Turns `{error: "..."}` or a zod `flatten()` object into one readable line. */
        fun errorMessage(text: String, status: Int): String {
            val fallback = "Request failed ($status)"
            val obj = runCatching { JSONObject(text) }.getOrNull() ?: return fallback
            val error = obj.opt("error") ?: return fallback
            if (error is String) return error
            if (error is JSONObject) {
                val parts = mutableListOf<String>()
                error.optJSONArray("formErrors")?.let { arr ->
                    for (i in 0 until arr.length()) parts += arr.optString(i)
                }
                error.optJSONObject("fieldErrors")?.let { fields ->
                    fields.keys().forEach { key ->
                        val messages = fields.opt(key)
                        val first = (messages as? JSONArray)?.optString(0) ?: messages?.toString().orEmpty()
                        parts += "$key: $first"
                    }
                }
                if (parts.isNotEmpty()) return parts.joinToString("; ")
            }
            return fallback
        }
    }
}
