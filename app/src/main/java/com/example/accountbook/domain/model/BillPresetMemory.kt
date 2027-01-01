package com.example.accountbook.domain.model

import org.json.JSONObject

/**
 * 待确认账单的「预设记忆」（2026-10-17 批次 33 / D9）：只记「上次入账用了什么」。
 *
 * 存 DataStore（不进应用内备份、也不进 Android 自动备份）——它是**行为记忆**而不是账目数据：
 * 清了不影响账，丢了只影响下次预设。
 */
object BillPresetMemory {

    const val MAX_ACCOUNT_ENTRIES = 50
    const val MAX_CATEGORY_ENTRIES = 200

    /**
     * 记忆键：来源 + 归一化商户（不可见分隔符，避免任一侧含分隔符时串键）。
     * 放在 data 层，免得 data 只为一个 key 反过来依赖 domain（sweep S4）。
     */
    fun categoryKey(sourcePackage: String, normalizedMerchant: String): String =
        sourcePackage + "\u0000" + normalizedMerchant

    /** 解析成 map；脏数据 / 非对象 / 非正数 id 一律丢弃（不抛异常） */
    fun parse(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val result = LinkedHashMap<String, Long>()
        json.keys().forEach { key ->
            val id = json.optLong(key, -1L)
            if (key.isNotBlank() && id > 0L) result[key] = id
        }
        return result
    }

    /** 序列化，超出上限时丢最早的（LinkedHashMap 的插入序 = 最近使用序） */
    fun encode(map: Map<String, Long>, maxEntries: Int): String {
        val json = JSONObject()
        map.entries.toList().takeLast(maxEntries).forEach { (key, id) -> json.put(key, id) }
        return json.toString()
    }

    /** 写入一条：先删再加 → 该键排到最后（最近使用） */
    fun put(map: Map<String, Long>, key: String, id: Long, maxEntries: Int): Map<String, Long> {
        if (key.isBlank() || id <= 0L) return map
        val next = LinkedHashMap(map)
        next.remove(key)
        next[key] = id
        return next.entries.toList().takeLast(maxEntries).associate { it.key to it.value }
    }
}
