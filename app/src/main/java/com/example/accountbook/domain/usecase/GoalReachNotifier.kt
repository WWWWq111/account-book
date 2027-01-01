package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.repository.GoalRepository
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.GoalKind
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import java.time.Instant
import java.time.LocalDate

/**
 * 账单保存后的目标达成检查（2026-09-16 用户确认）。
 *
 * 做三件事：
 * 1. **自动写完成**：攒钱目标自然达成时写入 `completedAt`（完成时间）；
 * 2. 产出「刚刚达到」的事件给界面弹窗（支出 → 消费上限；收入 → 攒钱目标）；
 * 3. 落「已提示键」去重，并清理「进度掉回目标以下」的攒钱键——这样用户手动「恢复进行中」后
 *    不会被立刻再次自动完成，直到进度掉回目标以下、再次达成时才重新提示（C-2 规则）。
 *
 * 只在账单保存路径调用，不在读取路径写库。
 */
class GoalReachNotifier(
    private val goalRepository: GoalRepository,
    /** 偏好端口（sweep S3）：JVM 单测可注入内存假实现 */
    private val preferences: GoalNotificationPreferences
) {

    suspend fun onRecordSaved(
        trigger: RecordType,
        accounts: List<Account>,
        records: List<Record>,
        today: LocalDate = LocalDate.now()
    ): List<GoalReached> {
        if (trigger == RecordType.TRANSFER) return emptyList()
        if (!preferences.goalEnabled()) return emptyList()
        val goals = goalRepository.getAll()
        if (goals.isEmpty()) return emptyList()
        val notified = preferences.notifiedKeys()

        // 1) 攒钱目标进度已掉回目标以下 → 清掉旧键，下一轮达成重新提示 / 重新自动完成
        val savings = goals.filter { it.kind == GoalKind.SAVINGS }
        val staleKeys = savings
            .filterNot { GoalCalculator.isAchieved(it, GoalCalculator.summary(it, accounts, records, today)) }
            .map { goalSavingsReachedKey(it.id) }
            .filter { it in notified }
            .toSet()
        if (staleKeys.isNotEmpty()) preferences.removeNotifiedKeys(staleKeys)

        // 2) 找出本次达到的目标（排除已提示键）
        val effectiveKeys = notified - staleKeys
        val events = findReachedGoals(goals, accounts, records, trigger, today, effectiveKeys)
        if (events.isEmpty()) return emptyList()

        // 3) 落去重键 + 攒钱目标自动写完成时间
        preferences.addNotifiedKeys(events.map { it.key }.toSet())
        val now = Instant.now()
        events.filter { it.kind == GoalKind.SAVINGS }.forEach { event ->
            val goal = goals.firstOrNull { it.id == event.goalId } ?: return@forEach
            if (!goal.isCompleted) {
                goalRepository.update(goal.copy(completedAt = now, updatedAt = now))
            }
        }
        return events
    }
}
