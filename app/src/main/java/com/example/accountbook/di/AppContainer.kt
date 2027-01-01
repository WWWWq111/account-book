package com.example.accountbook.di

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import com.example.accountbook.BuildConfig
import com.example.accountbook.data.backup.BackupManager
import com.example.accountbook.data.local.AppDatabase
import com.example.accountbook.data.local.RoomTransactionRunner
import com.example.accountbook.data.notification.NotificationSourceGate
import com.example.accountbook.data.preferences.NotificationDiagnosticsStore
import com.example.accountbook.data.preferences.RoomNotificationDiagnosticsStore
import com.example.accountbook.data.preferences.UserPreferencesRepository
import com.example.accountbook.data.repository.AccountRepository
import com.example.accountbook.data.repository.CategoryRepository
import com.example.accountbook.data.repository.GoalRepository
import com.example.accountbook.data.repository.PendingBillRepository
import com.example.accountbook.data.repository.SuspendedBillRepository
import com.example.accountbook.data.repository.ExclusionRuleRepository
import com.example.accountbook.data.local.ExclusionRuleDatabase
import com.example.accountbook.data.repository.RecordRepository
import com.example.accountbook.data.repository.TagRepository
import com.example.accountbook.data.update.UpdateChecker
import com.example.accountbook.data.update.UpdateManager
import com.example.accountbook.domain.usecase.AccountDeleter
import com.example.accountbook.domain.usecase.CategoryDeleter
import com.example.accountbook.domain.usecase.GoalReachNotifier
import com.example.accountbook.domain.usecase.RecordDeleter
import com.example.accountbook.domain.usecase.RecordWriter
import com.example.accountbook.domain.usecase.TransferManager
import com.example.accountbook.util.DefaultCategories
import com.example.accountbook.domain.usecase.GoalReached
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 手动依赖注入容器。项目规模较小，暂不引入 Hilt。
 */
class AppContainer(context: Context) {

    /**
     * 打开数据库**之前**本机是否已有账本文件（2026-09-24 批次 17）。
     *
     * 用途：区分「升级」与「全新安装」——信用彻底简化的破坏性清理强提示只在**升级**时弹一次，
     * 全新安装没有可被删除的历史数据，弹「已删除分期与出账快照」是误导。
     * 必须在 [AppDatabase.getInstance] 之前取（打开会触发迁移，迁移后旧库文件当然一直存在）。
     */
    val hadExistingDatabase: Boolean = context.getDatabasePath(AppDatabase.DATABASE_NAME).exists()

    private val database = AppDatabase.getInstance(context)

    val recordRepository = RecordRepository(database.recordDao())
    val categoryRepository = CategoryRepository(database.categoryDao())
    val accountRepository = AccountRepository(database.accountDao())

    /** 待确认账单（2026-10-06 批次 24）：通知解析出的草稿，只读写 pending_bills，**不碰 records / 余额** */
    val pendingBillRepository = PendingBillRepository(database.pendingBillDao())

    /** 暂存账单（2026-12-03 批次 39 / R5）：确认添加失败的单条账单；只读写 suspended_bills，不碰 records / 余额 */
    val suspendedBillRepository = SuspendedBillRepository(database.suspendedBillDao())
    /**
     * 排除清单（2026-12-06 存储重构）：独立 Room 库 exclusion_rules.db。
     * 不并进主库：规则由通知内容推导（含证据片段），主库在自动备份白名单里，并库会扩大隐私偏差；
     * 独立库 + sourcePackage 索引后，判定只查本包的行，条数不再需要上限。
     */
    val exclusionRuleRepository = ExclusionRuleRepository(ExclusionRuleDatabase.getInstance(context))

    /**
     * 正在编辑的待确认账单 id（2026-10-06 批次 24 / R6，**批次 25 / D1 修订**）：
     * 非空 = 编辑层已打开。确认弹窗**不再因此让位**（D6 修订：允许并存，编辑层必须完整覆盖其上，
     * 见 `docs/20261006-需求分析.md` §9.15）；由 `PendingBillsReviewHost` 打开 / 关闭编辑层时设置。
     */
    val pendingBillEditId = MutableStateFlow<Long?>(null)

