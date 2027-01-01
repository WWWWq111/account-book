package com.example.accountbook.ui.record

import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.Tag
import com.example.accountbook.domain.usecase.MerchantCategoryMemory
import com.example.accountbook.util.Formatters
import java.time.LocalDateTime

/** 记账页可选账户（已激活子账户）及展示名（父级·子级） */
data class AccountOption(
    val account: Account,
    val label: String
)

data class RecordUiState(
    val isEditing: Boolean = false,
    /** 记账类型：支出（默认）/ 收入（v5.1.0 恢复）/ 转账（v5.3.0 新增） */
    val recordType: RecordType = RecordType.EXPENSE,
    val amountText: String = "",
    val categoryId: Long? = null,
    val recordTime: LocalDateTime = LocalDateTime.now(),
    val remark: String = "",
    val categories: List<Category> = emptyList(),
    /** 全部账户（UI 分组展示与保留原选择用） */
    val accounts: List<Account> = emptyList(),
    /** 可选账户：已激活子账户（父级·子级），储蓄不参与记账 */
    val accountOptions: List<AccountOption> = emptyList(),
    /** 选择的子账户；null = 未选择（转账模式下为转出账户） */
    val accountId: Long? = null,
    /** 转账模式的转入账户候选（已激活资产/储蓄/信用，排除当前转出账户） */
    val toAccountOptions: List<AccountOption> = emptyList(),
    /** 转账模式的转入账户 */
    val toAccountId: Long? = null,
    /**
     * 记账页账户选择器的隐藏集合（2026-09-24 批次 17 R5）：只过滤本页的选择列表，
     * 账户页 / 统计页不受影响。
     */
    val hiddenAccountIds: Set<Long> = emptySet(),
    /** 选择列表图标显示三态（2026-09-24 批次 17 R7）：只作用于本页账户 chip */
    val iconDisplayMode: IconDisplayMode = IconDisplayMode.DEFAULT,
    /** 正在编辑的是一笔转账（类型锁定为转账，可改转出/转入/金额/日期/备注） */
    val isTransferBill: Boolean = false,
    /**
     * 正在编辑的是一条**待确认账单**（2026-10-06 批次 24 / R6）：保存只写 pending_bills，
     * 不写 records、不动余额；界面必须显示可见标识，避免用户误以为已入账。
     */
    val isPendingBill: Boolean = false,
    /**
     * 正在编辑的是一条**暂存账单**（2026-12-03 批次 39 / R5）：保存成功后即转为正式账单（写 records + 联动余额 + 删暂存行），
     * 失败则就地更新暂存原因并留在本页。它本身不计入任何统计 / 余额口径。
     */
    val isSuspendedBill: Boolean = false,
    /** 暂存账单当前待解决的问题（入账失败原因原文），显示在表单顶部 */
    val suspendedReason: String? = null,
    /**
     * 本页选中的标签（2026-10-17 批次 29 / R2 二期「标签统计」）。
     * **可多选、可以为空**（标签跨收支类型，是自定义维度，不像分类那样必填）。
     */
    val tagIds: List<Long> = emptyList(),
    /** 可选标签全集（新建后立即出现在列表里） */
    val allTags: List<Tag> = emptyList(),
    /**
     * 商家→分类记忆建议（2026-11-27 批次 37 / A2）：来自同一备注的历史账单，
     * **只是建议**——用户点「采用」才改 [categoryId]；不点则永不静默套用。
     * 建议分类与当前分类相同时为 null（没必要提示）。
     */
    val categorySuggestion: MerchantCategoryMemory.Suggestion? = null,
    /** 保存失败原因（如资产余额不足），展示后置空 */
    val errorMessage: String? = null
) {
    /** 转账模式：无分类，需转出 + 转入账户 */
    val isTransfer: Boolean get() = recordType == RecordType.TRANSFER

    val canSave: Boolean
        get() {
            // 金额必须 > 0（2026-09-11 排查修复）：此前 0 元能保存成功，而转账路径明确拒绝「金额需大于 0」
            val parsedAmount = Formatters.parseAmountToFen(amountText)
            if (parsedAmount == null || parsedAmount <= 0L || accountId == null) return false
            if (isTransfer) return toAccountId != null && toAccountId != accountId
            if (categoryId == null) return false
            return true
        }
}
