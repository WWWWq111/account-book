package com.example.accountbook.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.accountbook.data.local.entities.PendingBillEntity
import kotlinx.coroutines.flow.Flow

/**
 * 待确认账单 Dao（2026-10-06 批次 24）。
 *
 * [insert] 用 IGNORE：唯一索引 [PendingBillEntity.dedupKey] 冲突时不报错、返回 -1，
 * 调用方据此判断「这笔通知已经入过草稿」，从而做到重启后不重复入账。
 */
@Dao
interface PendingBillDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(bill: PendingBillEntity): Long

    /**
     * 弹窗按时间正序展示（最早的先处理）。
     *
     * **只返回主行**（`mergedIntoId IS NULL`，2026-10-10 批次 28 / R1）：合并进来的子行只作原文证据，
     * 既不出现在列表里，也不参与确认——否则一次付款会被确认两次。
     */
    @Query("SELECT * FROM pending_bills WHERE mergedIntoId IS NULL ORDER BY recordTime ASC, id ASC")
    fun observeAll(): Flow<List<PendingBillEntity>>

    @Query("SELECT * FROM pending_bills WHERE mergedIntoId IS NULL ORDER BY recordTime ASC, id ASC")
    suspend fun getAll(): List<PendingBillEntity>

    /**
     * 跨来源同笔合并的候选（R1）：只找**主行**，时间窗用毫秒（列存的是 epoch millis）。
     * 判定本身在纯函数 PendingBillDedup 里，这里只负责把候选捞出来。
     */
    @Query(
        "SELECT * FROM pending_bills WHERE mergedIntoId IS NULL AND amountFen = :amountFen " +
            "AND type = :type AND recordTime BETWEEN :fromMillis AND :toMillis"
    )
    suspend fun findMergeCandidates(amountFen: Long, type: String, fromMillis: Long, toMillis: Long): List<PendingBillEntity>

    /** 已合并来源（主行 id + 来源包名）：弹窗用它显示「已合并同笔通知：微信 / 工商银行」 */
    @Query("SELECT mergedIntoId AS parentId, sourcePackage AS sourcePackage FROM pending_bills WHERE mergedIntoId IS NOT NULL")
    fun observeMergedSources(): Flow<List<MergedSourceRef>>

    @Query("SELECT * FROM pending_bills WHERE id = :id")
    suspend fun getById(id: Long): PendingBillEntity?

    @Update
    suspend fun update(bill: PendingBillEntity)

    @Query("DELETE FROM pending_bills WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM pending_bills")
    suspend fun deleteAll()

    /** 批量删除（保留期 / 条数上限清理用）；id 列表为空时 SQL 也是安全的 no-op */
    @Query("DELETE FROM pending_bills WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    /** 条数上限按**主行**计（合并进来的子行不算一次付款） */
    @Query("SELECT COUNT(*) FROM pending_bills WHERE mergedIntoId IS NULL")
    suspend fun count(): Long

    @Query("DELETE FROM pending_bills WHERE mergedIntoId = :parentId")
    suspend fun deleteMergedOf(parentId: Long)

    @Query("DELETE FROM pending_bills WHERE mergedIntoId IN (:ids)")
    suspend fun deleteMergedOfIds(ids: List<Long>)

    /** 删主行时**连带删子行**：否则子行既不显示、也永远清不掉（R1 的孤儿风险） */
    @Transaction
    suspend fun deleteWithMerged(id: Long) {
        deleteMergedOf(id)
        deleteById(id)
    }

    @Transaction
    suspend fun deleteByIdsWithMerged(ids: List<Long>) {
        deleteMergedOfIds(ids)
        deleteByIds(ids)
    }
}

/** 已合并子行的来源引用（R1）：只服务于「这条草稿合并了哪些来源」的展示 */
data class MergedSourceRef(
    val parentId: Long,
    val sourcePackage: String
)
