package com.example.accountbook.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.accountbook.data.network.DeepSeekBalance
import com.example.accountbook.data.network.DeepSeekConsumption
import com.example.accountbook.data.network.DeepSeekUsage
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.RedDot

/**
 * 分区标题（设置页 / DeepSeek 分区共用）。
 *
 * 2026-10-05 批次 23：字重补 SemiBold（与统计页卡片标题一致，即用户说的「参考其他页面」）；
 * 标题由调用方挪到分区边框**之内**（见 SettingsScreen），因此这里的 8dp 仍是「标题 → 内容」的间距。
 */
@Composable
internal fun SectionTitle(
    text: String,
    /** 该分区的说明入口（2026-09-12：说明文字一律收进叹号弹窗）；null = 无说明 */
    hintLines: List<String>? = null,
    hintDescription: String = "说明"
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(bottom = 8.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (hintLines != null) {
            InfoHint(lines = hintLines, contentDescription = hintDescription)
        }
    }
}

/**
 * 开关设置行：标题 + 说明叹号 + Switch（2026-11-27 批次 37 / B6 抽出）。
 *
 * 设置页「实验性 → DeepSeek API」与「功能开关」弹窗共用同一个行样式，差别只在 [dialogDepth]：
 * 页面上是 0（说明弹窗为一层），弹窗内是 1（说明弹窗为二层，宽度走平台默认）。
 * 说明一律收进标题右侧叹号（2026-09-24 批次 21 R2），地面不平铺小字。
 */
@Composable
internal fun ToggleSettingRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    hintLines: List<String>,
    hintDescription: String,
    /** 本行所在宿主弹窗的层数：页面 = 0，一级弹窗内 = 1 */
    dialogDepth: Int = 0
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        InfoHint(
            lines = hintLines,
            contentDescription = hintDescription,
            dialogDepth = dialogDepth
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * 设置页的一行动作按钮。
 *
 * [showDot] = true 时在本行右侧显示一颗 A 类「新功能未读」红点（2026-12-03 批次 39 / R4）；
 * 红点由调用方按 [com.example.accountbook.ui.badge.NewFeatureRegistry] 判断，点行后自行清除。
 */
@Composable
internal fun ActionRow(
    text: String,
    isDanger: Boolean = false,
    showDot: Boolean = false,
    onClick: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppCapsuleButton(
            text = text,
            onClick = onClick,
            style = AppButtonStyle.OUTLINED,
            isDanger = isDanger,
            modifier = Modifier.weight(1f)
        )
        if (showDot) {
            Spacer(modifier = Modifier.width(8.dp))
            RedDot(contentDescription = "有新功能")
        }
    }
}

@Composable
internal fun DeepSeekBalanceContent(balance: DeepSeekBalance) {
    Column {
        BalanceRow(
            label = "账户状态",
            value = if (balance.isAvailable) "可用" else "不可用",
            valueColor = if (balance.isAvailable) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.error
            }
        )
        balance.balanceInfos.forEach { info ->
            BalanceRow(label = "总余额", value = "${info.totalBalance} ${info.currency}")
            BalanceRow(label = "充值余额", value = "${info.toppedUpBalance} ${info.currency}")
            BalanceRow(label = "赠金余额", value = "${info.grantedBalance} ${info.currency}")
        }
    }
}

/**
 * 「距上次查询消耗」行（2026-09-24 批次 18 R5 / D7）：挂在余额各行**之后**（由 `DeepSeekSection`
 * 在 `DeepSeekBalanceContent` 之后调用）。文案唯一来源 = [DeepSeekUsage.sinceLastText]，
 * 余额上升 / 币种变化 / 快照不足各有明确文案，**不显示成「消耗 ¥0」这类静默错误数字**。
 */
@Composable
internal fun DeepSeekConsumptionRow(consumption: DeepSeekConsumption?) {
    // 状态只算一次：文案与弱化色都从它派生（弱化判据收敛在 SinceLastQuery.isMuted，见 DeepSeekUsage）
    val status = DeepSeekUsage.sinceLastQuery(consumption)
    Text(
        text = DeepSeekUsage.sinceLastText(status),
        style = MaterialTheme.typography.bodyMedium,
        color = if (status.isMuted) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun BalanceRow(label: String, value: String, valueColor: Color? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = valueColor ?: MaterialTheme.colorScheme.onSurface
        )
    }
}
