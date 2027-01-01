package com.example.accountbook.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.accountbook.data.local.entities.SuspendedBillEntity
import kotlinx.coroutines.flow.Flow

/**
 * 暂存账单 Dao（2026-12-03 批次 39 / R5）。
 *
 * [insert] 用 IGNORE：唯一索引 [SuspendedBillEntity.dedupKey] 冲突时返回 -1，
 * 调用方据此判断「同一条待确认账单已经暂存过」，避免重复写入。
 */
@Dao
interface SuspendedBillDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(bill: SuspendedBillEntity): Long

    @Update
    suspend fun update(bill: SuspendedBillEntity)

    @Query("UPDATE suspended_bills SET reason = :reason, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateReason(id: Long, reason: String, updatedAt: java.time.Instant)

    @Query("SELECT * FROM suspended_bills ORDER BY recordTime DESC, id DESC")
    fun observeAll(): Flow<List<SuspendedBillEntity>>

    @Query("SELECT * FROM suspended_bills ORDER BY recordTime DESC, id DESC")
    suspend fun getAll(): List<SuspendedBillEntity>

    @Query("SELECT * FROM suspended_bills WHERE id = :id")
    suspend fun getById(id: Long): SuspendedBillEntity?

    @Query("DELETE FROM suspended_bills WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM suspended_bills")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM suspended_bills")
    suspend fun count(): Long

    @Query("SELECT COUNT(*) FROM suspended_bills WHERE recordTime BETWEEN :fromMillis AND :toMillis")
    suspend fun countInRange(fromMillis: Long, toMillis: Long): Long
}
