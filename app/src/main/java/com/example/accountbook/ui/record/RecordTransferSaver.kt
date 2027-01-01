package com.example.accountbook.ui.record

import androidx.lifecycle.viewModelScope
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.util.RecordChangeSummary
import com.example.accountbook.domain.usecase.RecordWriter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * 记账页的转账保存路径（2026-11-27 从 [RecordViewModel] 抽出，P2-2）。
 *
 * 只负责「校验 → TransferManager → 结果文案」；表单状态仍由 RecordViewModel 持有。
 */

/**
 * 转账保存（2026-10-22 从 [save] 原样抽出：语句、顺序、提前返回与 `_saving` 复位逐字未改）。
 *
 * 抽出的理由不是「函数太长」，而是这三条保存路径各有一套失败处理与副作用，挤在一个函数里时
 * 改一条路径要在一百多行里确认不会波及另外两条。
 */
internal fun RecordViewModel.saveTransfer(amount: Long, onResult: (String?) -> Unit) {
    // 转账：走 TransferManager（两端余额联动 + 记录写入在同一事务内完成，校验文案由其给出）
    val fromId = _state.value.accountId ?: run { _saving.value = false; return }
    val toId = _state.value.toAccountId ?: run { _saving.value = false; return }
    val transferTime = _state.value.recordTime.atZone(ZoneId.systemDefault()).toInstant()
    val editingTransfer = existingRecord?.takeIf { it.type == RecordType.TRANSFER }
    // 兜底（UI 已禁用该档）：编辑一笔普通账单时切成转账会「新建一笔转账、原账单仍在」，
    // 造成重复扣款；要改类型请删掉原账单再记一笔转账
    if (existingRecord != null && editingTransfer == null) {
        _state.update { it.copy(errorMessage = "编辑账单不能改为转账，请删除后重新记一笔转账") }
        _saving.value = false
        return
    }
    viewModelScope.launch {
        try {
            // 未修改判定（仅供编辑）：转账没有分类字段，两侧用同一个占位 categoryId 比较，
            // 否则会把「分类」误报成已变更
            val transferChanged = editingTransfer?.let { before ->
                RecordChangeSummary.changedFields(
                    base = RecordChangeSummary.snapshot(
                        type = before.type,
                        amount = before.amount,
                        categoryId = RecordViewModel.TRANSFER_PLACEHOLDER_CATEGORY,
                        accountId = before.accountId,
                        toAccountId = before.toAccountId,
                        recordTime = before.recordTime,
                        remark = before.remark
                    ),
                    current = RecordChangeSummary.snapshot(
                        type = RecordType.TRANSFER,
                        amount = amount,
                        categoryId = RecordViewModel.TRANSFER_PLACEHOLDER_CATEGORY,
                        accountId = fromId,
                        toAccountId = toId,
                        recordTime = transferTime,
                        remark = _state.value.remark
                    )
                )
            }
            if (editingTransfer != null && transferChanged.isNullOrEmpty()) {
                onResult(null)
                return@launch
            }
            // 2026-09-11 排查修复：编辑中的转账已被删除时必须先复核，
            // 否则 TransferManager.update 会先按旧转账回滚两端余额，再对一条不存在的记录写库
            // （@Update 命中 0 行不报错）→ 余额被改错且没有任何提示
            if (editingTransfer != null && !recordStillExists(editingTransfer.id)) {
                _state.update { it.copy(errorMessage = RecordViewModel.DELETED_RECORD_MESSAGE) }
                return@launch
            }
            val error = if (editingTransfer != null) {
                transferManager.update(
                    existing = editingTransfer,
                    fromAccountId = fromId,
                    toAccountId = toId,
                    amount = amount,
                    recordTime = transferTime,
                    remark = _state.value.remark
                )
            } else {
                transferManager.create(
                    fromAccountId = fromId,
                    toAccountId = toId,
                    amount = amount,
                    recordTime = transferTime,
                    remark = _state.value.remark.trim().ifEmpty { null }
                )
            }
            if (error != null) {
                _state.update { it.copy(errorMessage = error) }
            } else {
                onResult(
                    if (editingTransfer == null) {
                        "已保存转账 · ${timeTextOf(transferTime)}"
                    } else {
                        RecordChangeSummary.updateMessage("已更新转账", transferChanged!!) +
                            RecordChangeSummary.timeSuffix(
                                transferChanged,
                                timeTextOf(transferTime)
                            )
                    }
                )
            }
        } catch (e: Exception) {
            // 2026-09-11 排查修复：写库异常兜底，提示出走既有 errorMessage 通道，不让协程崩掉
            _state.update { it.copy(errorMessage = RecordWriter.saveFailureMessage(e)) }
        } finally {
            _saving.value = false
        }
    }
}

