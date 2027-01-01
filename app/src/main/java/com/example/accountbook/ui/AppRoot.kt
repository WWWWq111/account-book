package com.example.accountbook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import com.example.accountbook.BuildConfig
import com.example.accountbook.data.preferences.DarkModeOption
import com.example.accountbook.domain.usecase.ExclusionLearner
import java.time.LocalDate
import com.example.accountbook.data.update.DownloadProgress
import com.example.accountbook.data.update.UpdateCheckResult
import com.example.accountbook.data.update.UpdateInfo
import com.example.accountbook.di.AppContainer
import com.example.accountbook.navigation.AppNavHost
import com.example.accountbook.navigation.Routes
import com.example.accountbook.ui.badge.NewFeatureRegistry
import com.example.accountbook.ui.components.AppBusyHost
import com.example.accountbook.ui.components.AppToastHost
import com.example.accountbook.ui.components.CreditSimplificationNoticeDialog
import com.example.accountbook.ui.components.LocalAppBusy
import com.example.accountbook.ui.components.LocalAppToast
import com.example.accountbook.ui.components.ToastSeverity
import com.example.accountbook.ui.components.VersionUpdateDialog
import com.example.accountbook.ui.components.rememberAppBusyState
import com.example.accountbook.ui.components.rememberAppToastState
import com.example.accountbook.ui.goal.GoalLaunchSummaryHost
import com.example.accountbook.ui.pending.PendingBillsReviewHost
import com.example.accountbook.ui.settings.NotificationAccessPromptHost
import com.example.accountbook.ui.components.DayRolloverEffect
import com.example.accountbook.ui.goal.GoalReachedDialog
import com.example.accountbook.ui.theme.AccountBookTheme
import kotlinx.coroutines.launch

/**
 * 应用根组合：读取主题设置，等待 DataStore 加载完成后进入主界面。
 */
