package com.example.accountbook.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.DialogErrorText
import com.example.accountbook.ui.components.DialogScrollColumn
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.clearInputTrailingIcon
import com.example.accountbook.util.Formatters
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException

/**
 * 报表导出的范围选择弹窗（2026-11-27 批次 37 / A1）。
 *
 * 三种范围：本月 / 指定月份 / 自定义区间。报表是**只读可读报告**（HTML，可打印成 PDF），
 * 和「导出（JSON）」的完整备份是两条独立链路：报表不参与恢复，也不改变任何账目。
 *
 * 自定义区间用文本输入（yyyy-MM-dd）而不是日期控件：本机没有现成的日期选择器组件，
 * 而报表只需要「首尾两天」，文本输入 + 就地校验更可控（错误经 [DialogErrorText] 就地提示，
 * 不静默回退、不静默截断）。
 */
internal enum class ReportRangeMode(val label: String) {
    THIS_MONTH("本月"),
    MONTH("指定月份"),
    CUSTOM("自定义区间")
}

@Composable
internal fun ReportExportDialog(
    today: LocalDate,
    onExport: (start: LocalDate, endInclusive: LocalDate) -> Unit,
    onDismiss: () -> Unit
) {
    var mode by remember { mutableStateOf(ReportRangeMode.THIS_MONTH) }
    var month by remember { mutableStateOf(YearMonth.now()) }
    var startText by remember { mutableStateOf(today.withDayOfMonth(1).toString()) }
    var endText by remember { mutableStateOf(today.toString()) }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun resolve(): Pair<LocalDate, LocalDate>? {
        return when (mode) {
            ReportRangeMode.THIS_MONTH -> {
                val current = YearMonth.from(today)
                current.atDay(1) to current.atEndOfMonth()
            }
            ReportRangeMode.MONTH -> month.atDay(1) to month.atEndOfMonth()
            ReportRangeMode.CUSTOM -> {
                val start = parseDate(startText)
                val end = parseDate(endText)
                when {
                    start == null -> {
                        errorText = "起始日期格式应为 yyyy-MM-dd"
                        null
                    }
                    end == null -> {
                        errorText = "结束日期格式应为 yyyy-MM-dd"
                        null
                    }
                    end.isBefore(start) -> {
                        errorText = "结束日期不能早于起始日期"
                        null
                    }
                    else -> start to end
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = { onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("导出报表", modifier = Modifier.weight(1f))
                InfoHint(
                    lines = listOf(
                        "报表是给人看的可读报告（HTML）：汇总 + 明细 + 支出分类占比，可用浏览器打开并打印成 PDF",
                        "口径：支出只算支出账单（转账不计入支出、也不算收入），结余 = 收入 − 支出；金额单位元",
                        "报表只读生成，不改变任何账目与余额；要能恢复的完整备份请用「导出（JSON）」"
                    ),
                    contentDescription = "报表说明",
                    dialogDepth = 1    // 所在弹窗是一级 → 本说明弹窗为二级
                )
            }
        },
        text = {
            DialogScrollColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("报表范围", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReportRangeMode.entries.forEach { entry ->
                        FilterChip(
                            selected = mode == entry,
                            onClick = {
                                mode = entry
                                errorText = null
                            },
                            label = { Text(entry.label) }
                        )
                    }
                }
                if (mode == ReportRangeMode.MONTH) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { month = month.minusMonths(1) }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上个月")
                        }
                        Text(
                            text = Formatters.formatMonth(month),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { month = month.plusMonths(1) }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下个月")
                        }
                    }
                }
                if (mode == ReportRangeMode.CUSTOM) {
                    OutlinedTextField(
                        value = startText,
                        onValueChange = { startText = it },
                        trailingIcon = clearInputTrailingIcon(startText) { startText = "" },
                        label = { Text("起始日期") },
                        placeholder = { Text("yyyy-MM-dd") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = endText,
                        onValueChange = { endText = it },
                        trailingIcon = clearInputTrailingIcon(endText) { endText = "" },
                        label = { Text("结束日期") },
                        placeholder = { Text("yyyy-MM-dd") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    // 结束日期含当天：区间按「首尾两天都算」解释，并在报表页脚写明
                    DialogErrorText(message = errorText, isError = true)
                }
                Text(
                    text = "区间含首尾两天；报表文件名带日期，导出后可到「下载」或文件管理器里查看。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "导出",
                onClick = {
                    val range = resolve()
                    if (range != null) {
                        errorText = null
                        onExport(range.first, range.second)
                    }
                }
            )
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = { onDismiss() }, style = AppButtonStyle.OUTLINED)
        }
    )
}

/** 报表文件名：`account_book_report_20261101-20261130.html` */
internal fun reportFileName(start: LocalDate, endInclusive: LocalDate): String {
    val startText = start.toString().replace("-", "")
    val endText = endInclusive.toString().replace("-", "")
    return "account_book_report_${startText}-${endText}.html"
}

private fun parseDate(text: String): LocalDate? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    return try {
        LocalDate.parse(trimmed)
    } catch (_: DateTimeParseException) {
        null
    }
}
