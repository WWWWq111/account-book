package com.example.accountbook.data.update

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneId

/** 更新检查结果 */
sealed interface UpdateCheckResult {
    /** 发现新版本 */
    data class Available(val info: UpdateInfo) : UpdateCheckResult

    /** 已是最新版本 */
    data object NoUpdate : UpdateCheckResult

    /** 距上次检查未满一天，启动静默跳过 */
    data object NotDue : UpdateCheckResult

    /** 检查失败（无网络 / 解析错误等） */
    data class Failed(val reason: String) : UpdateCheckResult
}

/** 启动静默检查的频率控制：每天首次进入应用时检查一次（自然日粒度，当天已检查不重复） */
internal fun shouldCheck(
    lastCheckMillis: Long?,
    nowMillis: Long
): Boolean = lastCheckMillis == null || !isSameLocalDate(lastCheckMillis, nowMillis)

/** 两个时间戳是否处于同一个自然日（按系统时区） */
private fun isSameLocalDate(aMillis: Long, bMillis: Long): Boolean {
    val zone = ZoneId.systemDefault()
    return Instant.ofEpochMilli(aMillis).atZone(zone).toLocalDate() ==
        Instant.ofEpochMilli(bMillis).atZone(zone).toLocalDate()
}
private const val CONNECT_TIMEOUT_MS = 10_000
private const val TAG = "UpdateChecker"

/** 拉取远端 version.json 并对比本地版本号；多镜像源按序尝试 */
class UpdateChecker(
    private val jsonUrls: List<String>,
    private val localVersionCode: Int
) {
    /**
     * 检查更新。网络请求必须切到 IO 线程——主线程直接执行 HttpURLConnection
     * 会被 Android 强制抛 NetworkOnMainThreadException。
     */
    suspend fun check(): UpdateCheckResult = withContext(Dispatchers.IO) {
        for (url in jsonUrls) {
            try {
                val info = UpdateInfo.fromJson(fetch(url))
                val result = if (info.isNewerThan(localVersionCode)) {
                    UpdateCheckResult.Available(info)
                } else {
                    UpdateCheckResult.NoUpdate
                }
                Log.d(TAG, "检查完成（源 $url）：$result")
                return@withContext result
            } catch (e: Exception) {
                // 当前源失败，打日志后尝试下一个镜像源
                Log.w(TAG, "镜像源请求失败：$url", e)
            }
        }
        UpdateCheckResult.Failed("无法获取版本信息")
    }

    /** 单源拉取文本，失败抛异常 */
    private fun fetch(url: String): String {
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
}
