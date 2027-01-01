package com.example.accountbook.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

private val LightColorScheme = lightColorScheme(
    primary = Purple40,
    secondary = PurpleGrey40,
    tertiary = Pink40
)

private val DarkColorScheme = darkColorScheme(
    primary = Purple80,
    secondary = PurpleGrey80,
    tertiary = Pink80
)

/**
 * 当前是否为深色模式（2026-09-11 排查修复：语义色需要按深浅两套取值）。
 *
 * 这里必须用主题实际生效的 `darkTheme`，**不能在各处直接调 `isSystemInDarkTheme()`**：
 * 设置页支持「跟随系统 / 始终浅色 / 始终深色」，用户把应用锁成深色而系统仍是浅色时，
 * 只看系统会把浅色语义色画在深色底上（对比不足，正是本次要修的问题）。
 *
 * 默认值取系统设置，保证没有经过 [AccountBookTheme] 的调用方（预览/测试）也有合理取值。
 */
val LocalAppDarkTheme = staticCompositionLocalOf<Boolean?> { null }

@Composable
fun AccountBookTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography
    ) {
        // 语义色（支出红/收入绿）按同一份 darkTheme 取值，见 Color.kt 的 appExpenseColor()/appIncomeColor()
        CompositionLocalProvider(LocalAppDarkTheme provides darkTheme, content = content)
    }
}
