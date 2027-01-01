package com.example.accountbook.data.backup

import android.content.Context
import android.net.Uri
import com.example.accountbook.data.repository.AccountRepository
import com.example.accountbook.data.repository.CategoryRepository
import com.example.accountbook.data.repository.GoalRepository
import com.example.accountbook.data.repository.RecordRepository
import com.example.accountbook.data.repository.SuspendedBillRepository
import com.example.accountbook.data.repository.TagRepository
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.Goal
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.SuspendedBill
import com.example.accountbook.domain.model.Tag
import com.example.accountbook.domain.usecase.DirectTransactionRunner
import com.example.accountbook.domain.usecase.TransactionRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * 备份 / 恢复结果。
 *
 * @param skipped 不适用数据（旧备份中的收入记录等）
 * @param duplicates 与本地数据重复而忽略的记录数（保留本地）：按业务字段组合「计数占用」判定，
 *   库内同字段有几条就最多跳过文件里的前几条，超出部分视为真实账单照常导入
 * @param failures 失败原因明细：原因 -> 条数
 * @param unrecognized 文件不是本应用导出的 JSON 备份（或结构损坏）导致一条数据都未导入时为 true
 */
data class ImportResult(
    val categories: Int,
    val records: Int,
    val accounts: Int = 0,
    /** 导入的目标条数（2026-09-16 需求 2；旧备份没有该数组时为 0） */
    val goals: Int = 0,
    /** 导入的标签条数（2026-10-17 批次 29 / R2 二期，v11；旧备份没有该数组时为 0） */
    val tags: Int = 0,
    /** 导入的暂存账单条数（2026-12-03 批次 39 / R5，备份 v12；旧备份没有该数组时为 0） */
    val suspendedBills: Int = 0,
    /** 因「标题 + 类型」与本地重复而跳过的目标数（2026-09-18 F3；保留本地） */
    val duplicateGoals: Int = 0,
    val repayments: Int = 0,
    /**
     * 备份里存在、但本版本已不再支持而被忽略的条目数（2026-09-24 批次 17，路线①）。
     *
     * v8 及更早的 JSON 备份带 `installments` / `statements` 数组；这两类结构已随 DB v17→v18
     * 删除，导入时**按兼容默认值处理（整段忽略）**，并在这里计数——结果弹窗必须显式说明
     * 「已忽略 N 项不再支持的分期 / 出账快照数据」，禁止静默丢弃（硬规则⑤）。
     */
    val legacyIgnored: Int = 0,
    val skipped: Int = 0,
    val duplicates: Int = 0,
    val failures: Map<String, Int> = emptyMap(),
    val unrecognized: Boolean = false
)

/**
 * JSON 导出与导入（v5.9.11 起 CSV 整体退役：备份与恢复只有 JSON 一种格式）。
 * 导出由调用方提供 [OutputStream]（通常来自系统文件选择器），
 * 导入需要仓库用于去重与分类映射。
 */
object BackupManager {

    /** 导入文件大小上限：超过即拒绝（先看大小再 readBytes，避免整份读进内存触发 OOM） */
    const val MAX_IMPORT_BYTES = 20L * 1024 * 1024

    // 失败原因（导入结果弹窗与测试断言使用）
    const val FAIL_REASON_AMOUNT = "金额格式无法解析"
    const val FAIL_REASON_TIME = "时间格式无法解析"
    const val FAIL_REASON_ROW = "行格式错误（字段不足）"
    const val FAIL_REASON_CATEGORY = "关联分类不存在"
    const val FAIL_REASON_ACCOUNT = "关联账户不存在"
    const val FAIL_REASON_TAG = "关联标签不存在"
    const val FAIL_REASON_LIMIT = "暂存账单已达上限，未能导入"

    // ---------- 导出 ----------


