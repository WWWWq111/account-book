package com.example.accountbook.data.repository

import com.example.accountbook.data.local.RecordDao
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant

class RecordRepository(private val recordDao: RecordDao) : com.example.accountbook.domain.repository.RecordRepository {

    fun observeAll(): Flow<List<Record>> =
        recordDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeById(id: Long): Flow<Record?> =
        recordDao.observeById(id).map { it?.toDomain() }

    /** 左闭右开窗口查询 [start, endExclusive) */
    fun observeInRange(start: Instant, endExclusive: Instant): Flow<List<Record>> =
        recordDao.observeInRange(start, endExclusive).map { list -> list.map { it.toDomain() } }

    /** 最近 N 条（时间降序） */
    fun observeRecent(limit: Int): Flow<List<Record>> =
        recordDao.observeRecent(limit).map { list -> list.map { it.toDomain() } }

    /**
     * 账单页分页查询（窗口 + 分类 + 关键词下沉 SQL，limit 为单批条数）。
     * [pattern] 为**已转义**的 LIKE 模式串（见 `RecordDao.likeContainsPattern`），空串 = 不带关键词筛选。
     */
    fun observePage(
        start: Instant,
        endExclusive: Instant,
        categoryId: Long?,
        pattern: String,
        limit: Int
    ): Flow<List<Record>> =
        recordDao.observePage(start, endExclusive, categoryId, pattern, limit)
            .map { list -> list.map { it.toDomain() } }

    /** 账单页按类型合计（SQL 聚合，与分页无关）；type 传 RecordType.name，[pattern] 同 [observePage] */
    fun observeSumInRange(
        start: Instant,
        endExclusive: Instant,
        categoryId: Long?,
        pattern: String,
        type: RecordType
    ): Flow<Long> = recordDao.observeSumInRange(start, endExclusive, categoryId, pattern, type.name)

    /** 窗口内出现过的分类 id（筛选行数据源，不随分页缩减） */
    fun observeUsedCategoryIdsInRange(start: Instant, endExclusive: Instant): Flow<List<Long>> =
        recordDao.observeUsedCategoryIdsInRange(start, endExclusive)

    /** 当前筛选条件下的总条数（页尾「已显示 X / Y 条」用）；[pattern] 同 [observePage] */
    fun observeCountInRange(
        start: Instant,
        endExclusive: Instant,
        categoryId: Long?,
        pattern: String
    ): Flow<Long> = recordDao.observeCountInRange(start, endExclusive, categoryId, pattern)

    /** 有账单记录的分类 id 集合 */
    fun observeUsedCategoryIds(): Flow<List<Long>> = recordDao.observeUsedCategoryIds()

    fun search(keyword: String): Flow<List<Record>> =
        recordDao.search(keyword).map { list -> list.map { it.toDomain() } }

    fun observeByType(type: RecordType): Flow<List<Record>> =
        recordDao.observeByType(type.name).map { list -> list.map { it.toDomain() } }

    suspend fun getAll(): List<Record> = recordDao.getAll().map { it.toDomain() }

    /**
     * 备份流式导出（2026-12-06）：键集分页读取，调用方逐页写盘，内存只保留一页。
     * [beforeTime] / [beforeId] 是上一页最后一行的键（首页传 null / Long.MAX_VALUE）。
     */
    suspend fun getPageBefore(
        start: Instant?,
        endExclusive: Instant?,
        beforeTime: Instant?,
        beforeId: Long,
        limit: Int = 500
    ): List<Record> = recordDao.getPageBefore(start, endExclusive, beforeTime, beforeId, limit)
        .map { it.toDomain() }

    /** 按 id 取单条（编辑保存前的存在性复核用；[observeById] 是 Flow 版，不适合一次性判断） */
    suspend fun getById(id: Long): Record? = recordDao.getById(id)?.toDomain()

    /** 一次性窗口查询（按范围导出用） */
    suspend fun getInRange(start: Instant, endExclusive: Instant): List<Record> =
        recordDao.getInRange(start, endExclusive).map { it.toDomain() }

    override suspend fun insert(record: Record): Long = recordDao.insert(record.toEntity())

    override suspend fun update(record: Record) {
        recordDao.update(record.toEntity())
    }

    override suspend fun delete(record: Record) {
        recordDao.delete(record.toEntity())
    }

    suspend fun deleteById(id: Long) = recordDao.deleteById(id)

    suspend fun count(): Long = recordDao.count()

    /** 记录条数随数据库变化自动发射（设置页展示用） */
    fun observeCount(): Flow<Long> = recordDao.observeCount()

    suspend fun countByCategory(categoryId: Long): Long = recordDao.countByCategory(categoryId)

    override suspend fun migrateCategory(oldCategoryId: Long, newCategoryId: Long) =
        recordDao.migrateCategory(oldCategoryId, newCategoryId)

    suspend fun deleteAll() = recordDao.deleteAll()

    override suspend fun detachAccount(id: Long) = recordDao.detachAccount(id)
}