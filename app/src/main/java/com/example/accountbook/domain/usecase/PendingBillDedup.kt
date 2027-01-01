package com.example.accountbook.domain.usecase

import com.example.accountbook.domain.model.BillNotificationSources
import com.example.accountbook.domain.model.SourceKind
import com.example.accountbook.domain.model.PendingBill
import kotlin.math.abs

/**
 * 跨来源「同一笔付款」判定（2026-10-10 批次 28 / R1）：**纯函数**，规则集中在本文件。
 *
 * 为什么需要：一次付款常同时产生两条通知——支付 App（微信 / 支付宝 / 云闪付）一条、发卡行一条。
 * 它们的包名 / 通知 key / 原文都不同，旧 dedupKey（来源 + 通知 + 文本）**天然判不出同一笔**，
 * 于是同一笔钱进两条待确认。
 *
 * 判定口径（必须同时成立）：
 * 1. **金额相同、性质相同**（一条收入一条支出不并：那更可能是两件事）；
 * 2. **来源不同**，且**不允许双方都是「支付类」来源**——微信与支付宝可能各自并发同额付款，
 *    并把它们并成一笔会丢账；「支付 App ↔ 银行」才是要合并的典型形态；
 * 3. 通知时间差 ≤ [MERGE_WINDOW_SECONDS]。
 *
 * 命中后由调用方把后到的一条写成**子行**（`mergedIntoId`）：原文保留、诊断留痕，列表与确认只处理主行。
 * 误判的代价是「两笔真实同额付款被并成一条」，因此窗口取小、类别受限，并在弹窗里显式标出「已合并来源」。
 */
object PendingBillDedup {

    /** 合并窗口（秒）：覆盖银行动账延迟，又不至于把两笔真实同额付款并在一起 */
    const val MERGE_WINDOW_SECONDS = 120L

    /** 两条草稿是否属于同一笔付款 */
    fun isSamePayment(primary: PendingBill, incoming: PendingBill): Boolean {
        if (primary.mergedIntoId != null) return false
        if (primary.sourcePackage == incoming.sourcePackage) return false
        if (primary.amountFen != incoming.amountFen) return false
        if (primary.type != incoming.type) return false
        val bothPayment = BillNotificationSources.kindOf(primary.sourcePackage) == SourceKind.PAYMENT &&
            BillNotificationSources.kindOf(incoming.sourcePackage) == SourceKind.PAYMENT
        if (bothPayment) return false
        return abs(primary.recordTime.toEpochMilli() - incoming.recordTime.toEpochMilli()) <= MERGE_WINDOW_SECONDS * 1000L
    }

    /** 在既有主行里挑合并目标：窗口内时间最近的那条 */
    fun findMergeTarget(incoming: PendingBill, candidates: List<PendingBill>): PendingBill? =
        candidates
            .filter { isSamePayment(it, incoming) }
            .minByOrNull { abs(it.recordTime.toEpochMilli() - incoming.recordTime.toEpochMilli()) }
}
