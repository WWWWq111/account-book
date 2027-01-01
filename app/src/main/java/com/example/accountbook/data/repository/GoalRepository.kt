package com.example.accountbook.data.repository

import com.example.accountbook.data.local.GoalDao
import com.example.accountbook.data.local.entities.GoalAccountEntity
import com.example.accountbook.data.local.entities.GoalCategoryEntity
import com.example.accountbook.domain.model.Goal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * 目标仓库（2026-09-16 需求 2）。
 *
 * 目标与关联账户分两张表：这里用 flow combine 把「目标 + 关联 id」拼成领域模型，
 * 写入时先改目标再整体替换关联（删除 + 重插），保证不会残留旧关联。
 */
class GoalRepository(private val goalDao: GoalDao) : com.example.accountbook.domain.repository.GoalRepository {

    fun observeAll(): Flow<List<Goal>> =
        combine(
            goalDao.observeAll(),
            goalDao.observeAllLinks(),
            goalDao.observeAllCategoryLinks()
        ) { goals, links, categoryLinks ->
            val byGoal = links.groupBy({ it.goalId }, { it.accountId })
            val categoriesByGoal = categoryLinks.groupBy({ it.goalId }, { it.categoryId })
            goals.map { it.toDomain(byGoal[it.id].orEmpty(), categoriesByGoal[it.id].orEmpty()) }
        }

    override suspend fun getAll(): List<Goal> {
        val byGoal = goalDao.getAllLinks().groupBy({ it.goalId }, { it.accountId })
        val categoriesByGoal = goalDao.getAllCategoryLinks().groupBy({ it.goalId }, { it.categoryId })
        return goalDao.getAll().map { it.toDomain(byGoal[it.id].orEmpty(), categoriesByGoal[it.id].orEmpty()) }
    }

    suspend fun getById(id: Long): Goal? {
        val entity = goalDao.getById(id) ?: return null
        val accountIds = goalDao.getAllLinks().filter { it.goalId == id }.map { it.accountId }
        val categoryIds = goalDao.getAllCategoryLinks().filter { it.goalId == id }.map { it.categoryId }
        return entity.toDomain(accountIds, categoryIds)
    }

    /** 新增目标，返回新 id（关联账户一并写入） */
    suspend fun insert(goal: Goal): Long {
        val id = goalDao.insert(goal.toEntity())
        replaceLinks(id, goal.accountIds)
        replaceCategoryLinks(id, goal.categoryIds)
        return id
    }

    /** 更新目标（关联账户与关联分类都整体替换） */
    override suspend fun update(goal: Goal) {
        goalDao.update(goal.toEntity())
        replaceLinks(goal.id, goal.accountIds)
        replaceCategoryLinks(goal.id, goal.categoryIds)
    }

    suspend fun delete(id: Long) {
        goalDao.deleteLinks(id)
        goalDao.deleteCategoryLinks(id)
        goalDao.deleteById(id)
    }

    suspend fun count(): Long = goalDao.count()

    private suspend fun replaceLinks(goalId: Long, accountIds: List<Long>) {
        goalDao.deleteLinks(goalId)
        val distinct = accountIds.distinct()
        if (distinct.isNotEmpty()) {
            goalDao.insertLinks(distinct.map { GoalAccountEntity(goalId = goalId, accountId = it) })
        }
    }

    private suspend fun replaceCategoryLinks(goalId: Long, categoryIds: List<Long>) {
        goalDao.deleteCategoryLinks(goalId)
        val distinct = categoryIds.distinct()
        if (distinct.isNotEmpty()) {
            goalDao.insertCategoryLinks(distinct.map { GoalCategoryEntity(goalId = goalId, categoryId = it) })
        }
    }
}
