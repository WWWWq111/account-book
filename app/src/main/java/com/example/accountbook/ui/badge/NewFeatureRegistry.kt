package com.example.accountbook.ui.badge

/**
 * 新功能红点注册表（2026-12-03 批次 39 / R4）。
 *
 * 只登记「本版新增」的入口，6.0.0 及更早的功能一律不追认、不回填（拍板 P5）；
 * 红点状态存 DataStore（[com.example.accountbook.data.preferences.UserPreferences.pendingFeatureDots]），
 * **不进备份**，也不跨设备同步。
 *
 * 版本比较只取 `-beta` 之前的基础版本号：beta 包里 `6.1.0-beta.44` 与 `6.1.0` 视为同一版。
 */
object NewFeatureRegistry {

    /** 排除清单「学习」入口（批次 39 / R2） */
    const val DOT_EXCLUSION_LEARN = "exclusion-learn"

    /** 设置页「排除清单」行 id（[DotTarget.SettingsRow] 用） */
    const val ROW_EXCLUSION = "exclusion"

    /** 红点挂载位置 */
    sealed interface DotTarget {
        /** 设置页某一行（按行 id 匹配，不绑定文案） */
        data class SettingsRow(val rowId: String) : DotTarget

        /** 账单页右上工具栏图标 */
        data object BillsToolbar : DotTarget

        /** 底部导航某个路由对应的页面 */
        data class Route(val path: String) : DotTarget
    }

    data class FeatureDot(
        val id: String,
        /** 引入该功能的版本（基础版本号，如 "6.1.0"） */
        val introducedVersion: String,
        val target: DotTarget
    )

    val FEATURES: List<FeatureDot> = listOf(
        FeatureDot(DOT_EXCLUSION_LEARN, "6.1.0", DotTarget.SettingsRow(ROW_EXCLUSION))
    )

    /** 去掉 beta 后缀：`6.1.0-beta.44` → `6.1.0` */
    fun baseVersion(versionName: String): String = versionName.substringBefore('-').trim()

    /**
     * 用于红点比较的版本号：一律取基础版本号（`6.1.0-beta.47` → `6.1.0`）。
     *
     * 2026-12-06 发布前审查：原先给 beta 追加过 `-beta`，但 [isNewer] 会先去掉后缀再比数字，
     * 这个后缀从来没被观察到（注释承诺的行为并没有发生）。新功能红点的 `introducedVersion`
     * 本来就高于 beta 包的基础版本，直接比较即可，不再保留这层无效装饰。
     */
    fun effectiveVersion(versionName: String): String = baseVersion(versionName)

    /** [candidate] 是否比 [reference] 新；任一为空或无法解析数字时按「不比它新」处理 */
    fun isNewer(candidate: String, reference: String): Boolean {
        if (candidate.isBlank() || reference.isBlank()) return false
        // 2026-12-03 审查 W7：先去掉预发布后缀再切段，否则 "6.1.0-beta" 的末段 toIntOrNull 为 null 被丢掉，
        // 比较退化成 6.1 对 6.1.0，beta 包永远不算「比同号正式版新」。
        val left = candidate.substringBefore('-').split('.').mapNotNull { it.trim().toIntOrNull() }
        val right = reference.substringBefore('-').split('.').mapNotNull { it.trim().toIntOrNull() }
        if (left.isEmpty() || right.isEmpty()) return false
        for (index in 0 until maxOf(left.size, right.size)) {
            val a = left.getOrElse(index) { 0 }
            val b = right.getOrElse(index) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    /**
     * 相对 [lastSeenVersion] 的未读红点 id。
     *
     * 首次安装（[lastSeenVersion] 为空）返回空集——新用户不标点。
     */
    fun newlyUnread(lastSeenVersion: String, currentVersion: String = ""): Set<String> {
        // W3（2026-12-06 brooks 审查）：lastSeenVersion 是本次新增的偏好，6.0.x 升级用户没有这个键，
        // 原逻辑把它当「首次安装」→ 红点对任何人都不出现。改为：没有水位时把「不晚于当前版本」的功能
        // 全部标为未读（升级用户能看到本次新功能；全新安装会看到一次，进设置即清）。
        if (lastSeenVersion.isBlank()) {
            return FEATURES
                .filter { currentVersion.isBlank() || !isNewer(it.introducedVersion, currentVersion) }
                .map { it.id }
                .toSet()
        }
        return FEATURES
            .filter { isNewer(it.introducedVersion, lastSeenVersion) }
            .map { it.id }
            .toSet()
    }

    /**
     * [pending] 里是否还有挂在设置页的红点；[rowId] 为 null 表示任意设置行（扫把用）。
     *
     * 读侧在这里过滤注册表里已删的 id（功能下线后残留的未读不再显示）。
     */
    fun hasSettingsDot(pending: Set<String>, rowId: String? = null): Boolean =
        pending.any { id ->
            val target = FEATURES.firstOrNull { it.id == id }?.target
            target is DotTarget.SettingsRow && (rowId == null || target.rowId == rowId)
        }
}
