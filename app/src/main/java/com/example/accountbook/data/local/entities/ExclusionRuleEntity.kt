package com.example.accountbook.data.local.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 排除清单的一行（2026-12-06 重构，独立库 `exclusion_rules.db`）。
 *
 * 为什么按行存：监听服务**每条通知**都要判定一次，DataStore 那套「整段 JSON 解码 + 每次写入重写整个
 * 偏好文件」会随条数线性变慢。这里按 `sourcePackage` 建索引，每条通知只查本包名的行；写入只动变化行。
 *
 * 唯一索引 `(sourcePackage, template)`：同包名同模板只能有一条，重复插入由 `INSERT IGNORE` 吞掉，
 * 避免把「手动排除 + 学习产出」写成两条互相打架的规则。
 */
@Entity(
    tableName = "exclusion_rules",
    indices = [
        Index("sourcePackage"),
        Index(value = ["sourcePackage", "template"], unique = true)
    ]
)
data class ExclusionRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sourcePackage: String,
    val template: String,
    val sampleText: String,
    val enabled: Boolean,
    val createdAtMillis: Long,
    val origin: String,
    val learnedAtMillis: Long
)
