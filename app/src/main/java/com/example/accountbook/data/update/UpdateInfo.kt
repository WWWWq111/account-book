package com.example.accountbook.data.update

import org.json.JSONObject

/** 远端版本信息（对应 update/version.json） */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    /** 下载直链，按序回退（国内 Gitee 镜像优先，GitHub Releases 备用） */
    val urls: List<String>,
    /** 下载完整性校验 SHA-256（可选，缺省则跳过） */
    val sha256: String?,
    /** APK 大小（字节，可选） */
    val size: Long?,
    /** 更新说明 */
    val changelog: String,
    /** 强制更新：true 时对话框不可取消 */
    val force: Boolean
) {
    fun isNewerThan(localVersionCode: Int): Boolean = versionCode > localVersionCode

    /** 返回缺失或不合法的下载完整性信息；官方发布脚本会同时写入 sha256 与 size。 */
    fun downloadIntegrityError(): String? {
        val digest = sha256
        if (digest == null || digest.length != 64 || !digest.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return "更新信息不完整（缺少有效的 SHA-256 校验值），请稍后重试"
        }
        if (size == null || size <= 0L) {
            return "更新信息不完整（缺少有效的安装包大小），请稍后重试"
        }
        return null
    }

    companion object {
        /** 解析 version.json；字段缺失或非法时抛异常，由调用方统一兜底为“检查失败” */
        fun fromJson(json: String): UpdateInfo {
            val obj = JSONObject(json)
            val urls = obj.optJSONArray("urls")
                ?.let { array -> (0 until array.length()).map { array.getString(it) } }
                ?: obj.optString("url").takeIf { it.isNotBlank() }?.let(::listOf)
                ?: error("缺少下载地址 urls/url")
            if (urls.isEmpty()) error("下载地址为空")
            return UpdateInfo(
                versionCode = obj.getInt("versionCode"),
                versionName = obj.getString("versionName"),
                urls = urls,
                sha256 = obj.optString("sha256").trim().takeIf { it.isNotBlank() },
                size = obj.optLong("size").takeIf { it > 0L },
                changelog = obj.optString("changelog", ""),
                force = obj.optBoolean("force", false)
            )
        }
    }
}
