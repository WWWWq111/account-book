package com.example.accountbook.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 强制提醒弹窗里「改后状态」的符号（2026-09-13 用户要求：所有强制确认弹窗都要标出改成了什么）。
 *
 * - [CHECK]：变成「开启 / 生效 / 已保留」；
 * - [CLOSE]：变成「关闭 / 删除 / 清零」这类**减损**结果；
 * - [ARROW]：数值变化（金额 A → B），语义中性。
 */
enum class ConfirmSymbol { CHECK, CLOSE, ARROW }

/**
 * 一条「改后状态」：[text] 是**改前那半句**（普通文字），[mark] 是改后状态（单独着色 + 加符号）。
 *
 * ⚠️ **箭头由组件渲染，调用方不要在 [text] 末尾自己写「→」**（2026-09-13 修正）：符号是这一个决策的唯一
 * 渲染点，调用方再画一个就会出现「→ ➜」两个箭头，改符号时也会留下孤儿字符。
 *
 * 例：`ConfirmLine("可用额度：已开启", ConfirmMark("关闭", ConfirmSymbol.CLOSE, danger = true))`。
 */
data class ConfirmLine(val text: String, val mark: ConfirmMark? = null)

/** 改后的状态：[text] 为状态文案，[symbol] 为符号，[danger] = true 用警示色（关闭 / 删除 / 清零） */
data class ConfirmMark(
    val text: String,
    val symbol: ConfirmSymbol = ConfirmSymbol.ARROW,
    val danger: Boolean = false
)

/**
 * **强制提醒弹窗**：重要的金额 / 账单变更在真正落库前必须再过一层（2026-09-12 用户定稿）。
 *
 * 适用场景（别扩大也不要缩小）：① 还款、② 结清分期、③ 重置子账户（会清空余额/待还）、④ 导入备份、
 * ⑤ 功能开关（2026-09-13 追加）。
 * **已经是确认弹窗的不要再套一层**：删除账单、删除子/父账户、清空全部账目、批量删除分类。
 *
 * 用法：把原本直接落库的回调改成先写「待确认」状态，再用本弹窗渲染提醒；
 * 用户点提醒弹窗的确认按钮后才调用 ViewModel。**取消则回到下层弹窗**（下层弹窗保持打开、用户填的内容不丢），
 * 这也正是它必须是二级弹窗的原因。
 *
 * **样式约定（2026-09-13 用户定稿）**：
 * 1. 标题是**特殊样式**：警示图标 + 加粗 + 语义色（`error` / `primary`），一眼能认出「这是最后一次确认」；
 * 2. 正文里**每一条真正的状态改变**都要用 [results] 传进来，由本组件把「改后状态」单独着色并加符号
 *    （关闭 / 删除 / 清零用警示色 + ✕），**不要把这些状态混在 [lines] 的普通文字里**；
 * 3. [lines] 只留说明与后果句。
 *
 * @param title 提醒标题（例：「确认还款」）
 * @param results 改后状态行：**渲染在正文最上方**，逐条带符号与语义色（没有可标的就不传）
 * @param lines 说明 / 后果正文，**一个元素 = 一条**，逐条换行（不要把要点堆成一段）
 * @param confirmText 确认按钮文案，要写清动作（「确认还款」「确认结清」「确认重置」），不要只写「确定」
 * @param dialogDepth 本弹窗自身的层级：**从弹窗里触发的一律传 1**（叠在一级弹窗之上 → 二级弹窗，
 *   遮罩加深 + 半透明卡片）；从页面上触发的传 0（默认，系统 AlertDialog）。口径见 AGENTS.md「弹窗分级规则」
 * @param isDanger 破坏性操作（重置）用警示色（标题、图标与确认按钮一起转红）
 */
