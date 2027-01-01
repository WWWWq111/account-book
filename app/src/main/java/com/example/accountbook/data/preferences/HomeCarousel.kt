package com.example.accountbook.data.preferences

import org.json.JSONArray

/**
 * 首页轮播可放置的卡片种类（2026-09-23 批次 15，阶段 1）。
 *
 * [name] 是**持久化标识**（DataStore 里存的就是它）——改名等于丢配置，不要改。
 * 批次 16（统计模块卡片化）在这里**追加**条目即可，不必改任何存储格式：
 * 老配置里不认识的 id 由 [HomeCarouselConfig.parseCards] 直接丢弃（不许白屏）。
 */
enum class HomeCardId(val label: String) {
    /** 首页汇总卡（账户总余额 / 本月支出 / 今日支出 / 本月结余 / 待还合计）：**整张不拆**（D2 / D10） */
    BALANCE("总余额"),

    /** 首页目标卡（[com.example.accountbook.ui.goal.GoalHomeCard]）：无进行中目标或目标功能关闭时不渲染 */
    GOAL("目标");

    companion object {
        /** 按持久化 id 查卡片；不认识（更早版本删掉的卡 / 手改 DataStore）返回 null */
        fun fromId(id: String): HomeCardId? = entries.firstOrNull { it.name == id }
    }
}

/**
 * 首页轮播配置（2026-09-23 批次 15 / 阶段 2；批次 17 R3 移除自动播放与切换间隔）。
 *
 * 存储：DataStore 偏好（`user_preferences` 的 `home_carousel_cards`），**不进备份**（D8）——
 * [com.example.accountbook.data.backup.BackupManager] 只序列化业务数据表，从不读写 DataStore，
 * 因此轮播配置不随导出 / 导入走，换机 / 重装后回到默认值。
 *
 * 批次 17 R3 起轮播**不再自动播放**、也没有切换间隔：配置里只剩「显示哪几张卡片、按什么顺序」。
 */
data class HomeCarousel(
    val cards: List<HomeCardId> = HomeCarouselConfig.DEFAULT_CARDS
)

/**
 * 勾选 / 取消一张卡片的结果（纯逻辑返回值）。
 *
 * [error] 非空 = 这次操作**被拒绝**（[cards] 原样返回）：调用方必须就地提示，禁止静默忽略。
 */
data class CardToggleResult<T>(val cards: List<T>, val error: String? = null)

/**
 * 首页轮播配置的**纯逻辑**（解析 / 序列化 / 去重 / 未知 id 丢弃 / 上限 / 可见卡片）。
 *
 * 抽成 object（无 Android 依赖）是为了让这批规则能在 JVM 单测里被钉住——UI 只负责渲染与调用。
 */
object HomeCarouselConfig {

    /** 卡片上限（D4：超过时**禁止再勾选并就地提示**，不许静默截断） */
    const val MAX_CARDS = 5

    /** 默认卡片 `[总余额, 目标]`（D2） */
    val DEFAULT_CARDS: List<HomeCardId> = listOf(HomeCardId.BALANCE, HomeCardId.GOAL)

    /** 默认卡片的持久化形态（DataStore 缺 key 时的初值） */
    const val DEFAULT_CARDS_JSON = """["BALANCE","GOAL"]"""

    /** 候选卡片（设置页勾选列表的数据源；批次 16 追加统计卡片后这里自动变长） */
    val CANDIDATES: List<HomeCardId> = HomeCardId.entries.toList()

    /**
     * 解析存储里的卡片列表（**纯函数**）：
     * 去重 + 丢弃未知 id + 收敛上限；解析失败 / 空数组 / 全部未知时**复位默认**（不许首页白屏）。
     *
     * 为什么空结果要复位而不是留空：配置里唯一一张卡可能是「目标」，而目标页在功能关闭或
     * 没有进行中目标时会被跳过——真按空渲染，首页顶部就不剩任何东西了。
     */
    fun parseCards(raw: String?): List<HomeCardId> {
        if (raw.isNullOrBlank()) return DEFAULT_CARDS
        val parsed = runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                if (array.isNull(index)) null else array.optString(index, "").takeIf { it.isNotBlank() }
            }
        }.getOrNull() ?: return DEFAULT_CARDS
        return normalize(parsed.mapNotNull { HomeCardId.fromId(it) }).ifEmpty { DEFAULT_CARDS }
    }

    /** 序列化为 DataStore 里的 JSON 数组（顺序 = 轮播顺序） */
    fun encodeCards(cards: List<HomeCardId>): String {
        val array = JSONArray()
        normalize(cards).forEach { array.put(it.name) }
        return array.toString()
    }

    /**
     * 去重 + 上限收敛（**纯函数**）。
     *
     * 上限在这里是**防御性收敛**（防外部改写 DataStore 后渲染出超过 5 个指示点）；
     * 用户路径上的上限由 [toggle] 拒绝 + 就地提示保证，不会走到截断。
     */
    fun normalize(cards: List<HomeCardId>): List<HomeCardId> = normalizeCardIds(cards)

    /** 勾选 / 取消一张卡片（用户路径上的上限与「至少一张」都在这里拦） */
    fun toggle(cards: List<HomeCardId>, id: HomeCardId): CardToggleResult<HomeCardId> =
        toggleCard(normalize(cards), id)

    /**
     * 首页实际能渲染的卡片（**纯函数**）：
     * 先按配置顺序去重、丢弃未知 id，再跳过不可渲染的卡（目标功能关闭 / 没有进行中目标 → 跳过目标页，D5），
     * 最后一页不剩时**兜底回落到总余额卡**（避免首页顶部整块留白；这只是渲染兜底，不改用户配置）。
     */
    fun visibleCards(configured: List<HomeCardId>, goalAvailable: Boolean): List<HomeCardId> {
        val usable = normalize(configured).filter { it != HomeCardId.GOAL || goalAvailable }
        return usable.ifEmpty { listOf(DEFAULT_CARDS.first()) }
    }
}

/**
 * 去重 + 上限的**泛型核心**（纯函数，便于单测）。
 *
 * 为什么泛型：批次 15 的候选表只有两张卡，走不到 5 张上限分支；
 * 用合成候选（7 个占位项）才能把「上限 5」这条规则真正钉进单测。
 */
internal fun <T> normalizeCardIds(cards: List<T>, max: Int = HomeCarouselConfig.MAX_CARDS): List<T> =
    cards.distinct().take(max)

/**
 * 勾选 / 取消的**泛型核心**（纯函数，便于单测）：
 *
 * - 已勾选 → 取消；但**最后一张不许取消**（首页至少要有一张卡片），拒绝并给出就地提示；
 * - 未勾选 → 追加；已满 [max] 张时**拒绝并就地提示**（不许静默丢弃用户这次勾选）。
 */
internal fun <T> toggleCard(cards: List<T>, id: T, max: Int = HomeCarouselConfig.MAX_CARDS): CardToggleResult<T> =
    when {
        id in cards && cards.size <= 1 ->
            CardToggleResult(cards, "至少要保留一张卡片")
        id in cards ->
            CardToggleResult(cards - id)
        cards.size >= max ->
            CardToggleResult(cards, "最多只能启用 " + max + " 张卡片，请先取消一张再勾选")
        else ->
            CardToggleResult(cards + id)
    }

/** 用当前已保存的设置初始化草稿（设置页弹窗每次打开都从已保存值起步） */
fun UserPreferences.toHomeCarousel(): HomeCarousel = HomeCarousel(
    cards = HomeCarouselConfig.parseCards(homeCarouselCards)
)
