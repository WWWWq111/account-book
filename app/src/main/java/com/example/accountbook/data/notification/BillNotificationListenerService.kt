package com.example.accountbook.data.notification

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.accountbook.AccountBookApp
import com.example.accountbook.BuildConfig
import com.example.accountbook.data.preferences.NotificationDiagnosticEntry
import com.example.accountbook.data.preferences.NotificationDropReason
import com.example.accountbook.data.repository.PendingInsertOutcome
import com.example.accountbook.domain.usecase.AccountOrdering
import com.example.accountbook.domain.usecase.BillNotificationParser
import com.example.accountbook.domain.usecase.NotificationExclusionPolicy
import com.example.accountbook.domain.usecase.PendingBillFactory
import com.example.accountbook.domain.usecase.PendingBillPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * 通知栏账单监听服务（2026-10-06 批次 24 / R2）。
 *
 * 链路（唯一口径）：白名单过滤 → 纯函数解析 → 去重 → 写 pending_bills。
 * **绝不写 records、绝不动 accounts.balance**；解析不出的通知静默丢弃（不是用户操作）。
 * 开关关闭或未授权时直接丢弃，**不清空**已有待确认账单（R1）。
 *
 * 授权只能由用户在系统设置里手动完成（跳 Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS）；
 * 本服务不申请 POST_NOTIFICATIONS、不改写系统设置，也不回填 getActiveNotifications 的存量通知。
 */
class BillNotificationListenerService : NotificationListenerService() {

    /** 服务自带协程作用域：onNotificationPosted 在主线程回调，写库必须切到 IO */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 诊断写入总开关（2026-10-06 sweep / R4）：**正式版关闭**（`BuildConfig.NOTIFICATION_DIAGNOSTICS`）。
     *
     * 此前只把设置页的「通知诊断」入口按 BuildConfig 隐藏了，**写入没关**——于是正式版每次启动、
     * 每条白名单通知（含 title / text）仍会写进 DataStore，而这些记录在正式版既无入口可看、
     * 也没有用户价值。现在写入与入口同源：一处开关，两处一致。
     */
    private val diagnosticsEnabled: Boolean get() = BuildConfig.NOTIFICATION_DIAGNOSTICS

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        // 自愈：万一某些 ROM 不回调 onListenerConnected，也保证 bridge 在收到通知时被接上
        NotificationListenerBridge.attach(this)
        val container = (application as? AccountBookApp)?.container ?: return
        val packageName = sbn.packageName
        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = collectNotificationText(extras)
        val postedAt = Instant.ofEpochMilli(sbn.postTime)
        val notificationKey = sbn.key
        val preferences = container.preferencesRepository

