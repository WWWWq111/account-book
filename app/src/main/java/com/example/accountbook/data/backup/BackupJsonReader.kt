package com.example.accountbook.data.backup

import com.example.accountbook.data.repository.AccountRepository
import com.example.accountbook.data.repository.CategoryRepository
import com.example.accountbook.data.repository.GoalRepository
import com.example.accountbook.data.repository.RecordRepository
import com.example.accountbook.data.repository.SuspendedBillRepository
import com.example.accountbook.data.repository.TagRepository
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.AccountKind
import com.example.accountbook.domain.model.Category
import com.example.accountbook.domain.model.CategoryType
import com.example.accountbook.domain.model.Goal
import com.example.accountbook.domain.model.GoalDisplayMode
import com.example.accountbook.domain.model.GoalKind
import com.example.accountbook.domain.model.GoalPeriodType
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.model.SuspendedBill
import com.example.accountbook.domain.model.MAX_TAG_NAME_CHARS
import com.example.accountbook.domain.model.Tag
import com.example.accountbook.util.DefaultCategories
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import com.example.accountbook.domain.usecase.TransactionRunner

/**
 * JSON 备份的读取（合并语义：按名称/类型复用本地数据，重复项保留本地）。
 *
 * v12（2026-12-03 批次 39 / R5）：新增 `suspendedBills`（暂存账单）——**不参与任何金额汇总**，
 * 但属于用户数据必须完整往返；旧备份缺该数组 → 一条都不导入（不是错误）。
 *
 * 2026-09-24 批次 17（信用彻底简化，路线①）：只识别到 **v9** 结构——
 * `accounts` 不再有 `dueDay` / `billDay` / `creditType` / `defaultTerm`，
 * `records` 不再有 `installmentId`，也不再导入 `installments` / `statements` 两个数组。
 *
 * **旧备份（≤ v8）兼容**：多出来的字段与数组一律**整段忽略**（按兼容默认值处理），
 * 并把被忽略的条目数计进 [ImportResult.legacyIgnored]，
 * 由结果弹窗显式告知「已忽略 N 项不再支持的分期 / 出账快照数据」，不静默丢弃（硬规则⑤）。
 * `accounts.balance` / `creditLimit` / 记录本身照常导入，因此「导出 → 导入」的数据主线不受影响。
 *
 * 2026-09-18 从 `BackupManager.kt` 拆出，函数名加 `Body` 以区别于 `BackupManager` 上保留的转发入口。
 */

internal suspend fun importJsonBody(
    text: String,
    recordRepository: RecordRepository,
    categoryRepository: CategoryRepository,
    accountRepository: AccountRepository,
    goalRepository: GoalRepository? = null,
    tagRepository: TagRepository? = null,
    suspendedBillRepository: SuspendedBillRepository? = null
): ImportResult = importJsonBody(
    BackupImportSource.fromText(text),
    recordRepository,
    categoryRepository,
    accountRepository,
    goalRepository,
    tagRepository,
    suspendedBillRepository
)

/**
 * 导入数据源版本（2026-12-06 性能整改）：记录按批读取，流式来源不会把整份备份读进内存。
 *
 * @param recordTransactionRunner 非 null 时**每批记录包一个事务**（流式导入，避免一个超大事务压住数据库）；
 *   null 表示由调用方在外层包事务（文本入口保持原来的「整份原子导入」语义）。
 */