@Composable
fun ConfirmActionDialog(
    title: String,
    lines: List<String> = emptyList(),
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dialogDepth: Int = 0,
    dismissText: String = "取消",
    isDanger: Boolean = false,
    results: List<ConfirmLine> = emptyList()
) {
    val level = DialogLevel.forDepth(dialogDepth)
    if (level.chrome == DialogChrome.System) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { ConfirmTitle(title = title, isDanger = isDanger) },
            text = { ConfirmBody(results = results, lines = lines) },
            confirmButton = {
                AppCapsuleButton(text = confirmText, onClick = onConfirm, isDanger = isDanger)
            },
            dismissButton = {
                AppCapsuleButton(
                    text = dismissText,
                    onClick = onDismiss,
                    style = AppButtonStyle.OUTLINED
                )
            }
        )
    }
    if (level.chrome == DialogChrome.Overlay) {
        OverlayDialogShell(level = level, onDismiss = onDismiss) {
            ConfirmTitle(title = title, isDanger = isDanger)
            Spacer(modifier = Modifier.height(12.dp))
            ConfirmBody(results = results, lines = lines)
            Spacer(modifier = Modifier.height(16.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                DialogButtons(
                    confirmText = confirmText,
                    onConfirm = onConfirm,
                    confirmIsDanger = isDanger,
                    dismissText = dismissText,
                    onDismiss = onDismiss
                )
            }
        }
    }
}

/**
 * 提醒标题：**特殊样式**（2026-09-13 用户要求）——警示图标 + 加粗 + 语义色，
 * 让「这是最后一次确认、点下去就落库」在一眼之内就能认出来（普通信息弹窗的标题仍是朴素样式）。
 *
 * 颜色：破坏性操作用 `error`，其余用 `primary`；图标与文字同色，不额外引入新的配色语义。
 */
@Composable
private fun ConfirmTitle(title: String, isDanger: Boolean) {
    val color = if (isDanger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

/**
 * 提醒正文：**改后状态行在前、说明句在后**，超长时在弹窗内滚动（与说明弹窗同一套尺寸约束）。
 */
@Composable
private fun ConfirmBody(results: List<ConfirmLine>, lines: List<String>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        results.forEach { line -> ConfirmResultRow(line) }
        lines.forEach { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 一条改后状态：「<改前文字> ✓/✕/→ <改后状态>」。
 *
 * 符号与文字**同色**（开启 / 数值变动 = 主题色，关闭 / 删除 / 清零 = 警示色），加粗以与说明句区分；
 * 颜色语义不新增第二种解释：`danger` 就是「这一项在变少 / 被删掉」。
 *
 * **长名称不得挤掉金额（2026-09-23 批次 15 修复）**：`Row` 里**非 weighted 的子项先测量**，
 * 所以这里必须给前半句加 `Modifier.weight(1f, fill = false)`（`fill = false` 保持短文案时紧贴箭头），
 * 让符号 + 改后金额**先按自然宽度占位**，剩下的宽度才留给账户名。反过来（不加 weight）时，
 * 前半句会先吃掉整行宽度，箭头与金额被挤到 0 宽、连同超出右边界一起被裁掉——用户 2026-09-23
 * 反馈的「已从 X 还款 ¥Y / 待还 ¥A → ¥B 显示不全」正是这条。名称此时自动换行（不设 maxLines，
 * 不截断），金额与箭头在任何名称长度下都完整可见。
 */
@Composable
private fun ConfirmResultRow(line: ConfirmLine) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = line.text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            // fill = false：短文案不撑满剩余宽度，箭头紧贴其后；长文案换行且金额恒可见
            modifier = Modifier.weight(1f, fill = false)
        )
        val mark = line.mark ?: return@Row
        val color = if (mark.danger) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.primary
        }
        val icon: ImageVector = when (mark.symbol) {
            ConfirmSymbol.CHECK -> Icons.Filled.Check
            ConfirmSymbol.CLOSE -> Icons.Filled.Close
            ConfirmSymbol.ARROW -> Icons.AutoMirrored.Filled.ArrowForward
        }
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(2.dp))
        Text(
            text = mark.text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}
