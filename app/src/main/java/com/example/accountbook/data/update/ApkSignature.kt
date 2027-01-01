package com.example.accountbook.data.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * 更新包签名校验结果（2026-09-11 排查修复：由 Boolean 拆成三态）。
 *
 * 旧实现让 `apkSigningCertDigests` 在 `getPackageArchiveInfo` 返回 null 时给出空集合，
 * 空集合被判成「签名不一致」→ 界面统一报「签名校验失败：新版本签名与原版本不一致…请卸载旧版后重新安装」。
 * 下载被截断的坏包时提示牛头不对马嘴，更严重的是**引导用户卸载应用**
 * （未导出备份就卸载 = 本地账目全丢），因此拆成三态并区分文案。
 */
sealed interface ApkSignatureResult {
    /** 与已装应用存在共同签名者（兼容证书轮换），可以安装 */
    data object Ok : ApkSignatureResult

    /** 读不到包信息或没有签名信息：安装包损坏/不是有效 APK（下载不完整、被截断、根本不是 APK） */
    data object Corrupted : ApkSignatureResult

    /** 包本身正常，但签名与已装应用无交集：不是同一个签名者签发的包（更新链路可能被替换） */
    data object Mismatch : ApkSignatureResult
}

/**
 * 校验未通过时给用户看的文案（通过时为 null）。
 * 集中在这里，避免界面多处硬编码文案漂移；**不再出现「卸载旧版」措辞**（会引导用户清数据），
 * 改为先导出备份再尝试。
 */
val ApkSignatureResult.failureMessage: String?
    get() = when (this) {
        is ApkSignatureResult.Ok -> null
        is ApkSignatureResult.Corrupted -> "安装包损坏，请重新下载"
        is ApkSignatureResult.Mismatch ->
            "签名不一致：新版本与当前应用的签名不同，无法直接覆盖安装。如仍无法升级，请先导出备份后再尝试"
    }

/**
 * APK 签名校验：下载的更新包必须与当前已装应用由同一签名者签发，
 * 防止更新链路被攻破（仓库被入侵/令牌泄露/MITM）时被替换为他人签名的恶意包。
 * 该校验在配合专用 release 密钥后才能真正发挥作用。
 */
object ApkSignature {

    private fun digest(cert: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(cert)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    /** 提取指定 APK 文件签名证书的 SHA-256 摘要集合 */
    fun apkSigningCertDigests(context: Context, apkPath: String): Set<String> {
        val pm = context.packageManager
        val info = pm.getPackageArchiveInfo(apkPath, signingFlags()) ?: return emptySet()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            if (signingInfo == null) {
                emptySet()
            } else if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners.map { digest(it.toByteArray()) }.toSet()
            } else {
                signingInfo.signingCertificateHistory.map { digest(it.toByteArray()) }.toSet()
            }
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.map { digest(it.toByteArray()) }?.toSet() ?: emptySet()
        }
    }

    /** 提取当前已装应用签名证书的 SHA-256 摘要集合（含证书轮换历史） */
    fun installedSigningCertDigests(context: Context): Set<String> {
        val pm = context.packageManager
        val info = pm.getPackageInfo(context.packageName, signingFlags())
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            if (signingInfo == null) emptySet()
            else signingInfo.signingCertificateHistory.map { digest(it.toByteArray()) }.toSet()
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.map { digest(it.toByteArray()) }?.toSet() ?: emptySet()
        }
    }

    /**
     * 校验更新包签名（三态，见 [ApkSignatureResult]）。
     * 摘要集合为空 = 读不出签名信息（安装包损坏），与「读出来但和已装应用无交集」（签名不一致）分开报。
     */
    fun verify(context: Context, apkPath: String): ApkSignatureResult {
        val apk = apkSigningCertDigests(context, apkPath)
        // 2026-09-11 排查修复：空集合曾与「签名不一致」混为一谈，现在单独归为「安装包损坏」
        if (apk.isEmpty()) return ApkSignatureResult.Corrupted
        val installed = installedSigningCertDigests(context)
        return if (apk.any { it in installed }) ApkSignatureResult.Ok else ApkSignatureResult.Mismatch
    }

    /** 校验更新包签名是否与已装应用一致（存在交集即视为同一签名者，兼容证书轮换） */
    fun matchesInstalled(context: Context, apkPath: String): Boolean =
        verify(context, apkPath) is ApkSignatureResult.Ok

    @Suppress("DEPRECATION")
    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
}
