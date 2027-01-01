package com.example.accountbook.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.migration.Migration
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.TypeConverters
import com.example.accountbook.data.local.entities.AccountEntity
import com.example.accountbook.data.local.entities.CategoryEntity
import com.example.accountbook.data.local.entities.RecordEntity
import com.example.accountbook.data.local.entities.GoalAccountEntity
import com.example.accountbook.data.local.entities.GoalCategoryEntity
import com.example.accountbook.data.local.entities.GoalEntity
import com.example.accountbook.data.local.entities.NotificationDiagnosticEntity
import com.example.accountbook.data.local.entities.NotificationUnknownSourceEntity
import com.example.accountbook.data.local.entities.PendingBillEntity
import com.example.accountbook.data.local.entities.RecordTagEntity
import com.example.accountbook.data.local.entities.SuspendedBillEntity
import com.example.accountbook.data.local.entities.TagEntity
import com.example.accountbook.util.DefaultCategories

@Database(
    entities = [RecordEntity::class, CategoryEntity::class, AccountEntity::class, GoalEntity::class, GoalAccountEntity::class, GoalCategoryEntity::class, TagEntity::class, RecordTagEntity::class, PendingBillEntity::class, NotificationDiagnosticEntity::class, NotificationUnknownSourceEntity::class, SuspendedBillEntity::class],
    version = 26,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun recordDao(): RecordDao

    abstract fun categoryDao(): CategoryDao

    abstract fun accountDao(): AccountDao

    abstract fun goalDao(): GoalDao

    abstract fun tagDao(): TagDao

    abstract fun pendingBillDao(): PendingBillDao

    abstract fun suspendedBillDao(): SuspendedBillDao

    abstract fun notificationDiagnosticDao(): NotificationDiagnosticDao

    companion object {
        const val DATABASE_NAME = "account_book.db"

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26)
                    // 不启用 fallbackToDestructiveMigration：schema 不匹配时应显式失败，
                    // 避免因遗漏迁移而静默清空用户财务数据（数据保护）
                    .build().also { instance = it }
            }

        /**
         * v1 → v2：账户表引入（2026-09-11 补齐，见 docs/archive/20260911-需求分析.md 第七节遗留项 3）。
         *
         * 这是**既有缺口**：v1 时代的导出/数据库里没有 accounts 表，`records` 也没有 accountId，
         * 而 `addMigrations` 原先从 2→3 起 → 从 DB v1 升级会因缺少迁移直接抛异常、应用起不来。
         * 差异由 `app/schemas/.../1.json` 与 `2.json` 逐列比对得出（columns / indices / foreignKeys）：
         * 1) records 增加可空列 `accountId` 与索引 `index_records_accountId`；
         * 2) 新建 `accounts` 表与索引 `index_accounts_parentId`（自引用外键 parentId，ON DELETE RESTRICT）。
         * 纯增量、不动任何账目数据；彩排见 `scripts/migration-rehearsal/rehearse.py`。
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE records ADD COLUMN accountId INTEGER")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_records_accountId ON records(accountId)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS accounts (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "name TEXT NOT NULL, parentId INTEGER, icon TEXT NOT NULL, " +
                        "colorHex TEXT NOT NULL, sortOrder INTEGER NOT NULL, balance INTEGER, " +
                        "FOREIGN KEY(parentId) REFERENCES accounts(id) " +
                        "ON UPDATE NO ACTION ON DELETE RESTRICT)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_accounts_parentId ON accounts(parentId)")
            }
        }

        /**
         * v2 → v3：账户余额联动与支付方式重构。
         * 1) accounts 加 kind/dueDay 列（ALTER，保留数据），花呗标记 CREDIT；
         * 2) records 在 paymentMethod 列仍存在时映射支付方式 → 账户（按同名父级下第一个已激活资产子账户，CREDIT_CARD 映射信用子账户，CASH/OTHER 置空）；
         * 3) 重建 records 表删除 paymentMethod 列，并重建索引。
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN kind TEXT NOT NULL DEFAULT 'ASSET'")
                db.execSQL("ALTER TABLE accounts ADD COLUMN dueDay INTEGER NOT NULL DEFAULT 10")
                db.execSQL("UPDATE accounts SET kind = 'CREDIT' WHERE name = '花呗'")

                // 支付方式 → 账户映射（支付方式列此时仍存在）
                db.execSQL(
                    "UPDATE records SET accountId = (" +
                        "SELECT a.id FROM accounts a INNER JOIN accounts p ON a.parentId = p.id " +
                        "WHERE a.kind = 'ASSET' AND a.balance IS NOT NULL " +
                        "AND p.name = CASE records.paymentMethod " +
                        "WHEN 'ALIPAY' THEN '支付宝' WHEN 'WECHAT' THEN '微信' WHEN 'BANK_CARD' THEN '银行卡' END " +
                        "ORDER BY a.sortOrder ASC, a.id ASC LIMIT 1" +
                        ") WHERE records.paymentMethod IN ('ALIPAY','WECHAT','BANK_CARD') AND records.accountId IS NULL"
                )
                db.execSQL(
                    "UPDATE records SET accountId = (" +
                        "SELECT a.id FROM accounts a " +
                        "WHERE a.parentId IS NOT NULL AND a.kind = 'CREDIT' " +
                        "ORDER BY a.sortOrder ASC, a.id ASC LIMIT 1" +
                        ") WHERE records.paymentMethod = 'CREDIT_CARD' AND records.accountId IS NULL"
                )

                // 重建 records 去 paymentMethod 列（保留 accountId 与时间戳等既有列）
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `records_new` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`type` TEXT NOT NULL, `amount` INTEGER NOT NULL, `categoryId` INTEGER NOT NULL, " +
                        "`recordTime` INTEGER NOT NULL, `remark` TEXT, `createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, `accountId` INTEGER, " +
                        "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )"
                )
                db.execSQL(
                    "INSERT INTO records_new (id, type, amount, categoryId, recordTime, remark, createdAt, updatedAt, accountId) " +
                        "SELECT id, type, amount, categoryId, recordTime, remark, createdAt, updatedAt, accountId FROM records"
                )
                db.execSQL("DROP TABLE records")
                db.execSQL("ALTER TABLE records_new RENAME TO records")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_records_categoryId` ON `records` (`categoryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_records_recordTime` ON `records` (`recordTime`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_records_accountId` ON `records` (`accountId`)")
            }
        }

        /**
         * v3 → v4：内置账户删除保护与储蓄性质。
         * 1) accounts 加 builtIn 列（ALTER，默认 0）；
         * 2) 标记存量内置：三大父级 + 预设子账户白名单；
         * 3) 支付宝「余额宝」改名「余额宝-可用」，并新建「余额宝-攒着」（SAVINGS、未激活、内置）。
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN builtIn INTEGER NOT NULL DEFAULT 0")
                // 三大父级
                db.execSQL(
                    "UPDATE accounts SET builtIn = 1 " +
                        "WHERE parentId IS NULL AND name IN ('微信','支付宝','银行卡')"
                )
                // 预设子账户白名单（按「父级名|子账户名」，其中余额宝将被重命名为余额宝-可用）
                db.execSQL(
                    "UPDATE accounts SET builtIn = 1 WHERE parentId IS NOT NULL AND (" +
                        "(parentId = (SELECT id FROM accounts WHERE parentId IS NULL AND name = '微信') AND name IN ('零钱', '零钱通')) OR " +
                        "(parentId = (SELECT id FROM accounts WHERE parentId IS NULL AND name = '支付宝') AND name IN ('余额', '余额宝', '花呗')) OR " +
                        "(parentId = (SELECT id FROM accounts WHERE parentId IS NULL AND name = '银行卡') AND name IN ('借记卡', '储蓄卡')))"
                )
                // 支付宝「余额宝」→「余额宝-可用」（保留余额/性质/内置标记）
                db.execSQL(
                    "UPDATE accounts SET name = '余额宝-可用' " +
                        "WHERE name = '余额宝' AND parentId = " +
                        "(SELECT id FROM accounts WHERE parentId IS NULL AND name = '支付宝')"
                )
                // 新建「余额宝-攒着」（SAVINGS、未激活、内置），仅在支付宝父级存在时创建
                db.execSQL(
                    "INSERT INTO accounts (name, parentId, icon, colorHex, sortOrder, balance, kind, dueDay, builtIn) " +
                        "SELECT '余额宝-攒着', p.id, p.icon, p.colorHex, " +
                        "(SELECT COALESCE(MAX(a.sortOrder), 0) + 10 FROM accounts a WHERE a.parentId = p.id), " +
                        "NULL, 'SAVINGS', 10, 1 " +
                        "FROM accounts p WHERE p.parentId IS NULL AND p.name = '支付宝'"
                )
            }
        }

        /**
         * v4 → v5：v4.0.0 移除收入类型，数据全量清理（用户已确认：旧数据已导出，升级后重新适配导入）。
         * 删除顺序：先账单（含收入行，避免 RecordType 解析崩溃）→ 分类（账单已删，FK 可释放）→
         * 账户（先子后父，满足 accounts 自引用 FK RESTRICT）。清理后首次启动自动重新播种默认分类与账户。
         * 表结构不变，仅清空数据，Room 会校验 schema 一致。
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM records")
                db.execSQL("DELETE FROM categories")
                db.execSQL("DELETE FROM accounts WHERE parentId IS NOT NULL")
                db.execSQL("DELETE FROM accounts")
            }
        }

        /**
         * v5 → v6：新增 repayments 表（信用账户还款记录）。
         * 表结构新增，纯增量迁移，不清数据。删除信用账户级联删除其还款，删除来源资产账户将来源置空。
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `repayments` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`creditAccountId` INTEGER NOT NULL, " +
                        "`sourceAccountId` INTEGER, " +
                        "`amount` INTEGER NOT NULL, " +
                        "`recordTime` INTEGER NOT NULL, " +
                        "`remark` TEXT, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`creditAccountId`) REFERENCES `accounts`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE, " +
                        "FOREIGN KEY(`sourceAccountId`) REFERENCES `accounts`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE SET NULL )"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_repayments_creditAccountId` " +
                        "ON `repayments` (`creditAccountId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_repayments_sourceAccountId` " +
                        "ON `repayments` (`sourceAccountId`)"
                )
            }
        }
        /**
         * v6 → v7：花呗分期与信用账户可选项。
         * 1) accounts 加 supportInstallment 列（默认 0），存量花呗信用账户开启；
         * 2) records 加 installmentId 列（可空，关联分期计划）；
         * 3) 新建 installments 表（分期计划）。
         * 纯增量迁移，不清数据。
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN supportInstallment INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE accounts SET supportInstallment = 1 WHERE name = '花呗' AND kind = 'CREDIT'")
                db.execSQL("ALTER TABLE records ADD COLUMN installmentId INTEGER")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `installments` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`creditAccountId` INTEGER NOT NULL, " +
                        "`totalAmount` INTEGER NOT NULL, " +
                        "`termCount` INTEGER NOT NULL, " +
                        "`installmentAmount` INTEGER NOT NULL, " +
                        "`startPeriod` TEXT NOT NULL, " +
                        "`recordId` INTEGER, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`creditAccountId`) REFERENCES `accounts`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE, " +
                        "FOREIGN KEY(`recordId`) REFERENCES `records`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE SET NULL )"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_installments_creditAccountId` " +
                        "ON `installments` (`creditAccountId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_installments_recordId` " +
                        "ON `installments` (`recordId`)"
                )
            }
        }
        /**
         * v7 → v8：v4.2.0 起默认模板移除「银行卡」，解除存量「银行卡」子树的删除保护（builtIn 置 0）。
         * 仅改标记，不删除任何账户/账单/分类（保留迁移）；更新后用户可手动删除存量银行卡。
         * 匹配：父账户按 名称=银行卡 或 内置且同时存在 借记卡/储蓄卡 两个预设子账户（兼容父级改名）。
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE accounts SET builtIn = 0 " +
                        "WHERE parentId IS NULL AND builtIn = 1 AND (name = '银行卡' OR id IN (" +
                        "SELECT parentId FROM accounts WHERE parentId IS NOT NULL AND name IN ('借记卡','储蓄卡') " +
                        "GROUP BY parentId HAVING COUNT(DISTINCT name) = 2))"
                )
                db.execSQL(
                    "UPDATE accounts SET builtIn = 0 " +
                        "WHERE parentId IN (SELECT id FROM accounts WHERE parentId IS NULL AND name = '银行卡') " +
                        "OR parentId IN (SELECT parentId FROM accounts WHERE parentId IS NOT NULL AND name IN ('借记卡','储蓄卡') " +
                        "GROUP BY parentId HAVING COUNT(DISTINCT name) = 2)"
                )
            }
        }
        /**
         * v8 → v9：v5.0.0 移除内置账户体系（builtIn）与账户级 supportInstallment，改为信用子类型（creditType）+ 分期默认期数（defaultTerm）。
         * 全量清理（破坏性，已确认）：老用户靠导出/导入恢复；重建 accounts 表去掉 builtIn/supportInstallment、新增 creditType/defaultTerm。
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM installments")
                db.execSQL("DELETE FROM repayments")
                db.execSQL("DELETE FROM records")
                db.execSQL("DELETE FROM categories")
                db.execSQL("DELETE FROM accounts WHERE parentId IS NOT NULL")
                db.execSQL("DELETE FROM accounts")
                db.execSQL("DROP TABLE accounts")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `accounts` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `parentId` INTEGER, " +
                        "`icon` TEXT NOT NULL, `colorHex` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `balance` INTEGER, " +
                        "`kind` TEXT NOT NULL, `dueDay` INTEGER NOT NULL, `creditType` TEXT NOT NULL, `defaultTerm` INTEGER, " +
                        "FOREIGN KEY(`parentId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_accounts_parentId` ON `accounts` (`parentId`)")
            }
        }

        /**
         * v9 → v10：v5.1.0 恢复收入类型，为存量用户补齐默认收入分类。
         * 只按「名称 + 类型」插入缺失项（幂等，不覆盖用户自建/改名的分类），不触碰任何账目数据，
         * 因此属**非破坏性迁移**，无需清库；records.type / categories.type 本就是无约束 TEXT，加枚举值不需要改表。
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                DefaultCategories.incomeDefaults.forEach { category ->
                    db.execSQL(
                        "INSERT INTO categories (name, icon, colorHex, type, sortOrder, enabled) " +
                            "SELECT ?, ?, ?, ?, ?, 1 WHERE NOT EXISTS (" +
                            "SELECT 1 FROM categories WHERE name = ? AND type = ?)",
                        arrayOf(
                            category.name,
                            category.icon,
                            category.colorHex,
                            category.type.name,
                            category.sortOrder,
                            category.name,
                            category.type.name
                        )
                    )
                }
            }
        }
        /**
         * v10 → v11：v5.2.0 引入「转账」记录类型（子账户转账与花呗还款统一记成转账）。
         *
         * 三步，全部**非破坏性**：
         * 1. `records` 增加可空列 `toAccountId`（转入账户），既有行保持 NULL；
         * 2. 按「名称 + 类型」幂等插入内置「转账」分类（不覆盖用户数据）；
         * 3. 把历史 `repayments` 回填为转账记录（来源 → 信用），使还款也出现在账单里；
         *    回填按「来源 + 目标 + 金额 + 时间」判重，可重复执行；转账不计收支统计，故不影响任何汇总数字。
         * `repayments` 表保留不删（下降级安全），v5.2.0 起代码不再读写它。
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE records ADD COLUMN toAccountId INTEGER")

                val transfer = DefaultCategories.transferCategory
                db.execSQL(
                    "INSERT INTO categories (name, icon, colorHex, type, sortOrder, enabled) " +
                        "SELECT ?, ?, ?, ?, ?, 1 WHERE NOT EXISTS (" +
                        "SELECT 1 FROM categories WHERE name = ? AND type = ?)",
                    arrayOf(
                        transfer.name,
                        transfer.icon,
                        transfer.colorHex,
                        transfer.type.name,
                        transfer.sortOrder,
                        transfer.name,
                        transfer.type.name
                    )
                )

                // 历史还款 → 转账记录（幂等：同来源/目标/金额/时间只回填一次）。
                // **必须过滤来源为空的行**（2026-09-11 合并前审计修复）：`repayments.sourceAccountId`
                // 可空且删除来源账户时被 `ON DELETE SET NULL` 置空，不过滤会写出 `accountId = NULL`
                // 的转账记录；而 TransferManager 对这类记录一律拒绝（「转账记录缺少转出账户」），
                // 账单页删除/编辑转账又全部委托给它 → 用户既删不掉也改不了（僵尸记录）。
                // 导入路径本来就有同样的保护（BackupManager 跳过两端解析不到的转账），此处与之对齐。
                db.execSQL(
                    "INSERT INTO records (type, amount, categoryId, recordTime, remark, createdAt, updatedAt, accountId, installmentId, toAccountId) " +
                        "SELECT 'TRANSFER', r.amount, " +
                        "(SELECT id FROM categories WHERE name = ? AND type = ?), " +
                        "r.recordTime, r.remark, r.createdAt, r.createdAt, r.sourceAccountId, NULL, r.creditAccountId " +
                        "FROM repayments r " +
                        "WHERE r.sourceAccountId IS NOT NULL AND NOT EXISTS (" +
                        "SELECT 1 FROM records x WHERE x.type = 'TRANSFER' " +
                        "AND x.accountId IS r.sourceAccountId AND x.toAccountId = r.creditAccountId " +
                        "AND x.amount = r.amount AND x.recordTime = r.recordTime)",
                    arrayOf(transfer.name, transfer.type.name)
                )
            }
        }

        /**
         * v11 → v12：信用账户增加「出账日」。
         *
         * 支付宝客服确认的花呗口径（2026-09-10，见 docs/archive/20260910-账单周期分析.md）：账单按**出账日**截断，
         * 出账日之前消费属本期账单、出账日当天及之后属下期账单，与还款日无关。本迁移只加一个可空列：
         * 存量账户 `billDay` 为空 → 归期退化为「按还款日划分」的旧口径，用户可在账户页补填出账日。
         * 纯增量、不改动任何账目数据。
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN billDay INTEGER")
            }
        }

        /**
         * v12 → v13：分期利息（手续费）。
         *
         * 支付宝客服 2026-09-10 确认：分期利息**按期收取**（每期应还 = 本金/期数 + 利息/期数），
         * 提前结清时已出账利息正常还清、未出账利息可能另有费用（以其页面为准）。
         * 本迁移只加一个默认 0 的列（存量分期视为免息），不改动任何账目数据。
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE installments ADD COLUMN feeAmount INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v13 → v14：信用额度（B3）+ 出账快照表（B4），两项同一次迁移（见 docs/20260912-需求提出-3.md 第四批）。
         *
         * **纯增量**：① `accounts` 只加一个**可空**列 `creditLimit`（存量账户为空 → 界面不显示额度行，
         * 与 v5.4.0 逐字一致）；② 新建 `statements` 表（历史期不回溯补，老账户退化为实时计算）。
         * 不改任何既有列、不重建表、不动账目数据。
         */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN creditLimit INTEGER")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `statements` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`creditAccountId` INTEGER NOT NULL, " +
                        "`periodEnd` INTEGER NOT NULL, " +
                        "`amountFen` INTEGER NOT NULL, " +
                        "`dueDay` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`creditAccountId`) REFERENCES `accounts`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_statements_creditAccountId_periodEnd` " +
                        "ON `statements` (`creditAccountId`, `periodEnd`)"
                )
            }
        }

        /**
         * v14 → v15：目标功能（2026-09-16 需求 2）。
         *
         * **纯增量**：新建 `goals`（目标）与 `goal_accounts`（目标↔账户多选关联）两张表，
         * 不改任何既有列、不重建表、不动账目数据。删除目标或账户时关联级联删除。
         */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `goals` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`note` TEXT, " +
                        "`kind` TEXT NOT NULL, " +
                        "`targetAmount` INTEGER, " +
                        "`baselineAmount` INTEGER NOT NULL, " +
                        "`includeExistingAmount` INTEGER NOT NULL, " +
                        "`periodType` TEXT NOT NULL, " +
                        "`periodDays` INTEGER NOT NULL, " +
                        "`startDate` INTEGER, " +
                        "`deadline` INTEGER, " +
                        "`includeCreditExpense` INTEGER NOT NULL, " +
                        "`remindEveryDays` INTEGER NOT NULL, " +
                        "`showOnLaunch` INTEGER NOT NULL, " +
                        "`completedAt` INTEGER, " +
                        "`sortOrder` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `goal_accounts` (" +
                        "`goalId` INTEGER NOT NULL, " +
                        "`accountId` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`goalId`, `accountId`), " +
                        "FOREIGN KEY(`goalId`) REFERENCES `goals`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE, " +
                        "FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_goal_accounts_accountId` " +
                        "ON `goal_accounts` (`accountId`)"
                )
            }
        }

        /**
         * v15 → v16：目标首页展示方式（2026-09-16 需求 3）。
         *
         * **纯增量**：给 `goals` 加一列 `displayMode`（枚举名，NOT NULL DEFAULT 'VALUE'）。
         * 存量目标一律取默认值「数值」，因此升级后首页展示与 v5.6.1 逐字一致；
         * 不重建表、不动任何既有列与账目数据。
         */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `goals` ADD COLUMN `displayMode` TEXT NOT NULL DEFAULT 'VALUE'"
                )
            }
        }

        /**
         * v16 → v17：`categories` 加「同 type 下同名唯一」的唯一索引（2026-09-18 用户决策）。
         *
         * 为什么必须先合并再建索引：存量库可能已经有同名分类（历史上手动新增/改名产生，全库无约束），
         * 直接建唯一索引会失败 → 应用起不来。三步都必须按顺序：
         * 1) 名称规范化（`trim`）：让「餐饮」与「餐饮 」这类只差空白的行进入同一分组；
         * 2) **同组账单改指保留行**（保留 `MIN(id)`，即最早创建的那条）——`records.categoryId` 是
         *    `ON DELETE RESTRICT` 外键，必须先改指再删，否则删除会被外键拒绝；
         *    此步**只改分类归属、不动任何金额与账单条数**；
         * 3) 删除重复分类行（保留下来的那条的图标/颜色/启用状态即为最终状态），再建唯一索引。
         *
         * 索引名必须与 Room 依据实体声明生成的名字逐字一致（`index_categories_type_name`）。
         * 彩排见 `scripts/migration-rehearsal/rehearse.py` 的 16→17（含重复分类样例）。
         */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 归一化字符集必须覆盖 Kotlin `String.trim()` 会去掉的真实输入：ASCII 空白
                // （tab/LF/VT/FF/CR/空格）+ NBSP(U+00A0) + 全角空格(U+3000)。SQLite 单参数 `trim()`
                // 只去 ASCII 空格，会让「餐饮　」（全角空格）逃过合并，与写库路径形成两种口径（2026-09-18 代码审查）。
                val blanks = "char(9) || char(10) || char(11) || char(12) || char(13) || char(32) || char(160) || char(12288)"
                db.execSQL("UPDATE categories SET name = trim(name, $blanks) WHERE name <> trim(name, $blanks)")
                db.execSQL(
                    "UPDATE records SET categoryId = (" +
                        "SELECT MIN(k.id) FROM categories k " +
                        "JOIN categories c ON c.id = records.categoryId " +
                        "WHERE k.type = c.type AND k.name = c.name) " +
                        "WHERE categoryId IN (SELECT id FROM categories " +
                        "WHERE id NOT IN (SELECT MIN(id) FROM categories GROUP BY type, name))"
                )
                db.execSQL("DELETE FROM categories WHERE id NOT IN (SELECT MIN(id) FROM categories GROUP BY type, name)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_type_name` ON `categories` (`type`, `name`)")
            }
        }

        /**
         * v17 → v18：**破坏性清理**（2026-09-24 用户确认走路线①，见 docs/20260924-需求分析.md 第五、六节）——
         * 信贷周期模型与分期整体下线，「信用 = 剩余待还」成为唯一口径：
         * 1) 删除 `repayments` / `statements` / `installments` 三张表（repayments 自 v5.2.0 起已退役，
         *    另两张是周期应还与分期计划的载体）；
         * 2) 重建 `accounts` 去掉 `dueDay` / `billDay` / `creditType` / `defaultTerm`（保留 `creditLimit`）；
         * 3) 重建 `records` 去掉 `installmentId`。
         *
         * **为什么不能用 `ALTER TABLE … DROP COLUMN`**：API 28 的 SQLite 是 3.22，DROP COLUMN 要 3.35+。
         *
         * **为什么不是标准的「建新表 → 复制 → 删旧 → 改名」**：`accounts` 自引用（parentId RESTRICT）
         * 且被 `goal_accounts`（CASCADE）引用，在 `foreign_keys=ON` 下 `DROP TABLE accounts`
         * 的隐式 DELETE 会先删父行、立刻被 RESTRICT 拒绝（已用真实 SQLite 3.45 复现）。
         * 因此先把 `accounts` / `goal_accounts` 的数据搬到**无约束临时表**，显式清空两张表，
         * 重建后再按「父行先、子行后」回填——不依赖 `ALTER TABLE RENAME` 在旧版 SQLite 上
         * 不重写外键引用的历史行为，也不依赖 CASCADE。
         *
         * **不可逆**：分期计划与出账快照在设备上永久消失，只能靠升级前的 v8 备份恢复；
         * 升级强提示见 `ui/AppRoot.kt`。彩排见 `scripts/migration-rehearsal/rehearse.py` 的 17 → 18。
         */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // ① 先删子表：三张表都是 accounts / records 的子表，删子表永远是外键安全的
                db.execSQL("DROP TABLE IF EXISTS `repayments`")
                db.execSQL("DROP TABLE IF EXISTS `statements`")
                db.execSQL("DROP TABLE IF EXISTS `installments`")

                // ② accounts：数据搬到临时表 → 清空 → 重建 → 回填（见上方注释）
                db.execSQL(
                    "CREATE TABLE `_accounts_tmp` AS SELECT id, name, parentId, icon, colorHex, " +
                        "sortOrder, balance, kind, creditLimit FROM `accounts`"
                )
                db.execSQL("CREATE TABLE `_goal_accounts_tmp` AS SELECT goalId, accountId FROM `goal_accounts`")
                // goal_accounts 显式清空：不依赖外键是否启用（关闭时 CASCADE 不会触发）
                db.execSQL("DELETE FROM `goal_accounts`")
                db.execSQL("DELETE FROM `accounts` WHERE parentId IS NOT NULL")
                db.execSQL("DELETE FROM `accounts`")
                db.execSQL("DROP TABLE `accounts`")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `accounts` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `parentId` INTEGER, " +
                        "`icon` TEXT NOT NULL, `colorHex` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `balance` INTEGER, " +
                        "`kind` TEXT NOT NULL, `creditLimit` INTEGER, " +
                        "FOREIGN KEY(`parentId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )"
                )
                // 父行先插、子行后插：自引用外键是即时约束，顺序反了会被拒
                db.execSQL(
                    "INSERT INTO `accounts` (id, name, parentId, icon, colorHex, sortOrder, balance, kind, creditLimit) " +
                        "SELECT id, name, parentId, icon, colorHex, sortOrder, balance, kind, creditLimit " +
                        "FROM `_accounts_tmp` ORDER BY parentId IS NOT NULL, id"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_accounts_parentId` ON `accounts` (`parentId`)")
                db.execSQL(
                    "INSERT INTO `goal_accounts` (goalId, accountId) " +
                        "SELECT goalId, accountId FROM `_goal_accounts_tmp`"
                )
                db.execSQL("DROP TABLE `_accounts_tmp`")
                db.execSQL("DROP TABLE `_goal_accounts_tmp`")

                // ③ records：去掉 installmentId（installments 已删；records 无自引用，标准重建即可）
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `records_new` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` INTEGER NOT NULL, " +
                        "`categoryId` INTEGER NOT NULL, `recordTime` INTEGER NOT NULL, `remark` TEXT, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `accountId` INTEGER, `toAccountId` INTEGER, " +
                        "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )"
                )
                db.execSQL(
                    "INSERT INTO `records_new` (id, type, amount, categoryId, recordTime, remark, createdAt, updatedAt, accountId, toAccountId) " +
                        "SELECT id, type, amount, categoryId, recordTime, remark, createdAt, updatedAt, accountId, toAccountId FROM `records`"
                )
                db.execSQL("DROP TABLE `records`")
                db.execSQL("ALTER TABLE `records_new` RENAME TO `records`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_records_categoryId` ON `records` (`categoryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_records_recordTime` ON `records` (`recordTime`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_records_accountId` ON `records` (`accountId`)")
            }
        }

        /**
         * v18 → v19：新增 `pending_bills`（待确认账单，2026-10-06 批次 24）。
         *
         * **纯增量、只加表**：不动任何既有表与数据，没有破坏性清理。
         * 唯一索引 `index_pending_bills_dedupKey` 是「同一通知不重复入草稿」的硬保证（R3）：
         * 应用重启、同通知多次回调都靠它兜底，内存判重不算数。
         * **无外键**（D13）：草稿引用的账户 / 分类可能在确认前被删除，加 FK 会把删除挡住；
         * 确认入账时按 id 复核存在性。
         * 彩排见 `scripts/migration-rehearsal/rehearse.py` 的 18 → 19。
         */
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `pending_bills` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sourcePackage` TEXT NOT NULL, " +
                        "`rawText` TEXT NOT NULL, " +
                        "`amountFen` INTEGER NOT NULL, " +
                        "`type` TEXT NOT NULL, " +
                        "`categoryId` INTEGER, " +
                        "`accountId` INTEGER, " +
                        "`recordTime` INTEGER NOT NULL, " +
                        "`remark` TEXT, " +
                        "`dedupKey` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_pending_bills_dedupKey` " +
                        "ON `pending_bills` (`dedupKey`)"
                )
            }
        }

        /**
         * v19 → v20（2026-10-09 批次 26「转账入待确认账单」）：给 pending_bills 加一列**转入账户**。
         *
         * 为什么必须加列：转账要区分转出 / 转入两端，草稿表原本只有 `accountId`（现在语义为转出）。
         * 增量迁移：只 ALTER 加可空列，**不动任何既有数据**；两列都不加外键（D13）。
         * 彩排见 scripts/migration-rehearsal/rehearse.py 的 19 → 20。
         */
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `pending_bills` ADD COLUMN `toAccountId` INTEGER")
            }
        }

        /**
         * v20 → v21（2026-10-09 批次 27）：通知诊断从 DataStore 的 JSON 字符串改存 Room（用户拍板方案乙）。
         *
         * 为什么：原先每次追加都要整段 `parse → encode`，且与用户偏好**共用同一个 DataStore 文件**
         * ⇒ 通知密集时会重写偏好文件并触发全应用 `preferences` 流（首页 / 账单 / 统计 / 记录页重算）。
         * 改表后按行增删、只影响被写的行。纯增量：两张新表 + 一个索引，不动既有数据；
         * 旧的 DataStore key 由启动时一次性清理（见 UserPreferencesStorage 的清理方法）。
         * 彩排见 scripts/migration-rehearsal/rehearse.py 的 20 → 21。
         */
        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS notification_diagnostics (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, occurredAt INTEGER NOT NULL, packageName TEXT NOT NULL, label TEXT NOT NULL, reason TEXT NOT NULL, title TEXT, text TEXT, amountFen INTEGER, type TEXT)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_notification_diagnostics_occurredAt ON notification_diagnostics (occurredAt)")
                db.execSQL("CREATE TABLE IF NOT EXISTS notification_unknown_sources (packageName TEXT NOT NULL, count INTEGER NOT NULL, lastSeen INTEGER NOT NULL, PRIMARY KEY(packageName))")
            }
        }

        /**
         * v21 → v22（2026-10-10 批次 28 / R1）：跨来源同笔合并。
         *
         * 为什么：一次付款可能同时来两条通知（支付 App + 发卡行），旧 dedupKey（来源 + 通知 + 文本）
         * 判不出同一笔 ⇒ 两条草稿。新增可空列 `mergedIntoId`：子行指向主行，列表与确认只处理主行（= NULL），
         * 子行只作原文证据。**纯增量**，既有行该列为 NULL，不动任何数据。
         * 彩排见 scripts/migration-rehearsal/rehearse.py 的 21 → 22。
         */
        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `pending_bills` ADD COLUMN `mergedIntoId` INTEGER")
            }
        }

        /**
         * v22 → v23（2026-10-10 批次 28 / R3）：来源学习转正。
         *
         * 为什么：来源准入不再靠写死的包名白名单，而由「安装清单归类 + 学习转正」决定，
         * 学习信号就是这张表——新增 `parsedCount`（累计解析成功次数）与 `strongSignal`（是否见过金融通道）。
         * **纯增量**：两条 ALTER 加 `NOT NULL DEFAULT 0` 的列，存量行取 0（= 还没有学习样本）。
         * 彩排见 scripts/migration-rehearsal/rehearse.py 的 22 → 23。
         */
        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `notification_unknown_sources` ADD COLUMN `parsedCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `notification_unknown_sources` ADD COLUMN `strongSignal` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v23 → v24：目标 ↔ 分类关联表（2026-10-17 批次 29 / R2 二期「分类预算」）。
         *
         * **纯增量**：新建 `goal_categories`（复合主键 + 两个 CASCADE 外键 + categoryId 索引），
         * 与 v15 的 `goal_accounts` 完全对称。存量目标**没有任何关联行** ⇒ 统计范围仍是「不限分类」，
         * 升级后预算的已用 / 进度与改动前逐字一致；不重建任何既有表、不动一分钱账目。
         *
         * 彩排见 scripts/migration-rehearsal/rehearse.py 的 23 → 24。
         */
        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `goal_categories` (" +
                        "`goalId` INTEGER NOT NULL, " +
                        "`categoryId` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`goalId`, `categoryId`), " +
                        "FOREIGN KEY(`goalId`) REFERENCES `goals`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE, " +
                        "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_goal_categories_categoryId` " +
                        "ON `goal_categories` (`categoryId`)"
                )
            }
        }

        /**
         * v24 → v25：标签与「账单 ↔ 标签」关联表（2026-10-17 批次 29 / R2 二期「标签统计」）。
         *
         * **纯增量**：新建 `tags`（名称唯一索引）与 `record_tags`（复合主键 + 两个 CASCADE 外键 +
         * tagId 索引）。没有账单会被打标 ⇒ 升级后所有账单「无标签」，统计页标签维度为空，
         * 账目金额与既有口径逐字不变。
         *
         * 彩排见 scripts/migration-rehearsal/rehearse.py 的 24 → 25。
         */
        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tags` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`colorHex` TEXT NOT NULL, " +
                        "`sortOrder` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_name` ON `tags` (`name`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `record_tags` (" +
                        "`recordId` INTEGER NOT NULL, " +
                        "`tagId` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`recordId`, `tagId`), " +
                        "FOREIGN KEY(`recordId`) REFERENCES `records`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE, " +
                        "FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_record_tags_tagId` ON `record_tags` (`tagId`)")
            }
        }
/**
         * v25 → v26：暂存账单表（2026-12-03 批次 39 / R5）。
         *
         * **纯增量**：新建 `suspended_bills`（dedupKey 唯一索引 + recordTime 索引，无外键）。
         * 升级后表为空 ⇒ 所有既有口径（余额 / 统计 / 预算 / 目标 / 报表）逐字不变，
         * 只有之后「确认添加失败」的账单才会写进来。
         *
         * 彩排见 scripts/migration-rehearsal/rehearse.py 的 25 → 26。
         */
        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `suspended_bills` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sourcePackage` TEXT, " +
                        "`rawText` TEXT, " +
                        "`amountFen` INTEGER NOT NULL, " +
                        "`type` TEXT NOT NULL, " +
                        "`categoryId` INTEGER, " +
                        "`accountId` INTEGER, " +
                        "`toAccountId` INTEGER, " +
                        "`recordTime` INTEGER NOT NULL, " +
                        "`remark` TEXT, " +
                        "`reason` TEXT NOT NULL, " +
                        "`dedupKey` TEXT, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_suspended_bills_dedupKey` ON `suspended_bills` (`dedupKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_suspended_bills_recordTime` ON `suspended_bills` (`recordTime`)")
            }
        }
    }
}

