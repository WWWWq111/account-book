package com.example.accountbook.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.accountbook.data.local.entities.RecordEntity
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/**
 * 2026-09-11 排查修复：SQL LIKE 通配符转义（纯函数，便于单测）。
 *
 * 账单页关键词原先直接拼进 `'%' || :keyword || '%'`，用户输入 `%` 会命中全部账单、
 * 输入 `_` 会命中任意单字符——搜索框里输入这两个字符就等于「没有筛选」，与页面显示的关键词不符。
 * 这里把 `\` `%` `_` 三个字符各自前置反斜杠（先转义 `\` 再转义通配符，顺序不能颠倒），
 * 配合查询里的 `ESCAPE '\'` 即可把关键词当**字面量**匹配。
 *
 * 统一由 [com.example.accountbook.ui.bills.BillsViewModel] 调用一次（不做两遍转义）。
 */
fun escapeLikeKeyword(keyword: String): String =
    keyword
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_")

/**
 * SQL LIKE 模式串：`%转义后的关键词%`（空关键词返回空串，查询侧据此走「无筛选」分支）。
 */
fun likeContainsPattern(keyword: String): String =
    if (keyword.isEmpty()) "" else "%${escapeLikeKeyword(keyword)}%"

@Dao
interface RecordDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: RecordEntity): Long

    @Update
    suspend fun update(record: RecordEntity)

    @Delete
    suspend fun delete(record: RecordEntity)

    @Query("DELETE FROM records WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM records ORDER BY recordTime DESC, id DESC")
    fun observeAll(): Flow<List<RecordEntity>>

    @Query("SELECT * FROM records WHERE id = :id")
    fun observeById(id: Long): Flow<RecordEntity?>

    @Query("SELECT * FROM records WHERE id = :id")
    suspend fun getById(id: Long): RecordEntity?

    /** 最近 N 条（时间降序），首页最近账单用，避免全量订阅 */
    @Query("SELECT * FROM records ORDER BY recordTime DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<RecordEntity>>

    /** 有账单记录的分类 id 集合（账单页筛选行精简：只显示已使用的分类） */
    @Query("SELECT DISTINCT categoryId FROM records")
    fun observeUsedCategoryIds(): Flow<List<Long>>

    /** 左闭右开窗口查询 [start, endExclusive)，避免闭区间把边界时刻的下一窗口记录误包含 */
    @Query(
        "SELECT * FROM records WHERE recordTime >= :start AND recordTime < :endExclusive " +
            "ORDER BY recordTime DESC, id DESC"
    )
    fun observeInRange(start: Instant, endExclusive: Instant): Flow<List<RecordEntity>>

    /**
     * 账单页分页查询：窗口 + 分类筛选 + 关键词匹配全部下沉 SQL，LIMIT 控制单批条数。
     * 关键词与 [com.example.accountbook.domain.model.matchesKeyword] 同义：备注或分类名包含（不区分大小写）。
     * 调用方按 limit = 已加载条数 + 1 查询，多出的一条用于判断是否还有下一页。
     *
     * [pattern] 是**已转义**的 LIKE 模式串（由 [likeContainsPattern] 生成，如 `%50\%%`），
     * 查询用 `ESCAPE '\'` 把 `%` `_` 当字面量，空串即「不带关键词筛选」。
     */
    @Query(
        """
        SELECT * FROM records
        WHERE recordTime >= :start AND recordTime < :endExclusive
          AND (:categoryId IS NULL OR categoryId = :categoryId)
          AND (
                :pattern = ''
                OR remark LIKE :pattern ESCAPE '\'
                OR categoryId IN (SELECT id FROM categories WHERE name LIKE :pattern ESCAPE '\')
              )
        ORDER BY recordTime DESC, id DESC
        LIMIT :limit
        """
    )
    fun observePage(
        start: Instant,
        endExclusive: Instant,
        categoryId: Long?,
        pattern: String,
        limit: Int
    ): Flow<List<RecordEntity>>

    /**
     * 账单页按类型合计（SQL 聚合，与分页解耦）：`type` 传 EXPENSE / INCOME。
     * 若沿用「已加载列表求和」，合计会随滑动加载条数增长而失真。
     * [pattern] 口径同 [observePage]。
     */
    @Query(
        """
        SELECT COALESCE(SUM(amount), 0) FROM records
        WHERE type = :type
          AND recordTime >= :start AND recordTime < :endExclusive
          AND (:categoryId IS NULL OR categoryId = :categoryId)
          AND (
                :pattern = ''
                OR remark LIKE :pattern ESCAPE '\'
                OR categoryId IN (SELECT id FROM categories WHERE name LIKE :pattern ESCAPE '\')
              )
        """
    )
    fun observeSumInRange(
        start: Instant,
        endExclusive: Instant,
        categoryId: Long?,
        pattern: String,
        type: String
    ): Flow<Long>

    /** 窗口内出现过的分类 id（账单页筛选行：只显示当前周期用过的分类，不随分页缩减） */
    @Query(
        "SELECT DISTINCT categoryId FROM records " +
            "WHERE recordTime >= :start AND recordTime < :endExclusive"
    )
    fun observeUsedCategoryIdsInRange(start: Instant, endExclusive: Instant): Flow<List<Long>>

    /**
     * 当前筛选条件下的总条数（页尾「已显示 X / Y 条」用）。
     * WHERE 与 [observePage] 完全一致，保证分母与列表口径相同。[pattern] 口径同 [observePage]。
     */
    @Query(
        """
        SELECT COUNT(*) FROM records
        WHERE recordTime >= :start AND recordTime < :endExclusive
          AND (:categoryId IS NULL OR categoryId = :categoryId)
          AND (
                :pattern = ''
                OR remark LIKE :pattern ESCAPE '\'
                OR categoryId IN (SELECT id FROM categories WHERE name LIKE :pattern ESCAPE '\')
              )
        """
    )
    fun observeCountInRange(
        start: Instant,
        endExclusive: Instant,
        categoryId: Long?,
        pattern: String
    ): Flow<Long>

    /**
     * 按备注包含搜索。注意 SQL 侧已经自己拼了通配符（`'%' || :keyword || '%'`），
     * 因此 [keyword] 必须是**字面量**关键词、且其中不能再出现 `\` 转义（当前仅备份/设置页少量调用，
     * 用 `ESCAPE` 保持与账单页同一语义即可）。
     */
    @Query("SELECT * FROM records WHERE remark LIKE '%' || :keyword || '%' ESCAPE '\' ORDER BY recordTime DESC, id DESC")
    fun search(keyword: String): Flow<List<RecordEntity>>

    @Query("SELECT * FROM records WHERE type = :type ORDER BY recordTime DESC, id DESC")
    fun observeByType(type: String): Flow<List<RecordEntity>>

    @Query("SELECT * FROM records")
    suspend fun getAll(): List<RecordEntity>

    /** 一次性窗口查询（按范围导出用）：左闭右开 [start, endExclusive)，时间倒序 */
    @Query(
        "SELECT * FROM records WHERE recordTime >= :start AND recordTime < :endExclusive " +
            "ORDER BY recordTime DESC, id DESC"
    )
    suspend fun getInRange(start: Instant, endExclusive: Instant): List<RecordEntity>

    /**
     * 备份流式导出（2026-12-06）：按 (recordTime, id) 键集分页，从新到旧逐页取，
     * 不把整表读进内存。范围参数 null = 不限。
     */
    @Query(
        """
        SELECT * FROM records
        WHERE (:start IS NULL OR recordTime >= :start)
          AND (:endExclusive IS NULL OR recordTime < :endExclusive)
          AND (:beforeTime IS NULL
               OR recordTime < :beforeTime
               OR (recordTime = :beforeTime AND id < :beforeId))
        ORDER BY recordTime DESC, id DESC
        LIMIT :limit
        """
    )
    suspend fun getPageBefore(
        start: Instant?,
        endExclusive: Instant?,
        beforeTime: Instant?,
        beforeId: Long,
        limit: Int
    ): List<RecordEntity>

    @Query("SELECT COUNT(*) FROM records")
    suspend fun count(): Long

    @Query("SELECT COUNT(*) FROM records")
    fun observeCount(): Flow<Long>

    @Query("SELECT COUNT(*) FROM records WHERE categoryId = :categoryId")
    suspend fun countByCategory(categoryId: Long): Long

    /** 分类删除时将其下账单迁移到目标分类（单条 SQL 避免逐条更新） */
    @Query("UPDATE records SET categoryId = :newCategoryId WHERE categoryId = :oldCategoryId")
    suspend fun migrateCategory(oldCategoryId: Long, newCategoryId: Long)

    /** 账户删除时将其账单账户置空（accountId 可空，账单仍成立） */
    @Query("UPDATE records SET accountId = NULL WHERE accountId = :id")
    suspend fun detachAccount(id: Long)

    @Query("DELETE FROM records")
    suspend fun deleteAll()
}