        scope.launch {
            // 应用展示名：声明 QUERY_ALL_PACKAGES 后多数来源能解析到真实名字；解析不到就回落包名。
            val label = NotificationSourceLabels.resolve(this@BillNotificationListenerService, packageName)
                ?: packageName
            // 2026-10-06 sweep（Critical）：开关在**写内容之前**读一次。关闭时功能的承诺是「收到通知直接丢弃」，
            // 因此绝不允许把通知原文（title / text）落进诊断——丢弃原因仍然记录，否则真机上又会出现
            // 「明明收到了却什么都没有」的盲区。
            val prefs = preferences.preferences.first()
            val contentAllowed = prefs.notificationBillEnabled
            // 本机诊断：把「收到过、但没生成草稿」的原因记下来（只存本机、不进备份）。
            // runCatching 兜底 —— 诊断写失败绝不能影响记账链路，更不能把服务打崩。
            suspend fun record(
                reason: String,
                amountFen: Long? = null,
                type: String? = null,
                /** **未识别来源必须传 false**（见下方调用点）：私信 / 群消息 / 营销原文一律不留 */
                withContent: Boolean = true
            ) {
                if (!diagnosticsEnabled) return
                val allowContent = contentAllowed && withContent
                runCatching {
                    container.notificationDiagnosticsStore.append(
                        NotificationDiagnosticEntry(
                            occurredAt = sbn.postTime,
                            packageName = packageName,
                            label = label,
                            reason = reason,
                            title = title.takeIf { allowContent && it.isNotBlank() },
                            text = text.takeIf { allowContent && it.isNotBlank() },
                            amountFen = amountFen,
                            type = type
                        )
                    )
                }
            }
            // 常驻通知（前台服务 / 正在播放）与群汇总不是账单；开关关闭时功能的承诺是「直接丢弃」。
            // 两者都**先**排除，避免把「不是账单」的通知也算成来源学习样本。
            val ongoingOrSummary = sbn.isOngoing ||
                notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
            val parsed = if (ongoingOrSummary || !contentAllowed) {
                null
            } else {
                BillNotificationParser.parse(packageName, title, text, postedAt)
            }
            // 排除清单（2026-10-17 批次 29 / R1）：**同来源 + 同归一化模板**的通知不再识别成账单。
            // 判定刻意放在**来源准入门之前**：被用户明确排除的内容（营销 / 推广）不该再给来源学习
            // 贡献「解析成账单」的转正信号。命中即丢弃——不建草稿、不动学习统计，只留一条诊断。
            if (parsed != null && prefs.notificationExclusionEnabled) {
                // 2026-12-06 存储重构：按包名索引只取本应用的行（不再整份 JSON 解码，也不再有条数上限）
                val exclusionRules = container.exclusionRuleRepository.getEnabledByPackage(packageName)
                if (NotificationExclusionPolicy.match(exclusionRules, packageName, parsed.rawText) != null) {
                    // **不记内容**（2026-10-17 批次 32 修）：被排除的正是营销 / 推广，用户刚要求
                    // 「以后别认这类通知」；把它的 title / text 写进诊断与排除清单「只留 40 字证据片段」
                    // 的设计直接冲突。只记丢弃原因 + 金额 / 类型，与 SOURCE_UNTRUSTED 同一口径。
                    record(
                        NotificationDropReason.EXCLUDED,
                        amountFen = parsed.amountFen,
                        type = parsed.type.name,
                        withContent = false
                    )
                    return@launch
                }
            }
            // 来源准入（2026-10-10 批次 28 / R3）：**不再用写死的包名白名单**。未可信来源只登记观察数据
            // （包名 + 次数 + 解析成功次数 + 通道信号，**不记通知内容**），并**当场复判一次**——第 N 条恰好
            // 转正时这一条就直接建草稿，不让用户白丢一笔。
            // 注意：这次写入**不受 diagnosticsEnabled 约束**：来源观察表已是功能数据（学习转正的唯一依据），
            // 正式版也要写；而带 title / text 的诊断条目仍然只在测试版写。
            if (!container.notificationSourceGate.standing(packageName).trusted) {
                val trustedNow = container.notificationSourceGate.recordAndDecide(
                    packageName = packageName,
                    nowMillis = System.currentTimeMillis(),
                    parsed = parsed != null,
                    // S4：通道 id（很多银行用 transaction / pay 之类）+ 标题 + 正文命中金融信号词。
                    // 只读本服务已拿到的字段，不再去查系统通道名——那条 API 在编译 SDK 上不可用。
                    strongSignal = parsed != null &&
                        NotificationSourceCatalog.isFinanceSignal(
                            notification.channelId,
                            title,
                            text
                        )
                )
                if (!trustedNow) {
                    // **不记内容**（沿用未识别来源的既有隐私规则）：来源还没被认出来时，
                    // 它的通知可能是私信 / 群消息 / 营销原文，只登记包名与计数即可。
                    record(NotificationDropReason.SOURCE_UNTRUSTED, withContent = false)
                    return@launch
                }
            }
            when {
                sbn.isOngoing -> record(NotificationDropReason.ONGOING)
                notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 ->
                    record(NotificationDropReason.GROUP_SUMMARY)
                // R1：开关关闭直接丢弃（不清空已有草稿）
                !prefs.notificationBillEnabled -> record(NotificationDropReason.SWITCH_OFF)
                else -> {
                    if (parsed == null) {
                        record(NotificationDropReason.PARSE_FAILED)
                    } else {
                        // R4 / 批次 37：默认账户 = 文案强证据 → 同来源记忆 → 记账页同顺序第一个可见可用项；
                        // 分类 = 同 type 排序最前的已启用分类。取不到也要写入（置 null），由确认弹窗标红待补全。
                        // 候选集先按 AccountOrdering（已激活子账户 + 收入排除信用）与隐藏集合过滤，
                        // 预设函数不再重复判可用性——父账户 / 未激活账户不许入账。
                        val accounts = container.accountRepository.getAll()
                        val accountCandidates = AccountOrdering
                            .selectableAccounts(accounts, parsed.type)
                            .filter { it.id !in prefs.hiddenAccountIds }
                        val account = PendingBillPreset
                            .pickAccount(
                                rawText = parsed.rawText,
                                candidates = accountCandidates,
                                rememberedAccountId = prefs.billPresetAccount[packageName]
                            )
                            .account
                            ?: AccountOrdering.defaultAccount(accounts, parsed.type, prefs.hiddenAccountIds)
                        val category = container.categoryRepository.getEnabledByType(parsed.type.name).firstOrNull()

                        val bill = PendingBillFactory.create(
                            sourcePackage = packageName,
                            notificationKey = notificationKey,
                            parsed = parsed,
                            accountId = account?.id,
                            categoryId = category?.id,
                            createdAt = Instant.now()
                        )
                        // 去重与合并（2026-10-10 批次 28 / R1）：同通知重复投递由唯一索引兜底；
                        // **跨来源同笔**（微信 + 银行各来一条）改为把后到的一条写成子行，只留一条待确认。
                        // 三种结果都留诊断——合并同样不许静默。
                        val outcome = container.pendingBillRepository.insertIfAbsent(bill)
                        record(
                            when (outcome) {
                                PendingInsertOutcome.INSERTED -> NotificationDropReason.PARSED
                                PendingInsertOutcome.MERGED_DUPLICATE ->
                                    NotificationDropReason.PENDING_DUPLICATE_MERGED
                                PendingInsertOutcome.ALREADY_SEEN -> NotificationDropReason.DEDUPED
                            },
                            amountFen = parsed.amountFen,
                            type = parsed.type.name
                        )
                        // 保留期 / 条数上限的清理**不在这里做**（2026-10-10 发布前 sweep / C1+W7）：
                        // 服务侧删除时没有任何界面能告知用户，与「不许静默丢弃…必须在确认弹窗里显式告知」
                        // 相冲突（通知到达时 App 多在后台，弹窗的 notice 只覆盖「本次前台调用真的清了东西」）。
                        // 清理及其告知一并收敛到前台唯一入口 PendingBillsReviewViewModel.expireStaleDrafts()。
                    }
                }
            }
        }
    }

    /**
     * 监听服务被系统接上 / 解绑（2026-10-06 追加）：本机诊断里最关键的一条证据。
     *
     * 授权状态只说明「权限开着」，不代表服务此刻真的连着；只有这里出现过 LISTENER_CONNECTED，
     * 才能断定系统把回调交给了本 App。若一条都没有，就是系统侧没接上（权限勾错 App、App 被强杀 /
     * 禁止自启、安装后未重启等），与解析规则无关。
     */
    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationListenerBridge.attach(this)
        // 2026-11-11 批次 36 / R1：「最后一次连接时刻」正式版也写（只存时间，不存内容）。
        // 诊断事件仍只在测试版写，两件事刻意分开：前者是界面状态的数据来源，后者是排查用的流水。
        (application as? AccountBookApp)?.rememberListenerConnection(true)
        recordListenerEvent(NotificationDropReason.LISTENER_CONNECTED)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        NotificationListenerBridge.detach(this)
        // 写「断开时刻」必须走 applicationScope：本方法之后紧接着 onDestroy 会 cancel 服务自带的 scope
        (application as? AccountBookApp)?.rememberListenerConnection(false)
        recordListenerEvent(NotificationDropReason.LISTENER_DISCONNECTED)
    }

    private fun recordListenerEvent(reason: String) {
        if (!diagnosticsEnabled) return
        val container = (application as? AccountBookApp)?.container ?: return
        val now = System.currentTimeMillis()
        scope.launch {
            runCatching {
                container.notificationDiagnosticsStore.append(
                    NotificationDiagnosticEntry(
                        occurredAt = now,
                        packageName = "",
                        label = "监听服务",
                        reason = reason
                    )
                )
            }
        }
    }

    override fun onDestroy() {
        NotificationListenerBridge.detach(this)
        scope.cancel()
        super.onDestroy()
    }

}
