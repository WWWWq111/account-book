package com.example.accountbook.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.accountbook.data.local.entities.ExclusionRuleEntity
import kotlinx.coroutines.flow.Flow

/**
 * 排除清单 Dao（2026-12-06 重构）：**按行增删**，不再整段 JSON 编解码。
 *
 * 监听服务走 [getEnabledByPackage]：`sourcePackage` 有索引，成本只与本应用的行数有关，
 * 与清单总条数无关——这是「不设上限」成立的前提。
 */
@Dao
interface ExclusionRuleDao {

    @Query("SELECT * FROM exclusion_rules ORDER BY id")
    fun observeAll(): Flow<List<ExclusionRuleEntity>>

    @Query("SELECT * FROM exclusion_rules ORDER BY id")
    suspend fun getAll(): List<ExclusionRuleEntity>

    /** 只取本包名且启用的行（监听服务每条通知一次；走 sourcePackage 索引） */
    @Query("SELECT * FROM exclusion_rules WHERE sourcePackage = :sourcePackage AND enabled = 1 ORDER BY id")
    suspend fun getEnabledByPackage(sourcePackage: String): List<ExclusionRuleEntity>

    /** 唯一索引 (sourcePackage, template)：重复行按 IGNORE 跳过，返回 -1 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(rows: List<ExclusionRuleEntity>): List<Long>

    @Update
    suspend fun update(row: ExclusionRuleEntity)

    @Query("DELETE FROM exclusion_rules WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("SELECT COUNT(*) FROM exclusion_rules")
    suspend fun count(): Int
}
