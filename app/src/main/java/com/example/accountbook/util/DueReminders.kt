package com.example.accountbook.util

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 一条到期提醒（纯数据 + 已拼好的文案，便于单测与 UI 直接渲染）。
 *
 * 2026-09-24 批次 17（信用彻底简化，路线①）：信用还款日 / 出账日 / 分期到期三类提醒随
 * 信贷周期与分期功能整体下线，只剩目标提醒。原先用于区分提醒类型的 [ReminderKind] 与其
 * [kind] 字段、以及目标提醒恒为 0 / 假的 `amount` / `daysLeft` 一并删除——已确认
 * `ui/components/DueReminderBar` 与两个调用点只读 [key] / [text] / [isUrgent] / [accountName]
 * （[accountName] 仅作稳定排序键），保留它们只会留下「像是会变」的死字段。
 *
 * @param key 稳定键：**同日不重复弹出**与「用户关闭过」都按它记录；
 *   键里带日期，因此下一个提醒日会是一条新提醒（不会被上一次的关闭记录吃掉）
 * @param goalId 目标提醒对应的目标 id（点按跳目标管理页；当前调用点整条点按即进目标页，保留为语义字段）
 * @param accountName 目标标题（**当前唯一的稳定排序键**，也是用户可见文案的来源）
 * @param dueDate 提醒当日
 * @param text 一行文案
 * @param urgent 是否用警示色（目标提醒按「是否超支」显式传入）
 */
data class DueReminder(
    val key: String,
    val goalId: Long? = null,
    val accountName: String,
    val dueDate: LocalDate,
    val text: String,
    val urgent: Boolean = false
) {
    /** 目标超支：提示条用警示色 */
    val isUrgent: Boolean get() = urgent
}

/**
 * 目标提醒输入（2026-09-16 需求 2）。
 *
 * 频率口径（D8）：自 [anchor] 起每 [remindEveryDays] 天提醒一次（今天与起算日相差整数个周期即提醒）。
 * 当天关闭沿用既有「按天记账」机制，下一个提醒日是新 key，不会被上一次的关闭记录吃掉。
 *
 * 2026-09-24 批次 17 复核：原先的 `isDone` 入参已删除——唯一生产调用方
 * （`buildDueReminderState`）在装配前就已过滤掉已完成目标，该入参恒为假、毫无判别作用。
 *
 * @param detail 金额类目标的进度文案（`GoalCalculator.reminderDetail`）；文本目标为 null
 * @param isOver 是否超支（决定警示色）
 */
data class GoalReminderInput(
    val goalId: Long,
    val title: String,
    val remindEveryDays: Int,
    val anchor: LocalDate,
    val detail: String? = null,
    val isOver: Boolean = false
)

/**
 * 到期提醒口径（2026-09-13 第三批 A4，需求见 `docs/20260913-需求清单.md`）。
 *
 * **纯函数**：只吃「今天 + 已算好的输入」，不碰数据库、不读时钟，便于单测锁定口径。
 *
 * 2026-09-24 批次 17（信用彻底简化，路线①）：只保留**目标提醒**；
 * 信用还款日 / 出账日 / 分期到期三类提醒随信贷周期与分期功能整体下线。
 *
 * 2026-09-24 批次 17 复核：删除了从未被 [build] 使用的「提前 N 天」链路
 * （`leadDays` 入参与 `clampLeadDays` / `DEFAULT_LEAD_DAYS` 等常量）——目标没有到期日，
 * 提前天数对目标提醒没有意义，设置页对应输入框与「变更行」一并发删除。
 *
 * **明确不做**：系统通知与后台定时任务（要权限、要精确闹钟、要开机重排，国产 ROM 仍可能漏），
 * 也不做「到期当天重复弹」——用户关闭过的 [build] 入参 `dismissedKeys` 里带日期，
 * 由调用方按「今天」过滤。
 */
object DueReminders {

    /** 首页 / 账户页最多同时展示几条，其余合并成「还有 N 项到期」一行 */
    const val MAX_VISIBLE = 3

    /**
     * 生成当前应展示的提醒（已剔除用户关闭过的 key）。
     *
     * @param dismissedKeys 用户已关闭的提醒 key（**调用方须先按今天过滤**，跨天自然失效）
     * @param goals 目标提醒（2026-09-16 需求 2）；调用方须先剔除已完成目标
     */
    fun build(
        today: LocalDate,
        dismissedKeys: Set<String> = emptySet(),
        goals: List<GoalReminderInput> = emptyList()
    ): List<DueReminder> {
        val out = mutableListOf<DueReminder>()

        goals.forEach { goal ->
            // 频率 0 = 不提醒（已完成的目标不在这里判：装配层已过滤，见 GoalReminderInput 注释）
            if (goal.remindEveryDays <= 0) return@forEach
            val elapsed = ChronoUnit.DAYS.between(goal.anchor, today)
            // 起算日之前不提醒；相差整数个周期的那一天提醒一次（D8）
            if (elapsed < 0 || elapsed % goal.remindEveryDays != 0L) return@forEach
            out += DueReminder(
                key = "goal:${goal.goalId}:$today",
                goalId = goal.goalId,
                accountName = goal.title,
                dueDate = today,
                text = goalText(goal.title, goal.detail),
                urgent = goal.isOver
            )
        }

        return out
            .filterNot { it.key in dismissedKeys }
            .sortedWith(compareBy<DueReminder> { it.accountName })
    }

    /** 目标提醒文案：金额目标带进度，文本目标只提醒标题 */
    internal fun goalText(title: String, detail: String?): String =
        if (detail == null) "「$title」目标提醒" else "「$title」$detail"
}
