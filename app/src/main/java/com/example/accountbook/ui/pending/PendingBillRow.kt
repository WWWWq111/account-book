package com.example.accountbook.ui.pending

import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.RecordType

/** 确认弹窗里的一行（纯展示数据，2026-10-06 批次 24 / R5；批次 25 补分类 id / 图标 / 颜色供快速选择用） */
data class PendingBillRow(
    val id: Long,
    /** 展示名（内置名单 / 系统应用名）；取不到时就是包名 */
    val sourceLabel: String,
    /**
     * 来源包名（2026-12-07）：给 [com.example.accountbook.ui.components.AppSourceRow] 取应用图标用。
     * 空串 = 来源未知，此时不渲染图标（AppIcon 自己会兜住，组件不需要判空）。
     */
    val sourcePackage: String,
    val amountText: String,
    val type: RecordType,
    /** 整条分类（快速选择与三态 chip 都要用；null = 该行还没分类，界面显示「请选择分类」并标红） */
    val category: Category? = null,
    /** 转出账户 id（性质为转账时 = 转出账户）；null = 还没选，界面按字段标红 */
    val accountId: Long? = null,
    val accountLabel: String?,
    /** 账户对象（行内账户 chip 走 AccountChip 时需要图标 / 颜色 / 显示名） */
    val account: Account? = null,
    /** 转账的**转入账户**（2026-10-09 批次 26）：仅 type == TRANSFER 时有意义 */
    val toAccountId: Long? = null,
    val toAccountLabel: String? = null,
    val toAccount: Account? = null,
    /** 已合并的同笔来源展示名（R1；空 = 没合并）。后到的同笔通知挂成子行，只在这里露出来 */
    val mergedSources: List<String> = emptyList(),
    val timeText: String,
    val rawText: String,
    /** 账户/分类为什么是它（2026-10-22 批次 35 / N5）：展示时重算，不落库；null = 无可解释依据 */
    val basis: String? = null
)

/**
 * 待确认账单确认弹窗的 ViewModel（2026-10-06 批次 24 / R5）。
 *
 * 状态来源只能是 Room（进程被杀重开同样弹），本类不持有任何内存态弹窗开关。
 * 弹窗内触发的一切数据变更都经 onResult 回传提示文案（硬规则：不许静默失败）。
 */
