package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.PendingBill
import java.time.Duration
import java.time.Instant

/**
 * 待确认账单的保留期与条数上限（2026-10-06 批次 25 / 用户拍板：**7 天 / 50 条，溢出丢最旧**）。
 *
 * 为什么单独一个纯函数对象：判定「哪些该清」与实际「执行删除」分开，前者可以在 JVM 单测里穷尽边界，
 * 后者只出现在服务写入后与进入前台两处。**不许静默丢弃**（项目硬规则）——调用方拿到
 * [PendingBillExpiry] 后必须把条数写进通知诊断，并在确认弹窗里显式告知用户。
 *
 * 口径：过期按**通知时间** `recordTime`（不是入库时间 `createdAt`）算，7 天为**严格早于**；
 * 溢出在「未过期」的草稿里按 `(recordTime, id)` 升序丢最早的，保留最近 [MAX_COUNT] 条。
 * 过期与溢出**同时发生**时，先去掉过期，再对剩余部分应用条数上限。
 */
object PendingBillRetention {

    /** 保留天数（按 [PendingBill.recordTime]） */
    const val MAX_AGE_DAYS: Long = 7L

    /** 最多保留条数 */
    const val MAX_COUNT: Int = 50

    fun expire(bills: List<PendingBill>, now: Instant): PendingBillExpiry {
        val sorted = bills.sortedWith(compareBy({ it.recordTime }, { it.id }))
        val deadline = now.minus(Duration.ofDays(MAX_AGE_DAYS))
        val expired = sorted.filter { it.recordTime.isBefore(deadline) }
        val alive = sorted.filterNot { it.recordTime.isBefore(deadline) }
        val overflow = if (alive.size > MAX_COUNT) alive.take(alive.size - MAX_COUNT) else emptyList()
        return PendingBillExpiry(
            expiredIds = expired.map { it.id },
            overflowIds = overflow.map { it.id }
        )
    }
}

/** 一次清理的结果：分两类，便于分别写诊断与展示文案 */
data class PendingBillExpiry(
    val expiredIds: List<Long>,
    val overflowIds: List<Long>
) {
    val isEmpty: Boolean get() = expiredIds.isEmpty() && overflowIds.isEmpty()

    val totalCount: Int get() = expiredIds.size + overflowIds.size

    /** 给用户看的一句话（null = 没清理任何东西，界面不显示） */
    fun message(): String? = when {
        isEmpty -> null
        expiredIds.isNotEmpty() && overflowIds.isNotEmpty() ->
            "已自动清理 " + totalCount + " 条：超过 " + PendingBillRetention.MAX_AGE_DAYS +
                " 天 " + expiredIds.size + " 条、超过 " + PendingBillRetention.MAX_COUNT +
                " 条上限 " + overflowIds.size + " 条"
        expiredIds.isNotEmpty() ->
            "已自动清理 " + expiredIds.size + " 条超过 " + PendingBillRetention.MAX_AGE_DAYS + " 天的账单"
        else ->
            "已自动清理 " + overflowIds.size + " 条超出上限（最多保留 " +
                PendingBillRetention.MAX_COUNT + " 条）的账单"
    }
}
