package com.example.accountbook.domain.model

/**
 * 选择列表的图标显示三态（2026-09-24 批次 17 R7 / D9；批次 18 R2-3 扩到记账页分类 chip；
 * 批次 20 R1 起判定收口到公共 `ui/components/IconTextChip.kt`，R2/R3 扩到编辑目标与还款弹窗的账户选择）。
 *
 * **作用范围**：① 记账页的账户选择列表；② 记账页的分类选择 chip；③ 账单页的分类筛选列表；
 * ④ 编辑目标弹窗的账户选择（统计账户范围 / 关联账户）；⑤ 还款弹窗「还款来源」的账户选择；
 * ⑥ 设置页「图标显示」的三个示例 chip 本身。
 * 统计页分类占比图例是**例外口径**（只「只文字」隐藏图标、名称恒显示，见 `showsCategoryLegendIcon`）。
 *
 * 不作用于任何**图标按钮**（说明叹号 / 返回顶部 / 编辑 / 删除 / 添加等），否则会与
 * 「入口图标统一 Material Info」等 UI 硬规则冲突。「全部分类 / 加载更多 / 隐藏 / 全部账户」恒文字。
 *
 * 枚举声明顺序即设置页三选一控件的展示顺序（只图标 / 只文字 / 图标+文字）。
 * 存储值 = 枚举名；缺 key / 未知值一律回落 [DEFAULT]，旧安装升级后行为不变。
 */
enum class IconDisplayMode(val label: String) {
    /** 只显示图标：文字信息由 contentDescription 承担（无障碍不断言） */
    ICON_ONLY("只图标"),
    /** 只显示文字 */
    TEXT_ONLY("只文字"),
    /** 图标 + 文字（默认，与 2026-09-24 之前的行为一致） */
    ICON_AND_TEXT("图标+文字");

    /** 是否渲染图标 */
    val showsIcon: Boolean get() = this != TEXT_ONLY

    /** 是否渲染文字 */
    val showsText: Boolean get() = this != ICON_ONLY

    companion object {
        /** 默认值 = 图标+文字（老用户升级后界面不变） */
        val DEFAULT: IconDisplayMode = ICON_AND_TEXT

        /** 解析 DataStore 存储值：null / 空 / 未知枚举名一律回落 [DEFAULT]（向后兼容，不抛异常） */
        fun fromStored(value: String?): IconDisplayMode =
            entries.firstOrNull { it.name == value } ?: DEFAULT
    }
}
