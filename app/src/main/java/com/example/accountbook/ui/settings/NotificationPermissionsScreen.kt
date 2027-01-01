package com.example.accountbook.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.accountbook.data.notification.NotificationConnectionReport
import com.example.accountbook.data.notification.NotificationListenerBridge
import com.example.accountbook.data.notification.NotificationPermissions
import com.example.accountbook.data.notification.NotificationRebindReport
import com.example.accountbook.data.notification.NotificationSourceLabels
import com.example.accountbook.data.notification.RebindResult
import com.example.accountbook.data.notification.RebindStatus
import com.example.accountbook.di.AppContainer
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.LocalAppToast
import com.example.accountbook.ui.components.showOrIgnore
import com.example.accountbook.ui.components.ToastSeverity
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 「通知栏记账权限」独立页面（2026-10-06 用户要求）。
 *
 * 为什么单独一页：真机实测这台 OPPO/ColorOS 上，光有「通知使用权」不够——还要允许后台活动 /
 * 自启动 / 移出应用速冻，缺一项都会表现为「授权了但一条通知都收不到」。把这些项集中在一页，
 * 用户能自查、返修时也能自己先排查。
 *
 * 口径：**只查询 + 引导**，不申请自启动 / 前台服务 / 电池白名单，也不绕过 ROM 后台限制；
 * 能检测的如实显示，检测不到的明确写「无法检测」。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NotificationPermissionsScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val toast = LocalAppToast.current
    val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf(NotificationPermissions.isListenerGranted(context)) }
    var connected by remember { mutableStateOf(NotificationListenerBridge.isConnected) }
    var ignoringBattery by remember { mutableStateOf(NotificationPermissions.isIgnoringBatteryOptimizations(context)) }
    // 「重试连接」按下后的等待态：系统重绑是异步的，旧代码按下后同步读一次就下结论（必然显示未连接）
    var checking by remember { mutableStateOf(false) }
    // 等满 8 秒仍未接上时，把「真正的出路」留在页面上（toast 2.2 秒就消失，用户来不及照着做）
    var stillClosedLines by remember { mutableStateOf<List<String>>(emptyList()) }
    // 最近一次重绑结果：诊断信息里要带上它（否则用户复制出去的只有「未连接」，看不出请求过什么）
    var lastRebind by remember { mutableStateOf<RebindResult?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val prefs by container.preferencesRepository.preferences
        .collectAsStateWithLifecycle(initialValue = null)
    // 本次开机时刻：判定「上次连接是否早于本次开机」要用（elapsedRealtime 从开机起算，不受用户改表影响）
    val bootMillis = remember { System.currentTimeMillis() - SystemClock.elapsedRealtime() }
    val connectionLines = remember(connected, prefs, bootMillis) {
        NotificationConnectionReport.lines(
            NotificationConnectionReport.Snapshot(
                connectedNow = connected,
                lastConnectedAtMillis = prefs?.lastListenerConnectedAtMillis,
                lastDisconnectedAtMillis = prefs?.lastListenerDisconnectedAtMillis,
                nowMillis = System.currentTimeMillis(),
                bootMillis = bootMillis
            )
        )
    }

    // 回到本页（RESUMED）就重查：用户去系统设置改完返回必须立刻反映。
    // 停在 RESUMED 期间**双向**复查：未连上时每 2 秒追一次（最多 60 秒，系统重绑是异步的），
    // 已连上后改成每 5 秒一次——页面停留期间系统也可能解绑，只查一次会让页面一直谎报「已连接」。
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            granted = NotificationPermissions.isListenerGranted(context)
            connected = NotificationListenerBridge.isConnected
            ignoringBattery = NotificationPermissions.isIgnoringBatteryOptimizations(context)
            var waited = 0
            while (true) {
                if (!connected && waited < POLL_ROUNDS) {
                    delay(POLL_INTERVAL_MILLIS)
                    waited++
                } else {
                    delay(STEADY_INTERVAL_MILLIS)
                }
                val nowConnected = NotificationListenerBridge.isConnected
                // 连着却显示「未授权」是自相矛盾的（真机实测会这样：授权是在系统设置里完成，
                // 本页只在 RESUMED 时读过一次），所以每次都把授权状态一起重读
                val nowGranted = NotificationPermissions.isListenerGranted(context)
                if (nowConnected != connected || nowGranted != granted) {
                    connected = nowConnected
                    granted = nowGranted
                    // 连上之后再弹「等 8 秒仍没接上」就自相矛盾了，清掉
                    if (nowConnected) stillClosedLines = emptyList()
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("管理权限") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            SectionTitle("需要的设备侧权限")
            PermissionRow(
                title = "通知使用权",
                state = if (granted) "已授权" else "未授权 —— 功能不会生效",
                ok = granted,
                hintLines = listOf("系统设置 → 通知 → 通知使用权（各 ROM 位置不同）；授权后由系统把通知回调交给本 App"),
                actionLabel = if (granted) null else "去授权"
            ) {
                // 打不开设置页必须说出来（旧代码 runCatching 吞掉异常，用户点了没反应也不知道为什么）
                if (!openListenerSettings(context)) {
                    toast.showOrIgnore("打不开系统设置，请手动到 设置 → 通知 → 通知使用权", ToastSeverity.ERROR)
                }
            }

            PermissionRow(
                title = "监听服务连接",
                state = when {
                    connected -> "已连接"
                    granted -> "未连接 —— 系统当前没把通知交给本应用"
                    else -> "未连接 —— 先在上面的「通知使用权」里授权"
                },
                ok = connected,
                hintLines = listOf(
                    "「已启用」不等于「已连接」：系统设置里勾着本应用，只说明登记过，不代表系统此刻真的把通知交过来",
                    "重试连接会请求系统重新绑定；重绑是异步的，本页会自动等 8 秒复查，不用反复点"
                ),
                actionLabel = if (checking) "正在等待系统接上…" else "重试连接",
                statusLines = connectionLines,
                warningLines = stillClosedLines,
                footer = if (granted && !connected) {
                    {
                        RebindEscapeHint(
                            onOpenSettings = {
                                if (!openListenerSettings(context)) {
                                    toast.showOrIgnore(
                                        "打不开系统设置，请手动到 设置 → 通知 → 通知使用权",
                                        ToastSeverity.ERROR
                                    )
                                }
                            }
                        )
                    }
                } else {
                    null
                }
            ) {
                // 等待期间不再重复发请求：连点只会让「到底哪次生效」更难判断
                if (!checking) {
                    val result = NotificationListenerBridge.requestRebind(context)
                    lastRebind = result
                    // 分点 + 友好名（用户 2026-10-06 要求）：文案由纯函数拼装，包名经系统标签 / 已知来源表转可读名
                    toast.showOrIgnore(
                        NotificationRebindReport.lines(result) { NotificationSourceLabels.resolve(context, it) }
                            .joinToString("\n"),
                        if (result.status == RebindStatus.REQUESTED) ToastSeverity.INFO else ToastSeverity.ERROR
                    )
                    stillClosedLines = emptyList()
                    connected = NotificationListenerBridge.isConnected
                    if (result.status == RebindStatus.REQUESTED && !connected) {
                        checking = true
                        scope.launch {
                            var ok = false
                            var waited = 0
                            // 1 秒 / 3 秒 / 8 秒各复查一次：系统绑定是异步的，同步读到的必然是旧值
                            for (step in RETRY_STEPS_MILLIS) {
                                delay(step)
                                waited += (step / 1000L).toInt()
                                if (NotificationListenerBridge.isConnected) {
                                    ok = true
                                    break
                                }
                            }
                            connected = NotificationListenerBridge.isConnected
                            checking = false
                            if (ok) {
                                granted = NotificationPermissions.isListenerGranted(context)
                                stillClosedLines = emptyList()
                                toast.showOrIgnore("已连接：系统刚把通知交给本应用", ToastSeverity.SUCCESS)
                            } else {
                                // 失败不静默：toast 给结论，页面留下能照着做的三步（toast 2.2 秒就消失）
                                stillClosedLines = NotificationRebindReport.stillClosedLines(waited)
                                toast.showOrIgnore("仍未连接：按页面提示把通知使用权关掉再打开", ToastSeverity.ERROR)
                            }
                        }
                    }
                }
            }

            PermissionRow(
                title = "后台运行 / 自启动 / 省电",
                state = when (ignoringBattery) {
                    true -> "已允许后台活动（不受电池优化限制）"
                    false -> "可能被限制 —— 建议设为「不优化」"
                    null -> "无法检测 —— 请在系统设置里手动确认"
                },
                ok = ignoringBattery == true,
                hintLines = listOf(
                    "ColorOS：应用管理 → 耗电管理 → 允许后台活动；手机管家 → 自启动；电池 → 应用速冻 / 深度睡眠 → 移出；最近任务里加锁",
                    "这些项各 ROM 名称不同，且没有公开接口可检测，只能手动确认"
                ),
                actionLabel = "打开应用信息"
            ) {
                runCatching {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "本应用不会主动开启这些权限，也不会替你做任何系统设置的修改——是否授权完全由你决定。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(20.dp))
            SectionTitle("为什么需要这些")
            Text(
                text = "通知栏记账靠系统的「通知监听服务」取账单：权限只是第一步，国产 ROM 还会限制后台，" +
                    "一旦 App 进程被系统回收又没被重新绑定，这段时间到达的通知就收不到（系统不回填历史通知）。",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "本页只做「查询 + 引导」：不申请自启动 / 前台服务 / 电池白名单，也不绕过系统后台限制。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "隐私：通知原文与解析结果只存本机，不上传、不进备份；还没识别出来的来源只记包名与次数（不记通知内容）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(24.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppCapsuleButton(
                    text = "刷新状态",
                    onClick = {
                        // 重读前先留一份快照：用户点了按钮就必须看到结果（此前是静默重读，点了没反应）
                        val before = PermissionStatusText.Snapshot(granted, connected, ignoringBattery)
                        granted = NotificationPermissions.isListenerGranted(context)
                        connected = NotificationListenerBridge.isConnected
                        ignoringBattery = NotificationPermissions.isIgnoringBatteryOptimizations(context)
                        val after = PermissionStatusText.Snapshot(granted, connected, ignoringBattery)
                        toast.showOrIgnore(
                            PermissionStatusText.refreshLines(before, after).joinToString("\n"),
                            ToastSeverity.INFO
                        )
                    },
                    style = AppButtonStyle.OUTLINED
                )
                // P1（2026-11-11 批次 36）：把「查不到就说不清」的三项一次性复制成可粘贴的一段文本，
                // 用户不必截图描述；内容只含本机状态与包名，不含任何通知原文。
                AppCapsuleButton(
                    text = "复制诊断信息",
                    onClick = {
                        val text = buildDiagnosticsText(
                            context = context,
                            granted = granted,
                            connected = connected,
                            ignoringBattery = ignoringBattery,
                            connectionLines = connectionLines,
                            lastRebind = lastRebind,
                            lastConnectedAtMillis = prefs?.lastListenerConnectedAtMillis,
                            lastDisconnectedAtMillis = prefs?.lastListenerDisconnectedAtMillis,
                            nowMillis = System.currentTimeMillis(),
                            prefsLoaded = prefs != null
                        )
                        val copied = AndroidNotificationGateway(context)
                            .copyToClipboard("account-book 通知诊断", text)
                        // 复制失败必须说出来：否则用户以为已经复制，粘贴出来却是上一条内容
                        toast.showOrIgnore(
                            if (copied) "诊断信息已复制，可直接粘贴反馈" else "复制失败：剪贴板不可用",
                            if (copied) ToastSeverity.SUCCESS else ToastSeverity.ERROR
                        )
                    },
                    style = AppButtonStyle.OUTLINED
                )
                // 「返回」按钮已按要求移除：顶栏左侧箭头是唯一返回入口（页面上两个入口重复且易误触）
            }
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

/** 重试后等系统接上的复查点（毫秒，相对上一次复查的间隔）：1 秒 / 3 秒 / 8 秒 */
private val RETRY_STEPS_MILLIS = listOf(1_000L, 2_000L, 5_000L)

/** 未连上时每 2 秒追问一次，最多 30 轮（约 60 秒）——够系统把重绑做完，又不至于一直空转 */
private const val POLL_INTERVAL_MILLIS = 2_000L
private const val POLL_ROUNDS = 30

/** 已连上后仍每 5 秒复查一次：页面停留期间系统也可能解绑，不复查就会一直显示「已连接」 */
private const val STEADY_INTERVAL_MILLIS = 5_000L

/**
 * 打开系统的「通知使用权」列表页；返回 false 表示这个 ROM 上没有可用去处（调用方必须提示，不许静默）。
 *
 * 退路是「应用信息」：少数 ROM 没有独立的通知使用权设置页，至少能让用户从应用信息里找到入口。
 */
private fun openListenerSettings(context: Context): Boolean {
    val opened = runCatching {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }.isSuccess
    if (opened) return true
    return runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            )
        )
    }.isSuccess
}

/**
 * 「复制诊断信息」的内容（2026-11-11 批次 36 / P1）。
 *
 * 只写**本机状态**：权限是否授予、系统认定几个监听方（含可读名与包名）、本进程是否连着、
 * 上次连接 / 断开的相对与绝对时间、最近一次重绑结论、后台是否受限、导出时刻。
 * 不写通知原文、不写账单内容——诊断信息是要用户粘给别人的，隐私边界必须在这里就守住。
 */
private fun buildDiagnosticsText(
    context: Context,
    granted: Boolean,
    connected: Boolean,
    ignoringBattery: Boolean?,
    connectionLines: List<String>,
    lastRebind: RebindResult?,
    lastConnectedAtMillis: Long?,
    lastDisconnectedAtMillis: Long?,
    nowMillis: Long,
    prefsLoaded: Boolean
): String {
    val gateway = AndroidNotificationGateway(context)
    val versionName = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "未知"
    val enabled = gateway.enabledListenerPackages()
    val out = mutableListOf<String>()
    out += "应用：${context.packageName} $versionName"
    out += "通知使用权：" + if (granted) "已授权" else "未授权"
    if (enabled.isEmpty()) {
        out += "已启用监听方：0 个（系统当前没有任何已启用监听方）"
    } else {
        out += "已启用监听方：" + enabled.size + " 个"
        enabled.forEach { pkg ->
            val name = gateway.resolveName(pkg)?.takeIf { it.isNotBlank() } ?: "未知来源"
            out += "  · " + name + "（" + pkg + "）"
        }
    }
    out += "监听服务已连接：" + if (connected) "是" else "否"
    connectionLines.forEach { out += "  · " + it }
    // 这两行**必须**与连接状态无关地出现：页面在「已连接」时会省略时间行，
    // 而用户复制出去的目的正是让排查方看到「上次到底连过没有、什么时候断的」。
    // 偏好还没加载完就写「从未连接过」是错的（读不到 ≠ 没发生），所以单列一个「未知」态
    out += "上次连接：" + when {
        !prefsLoaded -> "未知（本机偏好尚未加载，稍后重新复制一次）"
        lastConnectedAtMillis == null -> "从未连接过"
        else -> NotificationConnectionReport.describe(lastConnectedAtMillis, nowMillis)
    }
    out += "上次断开：" + when {
        !prefsLoaded -> "未知（本机偏好尚未加载，稍后重新复制一次）"
        lastDisconnectedAtMillis == null -> "从未断开过"
        else -> NotificationConnectionReport.describe(lastDisconnectedAtMillis, nowMillis)
    }
    if (lastRebind == null) {
        out += "最近一次重绑：本次进入页面后尚未点过「重试连接」"
    } else {
        out += "最近一次重绑：" + NotificationRebindReport.diagnosticText(lastRebind) {
            NotificationSourceLabels.resolve(context, it)
        }
    }
    out += "后台运行限制：" + when (ignoringBattery) {
        true -> "已允许后台活动"
        false -> "可能受限（未加入电池优化白名单）"
        null -> "无法检测"
    }
    out += "采集时间：" + DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .format(LocalDateTime.now())
    return out.joinToString("\n")
}

/**
 * 「系统一直不接上」时给出的唯一有效动作（2026-11-11 批次 36 / R3）。
 *
 * 为什么是「关掉再打开」而不是再点一次「重试连接」：`requestRebind` 只是让系统重新读一遍已有的登记，
 * 登记本身陈旧（或绑定记录已丢）时它是空操作；只有取消再授予通知使用权，系统才会真正重建绑定。
 */
@Composable
private fun RebindEscapeHint(onOpenSettings: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
    ) {
        Text(
            text = "还没连上？到系统设置里把本应用的通知使用权关掉，再重新打开——这是唯一能强制系统重建绑定的动作。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(6.dp))
        AppCapsuleButton(
            text = "打开通知使用权设置",
            onClick = onOpenSettings,
            style = AppButtonStyle.OUTLINED
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    state: String,
    ok: Boolean,
    hintLines: List<String>,
    actionLabel: String?,
    statusLines: List<String> = emptyList(),
    warningLines: List<String> = emptyList(),
    footer: (@Composable () -> Unit)? = null,
    onAction: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            // 说明一律收进标题右侧的叹号（应用内统一口径），地面不铺长句
            InfoHint(lines = hintLines, contentDescription = title + "说明")
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = if (ok) "✓" else "！",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
        }
        Text(
            text = state,
            style = MaterialTheme.typography.bodyMedium,
            color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
        )
        // 派生状态（上次连接 / 上次断开）：灰色小字，跟在状态行下面
        statusLines.forEach { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        // 需要用户处置的提示（重绑没成功）：红色小字，逐行给出，不挤进 toast
        warningLines.forEach { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        if (actionLabel != null) {
            Spacer(modifier = Modifier.height(6.dp))
            AppCapsuleButton(text = actionLabel, onClick = onAction, style = AppButtonStyle.OUTLINED)
        }
        footer?.invoke()
    }
}

/**
 * 「通知栏记账已开、但通知使用权没给」时的提示弹窗（2026-10-06 用户要求）。
 *
 * 只提示**能检测到**的缺失项；每次启动最多提示一次（用户点掉后本次启动不再打扰）。
 * 挂在 AppRoot，属于页面层之上的一级弹窗。
 */
@Composable
fun NotificationAccessPromptHost(container: AppContainer) {
    val prefs by container.preferencesRepository.preferences
        .collectAsStateWithLifecycle(initialValue = null)
    val context = LocalContext.current
    var granted by remember { mutableStateOf(true) }
    var dismissed by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            granted = NotificationPermissions.isListenerGranted(context)
        }
    }

    val current = prefs
    if (current == null || !current.notificationBillEnabled || granted || dismissed) return

    AlertDialog(
        onDismissRequest = { dismissed = true },
        title = { Text("通知栏记账还没生效") },
        text = {
            Text(
                "「通知栏记账」已开启，但系统还没有授予「通知使用权」，因此任何通知都不会被读取。\n" +
                    "请到系统设置里授权（也可以到 设置 →「通知栏记账」→「管理权限」里逐项自查）。"
            )
        },
        confirmButton = {
            AppCapsuleButton(
                text = "去授权",
                onClick = {
                    dismissed = true
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }
                }
            )
        },
        dismissButton = {
            AppCapsuleButton(
                text = "知道了",
                onClick = { dismissed = true },
                style = AppButtonStyle.OUTLINED
            )
        }
    )
}
