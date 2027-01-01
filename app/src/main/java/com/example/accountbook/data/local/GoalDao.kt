package com.example.accountbook.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.accountbook.data.local.entities.GoalAccountEntity
import com.example.accountbook.data.local.entities.GoalCategoryEntity
import com.example.accountbook.data.local.entities.GoalEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface GoalDao {

    @Query("SELECT * FROM goals ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<GoalEntity>>

    @Query("SELECT * FROM goal_accounts")
    fun observeAllLinks(): Flow<List<GoalAccountEntity>>

    /** 目标 ↔ 分类关联（2026-10-17 批次 29 / R2 二期，DB v24） */
    @Query("SELECT * FROM goal_categories")
    fun observeAllCategoryLinks(): Flow<List<GoalCategoryEntity>>

    @Query("SELECT * FROM goals ORDER BY sortOrder ASC, id ASC")
    suspend fun getAll(): List<GoalEntity>

    @Query("SELECT * FROM goal_accounts")
    suspend fun getAllLinks(): List<GoalAccountEntity>

    @Query("SELECT * FROM goal_categories")
    suspend fun getAllCategoryLinks(): List<GoalCategoryEntity>

    @Query("SELECT * FROM goals WHERE id = :id")
    suspend fun getById(id: Long): GoalEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(goal: GoalEntity): Long

    @Update
    suspend fun update(goal: GoalEntity)

    @Query("DELETE FROM goals WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM goal_accounts WHERE goalId = :goalId")
    suspend fun deleteLinks(goalId: Long)

    @Query("DELETE FROM goal_categories WHERE goalId = :goalId")
    suspend fun deleteCategoryLinks(goalId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLinks(links: List<GoalAccountEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategoryLinks(links: List<GoalCategoryEntity>)

    @Query("SELECT COUNT(*) FROM goals")
    suspend fun count(): Long
}
