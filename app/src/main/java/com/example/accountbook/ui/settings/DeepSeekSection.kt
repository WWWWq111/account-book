package com.example.accountbook.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.accountbook.ui.components.sectionBorder
import com.example.accountbook.data.network.DeepSeekBalance
import com.example.accountbook.data.network.DeepSeekConsumption
import com.example.accountbook.data.network.DeepSeekPricing
import com.example.accountbook.data.network.DeepSeekPricingAssets
import com.example.accountbook.ui.components.ClearableTrailingRow
import com.example.accountbook.ui.components.PlainSectionCard
import java.time.Instant
import kotlinx.coroutines.delay

/**
 * 设置页「DeepSeek API」分区（2026-09-18 批次 12 从 `SettingsScreen` 抽出）：
 * Key 输入 + 余额查询 + 当前计费时段与剩余时间。
 *
 * 2026-12-03 批次 39 / R1：原「详情」一级弹窗（峰谷单价表、口径说明、数据来源行）整体删除，
 * 账户状态 / 三个余额 / 消耗估算**本来就在卡片里**，本次只在卡片底部补一行实时峰谷判断；
 * 口径文本与来源行不再保留（用户明确要求）。
 *
 * 是否显示由设置页「实验性 → DeepSeek API」开关（`UserPreferences.deepSeekEnabled`）决定：
 * 2026-11-27 批次 37 / B1、B6 起**默认关**，开关也从「功能开关」弹窗移进「实验性」分区；
 * 关闭只隐藏界面，**不清除**已保存的 Key 与余额快照。
 */
@Composable
internal fun DeepSeekSection(
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    loading: Boolean,
    error: String?,
    balance: DeepSeekBalance?,
    consumption: DeepSeekConsumption?,
    onRefresh: () -> Unit
) {
    var showApiKey by remember { mutableStateOf(false) }

    // 批次 22 P2：中性卡片去底（只去容器底色 + 显式 0 阴影；结构与 16dp 内边距不动）
    PlainSectionCard {
        // 批次 23：分区标题挪进边框内（与账户页一致：标题 16dp 内边距、标题→内容 8dp）
        SectionTitle(
            text = "DeepSeek API",
            hintLines = listOf(
                "填写 API Key 后可查看 DeepSeek 账户余额与峰谷计费信息",
                "只做余额查询，不会产生模型调用与费用",
                "Key 加密保存在本机，不会上传到其它服务"
            ),
            hintDescription = "DeepSeek API 说明"
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = onApiKeyChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("API Key") },
            singleLine = true,
            visualTransformation = if (showApiKey) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            // trailingIcon 已被「显隐」占位：X 与眼睛并排（2026-12-03 批次 39 / R6）
            trailingIcon = {
                ClearableTrailingRow(
                    value = apiKey,
                    onClear = { onApiKeyChange("") }
                ) {
                    IconButton(onClick = { showApiKey = !showApiKey }) {
                        Icon(
                            imageVector = if (showApiKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showApiKey) "隐藏 Key" else "显示 Key"
                        )
                    }
                }
            }
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "余额",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onRefresh) {
                Icon(Icons.Filled.Refresh, contentDescription = "刷新余额")
            }
        }
        when {
            loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "查询中…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            error != null -> Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            // 余额各行之后接「距上次查询消耗」一行（批次 18 R5 / D7）
            balance != null -> Column {
                DeepSeekBalanceContent(balance)
                DeepSeekConsumptionRow(consumption)
            }
            else -> Text(
                text = "点击右侧刷新按钮查看余额",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        DeepSeekPeriodLine()
    }
}

/**
 * 卡片内的「当前计费时段 + 剩余时间」（2026-12-03 批次 39 / R1，替代原「详情」弹窗）。
 *
 * 文案唯一来源 = [DeepSeekPricing.periodLine]（纯函数）。每 30 秒重新取一次当前时间，
 * 跨整点 / 跨日 / 周末 / 节假日全部由该函数复算；**不联网、不写库、不做前台服务**，
 * 组合销毁即停止。读取失败时明确写「读取失败」，不会静默回落成「空闲」。
 */
@Composable
private fun DeepSeekPeriodLine() {
    val context = LocalContext.current
    // 2026-12-06 发布前审查：assets 读取 + JSON 解析不能放在组合期（主线程）同步做
    val pricing by produceState<com.example.accountbook.data.network.DeepSeekPricingData?>(initialValue = null, context) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            DeepSeekPricingAssets.load(context)
        }
    }
    val nowMillis by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(30_000L)
            value = System.currentTimeMillis()
        }
    }
    val data = pricing ?: return
    val line = DeepSeekPricing.periodLine(data, Instant.ofEpochMilli(nowMillis))
    Column {
        Text(
            text = line,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp)
        )
        if (data.isFallback) {
            Text(
                text = DeepSeekPricing.PERIOD_FAILED_NOTE,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}
