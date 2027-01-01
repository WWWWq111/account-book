package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Goal
import com.example.accountbook.domain.model.GoalKind
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.util.Formatters
import java.time.LocalDate
import java.time.ZoneId

/**
 * 一条「刚刚达到目标 / 上限」的事件（账单保存后的弹窗提示，2026-09-16 用户确认）。
 *
 * @param over 消费上限是否**超出**（> 上限）；只是刚好用满为 false
 * @param key 去重键：攒钱 = `savings:{id}`（一个达成轮次提示一次，见 C-2 规则）；
 *   消费上限 = `cap:{id}:{周期起点}`（跨周期自然恢复）
 */
data class GoalReached(
    val goalId: Long,
    val kind: GoalKind,
    val title: String,
    val detail: String,
    val over: Boolean,
    val key: String
)

/** 攒钱目标达成去重键（**唯一来源**）：判定与 GoalReachNotifier 清理旧键共用同一处，避免前缀各写一遍。 */
internal fun goalSavingsReachedKey(goalId: Long): String = "savings:" + goalId

/** 消费上限按周期去重键（**唯一来源**）：周期起点取当期窗口起点，跨周期自然恢复。 */
internal fun goalCapReachedKey(goalId: Long, periodStart: LocalDate): String = "cap:" + goalId + ":" + periodStart

/**
 * 找出本次记账后「刚刚达到目标 / 上限」的目标（**纯函数**，便于单测）。
 *
 * 口径（2026-09-16 用户确认）：
 * - **支出**账单 → 只看「消费上限」（已花 ≥ 上限）；按周期窗口统计，**包含设置上限之前本周期已产生的支出**；
 * - **收入**账单 → 只看「攒钱目标」（进度 ≥ 目标金额）；
 * - 转账不触发；自由目标不参与（没有完成定义）。
 *
 * [notifiedKeys] 是已经提示过的去重键；命中即跳过（同一轮次/同一周期只提示一次）。
 */
fun findReachedGoals(
    goals: List<Goal>,
    accounts: List<Account>,
    records: List<Record>,
    trigger: RecordType,
    today: LocalDate,
    notifiedKeys: Set<String>,
    zone: ZoneId = ZoneId.systemDefault()
): List<GoalReached> = when (trigger) {
    RecordType.EXPENSE -> goals
        .filter { it.kind == GoalKind.SPEND_CAP }
        .mapNotNull { goal ->
            val target = goal.targetAmount ?: return@mapNotNull null
            if (target <= 0L) return@mapNotNull null
            val summary = GoalCalculator.summary(goal, accounts, records, today, zone)
            val spent = summary.current ?: return@mapNotNull null
            if (spent < target) return@mapNotNull null
            val range = GoalCalculator.window(goal, today, zone) ?: return@mapNotNull null
            val key = goalCapReachedKey(goal.id, range.start.atZone(zone).toLocalDate())
            if (key in notifiedKeys) return@mapNotNull null
            GoalReached(
                goalId = goal.id,
                kind = goal.kind,
                title = goal.title,
                detail = GoalCalculator.reminderDetail(goal, summary)
                    ?: ("已花 ¥" + Formatters.formatAmount(spent) + " / ¥" + Formatters.formatAmount(target)),
                over = spent > target,
                key = key
            )
        }

    RecordType.INCOME -> goals
        .filter { it.kind == GoalKind.SAVINGS }
        .mapNotNull { goal ->
            val summary = GoalCalculator.summary(goal, accounts, records, today, zone)
            if (!GoalCalculator.isAchieved(goal, summary)) return@mapNotNull null
            val key = goalSavingsReachedKey(goal.id)
            if (key in notifiedKeys) return@mapNotNull null
            GoalReached(
                goalId = goal.id,
                kind = goal.kind,
                title = goal.title,
                detail = GoalCalculator.reminderDetail(goal, summary) ?: "",
                over = false,
                key = key
            )
        }

    RecordType.TRANSFER -> emptyList()
}
