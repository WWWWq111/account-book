package com.example.accountbook.data.backup

import com.example.accountbook.data.repository.AccountRepository
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.AccountKind
import com.example.accountbook.domain.model.GoalKind
import com.example.accountbook.domain.model.Record
import org.json.JSONObject

/**
 * 备份导入的纯逻辑：去重键、账户字段解析、以及「无账单可解释的余额」回填。
 *
 * 2026-09-18 从 `BackupManager.kt`（单文件 1 230 行）按职责拆出；只搬位置，行为不变。
 *
 * 2026-09-24 批次 17（信用彻底简化，路线①）：分期计划与还款的去重键随 `Installment` / `Repayment`
 * 模型一并删除；账户的信用子类型解析（`creditType` / 旧 `supportInstallment` 回退）也一并删除。
 */

/** 记录去重键：全部业务字段（不含自增 id 与创建/更新时间戳），导入时用于判定重复 */
internal fun Record.dedupKey(): String = listOf(
    type.name,
    amount.toString(),
    categoryId.toString(),
    recordTime.toEpochMilli().toString(),
    remark.orEmpty(),
    accountId?.toString().orEmpty(),
    toAccountId?.toString().orEmpty()
).joinToString("|")


/** JSON 账户余额：键缺失或为 null 均视为未激活 */
internal fun accountBalance(item: JSONObject): Long? =
    if (!item.has("balance") || item.isNull("balance")) null else item.optLong("balance", 0L)

/**
 * 目标导入去重键（2026-09-18 F3）：标题 + 类型。
 * 目标没有天然唯一键（文件里的 id 是导出机器的自增值），故用二者组合判重。
 */
internal fun goalDedupKey(title: String, kind: GoalKind): String = title + "|" + kind.name


/**
 * 重名复用本地账户时默认**不覆盖本地数据**，但有一处例外（2026-09-18 F4）：
 * 本地**没有任何账单引用**该账户时，它的余额没有任何账单可以解释
 * （「清空全部账目」正是把账单删光、余额清零），此时采用备份里的余额，
 * 否则「导出 → 清空全部账目 → 导入」这条主恢复路径会丢掉账户余额。
 *
 * 有账单引用的账户保持本地不变，避免正常「合并导入」时当前余额被旧备份覆盖。
 * 文件里没有可用的 `balance`（键缺失或显式 null）时同样保持本地不变——**缺字段不等于「备份里
 * 该账户未激活」**，更不得把本地已激活账户置为未激活（硬规则⑤：旧备份缺字段按兼容默认值处理）。
 */
internal suspend fun restoreUnexplainedBalance(
    accountRepository: AccountRepository,
    local: Account,
    fileItem: JSONObject,
    referencedAccountIds: Set<Long>
) {
    if (local.id in referencedAccountIds) return
    val fileBalance = accountBalance(fileItem) ?: return
    if (fileBalance == local.balance) return
    accountRepository.update(local.copy(balance = fileBalance))
}


/** JSON 账户性质：键缺失/非法回退 ASSET */
internal fun accountKind(item: JSONObject): AccountKind =
    runCatching { AccountKind.valueOf(item.optString("kind", AccountKind.ASSET.name)) }
        .getOrDefault(AccountKind.ASSET)
