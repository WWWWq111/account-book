package com.example.accountbook.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.accountbook.data.notification.NotificationSourceLabels
import com.example.accountbook.domain.model.NotificationExclusion
import com.example.accountbook.domain.model.NotificationExclusionRule
import com.example.accountbook.domain.usecase.ExclusionFeatures
import com.example.accountbook.domain.usecase.ExclusionLearner
import com.example.accountbook.ui.components.AppButtonStyle
import com.example.accountbook.ui.components.AppCapsuleButton
import com.example.accountbook.ui.components.AppSourceRow
import com.example.accountbook.ui.components.DialogErrorBanner
import com.example.accountbook.ui.components.DialogLevel
import com.example.accountbook.ui.components.DialogScrollColumn
import com.example.accountbook.ui.components.InfoHint
import com.example.accountbook.ui.components.OverlayDialogShell
import com.example.accountbook.ui.components.SwipeToDeleteBox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「排除清单」管理弹窗（2026-10-17 批次 29 / R1；批次 30 按应用合并；批次 31 收敛为应用级排除；
 * **2026-12-03 批次 39 / R2 新增学习与特征勾选**）。
 *
 * 语义：
 * - **一条应用 = 一组规则**：开关只作用于该应用，开启 = 该应用的通知不再被识别成账单；
 * - 标题行右侧的「学习」按钮：从现有证据（**手动排除的也计入**）里提炼**关键特征词组合**，产出默认勾选、可逐条取消；
 * - 点应用行 → 二级弹窗：**只列排除特征**（相同关键词合并成一条，可三态勾选）；无关键词的原文排除折叠在底部；
 * - 特征勾选有变化 → 三级确认「已修改排除特征」，确认后立即保存并关闭；
 * - **草稿态**：所有改动不落库，直到点「确认」/ 三级保存；
 * - 失败就地提示（[onApply] 的回调把错误写回顶部横幅），**绝不用应用级 AppToast**——它被弹窗挡住。
 */