    suspend fun export(
        records: RecordStream,
        categories: List<Category>,
        accounts: List<Account>,
        output: OutputStream,
        /** 目标（2026-09-16 需求 2） */
        goals: List<Goal> = emptyList(),
        /** 标签（2026-10-17 批次 29 / R2 二期，v11） */
        tags: List<Tag> = emptyList(),
        /** 账单 id → 标签 id（v11）：写进每条记录的 `tagIds` */
        recordTags: Map<Long, List<Long>> = emptyMap(),
        /** 暂存账单（2026-12-03 批次 39 / R5，备份 v12）：用户数据，必须无损往返 */
        suspendedBills: List<SuspendedBill> = emptyList()
    ) = withContext(Dispatchers.IO) {
        output.bufferedWriter().use { writer ->
            writeJson(writer, records, categories, accounts, goals, tags, recordTags, suspendedBills)
        }
    }


    /**
     * 导入备份文件。分类按「名称 + 类型」去重复用；账单记录使用新的自增 ID 重新写入。
     *
     * 2026-09-18 批次 12（导入原子性）：**写库段整体放进一个事务**（[transactionRunner]），
     * 中途抛异常 / 进程被杀不会再留下「账户进来了、账单没进来」的半份导入。
     */
    suspend fun import(
        context: Context,
        uri: Uri,
        recordRepository: RecordRepository,
        categoryRepository: CategoryRepository,
        accountRepository: AccountRepository,
        /** 目标仓库（2026-09-16 需求 2）：旧调用点不传时目标不参与导入（其余数据照常） */
        goalRepository: GoalRepository? = null,
        /** 标签仓库（2026-10-17 批次 29 / R2 二期，v11）；旧调用点不传时标签不参与导入 */
        tagRepository: TagRepository? = null,
        /**
         * 暂存账单仓库（2026-12-03 批次 39 / R5，备份 v12）：传入才导入 suspendedBills；
         * 旧调用点不传时其余数据照常导入（暂存条数记 0）。
         */
        suspendedBillRepository: SuspendedBillRepository? = null,
        /**
         * 事务执行器（2026-09-18 批次 12）：默认 [DirectTransactionRunner]，保证既有调用点
         * 与单测不改也能编译；生产由 AppContainer 注入 RoomTransactionRunner。
         *
         * 2026-12-06 性能整改：流式导入把记录**按批（500 条）提交**，不再把 10 万条记录压在
         * 一个事务里；分类 / 账户 / 目标 / 标签等小数组仍逐条写入。代价是中途崩溃会留下部分数据
         * （与「逐行失败继续」的既有语义一致，结果弹窗会给出完整计数）。
         */
        transactionRunner: TransactionRunner = DirectTransactionRunner
    ): ImportResult {
        val source = withContext(Dispatchers.IO) {
            // 2026-12-06 审查修：大小探测与解析**各开一次流**。exceedsImportLimit 对非
            // FileInputStream 会一路读到结尾，若复用同一条流，解析端只会看到 EOF（云盘 / 管道式
            // provider 就会踩到）；重新打开一次既保留超大文件拦截，也不依赖流的 mark / reset。
            val probe = context.contentResolver.openInputStream(uri)
                ?: error("无法读取备份文件")
            val tooLarge = probe.use { exceedsImportLimit(it) }
            if (tooLarge) {
                error("备份文件过大（超过 ${MAX_IMPORT_BYTES / 1024 / 1024}MB），请改选范围较小的备份文件")
            }
            val stream = context.contentResolver.openInputStream(uri)
                ?: error("无法读取备份文件")
            val spool = File.createTempFile("import-records", ".ndjson", context.cacheDir)
            try {
                stream.use { BackupImportSource.fromStream(it, spool) }
            } catch (t: Throwable) {
                spool.delete()
                throw t
            }
        }
        return try {
            // 2026-12-06 审查修（high）：流式导入会同步读 spool 文件并逐行 JSONObject 解析，
            // 必须切到 IO 线程，否则大批量导入会在主线程做文件 I/O → ANR。
            withContext(Dispatchers.IO) {
                importJsonBody(
                    source = source,
                    recordRepository = recordRepository,
                    categoryRepository = categoryRepository,
                    accountRepository = accountRepository,
                    goalRepository = goalRepository,
                    tagRepository = tagRepository,
                    suspendedBillRepository = suspendedBillRepository,
                    recordTransactionRunner = transactionRunner
                )
            }
        } finally {
            source.close()
        }
    }

