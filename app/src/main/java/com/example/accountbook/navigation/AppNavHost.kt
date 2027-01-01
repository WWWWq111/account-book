package com.example.accountbook.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.accountbook.di.AppContainer
import com.example.accountbook.domain.model.CategoryType
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.ui.account.AccountEditScreen
import com.example.accountbook.ui.account.AccountManageScreen
import com.example.accountbook.ui.account.AccountScreen
import com.example.accountbook.ui.badge.NewFeatureRegistry
import com.example.accountbook.ui.bills.BillsScreen
import com.example.accountbook.ui.category.CategoryScreen
import com.example.accountbook.ui.goal.GoalScreen
import com.example.accountbook.ui.settings.NotificationPermissionsScreen
import com.example.accountbook.ui.home.HomeScreen
import com.example.accountbook.ui.record.RecordScreen
import com.example.accountbook.ui.settings.SettingsScreen
import com.example.accountbook.ui.statistics.StatisticsScreen
import java.time.LocalDate

private data class BottomItem(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val bottomItems = listOf(
    BottomItem(Routes.HOME, "首页", Icons.Filled.Home),
    BottomItem(Routes.BILLS, "账单", Icons.AutoMirrored.Filled.List),
    BottomItem(Routes.ACCOUNTS, "账户", Icons.Filled.AccountBalanceWallet),
    BottomItem(Routes.STATISTICS, "统计", Icons.Filled.BarChart),
    BottomItem(Routes.SETTINGS, "设置", Icons.Filled.Settings)
)

/** 应用主导航：底部导航 + 各页面路由 */
@Composable
fun AppNavHost(
    container: AppContainer,
    navController: NavHostController = rememberNavController()
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    // A 类「新功能未读」红点（2026-12-03 批次 39 / R4）：底部导航入口是设置页
    val prefs by container.preferencesRepository.preferences
        .collectAsStateWithLifecycle(initialValue = null)
    val hasSettingsFeatureDot = NewFeatureRegistry.hasSettingsDot(
        pending = prefs?.pendingFeatureDots ?: emptySet()
    )
    // B 类「暂存账单」红点（批次 39 / R5）：error 色，只有全部转正后消失
    val suspendedBills by container.suspendedBillRepository.observeAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val hasSuspendedDot = suspendedBills.isNotEmpty()

    Scaffold(
        bottomBar = {
            if (currentRoute in Routes.bottomBarRoutes) {
                NavigationBar {
                    bottomItems.forEach { item ->
                        NavigationBarItem(
                            selected = currentRoute == item.route,
                            onClick = {
                                navController.navigate(item.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                val badgeColor = when {
                                    item.route == Routes.SETTINGS && hasSettingsFeatureDot ->
                                        MaterialTheme.colorScheme.primary

                                    item.route == Routes.BILLS && hasSuspendedDot ->
                                        MaterialTheme.colorScheme.error

                                    else -> null
                                }
                                if (badgeColor != null) {
                                    BadgedBox(badge = { Badge(containerColor = badgeColor) }) {
                                        Icon(imageVector = item.icon, contentDescription = item.label)
                                    }
                                } else {
                                    Icon(imageVector = item.icon, contentDescription = item.label)
                                }
                            },
                            label = { Text(item.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        // 首页/账单页「请先创建账户 → 去创建」共用：切到账户 Tab，保留各 Tab 自己的返回栈状态
        val goAccountsTab: () -> Unit = {
            navController.navigate(Routes.ACCOUNTS) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    container = container,
                    onAddRecord = { navController.navigate(Routes.RECORD) },
                    onRecordClick = { recordId -> navController.navigate(Routes.recordEdit(recordId)) },
                    onGoAccounts = goAccountsTab,
                    // 目标卡「管理」与目标提醒点按（2026-09-16 需求 2；2026-09-24 批次 17 起提醒只剩目标）
                    onManageGoals = { navController.navigate(Routes.GOAL) },
                    onEditSuspendedBill = { id -> navController.navigate(Routes.recordSuspended(id)) }
                )
            }
            composable(Routes.BILLS) {
                BillsScreen(
                    container = container,
                    onRecordClick = { recordId -> navController.navigate(Routes.recordEdit(recordId)) },
                    onAddRecord = { navController.navigate(Routes.RECORD) },
                    // 点分组日期标题：进入记一笔页并预填该日期（时间取当前时间）
                    onAddRecordAtDate = { date -> navController.navigate(Routes.recordNew(date)) },
                    onGoAccounts = goAccountsTab,
                    onEditSuspendedBill = { id -> navController.navigate(Routes.recordSuspended(id)) }
                )
            }
            composable(Routes.ACCOUNTS) {
                AccountScreen(
                    container = container,
                    onManageAccounts = { navController.navigate(Routes.ACCOUNT_MANAGE) },
                    onManageGoals = { navController.navigate(Routes.GOAL) }
                )
            }
            composable(Routes.GOAL) {
                GoalScreen(
                    container = container,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Routes.ACCOUNT_MANAGE) {
                AccountManageScreen(
                    container = container,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Routes.ACCOUNT_EDIT) {
                // 2026-09-24 复核：本页只用 AccountViewModel（Factory 从 Application 取容器），
                // 不再需要 AppContainer 参数
                AccountEditScreen(
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Routes.STATISTICS) {
                // 统计页是**只读**页（2026-10-17 批次 30）：点账单只弹只读详情，不再跳编辑页
                StatisticsScreen(container = container)
            }
            composable(Routes.NOTIFICATION_PERMISSIONS) {
                NotificationPermissionsScreen(
                    container = container,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    container = container,
                    onManageGoals = { navController.navigate(Routes.GOAL) },
                    onOpenNotificationPermissions = { navController.navigate(Routes.NOTIFICATION_PERMISSIONS) }
                )
            }
            composable(Routes.RECORD) {
                RecordScreen(
                    container = container,
                    recordId = 0L,
                    onDone = { navController.popBackStack() },
                    onManageCategories = { type -> navController.navigate(Routes.categories(type)) },
                    onEditAccounts = { navController.navigate(Routes.ACCOUNT_EDIT) }
                )
            }
            composable(
                route = Routes.RECORD_NEW,
                arguments = listOf(navArgument(Routes.RECORD_ARG_DATE) { type = NavType.StringType })
            ) { entry ->
                // 日期以 ISO（yyyy-MM-dd）传参；解析失败按不预填处理，不阻塞进入记一笔页
                val initialDate = entry.arguments
                    ?.getString(Routes.RECORD_ARG_DATE)
                    ?.let { raw -> runCatching { LocalDate.parse(raw) }.getOrNull() }
                RecordScreen(
                    container = container,
                    recordId = 0L,
                    initialDate = initialDate,
                    onDone = { navController.popBackStack() },
                    onManageCategories = { type -> navController.navigate(Routes.categories(type)) },
                    onEditAccounts = { navController.navigate(Routes.ACCOUNT_EDIT) }
                )
            }
            composable(
                route = Routes.RECORD_SUSPENDED,
                arguments = listOf(navArgument(Routes.RECORD_ARG_SUSPENDED_ID) { type = NavType.LongType })
            ) { entry ->
                val suspendedId = entry.arguments?.getLong(Routes.RECORD_ARG_SUSPENDED_ID) ?: 0L
                RecordScreen(
                    container = container,
                    recordId = 0L,
                    suspendedBillId = suspendedId,
                    onDone = { navController.popBackStack() },
                    onManageCategories = { type -> navController.navigate(Routes.categories(type)) },
                    onEditAccounts = { navController.navigate(Routes.ACCOUNT_EDIT) }
                )
            }
            composable(
                route = Routes.RECORD_EDIT,
                arguments = listOf(navArgument(Routes.RECORD_ARG_ID) { type = NavType.LongType })
            ) { entry ->
                val recordId = entry.arguments?.getLong(Routes.RECORD_ARG_ID) ?: 0L
                RecordScreen(
                    container = container,
                    recordId = recordId,
                    onDone = { navController.popBackStack() },
                    onManageCategories = { type -> navController.navigate(Routes.categories(type)) },
                    onEditAccounts = { navController.navigate(Routes.ACCOUNT_EDIT) }
                )
            }
            // 待确认账单编辑：**不再是一条 nav 路由**（2026-10-06 批次 25 / D1）——
            // 它改为覆盖在确认弹窗之上的全屏弹层，见 PendingBillsReviewHost 内的 PendingBillEditOverlay。
            composable(
                route = Routes.CATEGORIES,
                arguments = listOf(
                    navArgument(Routes.CATEGORIES_ARG_TYPE) {
                        type = NavType.StringType
                        defaultValue = RecordType.EXPENSE.name
                    }
                )
            ) { entry ->
                // 记一笔页当前的收/支选择决定了分类管理页两个分区的先后顺序
                val recordType = entry.arguments?.getString(Routes.CATEGORIES_ARG_TYPE)
                    ?.let { name -> runCatching { RecordType.valueOf(name) }.getOrNull() }
                    ?: RecordType.EXPENSE
                CategoryScreen(
                    container = container,
                    preferredType = if (recordType == RecordType.INCOME) {
                        CategoryType.INCOME
                    } else {
                        CategoryType.EXPENSE
                    },
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}