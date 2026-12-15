package com.hayderameen.accountant.data.api

import com.hayderameen.accountant.data.UserInfo
import com.hayderameen.accountant.data.FALLBACK_CURRENCY
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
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
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + path)
            .method(method, requestBody)
            .header("Accept", "application/json")
            .header("X-Auth-Mode", "token")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()

        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ApiException(response.code, errorMessage(text, response.code))
            }
            text
        }
    }

    suspend fun login(baseUrl: String, email: String, password: String): Pair<String, UserInfo> =
        authenticate(baseUrl, "/auth/login", JSONObject().put("email", email).put("password", password))

    suspend fun signup(baseUrl: String, name: String, email: String, password: String): Pair<String, UserInfo> {
        val body = JSONObject().put("email", email).put("password", password)
        if (name.isNotBlank()) body.put("name", name)
        return authenticate(baseUrl, "/auth/signup", body)
    }

    private suspend fun authenticate(baseUrl: String, path: String, body: JSONObject): Pair<String, UserInfo> {
        val response = JSONObject(request(baseUrl, "POST", path, body.toString()))
        val token = response.optString("token")
        if (token.isBlank()) {
            throw IOException("Server did not return a token; update the server to the latest version")
        }
        return token to parseUser(response)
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
