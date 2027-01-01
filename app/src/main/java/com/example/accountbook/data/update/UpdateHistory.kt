package com.example.accountbook.data.update

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * 更新历史里的一个版本（2026-09-13 需求：设置 →「查看更新历史」）。
 *
 * @param versionName 版本号（如 5.5.0）
 * @param versionCode 版本序号（0 = 远端没写）
 * @param date 发布日期（yyyy-MM-dd），远端没写就为 null
 * @param changelogLines 更新说明，**已按行拆分**并去掉空行（界面直接逐行渲染）
 */
data class UpdateHistoryEntry(
    val versionName: String,
    val versionCode: Int,
    val date: String?,
    val changelogLines: List<String>
)

/** 更新历史最多展示几个版本（需求：最近三个） */
internal const val MAX_HISTORY_ENTRIES = 3

/**
 * 解析 `update/history.json`（**纯函数**，单测直接调它，不依赖网络与 Android）。
 *
 * 格式：`{ "app": "AccountBook", "history": [ { versionName, versionCode, date, changelog } ] }`
 *
 * 容错原则：**缺字段或格式不对的条目跳过，而不是整页抛异常**——历史文件是远端数据，
 * 将来加字段、某一条写坏，都不该让用户点开设置只看到一片空白。
 * 只取前 [MAX_HISTORY_ENTRIES] 条（文件里可以留更多，界面只展示最近三个）。
 */
internal fun parseUpdateHistory(json: String): List<UpdateHistoryEntry> {
    val array = JSONObject(json).optJSONArray("history") ?: return emptyList()
    return (0 until array.length())
        .mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val name = item.optString("versionName").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            UpdateHistoryEntry(
                versionName = name,
                versionCode = item.optInt("versionCode", 0),
                date = item.optString("date").takeIf { it.isNotBlank() },
                changelogLines = item.optString("changelog", "")
                    .lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            )
        }
        .take(MAX_HISTORY_ENTRIES)
}

/**
 * 拉取远端更新历史：多镜像按序尝试，**全部失败返回 null**（界面据此提示「网络不可用」）。
 *
 * 取不到历史不是错误状态（可能只是没网），所以这里不抛异常、也不返回空列表——
 * 空列表会被误读成「历史就是空的」，而 null 表示「这次没拿到」。
 */
class UpdateHistoryFetcher(private val jsonUrls: List<String>) {

    suspend fun fetch(): List<UpdateHistoryEntry>? = withContext(Dispatchers.IO) {
        for (url in jsonUrls) {
            try {
                val entries = parseUpdateHistory(fetchText(url))
                if (entries.isNotEmpty()) return@withContext entries
                Log.w(TAG, "更新历史为空：$url")
            } catch (e: Exception) {
                // 当前源失败（无网 / 404 / 解析失败）：打日志后尝试下一个镜像
                Log.w(TAG, "更新历史源请求失败：$url", e)
            }
        }
        null
    }

    /** 单源拉取文本，失败抛异常（与 `UpdateChecker` 的取数方式保持一致） */
    private fun fetchText(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = CONNECT_TIMEOUT_MS
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) error("HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TAG = "UpdateHistory"
        const val CONNECT_TIMEOUT_MS = 10_000
    }
}