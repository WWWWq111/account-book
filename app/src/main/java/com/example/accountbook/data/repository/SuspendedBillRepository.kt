package com.example.accountbook.data.repository

import com.example.accountbook.data.local.SuspendedBillDao
import com.example.accountbook.domain.model.SuspendedBill
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant

/**
 * 暂存账单仓库（2026-12-03 批次 39 / R5）：只读写 suspended_bills，**绝不碰 records / accounts.balance**。
 *
 * 转正（暂存 → 正式账单）不在这里做：必须走 RecordWriter 的事务（写记录 + 联动余额 + 删暂存行同一事务），
 * 否则会留下「余额扣了、暂存行还在」的不自洽状态。
 */
class SuspendedBillRepository(private val dao: SuspendedBillDao) {

    /** 暂存清单上限：超过即拒绝新增并提示用户先处理（§13.10） */
    companion object {
        const val MAX_SUSPENDED = 200
    }

    fun observeAll(): Flow<List<SuspendedBill>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun getAll(): List<SuspendedBill> = dao.getAll().map { it.toDomain() }

    suspend fun getById(id: Long): SuspendedBill? = dao.getById(id)?.toDomain()

    suspend fun count(): Long = dao.count()

    /**
     * 区间内暂存账单条数（左闭右开，与 [com.example.accountbook.domain.usecase.ReportBuilder.Report] 的窗口一致）。
     *
     * 报表不计入暂存金额，但必须在脚注里说明「另有 N 条暂存未计入」，不许静默省略。
     */
    suspend fun countInRange(from: Instant, toExclusive: Instant): Long =
        if (toExclusive.toEpochMilli() <= from.toEpochMilli()) 0L
        else dao.countInRange(from.toEpochMilli(), toExclusive.toEpochMilli() - 1)

    /** 写入结果（2026-12-03 审查 W4）：四种情况语义不同，不能都并成 false —— 否则「上限」会冒充「库异常」 */
    sealed interface InsertResult {
        data object Inserted : InsertResult

        /** 去重键已存在：这条已经暂存过（同一份备份 / 同一条待确认账单重复提交） */
        data object Duplicate : InsertResult

        /** 已达 [MAX_SUSPENDED] 上限，本次没有写入 */
        data object LimitReached : InsertResult

        /** 写库异常（磁盘 / 约束 / 迁移），附原始信息供调用方就地提示 */
        data class Failed(val message: String) : InsertResult
    }

    /** 写入一条暂存账单；调用方按 [InsertResult] 区分「已存在 / 到上限 / 写库失败」 */
    suspend fun insert(bill: SuspendedBill): InsertResult {
        if (dao.count() >= MAX_SUSPENDED) return InsertResult.LimitReached
        return try {
            if (dao.insert(bill.toEntity()) != -1L) InsertResult.Inserted else InsertResult.Duplicate
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            InsertResult.Failed(e.message ?: e::class.java.simpleName)
        }
    }

    /** 上限提示文案（UI 与备份导入共用，避免两处各写一遍） */
    fun limitMessage(): String =
        "暂存账单已达 " + MAX_SUSPENDED + " 条上限，请先在账单页处理暂存账单"

    suspend fun update(bill: SuspendedBill) = dao.update(bill.toEntity())

    /** 只更新失败原因（编辑保存再次失败时用），不动用户备注 */
    suspend fun updateReason(id: Long, reason: String, at: Instant = Instant.now()) =
        dao.updateReason(id, reason, at)

    suspend fun deleteById(id: Long) = dao.deleteById(id)

    suspend fun deleteAll() = dao.deleteAll()
}
