package com.example.accountbook.data.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 一次下载进度（2026-10-17 批次 29 / R3）：把比例与**平滑后的字节速率**一起回传，
 * 供更新弹窗在进度条下方右侧显示下载速度。
 *
 * @param fraction 0..1 的比例；**服务端未给 `Content-Length` 时为 null**（此时进度条退化为不确定态，
 *   但速度仍可算——这正是旧实现「恒 0%」的成因，见下方 download）。
 * @param bytesPerSecond 平滑后的字节/秒；刚开始的 <500ms 内还没有样本，为 null（界面显示「测速中…」）。
 */
data class DownloadProgress(
    val fraction: Float?,
    val bytesPerSecond: Long?
)

/** APK 下载与 SHA-256 校验 */
object UpdateDownloader {

    private const val BUFFER_SIZE = 8192

    /** APK 体积上限（字节），超出视为异常来源，防止下载超大文件耗尽磁盘 */
    private const val MAX_APK_BYTES = 512L * 1024 * 1024

    /** 速度采样窗口（毫秒）：窗口内字节数 ÷ 窗口时长 = 瞬时速率 */
    private const val SPEED_WINDOW_MS = 500L

    /** EMA 平滑：新样本占 3/10，避免每次 8KB 回调都让数字剧烈抖动 */
    private const val EMA_NEW_WEIGHT = 3L
    private const val EMA_TOTAL_WEIGHT = 10L

    /**
     * 流式下载到目标文件，[onProgress] 汇报比例与速度；失败抛异常。
     * expectedSize 与远端不一致或超上限时抛异常。
     *
     * 速度完全在读取循环里算（不需要 DownloadManager 轮询）：每 [SPEED_WINDOW_MS] 取一次窗口速率并做 EMA；
     * 每次读取都回调一次（进度条平滑），速度沿用最新 EMA。多源回退时本函数被重新调用，
     * 局部状态天然清零，不会算出负速度或极大值。
     */
    suspend fun download(
        url: String,
        target: File,
        expectedSize: Long?,
        onProgress: (DownloadProgress) -> Unit
    ): File =
        withContext(Dispatchers.IO) {
            target.parentFile?.mkdirs()
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            try {
                val responseCode = connection.responseCode
                if (responseCode != HttpURLConnection.HTTP_OK) {
                    // 408/429/5xx 可能是临时故障，由调用方做有限重试；其余状态直接换源。
                    if (responseCode == 408 || responseCode == 429 || responseCode in 500..599) {
                        throw IOException("HTTP $responseCode")
                    }
                    error("HTTP $responseCode")
                }
                val total = connection.contentLengthLong
                if (total > MAX_APK_BYTES) error("安装包过大")
                if (expectedSize != null && total > 0 && total != expectedSize) error("下载大小与版本信息不一致")
                connection.inputStream.use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var downloaded = 0L
                        var windowBytes = 0L
                        var windowStart = System.currentTimeMillis()
                        var smoothed: Long? = null
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            windowBytes += read
                            if (downloaded > MAX_APK_BYTES) error("安装包过大")
                            val now = System.currentTimeMillis()
                            val elapsed = now - windowStart
                            if (elapsed >= SPEED_WINDOW_MS) {
                                val instant = windowBytes * 1000L / elapsed
                                smoothed = smoothed?.let {
                                    (it * (EMA_TOTAL_WEIGHT - EMA_NEW_WEIGHT) + instant * EMA_NEW_WEIGHT) / EMA_TOTAL_WEIGHT
                                } ?: instant
                                windowBytes = 0L
                                windowStart = now
                            }
                            onProgress(
                                DownloadProgress(
                                    fraction = if (total > 0) downloaded.toFloat() / total else null,
                                    bytesPerSecond = smoothed
                                )
                            )
                        }
                    }
                }
                target
            } finally {
                connection.disconnect()
            }
        }

    /** 文件 SHA-256（小写十六进制，流式计算避免整文件读入内存） */
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
