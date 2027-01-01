package com.example.accountbook.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.accountbook.data.local.entities.NotificationDiagnosticEntity
import com.example.accountbook.data.local.entities.NotificationUnknownSourceEntity
import kotlinx.coroutines.flow.Flow

/**
 * 通知诊断 Dao（2026-10-09 批次 27，DB v21）：**按行增删**，不再整段 JSON 编解码。
 *
 * 上限语义与批次 25 一致（最近 [LIMIT_RECENT] 条 / 未知来源 [LIMIT_UNKNOWN] 个），
 * 但由 SQL 的 LIMIT 与裁剪语句承担：插入后调用 [trimRecent] / [trimUnknownSources] 即可，
 * 不再需要「读全量 → 截断 → 写全量」。
 */
@Dao
interface NotificationDiagnosticDao {

    companion object {
        /** 最近记录上限（与旧 DataStore 版一致：20 条） */
        const val LIMIT_RECENT = 20

        /** 未在白名单的来源上限（30 个） */
        const val LIMIT_UNKNOWN = 30
    }

    @Insert
    suspend fun insert(entry: NotificationDiagnosticEntity): Long

    /** 只保留最近 [limit] 条（新的在前）：删掉不在最近 N 条里的行 */
    @Query(
        "DELETE FROM notification_diagnostics WHERE id NOT IN (" +
            "SELECT id FROM notification_diagnostics ORDER BY occurredAt DESC, id DESC LIMIT :limit)"
    )
    suspend fun trimRecent(limit: Int)

    /** 新 → 旧；**自检记录（packageName 为空）必须保留**，由读取端一起映射 */
    @Query("SELECT * FROM notification_diagnostics ORDER BY occurredAt DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<NotificationDiagnosticEntity>>

    @Query("SELECT * FROM notification_diagnostics ORDER BY occurredAt DESC, id DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<NotificationDiagnosticEntity>

    @Query("DELETE FROM notification_diagnostics")
    suspend fun clearRecent()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUnknownSource(source: NotificationUnknownSourceEntity)

    /**
     * 累加一个来源包的观察数据（2026-10-10 发布前 sweep / W2 + 批次 28 / R3）：在**单条 SQL**里完成
     * 「读当前值 + 写回」，因此不存在「读-改-写」中间的竞态（通知密集时同一包名的两次并发不会丢计数）。
     *
     * 用 `INSERT OR REPLACE` + 子查询而**不用** `ON CONFLICT … DO UPDATE`：后者要求 SQLite ≥ 3.24
     * （Android API 30），本应用 minSdk 26 的机器上会直接抛错。
     */
    @Query(
        "INSERT OR REPLACE INTO notification_unknown_sources (packageName, count, lastSeen, parsedCount, strongSignal) " +
            "VALUES (:packageName, COALESCE((SELECT count FROM notification_unknown_sources " +
            "WHERE packageName = :packageName), 0) + 1, :lastSeen, " +
            "COALESCE((SELECT parsedCount FROM notification_unknown_sources WHERE packageName = :packageName), 0) + :parsedInc, " +
            "MAX(COALESCE((SELECT strongSignal FROM notification_unknown_sources WHERE packageName = :packageName), 0), :signal))"
    )
    suspend fun recordUnknownSource(packageName: String, lastSeen: Long, parsedInc: Int, signal: Int)

    @Query("SELECT * FROM notification_unknown_sources WHERE packageName = :packageName")
    suspend fun getUnknownSource(packageName: String): NotificationUnknownSourceEntity?

    @Query("SELECT * FROM notification_unknown_sources ORDER BY lastSeen DESC LIMIT :limit")
    fun observeUnknownSources(limit: Int): Flow<List<NotificationUnknownSourceEntity>>

    @Query("SELECT * FROM notification_unknown_sources ORDER BY lastSeen DESC LIMIT :limit")
    suspend fun getUnknownSources(limit: Int): List<NotificationUnknownSourceEntity>

    /** 只保留最近见到的 [limit] 个来源 */
    @Query(
        "DELETE FROM notification_unknown_sources WHERE packageName NOT IN (" +
            "SELECT packageName FROM notification_unknown_sources ORDER BY lastSeen DESC LIMIT :limit)"
    )
    suspend fun trimUnknownSources(limit: Int)

    @Query("DELETE FROM notification_unknown_sources")
    suspend fun clearUnknownSources()
}