    /**
     * 已解码文本 → 写库（2026-09-18 批次 12）：**整段写库在一个事务里**，异常时整体回滚。
     *
     * 语义不变：事务**不改变**「逐行失败继续」——坏行仍逐条收集进 [ImportResult.failures] 并展示
     * （硬规则「不许静默失败」）；事务只在抛异常 / 进程死亡时回滚整份导入。
     */
    internal suspend fun importText(
        text: String,
        recordRepository: RecordRepository,
        categoryRepository: CategoryRepository,
        accountRepository: AccountRepository,
        goalRepository: GoalRepository? = null,
        tagRepository: TagRepository? = null,
        suspendedBillRepository: SuspendedBillRepository? = null,
        transactionRunner: TransactionRunner = DirectTransactionRunner
    ): ImportResult = transactionRunner.run {
        if (!text.trimStart().startsWith("{")) {
            // v5.9.11 起只认 JSON 备份：CSV / 其它文本一律按「未识别」处理，
            // 走「导入失败」提示而不是静默 0 条成功
            return@run ImportResult(0, 0, 0, unrecognized = true)
        }
        importJson(
            text, recordRepository, categoryRepository, accountRepository, goalRepository, tagRepository,
            suspendedBillRepository
        )
    }


    /**
     * 文件是否超过 [maxBytes]：优先用可查询长度的流（本地文件、`ParcelFileDescriptor`）
     * 在读取前判断；长度未知时按 [maxBytes] + 1 字节限量读取，读到溢出即判定超限。
     * 无论哪条路径都不会把整份超大文件读进内存。
     */
    internal fun exceedsImportLimit(stream: InputStream, maxBytes: Long = MAX_IMPORT_BYTES): Boolean {
        if (maxBytes <= 0L) return true
        if (stream is FileInputStream) {
            return stream.channel.size() > maxBytes
        }
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (total <= maxBytes) {
            val read = stream.read(buffer, 0, minOf(buffer.size.toLong(), maxBytes + 1 - total).toInt())
            if (read <= 0) return false
            total += read
        }
        return true
    }


    /**
     * 解码导入文件字节流：按 BOM 识别 UTF-8 / UTF-16；无 BOM 时严格按 UTF-8 解码，
     * 无法解码时抛出异常由调用方提示导入失败。
     */
    internal fun decodeText(bytes: ByteArray): String {
        var offset = 0
        var charset: Charset? = null
        when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() -> {
                offset = 3
                charset = Charsets.UTF_8
            }
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> {
                offset = 2
                charset = Charsets.UTF_16LE
            }
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> {
                offset = 2
                charset = Charsets.UTF_16BE
            }
        }
        val content = bytes.copyOfRange(offset, bytes.size)
        charset?.let { return it.decode(ByteBuffer.wrap(content)).toString() }
        return Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(content))
            .toString()
    }


    /**
     * 导入 JSON 备份：实现在 `BackupJsonReader.kt` 的顶层函数 `importJsonBody`，此处只转发，
     * 以保持既有调用点（`BackupManager.importJson(...)`）与单测不变。
     */
    internal suspend fun importJson(
        text: String,
        recordRepository: RecordRepository,
        categoryRepository: CategoryRepository,
        accountRepository: AccountRepository,
        goalRepository: GoalRepository? = null,
        tagRepository: TagRepository? = null,
        suspendedBillRepository: SuspendedBillRepository? = null
    ): ImportResult = importJsonBody(
        text, recordRepository, categoryRepository, accountRepository, goalRepository, tagRepository,
        suspendedBillRepository
    )
}
