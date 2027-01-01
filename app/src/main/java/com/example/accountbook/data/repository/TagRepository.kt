package com.example.accountbook.data.repository

import com.example.accountbook.data.local.TagDao
import com.example.accountbook.data.local.entities.RecordTagEntity
import com.example.accountbook.domain.model.Tag
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 标签仓库（2026-10-17 批次 29 / R2 二期）。
 *
 * 两张表：`tags`（标签本体）+ `record_tags`（账单关联）。这里既暴露标签列表，
 * 也暴露「账单 id → 标签 id」的映射供记账页与统计页共用（**账单模型本身不带 tagIds**，
 * 避免为它改遍所有账单查询的签名）。
 */
class TagRepository(private val tagDao: TagDao) : com.example.accountbook.domain.repository.TagRepository {

    fun observeAll(): Flow<List<Tag>> = tagDao.observeAll().map { list -> list.map { it.toDomain() } }

    /** 账单 id → 标签 id 列表（保序：按标签的 sortOrder） */
    fun observeRecordTags(): Flow<Map<Long, List<Long>>> =
        tagDao.observeAllLinks().map { links -> links.groupBy({ it.recordId }, { it.tagId }) }

    suspend fun getAll(): List<Tag> = tagDao.getAll().map { it.toDomain() }

    /** 一次性读取「账单 id → 标签 id」（导出用；界面侧用 [observeRecordTags] 的 Flow） */
    suspend fun getRecordTags(): Map<Long, List<Long>> =
        tagDao.getAllLinks().groupBy({ it.recordId }, { it.tagId })

    suspend fun countByName(name: String): Int = tagDao.countByName(name)

    suspend fun getRecordTags(recordId: Long): List<Long> = tagDao.getLinksFor(recordId).map { it.tagId }

    suspend fun insert(tag: Tag): Long = tagDao.insert(tag.toEntity())

    suspend fun update(tag: Tag) = tagDao.update(tag.toEntity())

    /** 删除标签（关联行由外键 CASCADE 清理） */
    suspend fun delete(id: Long) = tagDao.deleteById(id)

    /**
     * 覆盖保存某账单的标签（先删后插，避免残留旧关联）。
     *
     * 「先删后插」在 DAO 的 @Transaction 里做（2026-10-17 批次 32）：原先仓库层分两次调用，
     * 插入失败就会只剩「已删除」，账单标签被静默清空。
     */
    override suspend fun replaceRecordTags(recordId: Long, tagIds: List<Long>) {
        tagDao.replaceLinks(recordId, tagIds.distinct().map { RecordTagEntity(recordId = recordId, tagId = it) })
    }

    /** 删除账单时显式清理关联（外键 CASCADE 是兜底，显式调用让删除路径不依赖 schema 细节） */
    suspend fun deleteRecordTags(recordId: Long) = tagDao.deleteLinksFor(recordId)
}
