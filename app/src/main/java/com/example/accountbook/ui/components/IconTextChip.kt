package com.example.accountbook.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.domain.model.Account
import com.example.accountbook.domain.model.Category

/**
 * 选择列表的**三态判定层**（2026-09-24 批次 20 R1 / D1）：把 [IconDisplayMode] 翻译成
 * 「图标槽挂不挂 / 文字槽挂不挂」，是**唯一允许读 [IconDisplayMode.showsIcon] /
 * [IconDisplayMode.showsText] 的地方**。
 *
 * 分层（详见 `docs/20260924-需求分析-4.md` 第 1.5 节）：
 * - **层 A（本文件）**：三态判定 + 账户 / 分类薄封装 [AccountChip] / [CategoryChip]；
 * - **层 B**：[ContentChip] —— 行容器 / 圆角 / 背景 / 描边 / 点击 / 内边距 / 图标与文字槽，**不改**；
 * - **层 C**：[AccountIcon] / [CategoryIcon]（图标本体），**不改**。
 *
 * **可重写 / 不可重写的边界**：
 * - 页面**可以**重写样式参数（`textStyle` / `contentPadding` / `shape` / `iconSpacing` /
 *   `containerColor` / `contentColor` / `modifier`）与两个槽（`icon` 用什么图标、`label` 文案）；
 * - 页面**不可**重写：① 三态判定本身（只传 `mode`，不得传 `showIcon` / `showText` 布尔）；
 *   ② 选中态语义（主色 18% 容器 + 主色描边，由 [ContentChip] 固定）；
 *   ③ 无障碍契约——本组件**不在 chip 上再挂 chip 级 `contentDescription`**，只图标时由传入
 *   `icon` 槽里的 [AccountIcon] / [CategoryIcon] 内 desc 承担。
 *
 * **例外**：统计页分类占比图例（`showsCategoryLegendIcon`）是唯一合法的特例口径——
 * 只「只文字」隐藏图标、名称恒显示，不接入本组件。
 *
 * @param mode 三态（唯一判定入口）
 * @param label 文字槽文案（`showsText` 为 false 时不渲染）
 * @param accentColor 该条目的主题色（账户 / 分类色）
 * @param icon 图标槽（`showsIcon` 为 false 时不渲染）
 */
@Composable
fun IconTextChip(
    mode: IconDisplayMode,
    label: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    iconSpacing: Dp = 6.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    shape: Shape = RoundedCornerShape(12.dp),
    containerColor: Color? = null,
    contentColor: Color? = null
) {
    ContentChip(
        selected = selected,
        onClick = onClick,
        accentColor = accentColor,
        modifier = modifier,
        icon = if (mode.showsIcon) icon else null,
        text = if (mode.showsText) label else null,
        textStyle = textStyle,
        iconSpacing = iconSpacing,
        contentPadding = contentPadding,
        shape = shape,
        containerColor = containerColor,
        contentColor = contentColor
    )
}

/**
 * 账户 chip：三种记账模式的账户选择（支出 / 收入 / 转账转出与转入）共用本组件，
 * 按 [mode] 三态渲染图标与文字。2026-09-24 批次 20 D1 从 `RecordScreen` 的 private
 * 上移为公共薄封装，让记账页 / 账单页 / 目标弹窗 / 还款弹窗都走同一个账户选择封装。
 *
 * 默认内边距与图标盒尺寸（10×8dp / 28dp 盒 / 16dp 图标）与记账页原样一致；
 * 需要更紧凑时由调用方传 `contentPadding` / `iconBoxSize` / `iconSize`。
 * 只图标时无障碍文案由 [AccountIcon] 内的 contentDescription 承担，**不在 chip 上再挂一层 desc**。
 */
@Composable
fun AccountChip(
    account: Account,
    label: String,
    selected: Boolean,
    mode: IconDisplayMode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    iconSpacing: Dp = 6.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    shape: Shape = RoundedCornerShape(12.dp),
    iconBoxSize: Dp = 28.dp,
    iconSize: Dp = 16.dp
) {
    IconTextChip(
        mode = mode,
        label = label,
        selected = selected,
        accentColor = parseHexColor(account.colorHex),
        onClick = onClick,
        icon = { AccountIcon(account = account, boxSize = iconBoxSize, iconSize = iconSize) },
        modifier = modifier,
        textStyle = textStyle,
        iconSpacing = iconSpacing,
        contentPadding = contentPadding,
        shape = shape
    )
}

/**
 * 分类 chip：与账户 chip 同款视觉；同样受 [mode] 三态控制——
 * 只图标 / 只文字 / 图标+文字。只图标时由 [CategoryIcon] 内的 contentDescription 承担无障碍。
 *
 * 默认尺寸与记账页原样一致；账单页筛选行传 `iconBoxSize = 20.dp` / `iconSize = 14.dp`
 * 与 `labelLarge` / 8×6dp 内边距（尺寸口径见 2026-09-24 批次 18 D3）。
 */
@Composable
fun CategoryChip(
    category: Category,
    selected: Boolean,
    mode: IconDisplayMode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    iconSpacing: Dp = 6.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    shape: Shape = RoundedCornerShape(12.dp),
    iconBoxSize: Dp = 28.dp,
    iconSize: Dp = 16.dp
) {
    IconTextChip(
        mode = mode,
        label = category.name,
        selected = selected,
        accentColor = parseHexColor(category.colorHex),
        onClick = onClick,
        icon = { CategoryIcon(category = category, boxSize = iconBoxSize, iconSize = iconSize) },
        modifier = modifier,
        textStyle = textStyle,
        iconSpacing = iconSpacing,
        contentPadding = contentPadding,
        shape = shape
    )
}