@Composable
internal fun NotificationExclusionDialog(
    rules: List<NotificationExclusionRule>,
    onApply: (List<NotificationExclusionRule>, (String?) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val saved = remember(rules) { rules }
    var draft by remember { mutableStateOf(saved) }
    /** 正在查看详情（二级弹窗）的应用包名 */
    var detailPackage by remember { mutableStateOf<String?>(null) }
    /** 学习进行中（图标换转圈并禁用重复点击） */
    var learning by remember { mutableStateOf(false) }
    /** 学习结果就地提示（弹窗会挡住应用级 AppToast，故不用 toast） */
    var learnMessage by remember { mutableStateOf<String?>(null) }
    var learnFailed by remember { mutableStateOf(false) }
    /** 保存失败提示（顶部横幅） */
    var saveError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val context = LocalContext.current

    /** 应用可读名：优先系统应用名（走 PM），取不到再回落内置表；都没有就不拿包名冒充名字 */
    fun appLabel(packageName: String): String? = NotificationSourceLabels.resolve(context, packageName)

    val groups = remember(draft) {
        draft.groupBy { it.sourcePackage }
            .toList()
            .sortedBy { (pkg, _) -> appLabel(pkg) ?: pkg }
    }
    val allEnabled = draft.isNotEmpty() && draft.all { it.enabled }
    // 2026-12-06：计数按「合并后的特征」算，不再数规则条数；无关键词的原文排除单独计数
    val featureCountAll = remember(draft) {
        draft.groupBy { it.sourcePackage }.values.sumOf { featureGroupsOf(it).size }
    }
    val rawOnlyCountAll = remember(draft) { draft.count { it.featureTokens().isEmpty() } }

    fun learn() {
        if (learning) return
        learning = true
        learnMessage = null
        scope.launch {
            try {
                if (draft.isEmpty()) {
                    learnFailed = true
                    learnMessage = "还没有排除清单，先添加几条再让应用学习"
                    return@launch
                }
                val result = withContext(Dispatchers.Default) {
                    ExclusionLearner.learn(draft, System.currentTimeMillis())
                }
                if (result.error != null) {
                    learnFailed = true
                    learnMessage = result.error
                } else if (result.addedCount == 0) {
                    learnFailed = false
                    learnMessage = "这次没有学到可用的新特征"
                } else {
                    draft = result.rules
                    learnFailed = false
                    learnMessage = "已学习 " + result.addedCount + " 条排除特征（覆盖 " +
                        result.coveredPackages + " 个应用），确认后生效"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 学习抛异常时不能什么也不说（弹窗挡着，用户只会觉得点了没反应）
                learnFailed = true
                learnMessage = "学习失败：" + (e.message ?: e::class.java.simpleName)
            } finally {
                learning = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("排除清单")
                Spacer(modifier = Modifier.width(4.dp))
                InfoHint(
                    lines = listOf(
                        "**按应用排除**：开启某个应用后，它的通知不再被识别成账单",
                        "点标题行的**学习图标**可从现有证据里提炼排除特征（只抽关键词组合，不复制原文；手动排除也算证据）；此后每天打开应用时会自动学一次",
                        "**不设条数上限**：规则按包名索引后逐行存储，通知判定只查本应用的行；学习按「包名 + 关键词组合」去重，不会越学越慢",
                        "特征学成后，参与学习的手动规则会保留（来源、模板、计数都在），但不再保存那 40 字通知正文",
                        "点应用名可查看**排除特征**：相同关键词会合并成一条、可勾选 / 取消（取消后不会被自动学习重新勾上）；无关键词的原文排除折叠在底部；应用名取不到时显示「未知应用」而不是包名",
                        "只保存来源、特征与一小段证据，**不保存通知原文**，也不上传"
                    ),
                    contentDescription = "排除清单说明",
                    dialogDepth = 1
                )
                Spacer(modifier = Modifier.width(4.dp))
                if (learning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    IconButton(onClick = { learn() }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.MenuBook,
                            contentDescription = "学习排除特征"
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                Checkbox(
                    checked = allEnabled,
                    onCheckedChange = { value -> draft = draft.map { it.copy(enabled = value) } },
                    enabled = draft.isNotEmpty(),
                    modifier = Modifier.semantics { contentDescription = "全选" }
                )
            }
        },
        text = {
            DialogScrollColumn(errorBanner = saveError) {
                if (learnMessage != null) {
                    Text(
                        text = learnMessage ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (learnFailed) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (draft.isEmpty()) {
                    Text(
                        text = "还没有排除任何应用。在「待确认账单」里对营销 / 推广这类通知点「排除」，确认后这个应用就会出现在这里。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = "已排除 " + groups.count { group -> group.second.all { rule -> rule.enabled } } +
                            " / " + groups.size + " 个应用 · 共 " + featureCountAll + " 条特征" +
                            if (rawOnlyCountAll > 0) "（另有 " + rawOnlyCountAll + " 条原文排除）" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(groups, key = { it.first }) { (pkg, members) ->
                            val enabled = members.all { it.enabled }
                            val featureCount = remember(members) { featureGroupsOf(members).size }
                            val rawCount = remember(members) { members.count { it.featureTokens().isEmpty() } }
                            SwipeToDeleteBox(
                                onDelete = {
                                    val ids = members.map { it.id }.toSet()
                                    draft = draft.filterNot { it.id in ids }
                                }
                            ) {
                                // 应用图标 + 名称 / 统计 + 开关：统一走 AppSourceRow（2026-12-07）
                                AppSourceRow(
                                    packageName = pkg,
                                    modifier = Modifier.fillMaxWidth().padding(8.dp)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { detailPackage = pkg }
                                    ) {
                                        Text(
                                            text = appLabel(pkg) ?: "未知应用",
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = featureCount.toString() + " 条特征" +
                                                (if (rawCount > 0) " · " + rawCount + " 条原文" else "") +
                                                " · " + if (enabled) "已排除" else "未排除",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = enabled,
                                        onCheckedChange = { value ->
                                            val ids = members.map { it.id }.toSet()
                                            draft = draft.map {
                                                if (it.id in ids) it.copy(enabled = value) else it
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            AppCapsuleButton(
                text = "确认",
                onClick = {
                    if (draft == saved) {
                        onDismiss()
                    } else {
                        saveError = null
                        onApply(draft) { error ->
                            if (error == null) onDismiss() else saveError = error
                        }
                    }
                }
            )
        },
        dismissButton = {
            AppCapsuleButton(text = "取消", onClick = onDismiss, style = AppButtonStyle.OUTLINED)
        }
    )

    detailPackage?.let { pkg ->
        val members = draft.filter { it.sourcePackage == pkg }
        // 2026-12-06：只列「排除特征」。同一应用下**关键词集合相同**的规则合并成一行
        // （「优惠券+限时」与「限时+优惠券」是同一条特征——匹配不要求顺序，分开列会看起来重复）。
        val featureGroups = remember(members) { featureGroupsOf(members) }
        val rawOnly = remember(members) { members.filter { it.featureTokens().isEmpty() } }
        // 详情里改的是**本地副本**（2026-12-03 审查 W2）：直接改父级 draft 时，用户关掉二级弹窗
        // 就等于把改动留在了草稿里，外层「确认」会把「取消掉的勾选」一起落盘。
        var detailDraft by remember(pkg) { mutableStateOf(members) }
        var showFeatureConfirm by remember(pkg) { mutableStateOf(false) }
        var confirmError by remember(pkg) { mutableStateOf<String?>(null) }
        var showRawOnly by remember(pkg) { mutableStateOf(false) }
        OverlayDialogShell(level = DialogLevel.forDepth(1), onDismiss = { detailPackage = null }) {
            AppSourceRow(packageName = pkg) {
                Text(
                    text = (appLabel(pkg) ?: "未知应用") + " 的排除内容",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(4.dp))
                InfoHint(
                    lines = listOf(
                        "勾选 = 启用这条特征；取消 = 停用整组（相同关键词的多条排除规则会一起停用）",
                        "相同关键词会合并成一条：勾选框有全选 / 部分启用 / 全不选三种状态，点一下在「全部启用」与「全部停用」之间切换",
                        "没有关键词的原文排除折叠在底部，按**整段原文**匹配，不参与特征勾选（仍可左滑删除单条规则）"
                    ),
                    contentDescription = "排除特征说明",
                    dialogDepth = 1
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            DialogScrollColumn(
                maxHeight = 320.dp,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "共 " + featureGroups.size + " 条特征" +
                        if (rawOnly.isNotEmpty()) "（另有 " + rawOnly.size + " 条原文排除）" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                featureGroups.forEach { group ->
                    val groupRules = detailDraft.filter { it.id in group.ruleIds }
                    val enabledCount = groupRules.count { it.enabled }
                    val toggle = when {
                        enabledCount == 0 -> ToggleableState.Off
                        enabledCount == groupRules.size -> ToggleableState.On
                        else -> ToggleableState.Indeterminate
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TriStateCheckbox(
                            state = toggle,
                            onClick = {
                                // 非全选 → 全部启用；已全选 → 全部停用
                                val enable = toggle != ToggleableState.On
                                detailDraft = detailDraft.map {
                                    if (it.id in group.ruleIds) it.copy(enabled = enable) else it
                                }
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = group.tokens.joinToString(" + "),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (groupRules.size > 1) {
                                Text(
                                    text = "由 " + groupRules.size + " 条排除规则合并",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                if (rawOnly.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showRawOnly = !showRawOnly },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "另有 " + rawOnly.size + " 条原文排除（无关键词）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (showRawOnly) Icons.Filled.KeyboardArrowUp else Icons.Filled.ArrowDropDown,
                            contentDescription = if (showRawOnly) "收起原文排除" else "展开原文排除",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (showRawOnly) {
                        rawOnly.forEach { rule ->
                            Column {
                                Text(
                                    text = rule.template,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "整段原文匹配，不参与特征勾选",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                AppCapsuleButton(
                    text = "确认",
                    onClick = {
                        confirmError = null
                        // 只有真的改过才追问；没改就直接回到上一级（改动都在副本里，关掉即丢弃）
                        if (detailDraft != members) showFeatureConfirm = true else detailPackage = null
                    }
                )
            }
        }

        if (showFeatureConfirm) {
            OverlayDialogShell(level = DialogLevel.forDepth(2), onDismiss = { showFeatureConfirm = false }) {
                Text(text = "已修改排除特征", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "保存后立即生效；取消则保留原勾选。",
                    style = MaterialTheme.typography.bodyMedium
                )
                DialogErrorBanner(confirmError)
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    AppCapsuleButton(
                        text = "取消",
                        style = AppButtonStyle.OUTLINED,
                        // 只关闭这一层：刚才的勾选留在详情副本里，可以继续调整
                        onClick = { showFeatureConfirm = false }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    AppCapsuleButton(
                        text = "确认保存",
                        onClick = {
                            confirmError = null
                            // 把详情副本合并回整张草稿后一次提交：落盘的就是用户确认过的勾选
                            val byId = detailDraft.associateBy { it.id }
                            val merged = draft.map { byId[it.id] ?: it }
                            onApply(merged) { error ->
                                if (error == null) onDismiss() else confirmError = error
                            }
                        }
                    )
                }
            }
        }
    }
}
private data class ExclusionFeatureGroup(val tokens: List<String>, val ruleIds: Set<Long>)

// 一条规则的「识别特征」：学习规则直接解模板；手动规则从原文现算（不落库，模板仍是整段原文，匹配口径不变）。
private fun NotificationExclusionRule.featureTokens(): List<String> =
    if (origin == NotificationExclusion.ORIGIN_LEARNED) ExclusionFeatures.tokensOf(template)
    else ExclusionFeatures.extract((sampleText ?: "") + " " + template)

// 同一应用内按**关键词集合**合并（顺序无关：匹配本来就不要求顺序），
// 否则「优惠券+限时」与「限时+优惠券」会显示成两行，看着重复、勾了只生效一半。
private fun featureGroupsOf(
    rules: List<NotificationExclusionRule>
): List<ExclusionFeatureGroup> {
    val merged = LinkedHashMap<String, ExclusionFeatureGroup>()
    rules.forEach { rule ->
        val tokens = rule.featureTokens()
        if (tokens.isEmpty()) return@forEach
        val key = tokens.sorted().joinToString("|")
        val existing = merged[key]
        merged[key] = if (existing == null) {
            ExclusionFeatureGroup(tokens = tokens, ruleIds = setOf(rule.id))
        } else {
            existing.copy(ruleIds = existing.ruleIds + rule.id)
        }
    }
    return merged.values.toList()
}