@Composable
fun AppRoot(container: AppContainer) {
    // null 表示 DataStore 尚未加载完成，先显示空页面避免主题误判闪烁
    val prefs by container.preferencesRepository.preferences
        .collectAsStateWithLifecycle(initialValue = null)
    // 账单保存后的目标达成提示（2026-09-16）：记账页写入事件，这里统一弹窗
    val goalReached by container.pendingGoalReached.collectAsStateWithLifecycle()

    // 委托属性无法智能转换，先缓存为局部变量
    val currentPrefs = prefs

    // 启动静默检查更新（每日最多一次，无更新/失败均不打扰）
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateProgress by remember { mutableStateOf<DownloadProgress?>(null) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // 2026-10-21 批次 34 / N1：自动检查改成「一个入口 + 两个触发点」，并在入口里做去重与在途守卫，
    // 避免冷启动时「首次组合」与「RESUMED 立即回调」同时各发一次请求。
    var updateChecking by remember { mutableStateOf(false) }
    fun checkUpdateIfDue() {
        if (currentPrefs == null || updateInfo != null || updateChecking) return
        updateChecking = true
        scope.launch {
            try {
                val result = container.updateManager.checkOnLaunch()
                if (result is UpdateCheckResult.Available) updateInfo = result.info
            } finally {
                updateChecking = false
            }
        }
    }
    // 触发点 ①：偏好加载完成时立即查一次（冷启动不等 10 分钟心跳）
    LaunchedEffect(currentPrefs != null) {
        if (currentPrefs != null) checkUpdateIfDue()
    }
    // 排除特征自动学习（2026-12-03 批次 39 / R2）：每天最多一次，回到前台时补跑；不引 WorkManager。
    // 只读本机已有的 ≤40 字证据，产出写回偏好；失败静默（不写水位，下次打开重试），绝不打扰用户。
    var exclusionLearnRunning by remember { mutableStateOf(false) }
    fun learnExclusionFeaturesIfDue() {
        val prefs = currentPrefs ?: return
        if (exclusionLearnRunning) return
        val today = LocalDate.now().toString()
        if (prefs.lastExclusionLearnDate == today) return
        exclusionLearnRunning = true
        scope.launch {
            try {
                // 2026-12-06 存储重构：旧 DataStore JSON → 独立库。Application 已搬过一次，这里兜住
                // 「监听服务可能先于 Activity 收到通知」的竞态；搬完才删旧 key（幂等）。
                val repo = container.exclusionRuleRepository
                // 搬成功才删旧 key：Application 先启动时通常已经清掉；这里兜住竞态，避免规则被二次搬回。
                // 2026-12-06 审查 medium：读**原始**旧 key（未设置时返回 null），不要用带默认值 "[]" 的
                // 偏好字段——两个搬运入口口径必须一致（AccountBookApp 也用这个 accessor）。
                if (repo.importLegacy(container.preferencesRepository.legacyNotificationExclusionRules())) {
                    container.preferencesRepository.clearLegacyNotificationExclusionRules()
                }
                val rules = repo.getAll()
                // 没有证据就不学，也不写水位（以后加了清单当天仍可补学）
                if (rules.isEmpty()) return@launch
                val result = ExclusionLearner.learn(rules, System.currentTimeMillis())
                if (result.error == null) {
                    if (result.addedCount > 0) repo.applyDiff(result.rules)
                    container.preferencesRepository.markExclusionLearned(today, System.currentTimeMillis())
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // 自动学习失败不打扰用户；水位不写，下次打开会重试
            } finally {
                exclusionLearnRunning = false
            }
        }
    }
    // 触发点 ②：偏好加载完成时补查一次。冷启动时 RESUMED 往往早于偏好读完，只靠 ① 会漏掉当天这一次。
    LaunchedEffect(currentPrefs != null) {
        if (currentPrefs != null) learnExclusionFeaturesIfDue()
    }
    // 新功能红点（2026-12-03 批次 39 / R4）：按上次启动的版本号算出未读，写进偏好后由各入口自行显示。
    // 没有水位（6.0.x 升级 / 首次装 6.1.0）时把当前版本新增功能标为未读；降级安装（当前版本更旧）不改水位、也不补点。
    var featureDotsChecked by remember { mutableStateOf(false) }
    LaunchedEffect(currentPrefs != null) {
        val prefs = currentPrefs ?: return@LaunchedEffect
        if (featureDotsChecked) return@LaunchedEffect
        featureDotsChecked = true
        val currentVersion = NewFeatureRegistry.effectiveVersion(BuildConfig.VERSION_NAME)
        val lastSeen = prefs.lastSeenVersion
        if (lastSeen.isNotBlank() && NewFeatureRegistry.isNewer(lastSeen, currentVersion)) return@LaunchedEffect
        if (lastSeen == currentVersion) return@LaunchedEffect
        container.preferencesRepository.applyFeatureDotUpgrade(
            currentVersion = currentVersion,
            newlyUnread = NewFeatureRegistry.newlyUnread(lastSeen, currentVersion)
        )
    }
    // 触发点 ③：**回到前台时补查**（N1 的核心）。原实现只有「首次组合」一个触发点；开启通知监听后
    // 进程常驻，跨天后「打开应用」只是 onResume、不重建组合 → 当天永远不会自动检查（只能手动点）。
    // 复用 DayRolloverEffect：RESUMED 立即回调 + 间隔心跳；每日去重仍由 shouldCheck 保证，
    // 同一自然日内反复切前台不会重复请求。心跳取 10 分钟：够覆盖跨零点，又不白转。
    DayRolloverEffect(intervalMs = 10 * 60 * 1000L) {
        checkUpdateIfDue()
        learnExclusionFeaturesIfDue()
    }

    val darkTheme = when (currentPrefs?.darkMode ?: DarkModeOption.SYSTEM) {
        DarkModeOption.DARK -> true
        DarkModeOption.LIGHT -> false
        else -> isSystemInDarkTheme()
    }

    // 导航控制器上提：确认弹窗宿主挂在 AppRoot，点行进编辑页需要它（2026-10-06 批次 24 / R6）
    val navController = rememberNavController()

    AccountBookTheme(darkTheme = darkTheme) {
        val toastState = rememberAppToastState()
        val busyState = rememberAppBusyState()
        CompositionLocalProvider(LocalAppToast provides toastState, LocalAppBusy provides busyState) {
            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    // 设置尚未加载完成：先显示空页面，避免内容闪现
                    currentPrefs == null -> Unit
                    else -> AppNavHost(container = container, navController = navController)
                }
                // 更新弹窗展示期间：非弹窗区域加灰色蒙版并拦截点击，避免快速操作错过更新（弹窗仅按钮可关闭）
                if (updateInfo != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Gray.copy(alpha = 0.5f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                    )
                }
                // 下载失败提示：避免静默收起让用户误以为下载成功
                LaunchedEffect(downloadError) {
                    downloadError?.let { message ->
                        toastState.show(message, ToastSeverity.ERROR)
                        downloadError = null
                    }
                }
                // 阻塞型操作（首页刷新）整屏蒙版：盖住底部导航与 FAB 并吞掉点击
                AppBusyHost(
                    state = busyState,
                    modifier = Modifier.fillMaxSize()
                )
                // 应用级居中提示：位于弹窗之下、FAB/底部按钮之上，避免被底部元素遮挡
                AppToastHost(
                    state = toastState,
                    modifier = Modifier.align(Alignment.Center)
                )
                // 启动目标概览（2026-09-16 需求 2 / D4-a）：冷启动后每天最多一次，无目标/未开启时不占位
                GoalLaunchSummaryHost(container = container)
                // 待确认账单确认弹窗（2026-10-06 批次 24 / R5）：一级弹窗，Room 驱动；编辑路由激活时让位
                PendingBillsReviewHost(
                    container = container,
                    onEditAccounts = { navController.navigate(Routes.ACCOUNT_EDIT) },
                onManageCategories = { type -> navController.navigate(Routes.categories(type)) }
                )
                // 「通知栏记账已开但通知使用权未给」的一次性提示（2026-10-06 追加）
                // 2026-10-21：更新弹窗在展示时不弹它（避免两个弹窗同时抢焦点把更新提示挤掉），
                // 关掉更新弹窗后它会照常出现。
                if (updateInfo == null) NotificationAccessPromptHost(container = container)
            }
        }

        // 信用彻底简化升级强提示（2026-09-24 批次 17，破坏性清理的强制告知）：
        // 偏好加载完成且用户还没确认过时弹一次，只有「我知道了」一个按钮，**不许静默**。
        //
        // 全新安装**不该**看到这段破坏性清理说明：它没有任何可被删除的历史数据。但
        // [AppContainer.hadExistingDatabase] 只在「本进程打开数据库之前文件已存在」时为真——
        // 全新安装的首次启动必须为 false（数据库文件正是在那一次被创建的），于是第二次启动它会变成
        // true、而提示标记仍是 false，这段「你的分期与出账快照已永久删除」就会弹给一个从未有过这类
        // 数据的新用户。因此全新安装的**首次启动就把标记置为已确认**；只有真正升级（打开前文件已存在）
        // 才会走到下面的弹窗。判定抽成纯函数 [shouldMarkCreditNoticeShownOnLaunch]，由 JVM 单测钉住。
        LaunchedEffect(currentPrefs) {
            val prefs = currentPrefs ?: return@LaunchedEffect
            if (shouldMarkCreditNoticeShownOnLaunch(container.hadExistingDatabase, prefs.creditSimplificationNoticeShown)) {
                // 新装的静默补标记：写失败不打断启动（下次启动会重试，用户看不到任何弹窗），
                // 但**不许让异常冒出去**——那会打崩 LaunchedEffect 所在的启动协程。
                runCatching { container.preferencesRepository.markCreditSimplificationNoticeShown() }
            }
        }
        if (currentPrefs != null && container.hadExistingDatabase && !currentPrefs.creditSimplificationNoticeShown) {
            CreditSimplificationNoticeDialog(
                // 失败就地提示并保持弹窗打开（成功时偏好流翻 true，弹窗自然消失）；
                // 绝不用应用级 AppToast——它会被独立窗口的 AlertDialog 整个挡住。
                onConfirm = { onResult ->
                    scope.launch {
                        onResult(
                            runCatching { container.preferencesRepository.markCreditSimplificationNoticeShown() }
                                .exceptionOrNull()?.let { "保存失败：${it.message ?: "未知错误"}" }
                        )
                    }
                }
            )
        }

        // 目标达成提示（普通弹窗）：记账页保存成功后写入事件，这里展示一次
        if (goalReached.isNotEmpty()) {
            GoalReachedDialog(
                events = goalReached,
                onDismiss = { container.pendingGoalReached.value = emptyList() }
            )
        }

        updateInfo?.let { info ->
            VersionUpdateDialog(
                info = info,
                progress = updateProgress,
                onDismiss = {
                    updateInfo = null
                    updateProgress = null
                },
                onDownload = {
                    scope.launch {
                        updateProgress = DownloadProgress(fraction = 0f, bytesPerSecond = null)
                        // 2026-09-11 排查修复：下载与安装拆成两段独立 try（旧实现共用一个 try，
                        // 安装阶段异常会被报成「下载更新失败」）；签名文案由 UpdateManager 统一给出，
                        // 不再引导用户「卸载旧版」（卸载会连带清掉本地账目）
                        val file = try {
                            container.updateManager.download(info) { progress ->
                                updateProgress = progress
                            }
                        } catch (e: Exception) {
                            updateInfo = null
                            updateProgress = null
                            downloadError = "下载更新失败：${e.message ?: "未知错误"}"
                            return@launch
                        }
                        try {
                            val installError = container.updateManager.installOrFailureMessage(file)
                            updateInfo = null
                            updateProgress = null
                            if (installError != null) downloadError = installError
                        } catch (e: Exception) {
                            updateInfo = null
                            updateProgress = null
                            downloadError = "安装失败：${e.message ?: "未知错误"}"
                        }
                    }
                }
            )
        }
    }
}

/**
 * 全新安装是否应当在**首次启动**就把「信用彻底简化升级强提示」标记为已确认（**纯函数**）。
 *
 * [AppContainer.hadExistingDatabase] 的语义是「本进程打开数据库之前文件已存在」，它只在
 * 真正升级时为真；全新安装的首次启动为假（数据库文件正是那次创建的），第二次启动起就变真。
 * 若只看它是否弹窗，新用户会在第二次启动收到一段「你的分期与出账快照已被永久删除」的误导提示。
 * 因此全新安装（[hadExistingDatabase] = false）且尚未标记（[noticeShown] = false）时应当补标记。
 *
 * 升级路径（[hadExistingDatabase] = true）恒为 false：提示必须照常弹出，直到用户确认。
 */
internal fun shouldMarkCreditNoticeShownOnLaunch(
    hadExistingDatabase: Boolean,
    noticeShown: Boolean
): Boolean = !hadExistingDatabase && !noticeShown