internal suspend fun importJsonBody(
    source: BackupImportSource,
    recordRepository: RecordRepository,
    categoryRepository: CategoryRepository,
    accountRepository: AccountRepository,
    goalRepository: GoalRepository? = null,
    tagRepository: TagRepository? = null,
    suspendedBillRepository: SuspendedBillRepository? = null,
    recordTransactionRunner: TransactionRunner? = null,
    recordBatchSize: Int = 500
): ImportResult {
    // 2026-09-11 排查修复：JSON 也要和 CSV 一样先判「是不是本应用的备份」。
    // 识别条件只看「app 标记 + records 数组」：不能要求 accounts 存在（v2.0.0 及更早不写 accounts）。
    if (!source.recognized) {
        return ImportResult(0, 0, 0, unrecognized = true)
    }
    val failures = mutableMapOf<String, Int>()

    // 2026-09-24 批次 17：v8 及更早备份里的分期计划与出账快照已随 DB v18 删除，
    // 两个数组整段忽略（缺数组 = 0），但要计数供结果弹窗显式说明（硬规则⑤）。
    val legacyIgnored = source.legacyIgnored

    // 本地账单快照（2026-09-18）：账户段判断「余额能否被账单解释」与账单段去重共用一次查询
    val localRecords = recordRepository.getAll()
    // 本地账单引用到的账户 id（F4）：重名复用的账户只有在「没有任何账单引用它」时才采用备份里的余额
    val referencedAccountIds = localRecords
        .flatMap { listOfNotNull(it.accountId, it.toAccountId) }
        .toSet()

    val existing = categoryRepository.getAll()
    // 可变：导入过程中新建的分类要立刻登记进映射，供同一份备份里后续的同名分类复用
    val existingKey = existing.associateBy { "${it.name}|${it.type.name}" }.toMutableMap()
    val categoryIdMap = mutableMapOf<Long, Long>()
    var importedCategories = 0

    for (item in source.categories) {
        // 名称一律 trim 后再比较/落库：与 `categories` 的 `index_categories_type_name` 唯一索引口径一致，
        // 否则「餐饮 」这种只差空格的备份名称会绕过 existingKey 命中、被当成新分类插入而触发约束冲突。
        val name = item.optString("name").trim()
        val typeRaw = item.optString("type")
        // v5.1.0 起收入分类重新受支持：EXPENSE / INCOME / GENERAL 均正常导入（未知值回退为支出）
        val type = runCatching { CategoryType.valueOf(typeRaw) }.getOrDefault(CategoryType.EXPENSE)
        val key = "$name|${type.name}"
        val existingId = existingKey[key]?.id
        val newId = if (existingId != null) {
            existingId
        } else {
            val created = Category(
                name = name,
                icon = item.optString("icon", "category"),
                colorHex = item.optString("colorHex", "#FF78909C"),
                type = type,
                sortOrder = item.optInt("sortOrder", 0),
                enabled = item.optBoolean("enabled", true)
            )
            val id = categoryRepository.insert(created)
            // 立刻登记进映射：有了唯一索引（index_categories_type_name）之后，同一份备份里再出现
            // 同名分类时若还去 insert 会抛约束错误、把整次导入打断（2026-09-18 代码审查发现的回归；
            // 索引之前导出的旧备份确实可能含同名分类）。CSV 路径用 categoryIdByKey.getOrPut 已经这么做了。
            existingKey[key] = created.copy(id = id)
            importedCategories++
            id
        }
        categoryIdMap[item.optLong("id")] = newId
    }

    // 账户：先建文件内 id→名称 映射，再先父后子创建（父级按名去重、子级按「父名|子名」去重；重复时复用本地、不覆盖本地数据）
    val existingAccounts = accountRepository.getAll()
    val existingParentById = existingAccounts.associateBy { it.id }
    val existingParentByName = existingAccounts.filter { it.parentId == null }.associateBy { it.name }
    val existingChildByKey = existingAccounts
        .filter { it.parentId != null }
        .associateBy { child ->
            val parentName = existingParentById[child.parentId]?.name.orEmpty()
            "$parentName|${child.name}"
        }
    val fileIdToName = mutableMapOf<Long, String>()
    for (item in source.accounts) {
        fileIdToName[item.optLong("id", -1L)] = item.optString("name")
    }
    val accountIdMap = mutableMapOf<Long, Long>()
    var importedAccounts = 0
    // 父级
    for (item in source.accounts) {
        val fileId = item.optLong("id", -1L)
        // 父级判定不能用 item.has("parentId")：JSONObject.has 对显式写出的 null（"parentId": null）返回 true，
        // 而导出的父账户一定带该字段 → 空库导入时父级、子级都被跳过、账户一个都建不出来
        // （2026-12-06 空库导入 v12 备份暴露：20014 条账单全部「关联账户不存在」）。
        if (fileId < 0L || item.optLong("parentId", -1L) >= 0L) continue
        val name = item.optString("name")
        val existingParent = existingParentByName[name]
        if (existingParent != null) {
            restoreUnexplainedBalance(accountRepository, existingParent, item, referencedAccountIds)
        }
        val newId = existingParent?.id ?: accountRepository.insert(
            Account(
                name = name,
                icon = item.optString("icon", "wallet"),
                colorHex = item.optString("colorHex", "#FF78909C"),
                sortOrder = item.optInt("sortOrder", 0),
                balance = accountBalance(item),
                kind = accountKind(item),
                // 信用额度（2026-09-13 B3）：旧备份没有该字段 → optLong 取不到时按「未设置」处理；
                // 非信用账户一律不落额度（与界面同口径，避免脏数据）
                creditLimit = item.optLong("creditLimit", -1L)
                    .takeIf { it >= 0L && accountKind(item) == AccountKind.CREDIT }
            )
        ).also { importedAccounts++ }
        accountIdMap[fileId] = newId
    }
    // 子级
    for (item in source.accounts) {
        val fileId = item.optLong("id", -1L)
        val fileParentId = item.optLong("parentId", -1L)
        if (fileId < 0L || fileParentId < 0L) continue
        val parentNewId = accountIdMap[fileParentId] ?: continue
        val fileParentName = fileIdToName[fileParentId] ?: continue
        val name = item.optString("name")
        val key = "$fileParentName|$name"
        val existingChild = existingChildByKey[key]
        if (existingChild != null) {
            restoreUnexplainedBalance(accountRepository, existingChild, item, referencedAccountIds)
        }
        val newId = existingChild?.id ?: accountRepository.insert(
            Account(
                name = name,
                parentId = parentNewId,
                icon = item.optString("icon", "wallet"),
                colorHex = item.optString("colorHex", "#FF78909C"),
                sortOrder = item.optInt("sortOrder", 0),
                balance = accountBalance(item),
                kind = accountKind(item),
                creditLimit = item.optLong("creditLimit", -1L)
                    .takeIf { it >= 0L && accountKind(item) == AccountKind.CREDIT }
            )
        ).also { importedAccounts++ }
        accountIdMap[fileId] = newId
    }

    // 目标（2026-09-16 需求 2，备份 v7）：账户先建好再导入，关联账户按 accountIdMap 重映射；
    // 旧备份没有 goals 数组 → 一条都不导入（其余数据照常）。
    // 关联账户解析不到时只丢弃该条关联（不整条丢弃目标），并计入失败明细，不静默。
    val goalsJson = source.goals
    var importedGoals = 0
    var duplicateGoals = 0
    if (goalsJson.isNotEmpty() && goalRepository != null) {
        // F3（2026-09-18）：库内已有目标的「标题 + 类型」。目标没有天然唯一键（文件里的 id 是导出机器的自增值），
        // 而「清空全部账目」按 D9 保留目标 → 不判重时「导出 → 清空 → 导入」会把每个目标翻一倍。
        val existingGoalKeys = goalRepository.getAll()
            .mapTo(mutableSetOf()) { goalDedupKey(it.title, it.kind) }
        for (item in goalsJson) {
            val title = item.optString("title").trim()
            if (title.isEmpty()) {
                failures.merge(BackupManager.FAIL_REASON_ROW, 1, Int::plus)
                continue
            }
            val goalKind = runCatching { GoalKind.valueOf(item.optString("kind")) }
                .getOrDefault(GoalKind.TEXT)
            if (!existingGoalKeys.add(goalDedupKey(title, goalKind))) {
                duplicateGoals++
                continue
            }
            val mappedAccountIds = mutableListOf<Long>()
            val accountIdsJson = item.optJSONArray("accountIds")
            if (accountIdsJson != null) {
                for (j in 0 until accountIdsJson.length()) {
                    val fileAccountId = accountIdsJson.optLong(j, -1L)
                    val newAccountId = accountIdMap[fileAccountId]
                    if (newAccountId == null) {
                        failures.merge(BackupManager.FAIL_REASON_ACCOUNT, 1, Int::plus)
                    } else {
                        mappedAccountIds += newAccountId
                    }
                }
            }
            // 消费预算的统计分类范围（2026-10-17 批次 29 / R2 二期，备份 v10）：
            // 缺该数组（v9 及更早备份）按「不限分类」处理——与这些版本的行为逐字一致。
            val mappedCategoryIds = mutableListOf<Long>()
            val categoryIdsJson = item.optJSONArray("categoryIds")
            if (categoryIdsJson != null) {
                for (j in 0 until categoryIdsJson.length()) {
                    val fileCategoryId = categoryIdsJson.optLong(j, -1L)
                    val newCategoryId = categoryIdMap[fileCategoryId]
                    if (newCategoryId == null) {
                        failures.merge(BackupManager.FAIL_REASON_CATEGORY, 1, Int::plus)
                    } else {
                        mappedCategoryIds += newCategoryId
                    }
                }
            }
            val startEpoch = item.optLong("startDate", -1L)
            val deadlineEpoch = item.optLong("deadline", -1L)
            val completedMillis = item.optLong("completedAt", -1L)
            val createdAtMillis = item.optLong("createdAt", 0L)
            goalRepository.insert(
                Goal(
                    id = 0L, // 重新分配自增 ID
                    title = title,
                    note = item.optString("note").ifBlank { null },
                    kind = goalKind,
                    // 缺字段按「未设置」处理；<= 0 的金额不是合法目标
                    targetAmount = item.optLong("targetAmount", -1L).takeIf { it > 0L },
                    baselineAmount = item.optLong("baselineAmount", 0L).coerceAtLeast(0L),
                    includeExistingAmount = item.optBoolean("includeExistingAmount", true),
                    periodType = runCatching { GoalPeriodType.valueOf(item.optString("periodType")) }
                        .getOrDefault(GoalPeriodType.NONE),
                    periodDays = item.optInt("periodDays", 0),
                    startDate = startEpoch.takeIf { it >= 0L }?.let(LocalDate::ofEpochDay),
                    deadline = deadlineEpoch.takeIf { it >= 0L }?.let(LocalDate::ofEpochDay),
                    includeCreditExpense = item.optBoolean("includeCreditExpense", true),
                    remindEveryDays = item.optInt("remindEveryDays", 0),
                    showOnLaunch = item.optBoolean("showOnLaunch", false),
                    // 缺字段（v7 及更早备份）按「数值」处理；未知值回落 VALUE，不丢整条目标
                    displayMode = runCatching { GoalDisplayMode.valueOf(item.optString("displayMode")) }
                        .getOrDefault(GoalDisplayMode.VALUE),
                    completedAt = completedMillis.takeIf { it > 0L }?.let(Instant::ofEpochMilli),
                    sortOrder = item.optInt("sortOrder", 0),
                    createdAt = if (createdAtMillis > 0L) Instant.ofEpochMilli(createdAtMillis) else Instant.now(),
                    updatedAt = Instant.now(),
                    accountIds = mappedAccountIds,
                    categoryIds = mappedCategoryIds
                )
            )
            importedGoals++
        }
    }

    // ---- 标签（v11，2026-10-17 批次 29 / R2 二期）----
    // 合并语义与分类一致：按**名称**复用本地标签、不覆盖本地的颜色与排序；同名的文件标签直接复用。
    val tagsJson = source.tags
    val tagIdMap = mutableMapOf<Long, Long>()
    var importedTags = 0
    if (tagsJson.isNotEmpty() && tagRepository != null) {
        val localTagByName = tagRepository.getAll().associateBy { it.name }.toMutableMap()
        for (item in tagsJson) {
            val name = item.optString("name").trim()
            if (name.isEmpty()) {
                failures.merge(BackupManager.FAIL_REASON_ROW, 1, Int::plus)
                continue
            }
            // 2026-10-17 批次 32：与前端同一上限（domain 的 MAX_TAG_NAME_CHARS）。不校验的话，
            // 超长名字能导进来、之后在界面上改名又会被拒 —— 变成「只能导入、不能维护」的数据。
            if (name.length > MAX_TAG_NAME_CHARS) {
                failures.merge(BackupManager.FAIL_REASON_ROW, 1, Int::plus)
                continue
            }
            val fileId = item.optLong("id", -1L)
            val existing = localTagByName[name]
            val resolved = if (existing != null) {
                existing
            } else {
                val createdAtMillis = item.optLong("createdAt", 0L)
                val created = Tag(
                    name = name,
                    colorHex = item.optString("colorHex", "#FF78909C"),
                    sortOrder = item.optInt("sortOrder", 0),
                    createdAt = if (createdAtMillis > 0L) Instant.ofEpochMilli(createdAtMillis) else Instant.now()
                )
                val newId = tagRepository.insert(created)
                importedTags++
                created.copy(id = newId).also { localTagByName[name] = it }
            }
            if (fileId >= 0L) tagIdMap[fileId] = resolved.id
        }
    }

    // 记录去重：库内每个业务字段组合的条数 + 本次文件已按该组合导入的条数。
    // 2026-09-11 排查修复：只用 Set 判重会把「文件内字段全同的两笔真实账单」当成重复静默丢掉
    // （新机导入自己的备份时，同金额/同分类/同账户/同备注或都不填备注的账单直接消失），
    // 现改为计数占用：只有「库内已有条数 > 本次文件已导入条数」才算与本地重复（保留本地、跳过该行）。
    // 2026-09-18：复用上面一次性取到的 localRecords，同一份库内账单不再查两遍。
    val existingRecordKeyCounts = localRecords
        .groupingBy { it.dedupKey() }
        .eachCount()
        .toMutableMap()
    val fileImportedKeyCounts = mutableMapOf<String, Int>()
    var importedRecords = 0
    var duplicates = 0
    var skipped = 0
    suspend fun importRecord(item: JSONObject) {
        // v5.1.0 起收入记录正常导入；仅类型无法识别时才跳过
        val recordType = runCatching { RecordType.valueOf(item.optString("type")) }.getOrNull()
        if (recordType == null) {
            skipped++
            return
        }
        // 2026-09-11 排查修复：金额与记账时间不再「缺字段就补 0 / 补当前时间」
        // （补 0 会写出金额为 0 的假账单，补当前时间会把历史账单挪到导入当天）
        val amount = item.optLong("amount", 0L)
        if (amount <= 0L) {
            failures.merge(BackupManager.FAIL_REASON_AMOUNT, 1, Int::plus)
            return
        }
        val timeMillis = item.optLong("recordTime", 0L)
        if (timeMillis <= 0L) {
            failures.merge(BackupManager.FAIL_REASON_TIME, 1, Int::plus)
            return
        }
        val oldCategoryId = item.optLong("categoryId", -1L)
        // 转账记录缺分类时回退内置「转账」分类（转账行必须有分类才能展示）
        val newCategoryId = categoryIdMap[oldCategoryId]
            ?: if (recordType == RecordType.TRANSFER) {
                transferCategoryId(categoryRepository)
            } else {
                existing.firstOrNull()?.id ?: -1L
            }
        if (newCategoryId < 0L) {
            failures.merge(BackupManager.FAIL_REASON_CATEGORY, 1, Int::plus)
            return
        }

        // 2026-09-11 排查修复：账户解析不到不再静默置 null。
        // 非转账行允许没有账户（旧备份本来就不带），但「写了账户却解析不到」要计入失败；
        // 转账行两端是必填，任一端解析不到都会写出「删不掉的僵尸转账」
        // （TransferManager.delete 会以「转账记录缺少转入/转出账户」拒绝），因此直接跳过并计失败。
        // 同一行最多计一次失败，避免两个字段都解析不到时被算成两条。
        val fileAccountId = item.optLong("accountId", -1L)
        val accountId = accountIdMap[fileAccountId]?.takeIf { it >= 0L }
        val fileToAccountId = item.optLong("toAccountId", -1L)
        val toAccountId = accountIdMap[fileToAccountId]?.takeIf { it >= 0L }
        val accountUnresolved = (fileAccountId >= 0L && accountId == null) ||
            (fileToAccountId >= 0L && toAccountId == null)
        if (accountUnresolved) {
            failures.merge(BackupManager.FAIL_REASON_ACCOUNT, 1, Int::plus)
        }
        if (recordType == RecordType.TRANSFER && (accountId == null || toAccountId == null)) {
            if (!accountUnresolved) failures.merge(BackupManager.FAIL_REASON_ACCOUNT, 1, Int::plus)
            return
        }

        val now = Instant.now()
        val createdAtMillis = item.optLong("createdAt", 0L)
        val updatedAtMillis = item.optLong("updatedAt", 0L)
        val record = Record(
            id = 0L, // 重新分配自增 ID
            type = recordType,
            amount = amount,
            categoryId = newCategoryId,
            recordTime = Instant.ofEpochMilli(timeMillis),
            remark = item.optString("remark").ifBlank { null },
            createdAt = if (createdAtMillis > 0L) Instant.ofEpochMilli(createdAtMillis) else now,
            updatedAt = if (updatedAtMillis > 0L) Instant.ofEpochMilli(updatedAtMillis) else now,
            accountId = accountId,
            toAccountId = toAccountId
        )
        val key = record.dedupKey()
        if ((fileImportedKeyCounts[key] ?: 0) < (existingRecordKeyCounts[key] ?: 0)) {
            duplicates++
            return
        }
        fileImportedKeyCounts[key] = (fileImportedKeyCounts[key] ?: 0) + 1
        val newRecordId = recordRepository.insert(record)
        importedRecords++
        // 标签关联（v11）：文件里的 tagIds 经 tagIdMap 重映射后写进关联表；
        // 解析不到的标签 id 只丢该关联并计数（与 goals.accountIds 同一口径，不丢整条账单）
        val fileTagIds = item.optJSONArray("tagIds")
        if (fileTagIds != null && fileTagIds.length() > 0 && tagRepository != null) {
            val mappedTagIds = mutableListOf<Long>()
            for (j in 0 until fileTagIds.length()) {
                val fileTagId = fileTagIds.optLong(j, -1L)
                val newTagId = tagIdMap[fileTagId]
                if (newTagId == null) {
                    failures.merge(BackupManager.FAIL_REASON_TAG, 1, Int::plus)
                } else {
                    mappedTagIds += newTagId
                }
            }
            if (mappedTagIds.isNotEmpty()) tagRepository.replaceRecordTags(newRecordId, mappedTagIds)
        }
    }
    suspend fun importRecordBatch(batch: List<JSONObject>) {
        batch.forEach { importRecord(it) }
    }
    if (recordTransactionRunner != null) {
        source.forEachRecordBatch(recordBatchSize) { batch ->
            recordTransactionRunner.run { importRecordBatch(batch) }
        }
    } else {
        source.forEachRecordBatch(recordBatchSize) { batch -> importRecordBatch(batch) }
    }


    // ---- 暂存账单（v12，2026-12-03 批次 39 / R5）----
    // 语义：暂存账单是「还没入账」的用户数据，必须完整往返；账户 / 分类按上面的映射重指向，
    // 解析不到就置空（列表里显示「账户已不存在 / 分类已删除」，等待用户重选），并计数告知。
    // 去重靠 dedupKey 唯一索引（INSERT IGNORE）：同一份备份导入两次不会翻倍。
    val suspendedJson = source.suspendedBills
    var importedSuspended = 0
    // W4（2026-12-06 brooks 审查）：漏传 repository 时以前整段静默跳过，备份「看着成功、其实丢了暂存账单」。
    // 现在按失败计数告知（导入结果弹窗会列出「结构异常」条数）。
    if (suspendedJson.isNotEmpty() && suspendedBillRepository == null) {
        failures.merge(BackupManager.FAIL_REASON_ROW, suspendedJson.size, Int::plus)
    }
    if (suspendedJson.isNotEmpty() && suspendedBillRepository != null) {
        for (item in suspendedJson) {
            // 2026-12-03 审查 W3：类型解析不出来就按失败计数丢弃 —— 以前静默回落 EXPENSE 会把收入改成支出
            val type = runCatching { RecordType.valueOf(item.optString("type")) }.getOrNull()
            if (type == null) {
                failures.merge(BackupManager.FAIL_REASON_ROW, 1, Int::plus)
                continue
            }
            val amount = item.optLong("amount", 0L)
            if (amount <= 0L) {
                failures.merge(BackupManager.FAIL_REASON_AMOUNT, 1, Int::plus)
                continue
            }
            val timeMillis = item.optLong("recordTime", 0L)
            if (timeMillis <= 0L) {
                failures.merge(BackupManager.FAIL_REASON_TIME, 1, Int::plus)
                continue
            }
            val fileCategoryId = item.optLong("categoryId", -1L)
            val mappedCategoryId = if (fileCategoryId >= 0L) categoryIdMap[fileCategoryId] else null
            if (fileCategoryId >= 0L && mappedCategoryId == null) {
                failures.merge(BackupManager.FAIL_REASON_CATEGORY, 1, Int::plus)
            }
            val fileAccountId = item.optLong("accountId", -1L)
            val mappedAccountId = if (fileAccountId >= 0L) accountIdMap[fileAccountId] else null
            if (fileAccountId >= 0L && mappedAccountId == null) {
                failures.merge(BackupManager.FAIL_REASON_ACCOUNT, 1, Int::plus)
            }
            val fileToAccountId = item.optLong("toAccountId", -1L)
            val mappedToAccountId = if (fileToAccountId >= 0L) accountIdMap[fileToAccountId] else null
            if (fileToAccountId >= 0L && mappedToAccountId == null) {
                failures.merge(BackupManager.FAIL_REASON_ACCOUNT, 1, Int::plus)
            }
            val createdAt = item.optLong("createdAt", 0L).takeIf { it > 0L }?.let(Instant::ofEpochMilli)
                ?: Instant.now()
            // 2026-12-03 审查 W3：updatedAt 必须按文件原样往返，不能被导入时刻覆盖
            val updatedAt = item.optLong("updatedAt", 0L).takeIf { it > 0L }?.let(Instant::ofEpochMilli)
                ?: createdAt
            // 2026-12-03 审查 W3：dedupKey 为空时给一个**由内容推导的稳定键**，否则同一份备份每导入一次
            // 就会新建一条（注释此前声称幂等，实际只有唯一索引在撑）。
            val dedupKey = item.optString("dedupKey").ifBlank {
                backupSuspendedDedupKey(
                    sourcePackage = item.optString("sourcePackage"),
                    rawText = item.optString("rawText"),
                    amount = amount,
                    timeMillis = timeMillis
                )
            }
            val result = suspendedBillRepository.insert(
                SuspendedBill(
                    id = 0L, // 重新分配自增 ID
                    sourcePackage = item.optString("sourcePackage").ifBlank { null },
                    rawText = item.optString("rawText").ifBlank { null },
                    amountFen = amount,
                    type = type,
                    categoryId = mappedCategoryId,
                    accountId = mappedAccountId,
                    toAccountId = mappedToAccountId,
                    recordTime = Instant.ofEpochMilli(timeMillis),
                    remark = item.optString("remark").ifBlank { null },
                    // reason 是失败原因原文，不能被备注覆盖；缺字段时给一句通用原因，不留空
                    reason = item.optString("reason").ifBlank { "从备份导入的暂存账单" },
                    dedupKey = dedupKey,
                    createdAt = createdAt,
                    updatedAt = updatedAt
                )
            )
            when (result) {
                SuspendedBillRepository.InsertResult.Inserted -> importedSuspended++
                // 与本地已有行同 dedupKey：算重复忽略（与 records 的重复口径一致，不算失败）
                SuspendedBillRepository.InsertResult.Duplicate -> duplicates++
                SuspendedBillRepository.InsertResult.LimitReached ->
                    failures.merge(BackupManager.FAIL_REASON_LIMIT, 1, Int::plus)
                is SuspendedBillRepository.InsertResult.Failed ->
                    failures.merge(BackupManager.FAIL_REASON_ROW, 1, Int::plus)
            }
        }
    }
    // 还款（旧备份 v3 的 repayments 数组）：v5.2.0 起还款即转账，统一映射成「来源 → 信用」的转账记录
    val repaymentsJson = source.repayments
    var importedRepayments = 0
    if (repaymentsJson.isNotEmpty()) {
        val transferCategoryId = transferCategoryId(categoryRepository)
        for (item in repaymentsJson) {
            val creditAccountId = accountIdMap[item.optLong("creditAccountId", -1L)]
            if (creditAccountId == null) {
                failures.merge(BackupManager.FAIL_REASON_ACCOUNT, 1, Int::plus)
                continue
            }
            val fileSourceId = item.optLong("sourceAccountId", -1L)
            val sourceAccountId = if (fileSourceId >= 0L) accountIdMap[fileSourceId] else null
            // 2026-09-11 排查修复：旧还款回填转账同样要校验金额与记账时间，
            // 缺 recordTime 时旧实现写出 1970-01-01 的转账，会把账单周期算到 55 年前
            val amount = item.optLong("amount", 0L)
            if (amount <= 0L) {
                failures.merge(BackupManager.FAIL_REASON_AMOUNT, 1, Int::plus)
                continue
            }
            val timeMillis = item.optLong("recordTime", 0L)
            if (timeMillis <= 0L) {
                failures.merge(BackupManager.FAIL_REASON_TIME, 1, Int::plus)
                continue
            }
            val createdAt = item.optLong("createdAt", 0L).takeIf { it > 0L }?.let(Instant::ofEpochMilli) ?: Instant.now()
            val record = Record(
                type = RecordType.TRANSFER,
                amount = amount,
                categoryId = transferCategoryId,
                recordTime = Instant.ofEpochMilli(timeMillis),
                remark = item.optString("remark").ifBlank { null },
                createdAt = createdAt,
                updatedAt = createdAt,
                accountId = sourceAccountId,
                toAccountId = creditAccountId
            )
            if (record.accountId == null) {
                failures.merge(BackupManager.FAIL_REASON_ACCOUNT, 1, Int::plus)
                continue
            }
            val key = record.dedupKey()
            if ((fileImportedKeyCounts[key] ?: 0) < (existingRecordKeyCounts[key] ?: 0)) {
                duplicates++
                continue
            }
            fileImportedKeyCounts[key] = (fileImportedKeyCounts[key] ?: 0) + 1
            recordRepository.insert(record)
            importedRepayments++
        }
    }

    return ImportResult(
        categories = importedCategories,
        accounts = importedAccounts,
        records = importedRecords,
        goals = importedGoals,
        duplicateGoals = duplicateGoals,
        repayments = importedRepayments,
        tags = importedTags,
        suspendedBills = importedSuspended,
        legacyIgnored = legacyIgnored,
        duplicates = duplicates,
        skipped = skipped,
        failures = failures
    )
}

