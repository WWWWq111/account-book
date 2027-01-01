package com.example.accountbook.data.update

import android.util.Log
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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

private sealed interface SourceCheckResult {
    data class Reachable(val info: UpdateInfo) : SourceCheckResult
    data object Incomplete : SourceCheckResult
    data object Unreachable : SourceCheckResult
}

/** 并发拉取各镜像的 version.json，取可达且元数据完整的新版本中 versionCode 最高者 */
class UpdateChecker(
    private val jsonUrls: List<String>,
    private val localVersionCode: Int
) {
    /**
     * 检查更新。网络请求必须切到 IO 线程——主线程直接执行 HttpURLConnection
     * 会被 Android 强制抛 NetworkOnMainThreadException。
     */
    suspend fun check(): UpdateCheckResult = withContext(Dispatchers.IO) {
        // 各镜像独立检查：一个源暂时落后或不可达时，仍能拿到另一个源的新版本。
        // 并发请求让最坏等待时间接近单个源的超时，而不是所有源超时之和。
        val results = coroutineScope {
            jsonUrls.map { url -> async { checkSource(url) } }.awaitAll()
        }
        val newest = results
            .filterIsInstance<SourceCheckResult.Reachable>()
            .map { it.info }
            .filter { it.isNewerThan(localVersionCode) }
            .maxByOrNull { it.versionCode }
        when {
            newest != null -> UpdateCheckResult.Available(newest)
            // 不能用另一个源的旧结果把「发现了新版本但校验信息不完整」伪装成已是最新。
            results.any { it is SourceCheckResult.Incomplete } ->
                UpdateCheckResult.Failed("更新信息不完整，请稍后重试")
            results.any { it is SourceCheckResult.Reachable } -> UpdateCheckResult.NoUpdate
            else -> UpdateCheckResult.Failed("无法获取版本信息")
        }
    }

    private fun checkSource(url: String): SourceCheckResult = try {
        val info = UpdateInfo.fromJson(fetch(url))
        if (info.isNewerThan(localVersionCode)) {
            val integrityError = info.downloadIntegrityError()
            if (integrityError != null) {
                Log.w(TAG, "镜像源更新信息不可用（$url）：$integrityError")
                SourceCheckResult.Incomplete
            } else {
                Log.d(TAG, "检查完成（源 $url）：发现版本 ${info.versionCode}")
                SourceCheckResult.Reachable(info)
            }
        } else {
            Log.d(TAG, "检查完成（源 $url）：未发现新版本")
            SourceCheckResult.Reachable(info)
        }
    } catch (e: Exception) {
        Log.w(TAG, "镜像源请求失败：$url", e)
        SourceCheckResult.Unreachable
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
