package com.example.accountbook.domain.repository

import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.Goal
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.Tag

/**
 * domain 层仓库端口（2026-11-27 P2-1）。
 *
 * 这些接口只声明 **domain/usecase 实际需要的契约**，实现留在 data 层；
 * 界面侧仍可直接使用 data 实现类上的完整查询方法（如分页、Flow 观察、统计 SQL）。
 *
 * 目标：消除 domain → data 的反向依赖。新增用例时若需要新方法，先在这里补端口，
 * 再由 data 实现类 override，禁止让 domain 重新 import `data.repository.*`。
 */
interface AccountRepository {
    suspend fun getById(id: Long): Account?
    suspend fun update(account: Account)
    suspend fun delete(account: Account)
}

interface RecordRepository {
    suspend fun insert(record: Record): Long
    suspend fun update(record: Record)
    suspend fun delete(record: Record)
    suspend fun migrateCategory(oldCategoryId: Long, newCategoryId: Long)
    suspend fun detachAccount(id: Long)
}

interface CategoryRepository {
    suspend fun getAll(): List<Category>
    suspend fun insert(category: Category): Long
    suspend fun delete(category: Category)
}

interface GoalRepository {
    suspend fun getAll(): List<Goal>
    suspend fun update(goal: Goal)
}

interface TagRepository {
    suspend fun replaceRecordTags(recordId: Long, tagIds: List<Long>)
}