/**
 * 内置「转账」分类 id（缺失则按默认定义补建，幂等）：转账记录缺分类与旧备份的还款映射共用。
 *
 * 2026-11-27 从退役的 `BackupCsvFile.kt` 迁来（CSV 整体退役，但这条回退逻辑仍被 JSON 导入使用）。
 */
internal suspend fun transferCategoryId(categoryRepository: CategoryRepository): Long {
    val existing = categoryRepository.getAll().firstOrNull { it.type == CategoryType.TRANSFER }
    if (existing != null) return existing.id
    return categoryRepository.insert(
        Category(
            name = DefaultCategories.TRANSFER_NAME,
            icon = DefaultCategories.transferCategory.icon,
            colorHex = DefaultCategories.transferCategory.colorHex,
            type = CategoryType.TRANSFER,
            sortOrder = DefaultCategories.transferCategory.sortOrder
        )
    )
}

/**
 * 备份里缺 dedupKey 的暂存账单：用内容生成**稳定**去重键（2026-12-03 审查 W3）。
 *
 * 同一份文件反复导入必须被判成重复，不能每导一次多一条；用 recordTime / 金额 / 来源 / 原文哈希，
 * 既稳定又不依赖自增 ID。
 */
private fun backupSuspendedDedupKey(
    sourcePackage: String,
    rawText: String,
    amount: Long,
    timeMillis: Long
): String = "backup:" + timeMillis + ":" + amount + ":" + sourcePackage.hashCode() + ":" + rawText.hashCode()
