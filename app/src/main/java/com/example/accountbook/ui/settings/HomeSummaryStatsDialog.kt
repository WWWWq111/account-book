package com.example.accountbook.ui.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.HomeSummaryConfig
import com.example.accountbook.domain.model.HomeSummaryItem
import com.example.accountbook.domain.model.HomeSummaryStat
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.DialogErrorText
import com.example.accountbook.ui.components.DialogLevel
import com.example.accountbook.ui.components.ContentChip
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.OverlayDialogShell
import com.example.accountbook.ui.components.reorderableItem
import com.example.accountbook.ui.components.rememberReorderableList
import com.example.accountbook.ui.components.clearInputTrailingIcon

/**
 * 「首页金额统计」设置弹窗（2026-10-17 批次 29 / R4 轻档；2026-11-27 批次 37 / B7 收缩为预设项）。
 * 页面打开、屏幕上只有它一层 → **一级弹窗**。
 *
 * - **只有 5 个预设**（[HomeSummaryStat]）：勾选 / 排序 / 改名 / 删除，取消勾选后从「可添加」再加回；
 *   自由编辑器（自定义项）已随 B7 整体退役。
 * - **草稿态 + 「确认」生效**：排序 / 改名 / 增删都只落本地草稿，取消或点弹窗外部直接丢弃。
 * - **上限 [HomeSummaryConfig.MAX_ITEMS]**（= 预设项总数）：超限**拒绝并就地提示**，不静默截断。
 * - 改名走**二级弹窗**（[OverlayDialogShell] + [DialogLevel.forDepth]），避免把输入框塞进可拖动行里
 *   与长按拖动手势打架。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun HomeSummaryStatsDialog(
    initial: List<HomeSummaryItem>,
    onConfirm: (List<HomeSummaryItem>) -> Unit,
    onDismiss: () -> Unit
) {
    val saved = remember(initial) { HomeSummaryConfig.normalize(initial) }
    var draft by remember { mutableStateOf(saved) }
    var inputError by remember { mutableStateOf<String?>(null) }
    /** 正在改名的统计项 id（null = 没打开改名弹窗） */
    var renamingId by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    val reorder = rememberReorderableList(
        items = draft,
        keyOf = { it.id },
        listState = listState,
        spacing = 8.dp
    ) { ordered -> draft = ordered }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("首页金额统计") },
        text = {
            LazyColumn(
                state = listState,
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "home_summary_stats_header") {
                    Column(
                        modifier = Modifier.padding(bottom = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "统计项",
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            InfoHint(
                                lines = listOf(
                                    "长按任意一行可拖动调整顺序，顺序即首页汇总卡上的显示顺序",
                                    "点行尾铅笔改名，点垃圾桶删除；删掉后可从下面「可添加」再加回来",
                                    "只有 **" + HomeSummaryConfig.MAX_ITEMS + " 个预设项**，不能自由新增；卡片始终两列、宽度不变",
                                    "「账户总余额」固定在卡片顶部，不在这里配置",
                                    "每一项后面的叹号写明它怎么算出来的"
                                ),
                                contentDescription = "统计项管理说明",
                                dialogDepth = 1
                            )
                        }
                        // 未加入的预设项：点一下加进列表（不再单开一个勾选区）
                        val unselected = HomeSummaryStat.entries.filter { stat -> draft.none { it.id == stat.name } }
                        if (unselected.isNotEmpty()) {
                            Text(
                                text = "可添加",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                unselected.forEach { stat ->
                                    ContentChip(
                                        selected = false,
                                        onClick = {
                                            val result = HomeSummaryConfig.toggle(draft, stat)
                                            draft = result.items
                                            inputError = result.error
                                        },
                                        accentColor = MaterialTheme.colorScheme.primary,
                                        text = stat.defaultLabel
                                    )
                                }
                            }
                        }
                        DialogErrorText(inputError)
                    }
                }

                itemsIndexed(reorder.preview, key = { _, item -> item.id }) { index, item ->
                    val dragging = reorder.isDragging(item.id)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (dragging) Modifier else Modifier.animateItem())
                            .reorderableItem(reorder, item)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = (index + 1).toString() + ". " + item.label,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        // 每行都有叹号：写明这一项的预设口径
                        InfoHint(
                            lines = item.ruleLines(),
                            contentDescription = item.label + "计算规则",
                            dialogDepth = 1
                        )
                        // 行内铅笔 = 改名（预设项没有可编辑口径，2026-11-27 批次 37 / B7）
                        IconButton(onClick = { renamingId = item.id }) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = "改名",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = {
                            val (updated, error) = HomeSummaryConfig.remove(draft, item.id)
                            draft = updated
                            inputError = error
                        }) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "删除统计项",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "确认",
                // 未改动 → 静默关闭，不写库、不提示（与功能开关 / 首页卡片同一口径）
                onClick = { if (draft == saved) onDismiss() else onConfirm(draft) }
            )
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppCapsuleButton(
                    text = "恢复默认",
                    onClick = {
                        draft = HomeSummaryConfig.reset()
                        inputError = null
                    },
                    style = AppButtonStyle.OUTLINED
                )
                Spacer(modifier = Modifier.width(8.dp))
                AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
            }
        }
    )

    // 二级弹窗：改名（叠在一级弹窗之上，不关掉它）
    renamingId?.let { id ->
        val current = draft.firstOrNull { it.id == id } ?: return@let
        RenameStatDialog(
            initial = current.label,
            onConfirm = { newLabel ->
                val (updated, error) = HomeSummaryConfig.rename(draft, id, newLabel)
                if (error == null) {
                    draft = updated
                    renamingId = null
                } else {
                    inputError = error
                    renamingId = null
                }
            },
            onDismiss = { renamingId = null }
        )
    }
}

/** 二级弹窗：修改一项金额统计的展示名（走二级弹窗外壳，长文案/校验失败就地提示） */
@Composable
private fun RenameStatDialog(
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    OverlayDialogShell(level = DialogLevel.forDepth(1), onDismiss = onDismiss) {
        Text("修改名称", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            trailingIcon = clearInputTrailingIcon(text) { text = "" },
            singleLine = true,
            label = { Text("名称") },
            supportingText = { Text("最多 " + HomeSummaryConfig.MAX_LABEL_CHARS + " 个字") },
            modifier = Modifier.fillMaxWidth()
        )
        DialogErrorText(error)
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
            Spacer(modifier = Modifier.width(8.dp))
            AppCapsuleButton(
                text = "确认",
                onClick = {
                    val trimmed = text.trim()
                    val problem = when {
                        trimmed.isEmpty() -> "名称不能为空"
                        trimmed.length > HomeSummaryConfig.MAX_LABEL_CHARS ->
                            "名称最多 " + HomeSummaryConfig.MAX_LABEL_CHARS + " 个字"
                        else -> null
                    }
                    if (problem == null) onConfirm(trimmed) else error = problem
                }
            )
        }
    }
}
