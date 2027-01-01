package com.example.accountbook.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * 通知诊断：一条「收到过什么 / 为什么没成草稿」的记录（2026-10-09 批次 27，DB v20→v21）。
 *
 * 为什么从 DataStore 的 JSON 字符串搬进 Room（用户 2026-10-09 拍板方案乙）：
 * 原先每次追加都要 `parse → 改 → encode` **整段 JSON**，而且诊断与「用户偏好」共用同一个
 * DataStore 文件 —— 通知密集时（每条通知一次写入）会重写偏好文件并**触发全应用 preferences 流**
 * （首页 / 账单 / 统计 / 记录页都会重算）。改表后：**按行增删、只写影响到的行**，也不再唤醒偏好流。
 *
 * 隐私口径不变：**只存本机、不进备份、不上传**；不在白名单的来源只记包名与次数（见
 * [NotificationUnknownSourceEntity]），白名单来源才可能带原文，且只在测试版写入。
 */
@Entity(
    tableName = "notification_diagnostics",
    indices = [Index(value = ["occurredAt"])]
)
data class NotificationDiagnosticEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "occurredAt")
    val occurredAt: Instant,
    /** 白名单来源的包名；**自检类记录（App 启动 / 监听服务事件）留空** —— 读取端必须保留空包名行 */
    @ColumnInfo(name = "packageName")
    val packageName: String,
    @ColumnInfo(name = "label")
    val label: String,
    @ColumnInfo(name = "reason")
    val reason: String,
    @ColumnInfo(name = "title")
    val title: String? = null,
    @ColumnInfo(name = "text")
    val text: String? = null,
    @ColumnInfo(name = "amountFen")
    val amountFen: Long? = null,
    @ColumnInfo(name = "type")
    val type: String? = null
)

/**
 * 来源观察表（只记包名 + 次数 + 最后时间 + 学习信号，**不记通知内容**）。
 * 主键就是包名 ⇒ 累加是一条 UPSERT，不再整段重写。
 *
 * 语义演进（2026-10-10 批次 28 / R3）：从「诊断用的未知来源清单」升级为**功能数据**——
 * 它是「来源学习转正」的唯一依据，因此**正式版也要写**（不再是测试版专属）。
 */
@Entity(tableName = "notification_unknown_sources")
data class NotificationUnknownSourceEntity(
    @PrimaryKey
    @ColumnInfo(name = "packageName")
    val packageName: String,
    @ColumnInfo(name = "count")
    val count: Int,
    @ColumnInfo(name = "lastSeen")
    val lastSeen: Instant,
    /**
     * 该来源累计被**解析成账单**的次数（2026-10-10 批次 28 / R3，DB v22→v23）：学习转正的唯一信号。
     * 与 [count] 的区别：[count] 是「看到过多少条通知」（含解析失败），本列只数成功的。
     */
    @ColumnInfo(name = "parsedCount")
    val parsedCount: Int = 0,
    /** 是否出现过「金融通道」信号（通道名 / 标题命中金融词，S4）：有它时转正阈值降为 1 */
    @ColumnInfo(name = "strongSignal")
    val strongSignal: Int = 0
)
