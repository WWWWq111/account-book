package com.example.accountbook.data.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.accountbook.data.preferences.UpdateCheckPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException

/**
 * 更新流程编排：检查（含每日频率限制）→ 下载（多源回退、有限重试、强制完整性校验 + 签名校验）→ 安装引导。
 * 失败策略：启动静默检查失败不打扰用户；手动检查失败由设置页提示。
 */
class UpdateManager(
    context: Context,
    private val preferencesRepository: UpdateCheckPreferences,
    private val checker: UpdateChecker,
    /** 更新历史源（带默认值，既有构造点与单测不受影响） */
    private val historyFetcher: UpdateHistoryFetcher = UpdateHistoryFetcher(DEFAULT_HISTORY_URLS)
) {
    private val appContext = context.applicationContext

    /**
     * 启动静默检查：一天最多一次，且只对外暴露"有新版本"这一种结果。
     * 时间戳只在**真的拿到远端版本信息**时写入，网络失败不写（见 [checkOnLaunchWith]）。
     */
    suspend fun checkOnLaunch(): UpdateCheckResult =
        checkOnLaunchWith(System.currentTimeMillis(), preferencesRepository) { checker.check() }

    /**
     * 设置页手动检查：不限制频率。
     * 失败同样不写时间戳 —— 否则手动检查失败一次，当天启动时的静默检查会被顶成 "NotDue"。
     */
    suspend fun checkNow(): UpdateCheckResult {
        val result = checker.check()
        if (result.recordsCheck()) {
            preferencesRepository.setLastUpdateCheckMillis(System.currentTimeMillis())
        }
        return result
    }

    /** 串行化下载：启动弹窗与设置页弹窗可能并发触发，避免并发写同一 APK 文件 */
    private val downloadMutex = Mutex()

    /** 下载 APK 到应用私有目录并校验 SHA-256；每个源对临时故障最多尝试两次，多源均失败时抛最后一次异常 */
    suspend fun download(info: UpdateInfo, onProgress: (DownloadProgress) -> Unit): File = downloadMutex.withLock {
        // 下载入口再校验一次，防止绕过检查器直接传入缺哈希/大小的新版本元数据。
        info.downloadIntegrityError()?.let { error(it) }
        val expectedSha256 = info.sha256 ?: error("更新信息不完整（缺少有效的 SHA-256 校验值），请稍后重试")
        val expectedSize = info.size ?: error("更新信息不完整（缺少有效的安装包大小），请稍后重试")
        val target = File(appContext.filesDir, "update/update.apk")
        var lastError: Exception? = null
        for (url in info.urls) {
            for (attempt in 1..DOWNLOAD_ATTEMPTS_PER_URL) {
                onProgress(DownloadProgress(fraction = 0f, bytesPerSecond = null))
                try {
                    UpdateDownloader.download(url, target, expectedSize = expectedSize, onProgress)
                    val actual = UpdateDownloader.sha256Hex(target)
                    if (!actual.equals(expectedSha256, ignoreCase = true)) {
                        error("安装包校验失败（sha256 不一致）")
                    }
                    return@withLock target
                } catch (e: CancellationException) {
                    target.delete()
                    throw e
                } catch (e: IOException) {
                    lastError = e
                    target.delete()
                    if (attempt < DOWNLOAD_ATTEMPTS_PER_URL) {
                        delay(DOWNLOAD_RETRY_DELAY_MS)
                    }
                } catch (e: Exception) {
                    // 校验不一致、HTTP 非临时错误、磁盘错误等：不重试同一源，直接换下一个源。
                    lastError = e
                    target.delete()
                    break
                }
            }
        }
        throw lastError ?: error("下载失败")
    }

    /**
     * 安装前签名校验（2026-09-11 排查修复）：把「安装包损坏」与「签名不一致」区分开，
     * 界面据此给出各自准确的文案（旧实现两者都返回 false，只能统一报「签名校验失败」）。
     */
    fun verifySignature(file: File): ApkSignatureResult =
        ApkSignature.verify(appContext, file.absolutePath)

    /**
     * 签名校验 + 安装引导的单入口（设置页与启动更新弹窗共用，文案只在这里维护）：
     * 返回 null 表示已成功发起系统安装；非 null 是给用户看的失败文案。
     */
    fun installOrFailureMessage(file: File): String? {
        verifySignature(file).failureMessage?.let { return it }
        return if (install(file)) {
            null
        } else {
            "安装失败：未能启动系统安装程序，请在系统设置中允许本应用安装未知来源应用后重试"
        }
    }

    /**
     * 引导系统安装 APK（Android 8+ 首次会提示允许未知来源）。
     * 安装前校验下载包签名与已装应用一致，不一致时返回 false 拒绝安装。
     * 需要给用户区分失败原因时用 [installOrFailureMessage]（本方法只回答"是否已发起安装"）。
     */
    fun install(file: File): Boolean {
        if (verifySignature(file) !is ApkSignatureResult.Ok) return false
        val uri = FileProvider.getUriForFile(
            appContext, "${appContext.packageName}.fileprovider", file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        appContext.startActivity(intent)
        return true
    }

    /**
     * 拉取「更新历史」（设置 →「查看更新历史」）。null = 这次没拿到（无网络/源不可用），
     * 界面据此提示「网络不可用，无法获取更新历史」，而不是显示空列表。
     */
    suspend fun fetchHistory(): List<UpdateHistoryEntry>? = historyFetcher.fetch()

    companion object {
        /** 同一个下载源最多尝试的次数（含首次）与重试前等待，避免网络故障时无限重试。 */
        private const val DOWNLOAD_ATTEMPTS_PER_URL = 2
        private const val DOWNLOAD_RETRY_DELAY_MS = 750L

        /** version.json 检查源：GitHub raw 为主，Gitee raw 备用（国内网络下可自动回退） */
        val DEFAULT_JSON_URLS = listOf(
            "https://raw.githubusercontent.com/WWWWq111/account-book/main/update/version.json",
            "https://gitee.com/Qinwwww453/account-book/raw/master/update/version.json"
        )

        /** 更新历史源（与 version.json 同目录，按相同顺序回退） */
        val DEFAULT_HISTORY_URLS = listOf(
            "https://raw.githubusercontent.com/WWWWq111/account-book/main/update/history.json",
            "https://gitee.com/Qinwwww453/account-book/raw/master/update/history.json"
        )
    }
}

/**
 * 启动静默检查的核心流程（不依赖 Context，便于 JVM 单测注入假设置与假检查器）。
 *
 * 2026-09-11 排查修复：旧实现**先写时间戳再检查**，网络失败（[UpdateCheckResult.Failed]）也算
 * 「今天查过了」→ 用户离线启动一次，当天剩余时间再也不会检查更新（哪怕后来网络恢复了）。
 * 现在只有 Available / NoUpdate（确实拿到了远端版本信息）才写时间戳；Failed 不写，当天仍会重试。
 */
internal suspend fun checkOnLaunchWith(
    nowMillis: Long,
    preferences: UpdateCheckPreferences,
    check: suspend () -> UpdateCheckResult
): UpdateCheckResult {
    if (!shouldCheck(preferences.lastUpdateCheckMillis(), nowMillis)) return UpdateCheckResult.NotDue
    val result = check()
    if (result.recordsCheck()) preferences.setLastUpdateCheckMillis(nowMillis)
    return result
}

/**
 * 结果是否代表「确实拿到了远端版本信息」（用于决定是否记录检查时间戳）：
 * Available / NoUpdate 算，Failed（无网络、解析失败）与 NotDue 不算。
 */
internal fun UpdateCheckResult.recordsCheck(): Boolean = when (this) {
    is UpdateCheckResult.Available -> true
    is UpdateCheckResult.NoUpdate -> true
    is UpdateCheckResult.Failed -> false
    is UpdateCheckResult.NotDue -> false
}
