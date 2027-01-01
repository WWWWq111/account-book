package com.example.accountbook.data.repository

import com.example.accountbook.data.local.PendingBillDao
import com.example.accountbook.domain.model.PendingBill
import com.example.accountbook.domain.usecase.PendingBillDedup
import com.example.accountbook.domain.usecase.PendingBillExpiry
import com.example.accountbook.domain.usecase.PendingBillRetention
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant

/**
 * 待确认账单仓库（2026-10-06 批次 24）：只读写 pending_bills，**绝不碰 records / accounts.balance**。
 */
class PendingBillRepository(private val dao: PendingBillDao) {

    fun observeAll(): Flow<List<PendingBill>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun getAll(): List<PendingBill> = dao.getAll().map { it.toDomain() }

    suspend fun getById(id: Long): PendingBill? = dao.getById(id)?.toDomain()

    /**
     * 去重写入（2026-10-10 批次 28 / R1）：
     * 1. 先按 [PendingBillDedup] 判「是否与既有主行是同一笔付款」（金额 / 性质 / 时间窗 / 来源类别）；
     * 2. 命中 ⇒ 本条写成**子行**（`mergedIntoId`），原文保留、不产生第二条待确认；
     * 3. 未命中 ⇒ 正常新增；唯一索引仍兜底「同通知重投递」（重投递会走 [PendingInsertOutcome.ALREADY_SEEN]，
     *    因此不会被重复合并）。
     */
    suspend fun insertIfAbsent(bill: PendingBill): PendingInsertOutcome {
        val target = PendingBillDedup.findMergeTarget(bill, mergeCandidates(bill))
        val row = if (target != null) bill.copy(mergedIntoId = target.id) else bill
        if (dao.insert(row.toEntity()) == -1L) return PendingInsertOutcome.ALREADY_SEEN
        return if (target != null) PendingInsertOutcome.MERGED_DUPLICATE else PendingInsertOutcome.INSERTED
    }

    private suspend fun mergeCandidates(bill: PendingBill): List<PendingBill> {
        val windowMillis = PendingBillDedup.MERGE_WINDOW_SECONDS * 1000L
        val at = bill.recordTime.toEpochMilli()
        return dao.findMergeCandidates(bill.amountFen, bill.type.name, at - windowMillis, at + windowMillis)
            .map { it.toDomain() }
    }

    /** 主行 id → 已合并的来源包名（去重后），供弹窗展示 */
    fun observeMergedSources(): Flow<Map<Long, List<String>>> =
        dao.observeMergedSources().map { rows ->
            rows.groupBy({ it.parentId }, { it.sourcePackage }).mapValues { entry -> entry.value.distinct() }
        }

    /** 批量删除（保留期 / 条数上限清理用）；空列表直接返回，不发起无意义写库。**连带删子行** */
    suspend fun deleteByIds(ids: List<Long>) {
        if (ids.isEmpty()) return
        dao.deleteByIdsWithMerged(ids)
    }

    /**
     * 按保留期与条数上限清理草稿（2026-10-06 批次 25）。
     * 返回**清理结果**（含条数与分类），调用方必须据此写诊断并在弹窗里告知用户——不许静默丢弃。
     */
    suspend fun expireByPolicy(now: Instant = Instant.now()): PendingBillExpiry {
        val expiry = PendingBillRetention.expire(getAll(), now)
        deleteByIds(expiry.expiredIds + expiry.overflowIds)
        return expiry
    }

    suspend fun update(bill: PendingBill) {
        dao.update(bill.toEntity())
    }

    /** 删主行（滑删 / 确认入账后）：**连带删子行**，不留孤儿 */
    suspend fun deleteById(id: Long) = dao.deleteWithMerged(id)

    suspend fun deleteAll() = dao.deleteAll()

    suspend fun count(): Long = dao.count()
}

/** 写入草稿的结果（R1）：调用方据此写诊断——**三种结果都要留痕，不许静默** */
enum class PendingInsertOutcome {
    /** 真的新增了一条主行 */
    INSERTED,

    /** 与既有主行是同一笔付款（跨来源），已写成子行合并 */
    MERGED_DUPLICATE,

    /** 同一条通知重复投递（唯一索引兜底），已忽略 */
    ALREADY_SEEN
}
