package com.example.accountbook.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.Category

/**
 * 删除分类的**迁移确认弹窗**（2026-09-11 用户提出）：
 * 待删分类下还有账单时，先让用户**自己选择**这些账单要归到哪个现有分类，而不是静默塞进兜底分类。
 *
 * 背景：此前删除分类会把其账单自动迁移到「其他 / 其他收入」；一旦这两个兜底分类被**改名或删除**，
 * 兜底就退化为「同类型排序最前的分类」——账单会悄悄跑到「餐饮 / 工资」这类完全无关的分类下，
 * 用户既看不到也想不到。现在改为显式选择（候选 = 同类型、已启用、且不在本次删除名单里）。
 *
 * @param affectedCount 受影响账单条数（> 0 才会展示本弹窗）
 * @param categoryNames 正在删除的分类名（用于文案）
 * @param candidates 可选的目标分类（同类型且已启用）
 * @param onConfirm 用户选定目标分类后的回调
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryMigrationDialog(
    affectedCount: Int,
    categoryNames: List<String>,
    candidates: List<Category>,
    onDismiss: () -> Unit,
    onConfirm: (Category) -> Unit
) {
    var selectedId by remember(candidates) { mutableStateOf(candidates.firstOrNull()?.id) }
    val namesText = categoryNames.joinToString("、") { "「$it」" }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (categoryNames.size > 1) "删除分类并迁移账单" else "删除分类") },
        text = {
            DialogScrollColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "将删除 $namesText，其下共有 $affectedCount 条账单。请选择这些账单要归入哪个分类：",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(4.dp))
                if (candidates.isEmpty()) {
                    Text(
                        text = "该类型下没有其它已启用的分类可以接收这些账单，无法删除。请先新建或启用一个同类型分类再试。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    // 2026-09-18 修：此处原为「Column + 每个候选一个 Row」，Column 只会纵向堆叠，
                    // 导致每个分类独占一行（Row 撑满宽度也不会把 chip 拉宽，只会留出大片空白）。
                    // 与全应用其它 chip 组（账单页筛选、记一笔、目标编辑、设置导出）一致改用 FlowRow：
                    // 一行放得下就并排，放不下自动换行。
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        candidates.forEach { category ->
                            FilterChip(
                                selected = selectedId == category.id,
                                onClick = { selectedId = category.id },
                                label = { Text(category.name) }
                            )
                        }
                    }
                    Text(
                        text = "迁移只改账单的分类归属，金额与账户不受影响。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "删除并迁移",
                onClick = { candidates.firstOrNull { it.id == selectedId }?.let(onConfirm) },
                enabled = candidates.isNotEmpty(),
                isDanger = true
            )
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    )
}
