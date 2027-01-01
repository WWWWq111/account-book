package com.example.accountbook.data.preferences

import com.example.accountbook.domain.model.*
import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.accountbook.domain.usecase.GoalNotificationPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.LocalDate

/**
 * 用户设置 DataStore。
 *
 * 2026-09-11 排查修复：加 [ReplaceFileCorruptionHandler] —— 文件损坏（写一半退出/被外部改坏）时
 * 直接替换为空设置继续跑，而不是让读取链一路抛异常（旧实现会让主题/设置读取崩溃或整屏空白）。
 * 配合 [UserPreferencesRepository.preferences] 里的 IOException 兜底，双保险。
 */
private val Context.dataStore by preferencesDataStore(
    name = "user_preferences",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/** 深色模式选项 */
object DarkModeOption {
    const val SYSTEM = "SYSTEM"
    const val LIGHT = "LIGHT"
    const val DARK = "DARK"

    fun label(value: String): String = when (value) {
        LIGHT -> "浅色"
        DARK -> "深色"
        else -> "跟随系统"
    }
}

/** 用户设置快照 */
data class UserPreferences(
    val darkMode: String = DarkModeOption.SYSTEM,
    /** 上次检查更新的时间戳（毫秒），用于启动时每日一次检查 */
    val lastUpdateCheckMillis: Long? = null,
    /**
     * DeepSeek API Key（Keystore 加密存储，仅用于查询账户余额）。
     * 解密失败时为空串，此时必须看 [apiKeyDecryptFailed] 才能区分「没填」与「解密失败」。
     */
    val deepSeekApiKey: String = "",
    /**
     * API Key 解密失败（2026-09-11 排查修复）。
     *
     * 系统密钥（Keystore 别名）被清除或变更后，旧密文无法解密：此时 [deepSeekApiKey] 为空，
     * 但**密文保留在 DataStore 中不被覆盖**（读取路径从不写回），界面据此提示用户重新填写。
     * 旧实现失败即返回空串，用户无法区分「没填」与「解密失败」，一旦再保存就用新密钥覆盖旧密文，
     * 原 Key 永久丢失且无任何提示。
     */
    val apiKeyDecryptFailed: Boolean = false,
    /**
     * 到期提醒开关（2026-09-13 第三批 A4）：关闭后首页/账户页不再出现任何到期提示条。
     * 存 DataStore 而非数据库——它是**偏好**，不进备份、不参与任何金额口径。
     */
    val dueReminderEnabled: Boolean = true,
    /** 用户关闭提醒的日期（yyyy-MM-dd）：与今天不同则视为「今天还没关过」 */
    val dismissedReminderDate: String? = null,
    /** 该日被关闭的提醒 key（跨天自动失效，不需要清理任务） */
    val dismissedReminderKeys: Set<String> = emptySet(),
    /**
     * 可用额度显示开关（2026-09-13 第四批 B3 追加需求）：与到期提醒一样由用户自己决定开不开。
     * 关掉后账户页与信用详情都不再显示「可用额度」行；额度本身仍在库里，不影响任何金额。
     * 存 DataStore 而非数据库——它是**偏好**，不进备份、不参与任何金额口径。
     */
    val creditLimitEnabled: Boolean = true,
    /**
     * 「信用彻底简化」升级强提示是否已确认（2026-09-24 批次 17，破坏性清理的强制告知）。
     *
     * DB v17→v18 会删除分期计划与出账快照等历史结构数据且不可恢复，因此首次启动（或升级后
     * 首次进入）必须弹一次不可忽略的说明，用户确认后这里置 true，不再打扰。
     * 存 DataStore 而非数据库——它是本机偏好，不进备份；**不能**用 DB 版本推导，
     * 因为升级后 DB 已变成 18，无从知道用户是否看过提示。
     */
    val creditSimplificationNoticeShown: Boolean = false,
    /**
     * 目标功能总开关（2026-09-16 需求 2）：关闭后首页目标卡与设置页入口隐藏，
     * **数据保留**、不影响任何金额（与可用额度同一套「只影响显示」口径）。
     */
    val goalEnabled: Boolean = true,
    /**
     * 启动时展示目标概览（2026-09-16 需求 2 / D4-a）：冷启动后每天第一次弹出一次，
     * 只列「参与概览」的进行中目标；默认关（弹窗需用户主动开启）。
     */
    val goalLaunchSummaryEnabled: Boolean = false,
    /** 上次展示启动目标概览的日期（yyyy-MM-dd）：同一天不重复弹（D4-a） */
    val goalLaunchShownDate: String? = null,
    /**
     * 已提示过的目标达成去重键（2026-09-16）：攒钱 `savings:{id}`、消费上限 `cap:{id}:{周期起点}`。
     * 存 DataStore 而非数据库——它是偏好，不进备份。攒钱键在进度掉回目标以下时被清除，
     * 从而支持「恢复进行中后不再立刻自动完成，掉回目标以下再达成才重新提示」。
     */
    val goalNotifiedKeys: Set<String> = emptySet(),
    /**
     * DeepSeek 功能开关（2026-09-18 批次 12；2026-11-27 批次 37 / B1、B6 调整）：
     * 关闭后设置页隐藏整个「DeepSeek API」分区，**不删除已保存的 Key 与余额快照**
     * （与「目标 / 可用额度」同一套「只影响显示」口径）。
     *
     * - 开关位置：从「功能开关」弹窗移进设置页「实验性」分区（它是外部 API、非记账功能，
     *   不该和「到期提醒 / 可用额度」这类界面开关并列）。
     * - **默认关**：只有显式打开并填写 Key 才会联网；老用户已保存的值不受影响（只改默认值，不改已存值）。
     */
    val deepSeekEnabled: Boolean = false,
    /**
     * DeepSeek 余额快照（2026-09-18 批次 12，D4）：**本机观测值**，用于估算消耗。
     * JSON 数组，裁剪策略见 `DeepSeekUsage`（最多 60 条 / 最近 90 天）；**不进备份、不动 Room**。
     */
    val deepSeekBalanceSnapshots: String = "[]",
    /**
     * 首页轮播卡片（2026-09-23 批次 15 / 阶段 2，D2）：**有序**的卡片 id JSON 数组，
     * 默认 `["BALANCE","GOAL"]`。解析口径见 `HomeCarouselConfig.parseCards`
     * （去重 / 丢弃未知 id / 上限 5 张 / 全部无效时复位默认，不许白屏）。
     * 存 DataStore 而非数据库——它是**偏好**，不进备份、不参与任何金额口径（D8）。
     */
    val homeCarouselCards: String = HomeCarouselConfig.DEFAULT_CARDS_JSON,
    /**
     * 首页汇总卡的「金额统计」配置（2026-10-17 批次 29 / R4 轻档）：JSON 数组，
     * 元素 = 统计项 id + 展示名；解析与上限见 [HomeSummaryConfig]（最多 4 项、空则复位默认）。
     * 存 DataStore 而非数据库——它是偏好，不进备份、不参与任何金额口径。
     */
    val homeSummaryStats: String = HomeSummaryConfig.DEFAULT_JSON,
    /**
     * 旧版「自定义统计项」迁移提示是否待展示（2026-11-27 批次 37 / B7）。
     *
     * true = 配置里还有旧自定义项、且从没提示过 → 设置页提示一次后由
     * [UserPreferencesRepository.markHomeSummaryMigrationNoticed] 置位，不再出现。
     * 迁移本身在解析配置时完成（映射到最接近的预设），不依赖这个标记。
     */
    val homeSummaryMigrationPending: Boolean = false,
    /**
     * 迁移时**被合并掉**的旧自定义项条数（2026-11-27 批次 37 / B7）。
     *
     * 两条旧项映射到同一预设时汇总卡只能留一项，一次性的迁移提示要据此说明「合并了几项」，
     * 不能让用户少看一项却以为全部保留了（硬规则④：不许静默丢弃）。
     */
    val homeSummaryMergedCount: Int = 0,
    /**
     * 记账页账户选择器里被隐藏的账户 id 集合（2026-09-24 批次 17 R5 / D8）。
     *
     * **只影响记账页的账户选择列表**：账户页 / 账户管理页 / 统计页照旧展示全部账户；
     * 存 DataStore 而非数据库——它是偏好，不进备份、不参与任何金额口径。
     * 旧安装缺 key → 空集（全部显示），行为不变；编码/解码见 [encodeHiddenAccountIds] / [decodeHiddenAccountIds]。
     */
    val hiddenAccountIds: Set<Long> = emptySet(),
    /**
     * 通知栏记账开关（2026-10-06 批次 24 / R1、D8）：**默认关**，用户显式开启 + 手动授权后才生效。
     * 关闭时监听服务收到通知直接丢弃（**不清空**已有待确认账单）。
     * 存 DataStore 而非数据库——它是偏好，不进备份、不参与任何金额口径。
     */
    val notificationBillEnabled: Boolean = false,
    /**
     * 排除清单子开关（2026-10-17 批次 29 / R1）：**默认关**，属于「通知栏记账」的子功能。
     *
     * 关闭时：待确认弹窗不显示「排除」按钮、左滑也不出现「移入排除清单」，监听服务不做排除过滤。
     * 已有排除清单**保留**（只是不生效）——与「开关关闭不清空已有待确认账单」同一口径。
     * 存 DataStore 而非数据库——它是偏好，不进备份、不参与任何金额口径。
     */
    val notificationExclusionEnabled: Boolean = false,
    /**
     * 排除清单（2026-10-17 批次 29 / R1）：JSON 数组，模型与解析见 [NotificationExclusion]。
     *
     * 由**通知内容**推导而来（归一化模板 + 截断证据片段，**不含整条原文**），只存本机：
     * 不进应用内导出 / 备份，也不在 Android 自动备份白名单里（`backup_rules.xml` 只含主库）。
     */
    val notificationExclusionRules: String = NotificationExclusion.DEFAULT_RULES_JSON,
    /**
     * 排除特征自动学习的水位（2026-12-03 批次 39 / R2）：yyyy-MM-dd 与毫秒时间戳。
     *
     * 只用来保证「每天最多自动学一次」；用户当天没打开应用就顺延到下次打开（不引 WorkManager）。
     * 存 DataStore，不进备份。
     */
    val lastExclusionLearnDate: String = "",
    /**
     * 未读的新功能红点 id（2026-12-03 批次 39 / R4）。
     *
     * id 由 [com.example.accountbook.ui.badge.NewFeatureRegistry] 定义；只存「已登记且未读」的 id，
     * 功能下线后读侧会按注册表过滤掉。存 DataStore，**不进备份**、不跨设备。
     */
    val pendingFeatureDots: Set<String> = emptySet(),
    /**
     * 上次启动时的应用版本（基础版本号，不含 `-beta`，2026-12-03 批次 39 / R4）。
     *
     * 空 = 首次安装：视为已有功能全部已读，不给任何入口标点。
     */
    val lastSeenVersion: String = "",
    /**
     * 选择列表图标显示三态（2026-09-24 批次 17 R7）：只图标 / 只文字 / 图标+文字（默认）。
     * **作用范围 6 处**：① 记账页账户选择列表；② 记账页分类选择 chip（含转账转入）；
     * ③ 账单页分类筛选；④ 编辑目标弹窗的账户选择（统计账户范围 / 关联账户）；
     * ⑤ 还款弹窗「还款来源」；⑥ 设置页「图标显示」弹窗的三个示例 chip 本身。
     * 图标按钮与纯展示不受控。
     *
     * 2026-11-27 批次 37 / B6：设置入口从「功能开关」弹窗独立成「显示与提醒 → 图标显示」弹窗
     * （三选一不是开关，与草稿+整组落库的功能开关不同批），值对象本身不变。
     * 存 DataStore，不进备份。旧安装缺 key → [IconDisplayMode.DEFAULT]，行为不变。
     */
    val iconDisplayMode: IconDisplayMode = IconDisplayMode.DEFAULT,
    /**
     * 待确认账单的预设记忆（2026-10-17 批次 33 / D9）：来源包名 → 上次入账用的账户 id。
     * 存 DataStore，不进备份；旧安装缺 key → 空表（等于不预设，行为不变）。
     */
    val billPresetAccount: Map<String, Long> = emptyMap(),
    /** 同上：来源包名 + 归一化商户 → 上次入账用的分类 id */
    val billPresetCategory: Map<String, Long> = emptyMap(),
    /** 上次导出备份的时间（2026-10-22 批次 35 / N2）；null = 从未导出过 */
    val lastExportAtMillis: Long? = null,
    /**
     * 通知监听服务**最后一次被系统接上**的时间戳（2026-11-11 批次 36 / R1）；null = 从来没连上过。
     *
     * 为什么存：此前「监听服务连接」只有一个进程内静态标志，进程一重启就归零，
     * 于是「系统从来没绑过本应用」和「刚刚被杀了」在界面上无法区分（2026-11-11 真机反馈：
     * 正式版重启后一直显示未连接，重试也无效，但测试版正常）。
     * **只存时间戳，不存任何通知内容**；存 DataStore 而非数据库——它是本机观测值，不进备份。
     */
    val lastListenerConnectedAtMillis: Long? = null,
    /** 同上：最后**断开**的时间戳（只在 [lastListenerConnectedAtMillis] 之后有意义） */
    val lastListenerDisconnectedAtMillis: Long? = null
)

/**
 * 隐藏账户集合编码（纯逻辑，便于单测）：账户 id → 字符串集合。
 * 只保留正数 id；0 / 负数不是合法账户主键，直接丢弃。
 */
fun encodeHiddenAccountIds(ids: Set<Long>): Set<String> =
    ids.filter { it > 0L }.map { it.toString() }.toSet()

/**
 * 隐藏账户集合解码（纯逻辑，便于单测）：只保留能解析为正数的项。
 * 隐藏集合是纯显示偏好，脏值（手改 / 旧版本遗留）静默丢弃即可——不影响任何金额，也不会被展示。
 */
fun decodeHiddenAccountIds(raw: Set<String>): Set<Long> =
    raw.mapNotNull { it.toLongOrNull() }.filter { it > 0L }.toSet()

/** 取「今天」被关闭的提醒 key：日期对不上就当作没关过（跨天自然重新提醒） */
fun UserPreferences.dismissedReminderKeysOn(today: LocalDate): Set<String> =
    if (dismissedReminderDate == today.toString()) dismissedReminderKeys else emptySet()

/**
 * 更新检查频率控制所需的最小设置读写接口。
 *
 * 抽成接口是为了让 `UpdateManager` 的「每日一次」判定能在 JVM 单测里注入假实现
 * （真实现走 DataStore，JVM 单测拿不到 Android Context，无法构造）。
 */
interface UpdateCheckPreferences {
    suspend fun lastUpdateCheckMillis(): Long?
    suspend fun setLastUpdateCheckMillis(millis: Long)
}

/**
 * 存储态 API Key 的解析（密文前缀 + 解密失败标记）。
 * 抽成不依赖 Context 的纯逻辑，便于单测用「假解密器」触发失败分支。
 */
internal object StoredApiKey {

    /** 密文前缀标记：用于区分加密值与遗留明文值 */
    const val ENC_PREFIX = "enc:v1:"

    /** 解析结果：[value] 为明文（失败时为空串），[failed] 表示密文无法解密 */
    data class Resolved(val value: String, val failed: Boolean)

    /**
     * 解析存储值：加密值解密返回明文，遗留明文值直接返回。
     *
     * 解密失败（Keystore 密钥被清除/变更）时返回空明文 + failed=true ——
     * 本函数不写回任何东西，**密文保持原样**，失败状态由 [UserPreferences.apiKeyDecryptFailed] 对外暴露。
     */
    fun resolve(raw: String?, decrypt: (String) -> String = ApiKeyCipher::decrypt): Resolved {
        if (raw.isNullOrEmpty()) return Resolved("", false)
        if (!raw.startsWith(ENC_PREFIX)) return Resolved(raw, false)
        return runCatching { Resolved(decrypt(raw.removePrefix(ENC_PREFIX)), false) }
            .getOrElse { Resolved("", true) }
    }

    /** 加密为带前缀的存储值 */
    fun encrypt(plainText: String): String = ENC_PREFIX + ApiKeyCipher.encrypt(plainText)
}

/** DataStore 设置仓库 */
class UserPreferencesRepository(private val context: Context) :
    UpdateCheckPreferences,
    GoalNotificationPreferences {

    private object Keys {
        val DARK_MODE = stringPreferencesKey("dark_mode")
        val LAST_UPDATE_CHECK = longPreferencesKey("last_update_check")
        val DEEPSEEK_API_KEY = stringPreferencesKey("deepseek_api_key")
        val DUE_REMINDER_ENABLED = booleanPreferencesKey("due_reminder_enabled")
        val DISMISSED_REMINDER_DATE = stringPreferencesKey("dismissed_reminder_date")
        val DISMISSED_REMINDER_KEYS = stringSetPreferencesKey("dismissed_reminder_keys")
        val CREDIT_LIMIT_ENABLED = booleanPreferencesKey("credit_limit_enabled")
        val CREDIT_SIMPLIFICATION_NOTICE_SHOWN = booleanPreferencesKey("credit_simplification_notice_shown")
        val GOAL_ENABLED = booleanPreferencesKey("goal_enabled")
        val GOAL_LAUNCH_SUMMARY_ENABLED = booleanPreferencesKey("goal_launch_summary_enabled")
        val GOAL_LAUNCH_SHOWN_DATE = stringPreferencesKey("goal_launch_shown_date")
        val GOAL_NOTIFIED_KEYS = stringSetPreferencesKey("goal_notified_keys")
        val DEEPSEEK_ENABLED = booleanPreferencesKey("deepseek_enabled")

        // 通知栏记账开关（2026-10-06 批次 24）：旧安装无此 key → false（默认关，行为不变）
        val NOTIFICATION_BILL_ENABLED = booleanPreferencesKey("notification_bill_enabled")

        // 排除清单子开关 + 排除清单（2026-10-17 批次 29 / R1）：旧安装无 key → 关闭 / 空清单，行为不变
        val NOTIFICATION_EXCLUSION_ENABLED = booleanPreferencesKey("notification_exclusion_enabled")
        val NOTIFICATION_EXCLUSION_RULES = stringPreferencesKey("notification_exclusion_rules")
        val LAST_EXCLUSION_LEARN_DATE = stringPreferencesKey("last_exclusion_learn_date")
        val LAST_EXCLUSION_LEARN_AT = longPreferencesKey("last_exclusion_learn_at")

        // 新功能红点（2026-12-03 批次 39 / R4）：只影响显示，不进备份
        val PENDING_FEATURE_DOTS = stringSetPreferencesKey("pending_feature_dots")
        val LAST_SEEN_VERSION = stringPreferencesKey("last_seen_version")
        val DEEPSEEK_BALANCE_SNAPSHOTS = stringPreferencesKey("deepseek_balance_snapshots")

        // 通知诊断（2026-10-06 批次 24 追加）：JSON 文本，只存本机、不进备份；
        // 刻意放 DataStore 而不是 Room —— backup_rules.xml 的自动备份白名单只有 account_book.db，
        // DataStore 不在其中，诊断原文因此不会被系统云备份带走
        val NOTIFICATION_DIAGNOSTICS = stringPreferencesKey("notification_diagnostics")

        // 首页轮播（2026-09-23 批次 15 / 阶段 2；批次 17 R3 起只剩卡片列表）：与其它「只影响显示」的偏好同一层，不进备份
        val HOME_CAROUSEL_CARDS = stringPreferencesKey("home_carousel_cards")

        // 首页金额统计（2026-10-17 批次 29 / R4 轻档）：旧安装无此 key → 现状四项，行为不变
        val HOME_SUMMARY_STATS = stringPreferencesKey("home_summary_stats")

        // 旧自定义统计项迁移提示是否已展示（2026-11-27 批次 37 / B7）：无此 key → 未提示
        val HOME_SUMMARY_MIGRATION_NOTICE = booleanPreferencesKey("home_summary_migration_notice")

        // 上次导出备份的时间（2026-10-22 批次 35 / N2）：用于「多久没备份」提醒；不进备份、不进云备份
        val LAST_EXPORT_AT = longPreferencesKey("last_export_at")

        // 监听服务连上 / 断开的时间戳（2026-11-11 批次 36 / R1）：只存时间，不存通知内容；
        // 旧安装无 key → null（= 从未记录），界面显示「从未连接过」，行为不倒退
        val LAST_LISTENER_CONNECTED_AT = longPreferencesKey("last_listener_connected_at")
        val LAST_LISTENER_DISCONNECTED_AT = longPreferencesKey("last_listener_disconnected_at")

        // 待确认账单预设记忆（2026-10-17 批次 33 / D9）：JSON map；不进备份、不进云备份
        val BILL_PRESET_ACCOUNT = stringPreferencesKey("bill_preset_account")
        val BILL_PRESET_CATEGORY = stringPreferencesKey("bill_preset_category")

        // 记账页账户选择器隐藏集合（2026-09-24 批次 17 R5）：存账户 id 的字符串集合；旧安装无此 key → 空集
        val HIDDEN_ACCOUNT_IDS = stringSetPreferencesKey("hidden_account_ids")

        // 选择列表图标显示三态（2026-09-24 批次 17 R7）：存枚举名；旧安装无此 key → 图标+文字
        val ICON_DISPLAY_MODE = stringPreferencesKey("icon_display_mode")
    }

    val preferences: Flow<UserPreferences> = context.dataStore.data
        // 2026-09-11 排查修复：读取 IOException（DataStore 文件损坏等）不再让整条 flow 抛异常
        // —— 旧实现会让 AppRoot 的主题收集直接失败（整屏空白/崩溃）；这里回退空设置继续跑。
        // 非 IOException 照旧抛出，避免掩盖真实缺陷。
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs ->
            val apiKey = StoredApiKey.resolve(prefs[Keys.DEEPSEEK_API_KEY])
            // 2026-11-27 批次 37 / B7：解析一次拿到「是否含旧自定义项」；迁移本身在 parse 里完成
            val rawHomeSummary = prefs[Keys.HOME_SUMMARY_STATS] ?: HomeSummaryConfig.DEFAULT_JSON
            val homeSummaryParsed = HomeSummaryConfig.parse(rawHomeSummary)
            UserPreferences(
                darkMode = prefs[Keys.DARK_MODE] ?: DarkModeOption.SYSTEM,
                lastUpdateCheckMillis = prefs[Keys.LAST_UPDATE_CHECK],
                deepSeekApiKey = apiKey.value,
                apiKeyDecryptFailed = apiKey.failed,
                dueReminderEnabled = prefs[Keys.DUE_REMINDER_ENABLED] ?: true,
                dismissedReminderDate = prefs[Keys.DISMISSED_REMINDER_DATE],
                dismissedReminderKeys = prefs[Keys.DISMISSED_REMINDER_KEYS] ?: emptySet(),
                lastExportAtMillis = prefs[Keys.LAST_EXPORT_AT],
                lastListenerConnectedAtMillis = prefs[Keys.LAST_LISTENER_CONNECTED_AT],
                lastListenerDisconnectedAtMillis = prefs[Keys.LAST_LISTENER_DISCONNECTED_AT],
                creditLimitEnabled = prefs[Keys.CREDIT_LIMIT_ENABLED] ?: true,
                creditSimplificationNoticeShown = prefs[Keys.CREDIT_SIMPLIFICATION_NOTICE_SHOWN] ?: false,
                goalEnabled = prefs[Keys.GOAL_ENABLED] ?: true,
                goalLaunchSummaryEnabled = prefs[Keys.GOAL_LAUNCH_SUMMARY_ENABLED] ?: false,
                goalLaunchShownDate = prefs[Keys.GOAL_LAUNCH_SHOWN_DATE],
                goalNotifiedKeys = prefs[Keys.GOAL_NOTIFIED_KEYS] ?: emptySet(),
                // 2026-11-27 批次 37 / B1：默认关（只有显式打开才联网）；已保存的值优先。
                // 没存过这个 key、但已经存过 API Key 的老用户回退为「开」——他们升级前默认是开、
                // 分区可见，键还在却整块消失等于静默丢功能（硬规则④）。
                deepSeekEnabled = prefs[Keys.DEEPSEEK_ENABLED] ?: apiKey.value.isNotBlank(),
                notificationBillEnabled = prefs[Keys.NOTIFICATION_BILL_ENABLED] ?: false,
                notificationExclusionEnabled = prefs[Keys.NOTIFICATION_EXCLUSION_ENABLED] ?: false,
                notificationExclusionRules = prefs[Keys.NOTIFICATION_EXCLUSION_RULES]
                    ?: NotificationExclusion.DEFAULT_RULES_JSON,
                lastExclusionLearnDate = prefs[Keys.LAST_EXCLUSION_LEARN_DATE] ?: "",
                pendingFeatureDots = prefs[Keys.PENDING_FEATURE_DOTS] ?: emptySet(),
                lastSeenVersion = prefs[Keys.LAST_SEEN_VERSION] ?: "",
                deepSeekBalanceSnapshots = prefs[Keys.DEEPSEEK_BALANCE_SNAPSHOTS] ?: "[]",
                homeCarouselCards = prefs[Keys.HOME_CAROUSEL_CARDS] ?: HomeCarouselConfig.DEFAULT_CARDS_JSON,
                // 原样交给界面（encode 由写侧负责），只有旧自定义项需要提示一次迁移
                homeSummaryStats = rawHomeSummary,
                homeSummaryMigrationPending = homeSummaryParsed.migratedFromCustom &&
                    !(prefs[Keys.HOME_SUMMARY_MIGRATION_NOTICE] ?: false),
                homeSummaryMergedCount = homeSummaryParsed.mergedCount,
                hiddenAccountIds = decodeHiddenAccountIds(prefs[Keys.HIDDEN_ACCOUNT_IDS] ?: emptySet()),
                iconDisplayMode = IconDisplayMode.fromStored(prefs[Keys.ICON_DISPLAY_MODE]),
                billPresetAccount = BillPresetMemory.parse(prefs[Keys.BILL_PRESET_ACCOUNT]),
                billPresetCategory = BillPresetMemory.parse(prefs[Keys.BILL_PRESET_CATEGORY])
            )
        }
        .flowOn(Dispatchers.Default)

    suspend fun setDarkMode(mode: String) {
        context.dataStore.edit { it[Keys.DARK_MODE] = mode }
    }

    /**
     * 读取上次检查更新时间戳。
     * 文件损坏时视为「从未检查过」（当天再查一次，无副作用），避免读取异常把启动检查整条协程打崩。
     */
    override suspend fun lastUpdateCheckMillis(): Long? = try {
        context.dataStore.data.first()[Keys.LAST_UPDATE_CHECK]
    } catch (e: IOException) {
        null
    }

    override suspend fun setLastUpdateCheckMillis(millis: Long) {
        context.dataStore.edit { it[Keys.LAST_UPDATE_CHECK] = millis }
    }

    /**
     * 一次写入整组「显示与提醒 → 功能开关」（2026-09-16 sweep S2）。
     *
     * 此前是 5 个逐字段 setter（5 次 edit），加一个开关就要在多处补一行；现在由 FeatureToggles
     * 承载整组值、一次 edit 落库。
     *
     * 注意（2026-10-06 sweep）：`FeatureToggles` 各字段都带默认值，因此「新增开关却漏改
     * `toFeatureToggles` / `applyToggles`」**不会**编译报错，而是静默不落库——新增开关时两处都要补。
     * 原先这里写的「漏改字段会编译不过」是不成立的。
     *
     * 2026-09-24 复核：这里原先还写 「due_reminder_lead_days」，随「提前 N 天」链路一并删除
     * （目标没有到期日，提前天数从未被 `DueReminders.build` 使用）。
     *
     * 2026-11-27 批次 37 / B6：只写「功能开关」弹窗里的 6 个开关。DeepSeek 开关与图标显示三态已移出
     * 本组（各自有独立入口与独立 setter：[setDeepSeekEnabled] / [setIconDisplayMode]）——它们不再随
     * 弹窗一次写回，避免「改了别的开关却把这两项覆盖回旧值」。
     */
    suspend fun applyToggles(toggles: FeatureToggles) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DUE_REMINDER_ENABLED] = toggles.dueReminderEnabled
            prefs[Keys.CREDIT_LIMIT_ENABLED] = toggles.creditLimitEnabled
            prefs[Keys.GOAL_ENABLED] = toggles.goalEnabled
            prefs[Keys.GOAL_LAUNCH_SUMMARY_ENABLED] = toggles.goalLaunchSummaryEnabled
            prefs[Keys.NOTIFICATION_BILL_ENABLED] = toggles.notificationBillEnabled
            prefs[Keys.NOTIFICATION_EXCLUSION_ENABLED] = toggles.notificationExclusionEnabled
        }
    }

    /**
     * 保存「选择列表图标显示」三态（2026-11-27 批次 37 / B6：从功能开关弹窗独立出来）。
     *
     * 只写这一个 key；它只影响显示，**不进数据库、不进备份**。
     */
    suspend fun setIconDisplayMode(mode: IconDisplayMode) {
        context.dataStore.edit { it[Keys.ICON_DISPLAY_MODE] = mode.name }
    }

    /**
     * 保存 DeepSeek 分区开关（2026-11-27 批次 37 / B1、B6：移到设置页「实验性」分区）。
     *
     * 只写这一个 key，**不清除已保存的 Key 与余额快照**（关掉只是不显示该分区）。
     */
    suspend fun setDeepSeekEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DEEPSEEK_ENABLED] = enabled }
    }

    /**
     * 覆盖保存记账页账户选择器的隐藏集合（2026-09-24 批次 17 R5）。
     *
     * 只写这一个 key：空集合删除 key（保持文件干净，读回仍是空集 = 全部显示）。
     * 编码见 [encodeHiddenAccountIds]；**不写数据库、不进备份**——它只影响显示。
     */
    suspend fun setHiddenAccountIds(ids: Set<Long>) {
        context.dataStore.edit { prefs ->
            val encoded = encodeHiddenAccountIds(ids)
            if (encoded.isEmpty()) {
                prefs.remove(Keys.HIDDEN_ACCOUNT_IDS)
            } else {
                prefs[Keys.HIDDEN_ACCOUNT_IDS] = encoded
            }
        }
    }

    /**
     * 一次写入「首页卡片」设置（2026-09-23 批次 15 / 阶段 2；批次 17 R3 移除自动播放与切换间隔）。
     *
     * 走这一个入口把规则收口：卡片先经 [HomeCarouselConfig.normalize]（去重 + 丢弃未知 / 上限）——
     * 于是「设置页草稿 → 落库」不会写进任何界面渲染不了的配置。
     */
    suspend fun applyHomeCarousel(carousel: HomeCarousel) {
        val cards = HomeCarouselConfig.normalize(carousel.cards)
            .ifEmpty { HomeCarouselConfig.DEFAULT_CARDS }
        context.dataStore.edit { prefs ->
            prefs[Keys.HOME_CAROUSEL_CARDS] = HomeCarouselConfig.encodeCards(cards)
        }
    }

    /**
     * 兼容旧 key 的写入（2026-12-06 存储重构后**已不是主路径**）。
     *
     * 排除清单现在存在独立 Room 库 exclusion_rules.db（[ExclusionRuleRepository]）；这里只保留给
     * 「旧 JSON 搬运」与历史测试使用，新代码不要再调用。
     */
    suspend fun setNotificationExclusionRules(rules: List<NotificationExclusionRule>) {
        val encoded = NotificationExclusion.encodeRules(rules)
        context.dataStore.edit { prefs ->
            prefs[Keys.NOTIFICATION_EXCLUSION_RULES] = encoded
        }
    }

    /** 旧 DataStore 里的排除规则 JSON（仅供一次性搬运；搬完即删，见 [clearLegacyNotificationExclusionRules]） */
    suspend fun legacyNotificationExclusionRules(): String? = context.dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> prefs[Keys.NOTIFICATION_EXCLUSION_RULES] }
        .first()

    /** 搬运成功后删掉旧 key（幂等；搬运失败时**不要**调用，否则会丢数据） */
    suspend fun clearLegacyNotificationExclusionRules() {
        context.dataStore.edit { prefs -> prefs.remove(Keys.NOTIFICATION_EXCLUSION_RULES) }
    }

    /**
     * 记录一次自动学习完成（2026-12-03 批次 39 / R2）：日期水位 + 毫秒时间戳。
     *
     * 只有学习**成功**（含「没学到新特征」）才调用；被拒绝（超上限）不写水位，
     * 用户清理后当天再打开应用会重试。
     */
    suspend fun markExclusionLearned(dateIso: String, atMillis: Long) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_EXCLUSION_LEARN_DATE] = dateIso
            prefs[Keys.LAST_EXCLUSION_LEARN_AT] = atMillis
        }
    }

    /**
     * 记录「当前版本已启动过」并把新功能的未读红点写进偏好（2026-12-03 批次 39 / R4）。
     *
     * [newlyUnread] 由 [com.example.accountbook.ui.badge.NewFeatureRegistry.newlyUnread] 按上次版本算好；
     * 首次安装传空集。写入用并集，连续两次启动不会丢点。
     */
    suspend fun applyFeatureDotUpgrade(currentVersion: String, newlyUnread: Set<String>) {
        context.dataStore.edit { prefs ->
            if (newlyUnread.isNotEmpty()) {
                prefs[Keys.PENDING_FEATURE_DOTS] = (prefs[Keys.PENDING_FEATURE_DOTS] ?: emptySet()) + newlyUnread
            }
            prefs[Keys.LAST_SEEN_VERSION] = currentVersion
        }
    }

    /** 清掉若干条未读红点（点击入口 / 打开弹窗，2026-12-03 批次 39 / R4） */
    suspend fun clearFeatureDots(ids: Set<String>) {
        if (ids.isEmpty()) return
        context.dataStore.edit { prefs ->
            val pending = prefs[Keys.PENDING_FEATURE_DOTS]
            if (pending != null) prefs[Keys.PENDING_FEATURE_DOTS] = pending - ids
        }
    }

    /** 设置页「扫把」：清空全部 A 类红点（暂存账单的 B 类点不在这里，2026-12-03 批次 39 / R4） */
    suspend fun clearAllFeatureDots() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.PENDING_FEATURE_DOTS)
        }
    }

    /**
     * 覆盖保存首页「金额统计」配置（2026-10-17 批次 29 / R4 轻档）。
     *
     * 走这一个入口把规则收口：写入前先经 [HomeSummaryConfig.normalize]（去重 / 丢未知 / 限长；
     * 上限取 [HomeSummaryConfig.MAX_ITEMS]，2026-10-17 批次 32 起不再把具体数字写进注释），
     * 于是「设置页草稿 → 落库」不会写进任何界面渲染不了的配置。
     */
    suspend fun applyHomeSummaryStats(items: List<HomeSummaryItem>) {
        val normalized = HomeSummaryConfig.normalize(items).ifEmpty { HomeSummaryConfig.DEFAULT_ITEMS }
        context.dataStore.edit { prefs ->
            prefs[Keys.HOME_SUMMARY_STATS] = HomeSummaryConfig.encodeItems(normalized)
        }
    }

    /**
     * 标记「旧版自定义统计项已迁移」的提示已展示（2026-11-27 批次 37 / B7）。
     *
     * 只影响提示是否再出现；迁移结果早在上一次 [preferences] 解析时就落到 [UserPreferences.homeSummaryStats]
     * 的取值里，写不写这个 key 都不会丢配置。写失败由调用方提示，不阻断。
     */
    suspend fun markHomeSummaryMigrationNoticed() {
        context.dataStore.edit { prefs -> prefs[Keys.HOME_SUMMARY_MIGRATION_NOTICE] = true }
    }

    /**
     * 记住「待确认账单这次入账用了哪个账户 / 分类」（2026-10-17 批次 33 / D9）。
     *
     * 只在**入账成功后**调用；用户没改也记（这就是「上次用过的」语义，下次同来源直接预设）。
     * 单次写入两个 key，避免两次 edit 造成不必要的偏好流重发。
     *
     * @param merchantKey 归一化商户（null = 这条通知没有可用的商户键，此时只记账户）
     */
    suspend fun rememberBillPreset(
        sourcePackage: String,
        accountId: Long?,
        categoryId: Long?,
        merchantKey: String?
    ) {
        if (sourcePackage.isBlank()) return
        if (accountId == null && (categoryId == null || merchantKey == null)) return
        context.dataStore.edit { prefs ->
            if (accountId != null) {
                val next = BillPresetMemory.put(
                    map = BillPresetMemory.parse(prefs[Keys.BILL_PRESET_ACCOUNT]),
                    key = sourcePackage,
                    id = accountId,
                    maxEntries = BillPresetMemory.MAX_ACCOUNT_ENTRIES
                )
                prefs[Keys.BILL_PRESET_ACCOUNT] = BillPresetMemory.encode(next, BillPresetMemory.MAX_ACCOUNT_ENTRIES)
            }
            if (categoryId != null && merchantKey != null) {
                val next = BillPresetMemory.put(
                    map = BillPresetMemory.parse(prefs[Keys.BILL_PRESET_CATEGORY]),
                    key = BillPresetMemory.categoryKey(sourcePackage, merchantKey),
                    id = categoryId,
                    maxEntries = BillPresetMemory.MAX_CATEGORY_ENTRIES
                )
                prefs[Keys.BILL_PRESET_CATEGORY] = BillPresetMemory.encode(next, BillPresetMemory.MAX_CATEGORY_ENTRIES)
            }
        }
    }

    /** 记录「信用彻底简化」升级强提示已确认（2026-09-24 批次 17）：确认后不再打扰 */
    suspend fun markCreditSimplificationNoticeShown() {
        context.dataStore.edit { it[Keys.CREDIT_SIMPLIFICATION_NOTICE_SHOWN] = true }
    }

    /** 记录「今天已展示过启动目标概览」，同一天不再重复弹 */
    suspend fun setGoalLaunchShownDate(date: String) {
        context.dataStore.edit { it[Keys.GOAL_LAUNCH_SHOWN_DATE] = date }
    }

    // ---------- GoalNotificationPreferences 端口实现（2026-09-16 sweep S3） ----------

    override suspend fun goalEnabled(): Boolean = preferences.first().goalEnabled

    override suspend fun notifiedKeys(): Set<String> = preferences.first().goalNotifiedKeys

    override suspend fun addNotifiedKeys(keys: Set<String>) = addGoalNotifiedKeys(keys)

    override suspend fun removeNotifiedKeys(keys: Set<String>) = removeGoalNotifiedKeys(keys)

    /** 记下已提示过的目标达成键（消费上限按周期、攒钱按达成轮次） */
    suspend fun addGoalNotifiedKeys(keys: Set<String>) {
        if (keys.isEmpty()) return
        context.dataStore.edit { prefs ->
            prefs[Keys.GOAL_NOTIFIED_KEYS] = (prefs[Keys.GOAL_NOTIFIED_KEYS] ?: emptySet()) + keys
        }
    }

    /** 清除目标达成键（攒钱目标进度掉回目标以下时，下一轮达成重新提示） */
    suspend fun removeGoalNotifiedKeys(keys: Set<String>) {
        if (keys.isEmpty()) return
        context.dataStore.edit { prefs ->
            prefs[Keys.GOAL_NOTIFIED_KEYS] = (prefs[Keys.GOAL_NOTIFIED_KEYS] ?: emptySet()) - keys
        }
    }

    /**
     * 关闭一条到期提醒：**按天记账**——日期变了就把集合重置成只含本条，
     * 因此「同一天不重复弹出」成立，且不需要任何清理任务。
     */
    /** 记录「这次导出成功」（2026-10-22 批次 35 / N2）：首页据此算「多久没备份」。 */
    suspend fun markExported(nowMillis: Long) {
        context.dataStore.edit { it[Keys.LAST_EXPORT_AT] = nowMillis }
    }

    /**
     * 记录监听服务**被系统接上**的时刻（2026-11-11 批次 36 / R1）。
     *
     * 由 BillNotificationListenerService.onListenerConnected 经 AccountBookApp.rememberListenerConnection
     * 写入（走 applicationScope，服务被销毁也不丢这次写）。与诊断开关无关：诊断记的是「事件列表」，
     * 这里记的是「最后一次状态」，正式版也要有。**只存时间戳，不存任何通知内容。**
     */
    suspend fun markListenerConnected(nowMillis: Long) {
        context.dataStore.edit { it[Keys.LAST_LISTENER_CONNECTED_AT] = nowMillis }
    }

    /** 记录监听服务**被系统断开**的时刻；与 markListenerConnected 同一口径，只存时间。 */
    suspend fun markListenerDisconnected(nowMillis: Long) {
        context.dataStore.edit { it[Keys.LAST_LISTENER_DISCONNECTED_AT] = nowMillis }
    }

    suspend fun dismissReminder(key: String, today: LocalDate) {
        context.dataStore.edit { prefs ->
            val sameDay = prefs[Keys.DISMISSED_REMINDER_DATE] == today.toString()
            val current = if (sameDay) prefs[Keys.DISMISSED_REMINDER_KEYS] ?: emptySet() else emptySet()
            prefs[Keys.DISMISSED_REMINDER_DATE] = today.toString()
            prefs[Keys.DISMISSED_REMINDER_KEYS] = current + key
        }
    }

    suspend fun setDeepSeekApiKey(key: String) {
        context.dataStore.edit { prefs ->
            if (key.isBlank()) {
                prefs.remove(Keys.DEEPSEEK_API_KEY)
            } else {
                prefs[Keys.DEEPSEEK_API_KEY] = StoredApiKey.encrypt(key)
            }
        }
    }

    /**
     * 覆盖保存余额快照 JSON（2026-09-18 批次 12，D4）。
     * 追加与裁剪在 `DeepSeekUsage` 的纯函数里做，这里只负责一次写库。
     */
    suspend fun setDeepSeekBalanceSnapshots(json: String) {
        context.dataStore.edit { it[Keys.DEEPSEEK_BALANCE_SNAPSHOTS] = json }
    }

    // ---------- 通知诊断（2026-10-06 批次 24）：**2026-10-09 批次 27 已整体搬进 Room** ----------
    // 诊断读写入口统一走 NotificationDiagnosticsStore（生产实现 = RoomNotificationDiagnosticsStore）；
    // 这里只留「旧 key 的一次性搬运」：读旧 JSON → 由 Room 实现写表 → 成功后删 key。

    /** 旧 DataStore 里的诊断 JSON（仅供一次性搬运；搬完即删，见 [clearLegacyNotificationDiagnostics]） */
    suspend fun legacyNotificationDiagnostics(): String? = context.dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> prefs[Keys.NOTIFICATION_DIAGNOSTICS] }
        .first()

    /** 搬运成功后删掉旧 key（幂等；搬运失败时**不要**调用，否则会丢数据） */
    suspend fun clearLegacyNotificationDiagnostics() {
        context.dataStore.edit { prefs -> prefs.remove(Keys.NOTIFICATION_DIAGNOSTICS) }
    }

    /** 一次性迁移：将旧版明文 API Key 重加密为 Keystore 密文（幂等，启动时调用） */
    suspend fun migrateLegacyApiKey() {
        context.dataStore.edit { prefs ->
            val raw = prefs[Keys.DEEPSEEK_API_KEY]
            if (!raw.isNullOrEmpty() && !raw.startsWith(StoredApiKey.ENC_PREFIX)) {
                prefs[Keys.DEEPSEEK_API_KEY] = StoredApiKey.encrypt(raw)
            }
        }
    }
}

/** 用当前已保存的设置初始化草稿（设置页弹窗每次打开都从已保存值起步） */
fun UserPreferences.toHomeSummaryStats(): List<HomeSummaryItem> =
    HomeSummaryConfig.parseItems(homeSummaryStats)
