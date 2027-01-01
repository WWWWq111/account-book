package com.example.accountbook.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)

val Purple40 = Color(0xFF6650A4)
val PurpleGrey40 = Color(0xFF625B71)
val Pink40 = Color(0xFF7D5260)

/**
 * 语义色（2026-09-11 排查修复）：原先只有一组固定值，深色模式下对比不足
 * （大红 #E53935 / 深绿 #2E7D32 压在深色底上发闷、与背景拉不开层次）。
 * 现按 light / dark 各给一份，取值规则与 Material3 的错误色/主色一致：
 * 浅色底用深色（对比 ≈4.5:1）、深色底用浅色（对比 ≈4.5:1 以上）。
 *
 * 取色用可组合函数 [appExpenseColor] / [appIncomeColor]（自动跟随
 * [LocalAppDarkTheme]，即设置里的「深色模式」而非只看系统），
 * 不要把下面的常量直接写进界面。
 */

/** 支出统一展示色（浅色模式） */
val ExpenseColorLight = Color(0xFFE53935)

/** 收入统一展示色（浅色模式） */
val IncomeColorLight = Color(0xFF2E7D32)

/** 支出统一展示色（深色模式）：提亮后的红，深底上仍清晰 */
val ExpenseColorDark = Color(0xFFEF5350)

/** 收入统一展示色（深色模式）：提亮后的绿，深底上仍清晰 */
val IncomeColorDark = Color(0xFF66BB6A)

/**
 * 按当前主题取「支出」语义色（**只能在组合函数内调用**）：
 * 深色模式取 [ExpenseColorDark]，否则取 [ExpenseColorLight]。
 *
 * 跟随的是 [LocalAppDarkTheme]（设置里的「深色模式」实际生效值），不是只看系统。
 * 之所以不把这个函数直接叫 `ExpenseColor()`：它与同名属性生成的 JVM getter 都是
 * `ExpenseColor`，同一文件内会触发「平台声明冲突」（JVM 签名相同无法共存），
 * 故用 `app` 前缀区分；函数体里走 [expenseColorValue] 纯函数取色，方便单测。
 */
@Composable
@ReadOnlyComposable
fun appExpenseColor(): Color =
    expenseColorValue(LocalAppDarkTheme.current ?: isSystemInDarkTheme())

/** 按当前主题取「收入」语义色，规则与 [appExpenseColor] 相同（只能在组合函数内调用） */
@Composable
@ReadOnlyComposable
fun appIncomeColor(): Color =
    incomeColorValue(LocalAppDarkTheme.current ?: isSystemInDarkTheme())

/**
 * 深浅取值（纯函数，便于单测与预览）：参数为 true 时用深色模式的一组。
 */
internal fun expenseColorValue(dark: Boolean): Color =
    if (dark) ExpenseColorDark else ExpenseColorLight

internal fun incomeColorValue(dark: Boolean): Color =
    if (dark) IncomeColorDark else IncomeColorLight

/**
 * 目标进度条「刻度」色（浅色模式）：比轨道 `surfaceVariant` 深一档，25/50/75% 三条线肉眼可辨。
 */
val ProgressTickColorLight = Color(0xFFCAC4D0)

/**
 * 目标进度条「刻度」色（深色模式）：**必须同时区别于轨道与边框**。
 *
 * M3 默认深色方案里 `surfaceVariant`（轨道）与 `outlineVariant` 同为 `#49454F`，
 * 直接拿 `outlineVariant` 当刻度会与轨道完全同色（2026-09-18 像素实测两者均为 (73,69,79)、
 * 刻度在深色下不可见），故取轨道 `#49454F` 与边框 `outline` `#938F99` 的中间值，
 * 保证「轨道 / 边框 / 填充 / 刻度」四者可分辨。
 */
val ProgressTickColorDark = Color(0xFF6E6A74)

/** 按当前主题取目标进度条刻度色（**只能在组合函数内调用**，跟随 [LocalAppDarkTheme]） */
@Composable
@ReadOnlyComposable
fun appProgressTickColor(): Color =
    progressTickColorValue(LocalAppDarkTheme.current ?: isSystemInDarkTheme())

/** 刻度色深浅取值（纯函数，便于单测与预览） */
internal fun progressTickColorValue(dark: Boolean): Color =
    if (dark) ProgressTickColorDark else ProgressTickColorLight
