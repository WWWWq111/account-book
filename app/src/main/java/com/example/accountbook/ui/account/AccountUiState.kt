package com.example.accountbook.ui.account

import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.IconDisplayMode

/**
 * 父级账户行：父级 + 已排序子账户 + 总余额（无已激活子账户时为 null）。
 *
 * 2026-09-24 复核：原先的 `creditBalance`（信用子账户剩余待还合计）已删除——main 侧零读取点
 * （账户页 / 信用详情各自按 `Account.balance` 调 `SummaryCalculator.creditOutstanding`）。
 */
data class ParentAccountRow(
    val parent: Account,
    val children: List<Account>,
    val totalBalance: Long?
)

/**
 * 账户页状态。
 *
 * 2026-09-24 批次 17（信用彻底简化，路线①）：信用只剩**剩余待还 = accounts.balance**
 * 一个口径（权威算法 [SummaryCalculator.creditOutstanding]），不再有本期 / 次期 / 应还 /
 * 逾期 / 期初基数 / 出账快照 / 分期等派生字段——账户行本身携带 [Account]，界面按同一函数取值。
 */
data class AccountUiState(
    val rows: List<ParentAccountRow> = emptyList(),
    /** 是否显示「可用额度」行（设置 →「显示与提醒」开关，2026-09-13）；关闭后额度行整行不渲染 */
    val creditLimitVisible: Boolean = true,
    /**
     * 记账页账户选择器的隐藏集合（2026-09-24 批次 17 R5）。
     *
     * 账户页 / 账户管理页**不消费**这个集合——它们始终展示全部账户；
     * 只有「编辑账户」页（AccountEditScreen）与记账页选择器用它决定开关状态与可见性。
     */
    val hiddenAccountIds: Set<Long> = emptySet(),
    /**
     * 账户选择三态（2026-09-24 批次 20 R3）：还款弹窗「还款来源」的账户 chip 按它渲染。
     * 默认 = 图标+文字，与设置页同源。
     */
    val iconDisplayMode: IconDisplayMode = IconDisplayMode.DEFAULT
)

/**
 * 「编辑子账户」弹窗里**用户真正能改**的字段（枚举顺序 = 提示文案里的排列优先级）。
 * 与 `EditSubAccountDialog` 的输入一一对应：名称输入框 → [NAME]、性质 FilterChip → [KIND]、
 * 信用额度输入框 → [CREDIT_LIMIT]。
 *
 * 2026-09-24 批次 17：信用类型（信贷 / 分期）与默认期数随分期功能整体下线，不再是本弹窗的字段。
 *
 * ⚠️ 本弹窗**将来新增可改字段时必须同步扩展本枚举**：一旦漏掉某个用户可改的
 * 字段，就会出现「确实改了却静默关闭」——这是本套逻辑最容易出的问题（见 docs/archive/20260911-需求分析.md 第七节）。
 */
enum class SubAccountChangeField(val label: String) {
    NAME("名称"),
    KIND("性质"),
    CREDIT_LIMIT("信用额度")
}
