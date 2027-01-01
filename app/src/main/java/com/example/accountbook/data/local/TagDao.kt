package com.example.accountbook.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.accountbook.data.local.entities.RecordTagEntity
import com.example.accountbook.data.local.entities.TagEntity
import kotlinx.coroutines.flow.Flow

/**
 * 标签 Dao（2026-10-17 批次 29 / R2 二期，DB v24→v25）。
 *
 * 标签本体与「账单 ↔ 标签」关联分两张表：账单侧只存关联，标签改名/改色不影响已打的标。
 */
@Dao
interface TagDao {

    @Query("SELECT * FROM tags ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags ORDER BY sortOrder ASC, id ASC")
    suspend fun getAll(): List<TagEntity>

    @Query("SELECT * FROM tags WHERE id = :id")
    suspend fun getById(id: Long): TagEntity?

    /** 同名查重（UX 前置检查；唯一索引才是硬保证） */
    @Query("SELECT COUNT(*) FROM tags WHERE name = :name")
    suspend fun countByName(name: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(tag: TagEntity): Long

    @Update
    suspend fun update(tag: TagEntity)

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM record_tags")
    fun observeAllLinks(): Flow<List<RecordTagEntity>>

    @Query("SELECT * FROM record_tags")
    suspend fun getAllLinks(): List<RecordTagEntity>

    @Query("SELECT * FROM record_tags WHERE recordId = :recordId")
    suspend fun getLinksFor(recordId: Long): List<RecordTagEntity>

    @Query("DELETE FROM record_tags WHERE recordId = :recordId")
    suspend fun deleteLinksFor(recordId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLinks(links: List<RecordTagEntity>)

    /**
     * 「先删后插」覆盖某账单的全部标签关联（2026-10-17 批次 32）。
     *
     * **必须在同一事务里**：原先是仓库层分两次调用，插入失败（外键 / 唯一索引冲突）就会只剩
     * 「已删除」——账单的标签被静默清空。导入路径没有外层事务，正好会踩到。
     */
    @Transaction
    suspend fun replaceLinks(recordId: Long, links: List<RecordTagEntity>) {
        deleteLinksFor(recordId)
        if (links.isNotEmpty()) insertLinks(links)
    }
}
