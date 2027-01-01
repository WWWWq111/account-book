package com.example.accountbook.util

import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType

/**
 * 账单编辑的「变更字段」判定与提示文案（2026-09-11 需求：提示按实际修改内容生成）。
 *
 * 背景：过去保存成功只会回一句统一模板（「已保存账单」/「已更新账单」+ 日期时间），与「改了哪个字段」
 * 无关。用户只改了分类却看到「已更新账单」时无法确认改动是否真的落到需要的地方，容易被误导。
 * 现在按实际差异生成文案，例如「已更新账单分类」「已更新账单金额与分类」「已更新账单金额等 3 项」；
 * **完全没改时返回 null**，调用方据此不写库、不提示、直接关闭（用户已确认的口径）。
 *
 * 这是纯函数（无 Android 依赖，便于单测）；判定规则：
 * - **时间按分钟比较**：界面只显示到分钟（`Formatters.formatDateTime`），用户点开时间选择器再确认
 *   （即使没改）可能把秒/毫秒规范化掉，若按 Instant 逐字段比较会把「打开又保存」误判成改了时间；
 * - **金额比较分值**：`12.00` 与 `12` 是同一次输入的不同写法，按输入文本比较会误判；
 * - **备注空白归一化为 null**：`""` / 纯空白 / null 视为同一个「无备注」。
 *
 * ⚠️ **新增账单字段时必须同步扩展本文件与 `RecordChangeSummaryTest`**：一旦某个用户可改的字段没进
 * 比较维度，就会出现「确实改了却静默关闭」——这是本套逻辑最容易出的问题（见 docs/archive/20260911-需求分析.md 第 5 节）。
 */
object RecordChangeSummary {

    /** 参与比较的字段（枚举顺序 = 提示文案里的排列优先级：金额 → 分类 → 账户 → 转入 → 时间 → 备注 → 类型） */
    enum class Field(val label: String) {
        AMOUNT("金额"),
        CATEGORY("分类"),
        ACCOUNT("账户"),
        TO_ACCOUNT("转入账户"),
        TIME("时间"),
        REMARK("备注"),
        TYPE("类型")
    }

    /** 归一化后的比较快照（只保留参与比较的字段） */
    data class Snapshot(
        val type: RecordType,
        val amount: Long,
        val categoryId: Long,
        val accountId: Long?,
        val toAccountId: Long?,
        /** 分钟粒度的 epoch 分钟：秒及以下一律忽略 */
        val minute: Long,
        /** 备注（空白已归一化为 null） */
        val remark: String?
    )

    /** 由记录构造快照（编辑基线 = 打开编辑页时读到的原始记录；比较对象 = 实际写入的记录） */
    fun snapshot(record: Record): Snapshot = Snapshot(
        type = record.type,
        amount = record.amount,
        categoryId = record.categoryId,
        accountId = record.accountId,
        toAccountId = record.toAccountId,
        minute = record.recordTime.epochSecond / 60L,
        remark = normalizeRemark(record.remark)
    )

    /** 由「页面当前输入」构造快照（转账走 TransferManager，不经过 Record 对象） */
    fun snapshot(
        type: RecordType,
        amount: Long,
        categoryId: Long,
        accountId: Long?,
        toAccountId: Long?,
        recordTime: java.time.Instant,
        remark: String?
    ): Snapshot = Snapshot(
        type = type,
        amount = amount,
        categoryId = categoryId,
        accountId = accountId,
        toAccountId = toAccountId,
        minute = recordTime.epochSecond / 60L,
        remark = normalizeRemark(remark)
    )

    fun normalizeRemark(remark: String?): String? = remark?.trim()?.ifEmpty { null }

    /** 返回相对基线发生变化（或新增）的字段；完全一致时返回空列表 = 未做任何修改 */
    fun changedFields(base: Snapshot, current: Snapshot): List<Field> = buildList {
        if (base.amount != current.amount) add(Field.AMOUNT)
        if (base.categoryId != current.categoryId) add(Field.CATEGORY)
        if (base.accountId != current.accountId) add(Field.ACCOUNT)
        if (base.toAccountId != current.toAccountId) add(Field.TO_ACCOUNT)
        if (base.minute != current.minute) add(Field.TIME)
        if (base.remark != current.remark) add(Field.REMARK)
        if (base.type != current.type) add(Field.TYPE)
    }

    /**
     * 编辑保存的提示文案（不含时间后缀，时间后缀由 [timeSuffix] 按需追加）：
     * 1 项 → 「已更新账单分类」；2 项 → 「已更新账单金额与分类」；≥3 项 → 「已更新账单金额等 3 项」。
     *
     * 拼装规则已抽到 [ChangeSummary]（子账户/分类编辑共用同一口径），这里只做 Field → 标签的映射。
     *
     * @param prefix 账单/转账的前缀文案，如「已更新账单」「已更新转账」
     * @return null 表示没有任何修改（调用方应直接关闭、不写库也不提示）
     */
    fun updateMessage(prefix: String, changed: List<Field>): String? =
        ChangeSummary.message(prefix, changed.map { it.label })

    /**
     * 时间后缀：**只在时间真的被改过时**才附上（未改时间却带一串时间反而成了噪音，
     * 这是 2026-09-11 需求里明确的一点）。
     */
    fun timeSuffix(changed: List<Field>, formattedTime: String): String =
        ChangeSummary.timeSuffix(Field.TIME in changed, formattedTime)
}
