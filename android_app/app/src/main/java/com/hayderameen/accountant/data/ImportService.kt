package com.hayderameen.accountant.data

import com.hayderameen.accountant.data.api.ApiClient
import com.hayderameen.accountant.data.auth.AuthManager
import org.json.JSONObject
import java.time.Instant

data class ImportPreview(
    val jobId: String,
    val accounts: Int,
    val categories: Int,
    val transactions: Int,
    val incomeTotal: Long,
    val expenseTotal: Long,
    val dateFrom: Long?,
    val dateTo: Long?,
)

data class ImportResult(val imported: Int, val skipped: Int)

/**
 * Money Manager import. Unlike everything else this needs a connection: the
 * server reads the backup file. The imported data then arrives on the phone
 * through the normal sync.
 */
class ImportService(
    private val api: ApiClient,
    private val auth: AuthManager,
    private val requestSync: () -> Unit,
) {
    suspend fun preview(fileName: String, bytes: ByteArray): ImportPreview {
        val text = auth.authorized { url, token ->
            api.upload(url, "/import/preview", "file", fileName, bytes, token)
        }
        val o = JSONObject(text)
        val p = o.getJSONObject("preview")
        return ImportPreview(
            jobId = o.getString("jobId"),
            accounts = p.optInt("accounts"),
            categories = p.optInt("categories"),
            transactions = p.optInt("transactions"),
            incomeTotal = p.optDouble("incomeTotal", 0.0).toLong(),
            expenseTotal = p.optDouble("expenseTotal", 0.0).toLong(),
            dateFrom = p.isoDate("dateFrom"),
            dateTo = p.isoDate("dateTo"),
        )
    }

    suspend fun confirm(jobId: String, runAutomations: Boolean): ImportResult {
        val body = JSONObject().put("jobId", jobId).put("runAutomationsOnImport", runAutomations)
        val text = auth.authorized { url, token ->
            api.request(url, "POST", "/import/confirm", body.toString(), token)
        }
        requestSync()
        val o = JSONObject(text)
        return ImportResult(o.optInt("imported"), o.optInt("skipped"))
    }

    private fun JSONObject.isoDate(name: String): Long? {
        if (isNull(name)) return null
        return runCatching { Instant.parse(optString(name)).toEpochMilli() }.getOrNull()
    }
}
