package com.example.accountbook.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** DeepSeek 账户余额（GET /user/balance 响应子集） */
data class DeepSeekBalance(
    val isAvailable: Boolean,
    /** 各币种余额明细，通常一条（CNY） */
    val balanceInfos: List<BalanceInfo>
) {
    data class BalanceInfo(
        val currency: String,
        val totalBalance: String,
        val grantedBalance: String,
        val toppedUpBalance: String
    )
}

/** 解析 DeepSeek /user/balance 响应 JSON；字段缺失容错为默认值，非法 JSON 抛异常 */
fun parseBalanceResponse(json: String): DeepSeekBalance {
    val root = JSONObject(json)
    val isAvailable = root.optBoolean("is_available", false)
    val infos = root.optJSONArray("balance_infos")?.let { array ->
        buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                add(
                    DeepSeekBalance.BalanceInfo(
                        currency = item.optString("currency", ""),
                        totalBalance = item.optString("total_balance", ""),
                        grantedBalance = item.optString("granted_balance", ""),
                        toppedUpBalance = item.optString("topped_up_balance", "")
                    )
                )
            }
        }
    } ?: emptyList()
    return DeepSeekBalance(isAvailable = isAvailable, balanceInfos = infos)
}

/** DeepSeek 开放平台 API 客户端（余额查询，仅查看不产生调用） */
object DeepSeekClient {

    private const val BALANCE_URL = "https://api.deepseek.com/user/balance"
    private const val TIMEOUT_MILLIS = 15_000

    /** 查询账户余额；API Key 无效或网络失败时抛异常 */
    suspend fun fetchBalance(apiKey: String): DeepSeekBalance = withContext(Dispatchers.IO) {
        val connection = URL(BALANCE_URL).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        connection.setRequestProperty("Authorization", "Bearer $apiKey")
        try {
            val code = connection.responseCode
            val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code != HttpURLConnection.HTTP_OK) {
                error("HTTP $code${if (body.isNotBlank()) "：${body.take(200)}" else ""}")
            }
            parseBalanceResponse(body)
        } finally {
            connection.disconnect()
        }
    }
}
