package com.example.accountbook.data.repository

import com.example.accountbook.data.local.CategoryDao
import com.example.accountbook.domain.model.Category
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class CategoryRepository(private val categoryDao: CategoryDao) : com.example.accountbook.domain.repository.CategoryRepository {

    fun observeAll(): Flow<List<Category>> =
        categoryDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeEnabled(): Flow<List<Category>> =
        categoryDao.observeEnabled().map { list -> list.map { it.toDomain() } }

    fun observeEnabledByType(type: String): Flow<List<Category>> =
        categoryDao.observeEnabledByType(type).map { list -> list.map { it.toDomain() } }

    fun observeById(id: Long): Flow<Category?> =
        categoryDao.observeById(id).map { it?.toDomain() }

    suspend fun getById(id: Long): Category? = categoryDao.getById(id)?.toDomain()

    /** 默认分类：同 type 下排序最前的已启用分类（2026-10-06 批次 24 / R4）；取不到时返回空列表 */
    suspend fun getEnabledByType(type: String): List<Category> =
        categoryDao.getEnabledByType(type).map { it.toDomain() }

    override suspend fun getAll(): List<Category> = categoryDao.getAll().map { it.toDomain() }

    override suspend fun insert(category: Category): Long = categoryDao.insert(category.toEntity())

    suspend fun update(category: Category) {
        categoryDao.update(category.toEntity())
    }

    /** 批量更新（单事务）：拖动排序等场景一次落库 */
    suspend fun updateAll(categories: List<Category>) {
        if (categories.isEmpty()) return
        categoryDao.updateAll(categories.map { it.toEntity() })
    }

    override suspend fun delete(category: Category) {
        categoryDao.delete(category.toEntity())
    }

    suspend fun count(): Long = categoryDao.count()

    suspend fun countByType(type: String): Long = categoryDao.countByType(type)

    /** 同 type 下同名分类计数（口径与唯一索引 `index_categories_type_name` 一致，`excludeId` 排除自身） */
    suspend fun countByName(type: String, name: String, excludeId: Long = 0L): Long =
        categoryDao.countByName(type, name, excludeId)
}