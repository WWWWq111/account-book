package com.example.accountbook.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.IconDisplayMode
import com.example.accountbook.domain.model.Account

/**
 * **账户多选行**（2026-09-24 批次 20 遗留项落地）：把「从账户集合里多选」这件事收口到一处。
 *
 * 抽离缘由：编辑目标弹窗的「统计账户范围」（消费上限）与「关联账户（可多选）」（储蓄）此前是
 * 两段近乎逐字相同的调用点（jscpd 报 185 tokens / 21 行），选中态的增删逻辑也各写了一遍。
 * 现在两处都只声明「有哪些账户 / 哪些已选 / 怎么切」，逐项渲染与三态判定都在这里。
 *
 * 分层与边界（与 [IconTextChip] 同一套口径）：
 * - **纯展示**：本组件不持有任何业务状态、不碰 ViewModel；只把 [selectedIds] 映射成选中态，把
 *   点击换算成 [onToggle]（要增还是要减由 [toggleAccountSelection] 决定，页面无需自己写 `if`）；
 * - 逐项固定复用 [AccountChip]，因此**三态判定**（只传 [mode]）、**选中态语义**（主色 18% 容器 +
 *   主色描边）、**无障碍契约**（不在 chip 上再挂一层 desc，只图标时由 `AccountIcon` 内的
 *   `contentDescription` 承担）**不可由页面重写**；
 * - 页面**可以**重写样式参数（`textStyle` / `contentPadding` / `shape` /
 *   `iconBoxSize` / `iconSize` / `horizontalArrangement` / `verticalArrangement` / `modifier`）
 *   与两个槽（[labelOf] 文案、[leading] 前置内容）。
 *
 * **「全部账户」这类「不限定」开关不是账户选项**：它只是把已选清空，不属于本列表的账户项，
 * 所以不进组件参数，而是由页面通过 [leading] 槽放进同一行（保证与账户 chip 同排对齐、不因
 * 只图标模式错位）。恒文字的动作 chip 同理。
 *
 * @param accounts 候选账户（顺序即渲染顺序；过滤条件仍由页面决定）
 * @param selectedIds 已选账户 id；空集合 = 未选任何账户（即「不限定」）
 * @param mode 三态（唯一判定入口，透传给 [AccountChip]）
 * @param onToggle 某个账户 chip 被点击时回调其 id；增减由调用方用 [toggleAccountSelection] 落地
 * @param labelOf 文字槽文案（默认账户名；调用方通常传「父名·子名」的映射）
 * @param leading 前置槽（如「全部账户」开关）；null 则不渲染
 * @param horizontalArrangement 同一排内 chip 的横向间距
 * @param verticalArrangement 换行后**两排之间**的纵向间距；默认 8dp——缺省时 FlowRow 不带行距，
 *   账户多到换行时两排会**紧贴**（用超宽账户名最容易复现），因此默认值必须与页面同款显式给定
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountMultiSelectRow(
    accounts: List<Account>,
    selectedIds: Collection<Long>,
    mode: IconDisplayMode,
    onToggle: (Long) -> Unit,
    modifier: Modifier = Modifier,
    labelOf: (Account) -> String = { it.name },
    leading: (@Composable () -> Unit)? = null,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(8.dp),
    /** 换行后两排之间的纵向间距（默认 8dp，与 BillsScreen 的分类筛选行同款） */
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(8.dp),
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    shape: Shape = RoundedCornerShape(12.dp),
    iconBoxSize: Dp = 28.dp,
    iconSize: Dp = 16.dp
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = horizontalArrangement,
        verticalArrangement = verticalArrangement
    ) {
        if (leading != null) leading()
        accounts.forEach { account ->
            AccountChip(
                account = account,
                label = labelOf(account),
                selected = isAccountSelected(selectedIds, account.id),
                mode = mode,
                onClick = { onToggle(account.id) },
                textStyle = textStyle,
                contentPadding = contentPadding,
                shape = shape,
                iconBoxSize = iconBoxSize,
                iconSize = iconSize
            )
        }
    }
}

/**
 * 「已选集合 ↔ 选中态」的映射（**纯函数**，被单测钉住）：某账户是否处于选中态。
 *
 * 是本组件判定选中态的唯一入口——页面不要再自己写 `id in list`。
 */
fun isAccountSelected(selectedIds: Collection<Long>, accountId: Long): Boolean =
    accountId in selectedIds

/**
 * 多选切换（**纯函数**）：已选则移除、未选则追加，**保持列表顺序**（与抽离前逐字一致的语义）。
 *
 * 传 [List] 而不是 `Set` 是为了不改变落库的 `Goal.accountIds` 顺序（Set 往返会丢顺序）。
 */
fun toggleAccountSelection(selectedIds: List<Long>, accountId: Long): List<Long> =
    if (accountId in selectedIds) selectedIds - accountId else selectedIds + accountId
