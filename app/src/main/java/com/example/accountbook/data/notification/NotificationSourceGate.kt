package com.example.accountbook.data.notification

import com.example.accountbook.domain.model.SourceKind
import com.example.accountbook.domain.model.BillNotificationSources
import android.content.Context
import com.example.accountbook.data.preferences.NotificationDiagnosticsStore
import com.example.accountbook.data.preferences.UnknownSourceStat
import com.example.accountbook.domain.usecase.NotificationSourcePolicy

/**
 * 来源准入（2026-10-10 批次 28 / R3）：把「内置名单 + 安装清单归类 + 学习统计」聚成一次判定，
 * 并把**未可信来源**的观察数据写进来源观察表。
 *
 * 判定规则本身是纯函数（[NotificationSourcePolicy.SourceStanding.trusted]），本类只负责取数与落数——
 * 规则集中在 domain，取数集中在 data。
 */
class NotificationSourceGate(
    private val context: Context,
    private val diagnosticsStore: NotificationDiagnosticsStore
) {

    /** 当前判定依据 */
    suspend fun standing(packageName: String): NotificationSourcePolicy.SourceStanding {
        val stat = diagnosticsStore.unknownSource(packageName)
        val label = NotificationSourceLabels.resolve(context, packageName)
        return NotificationSourcePolicy.SourceStanding(
            packageName = packageName,
            label = label,
            builtIn = BillNotificationSources.isWhitelisted(packageName),
            parsedCount = stat?.parsedCount ?: 0,
            strongSignal = stat?.strongSignal ?: false,
            financeName = NotificationSourceCatalog.isFinanceName(label, packageName)
        )
    }

    /**
     * 未可信来源：先登记观察数据（包名 + 次数 + 解析成功次数 + 强信号），再用最新统计**重新判一次**——
     * 让「第 [NotificationSourcePolicy.TRUST_THRESHOLD] 条」当场转正，这一条通知直接建成草稿
     * （否则转正只对下一条生效，用户会白丢一笔）。
     */
    suspend fun recordAndDecide(
        packageName: String,
        nowMillis: Long,
        parsed: Boolean,
        strongSignal: Boolean
    ): Boolean {
        diagnosticsStore.recordUnknownSource(
            packageName = packageName,
            nowMillis = nowMillis,
            parsed = parsed,
            strongSignal = strongSignal
        )
        return standing(packageName).trusted
    }

    /** 观察表里的来源（看到过通知、但未必可信） */
    suspend fun observations(limit: Int): List<UnknownSourceStat> =
        diagnosticsStore.unknownSources(limit)
}