    /** 目标 / 计划（2026-09-16 需求 2） */
    val goalRepository = GoalRepository(database.goalDao())

    /** 标签（2026-10-17 批次 29 / R2 二期「标签统计」，DB v25）：标签本体 + 账单关联 */
    val tagRepository = TagRepository(database.tagDao())

    /** 事务执行器：转账/还款的多表写入 + 余额联动必须整体成功或整体回滚 */
    val transactionRunner = RoomTransactionRunner(database)
    val categoryDeleter = CategoryDeleter(categoryRepository, recordRepository, transactionRunner)
    val accountDeleter = AccountDeleter(accountRepository, recordRepository, transactionRunner)
    val transferManager = TransferManager(accountRepository, recordRepository, categoryRepository, transactionRunner)
    // 删除路径的多步写（改余额 + 删记录）也必须同一事务，否则中途失败会留下「账单解释不了的余额」
    val recordDeleter = RecordDeleter(
        recordRepository, accountRepository, transferManager, transactionRunner
    )
    // 写入路径与删除路径同口径：写记录 + 改余额在同一事务内完成（2026-10-06 批次 24 / R7、D11）
    val recordWriter = RecordWriter(recordRepository, accountRepository, transactionRunner, tagRepository)
    val preferencesRepository = UserPreferencesRepository(context)

    /**
     * 通知诊断读写端口（2026-10-09 批次 27 / 用户拍板方案乙）：**按行存 Room**。
     *
     * 为什么不再用偏好 DataStore：诊断与用户偏好共用同一个文件，每条通知一次「读全量 → 改 → 写全量」
     * 会重写偏好文件并唤醒全应用 preferences 流（首页 / 账单 / 统计 / 记录页重算）。
     */
    val notificationDiagnosticsStore: NotificationDiagnosticsStore =
        RoomNotificationDiagnosticsStore(database.notificationDiagnosticDao())

    /**
     * 来源准入（2026-10-10 批次 28 / R3）：来源不再靠写死的包名白名单，而由「内置名单 + 安装清单归类 +
     * 学习转正 + 用户纠错开关」共同决定；未可信来源的观察数据（包名 / 次数 / 解析成功次数 / 通道信号）
     * 写进来源观察表，**正式版也写**——它是功能数据，不是诊断附属物。
     */
    val notificationSourceGate = NotificationSourceGate(
        context = context,
        diagnosticsStore = notificationDiagnosticsStore
    )

    /** 账单保存后的目标达成检查（2026-09-16）：支出查消费上限、收入查攒钱目标 */
    val goalReachNotifier = GoalReachNotifier(goalRepository, preferencesRepository)

    /** 一次性「目标达成」弹窗事件：记账页写入，AppRoot 展示后清空 */
    val pendingGoalReached = MutableStateFlow<List<GoalReached>>(emptyList())
    val backupManager: BackupManager = BackupManager
    val updateManager = UpdateManager(
        context = context,
        preferencesRepository = preferencesRepository,
        checker = UpdateChecker(
            jsonUrls = UpdateManager.DEFAULT_JSON_URLS,
            localVersionCode = installedVersionCode(context)
        )
    )

    /** 以「系统已安装版本」为更新判定基准（覆盖安装后进程残留旧代码也能正确判定已是最新） */
    private fun installedVersionCode(context: Context): Int = runCatching {
        PackageInfoCompat.getLongVersionCode(
            context.packageManager.getPackageInfo(context.packageName, 0)
        ).toInt()
    }.getOrDefault(BuildConfig.VERSION_CODE)

    /** 首次启动写入默认分类 */
    suspend fun seedDefaultCategories() {
        if (categoryRepository.count() == 0L) {
            DefaultCategories.all.forEach { categoryRepository.insert(it) }
        }
    }
}
