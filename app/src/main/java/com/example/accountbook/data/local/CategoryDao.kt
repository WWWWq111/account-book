package com.example.accountbook.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.accountbook.data.local.entities.CategoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDao {

    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE enabled = 1 ORDER BY sortOrder ASC, id ASC")
    fun observeEnabled(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE type = :type AND enabled = 1 ORDER BY sortOrder ASC, id ASC")
    fun observeEnabledByType(type: String): Flow<List<CategoryEntity>>

    /** 一次性取「同 type 下已启用分类（sortOrder 升序）」——待确认账单默认分类用（2026-10-06 批次 24） */
    @Query("SELECT * FROM categories WHERE type = :type AND enabled = 1 ORDER BY sortOrder ASC, id ASC")
    suspend fun getEnabledByType(type: String): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE id = :id")
    fun observeById(id: Long): Flow<CategoryEntity?>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun getById(id: Long): CategoryEntity?

    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, id ASC")
    suspend fun getAll(): List<CategoryEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(category: CategoryEntity): Long

    @Update
    suspend fun update(category: CategoryEntity)

    /** 批量更新（单事务）：拖动排序等一次性改多行，避免 N 次写入触发 N 次表失效 */
    @Update
    suspend fun updateAll(categories: List<CategoryEntity>)

    @Delete
    suspend fun delete(category: CategoryEntity)

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Long

    @Query("SELECT COUNT(*) FROM categories WHERE type = :type")
    suspend fun countByType(type: String): Long

    /**
     * 同一 type 下同名分类的数量（`excludeId` 用于编辑时排除自身）。
     * 比较口径必须与唯一索引 `index_categories_type_name` 一致：同 `type` + 同 `name`（调用方传入 trim 后的名称）。
     */
    @Query("SELECT COUNT(*) FROM categories WHERE type = :type AND name = :name AND id <> :excludeId")
    suspend fun countByName(type: String, name: String, excludeId: Long): Long
}