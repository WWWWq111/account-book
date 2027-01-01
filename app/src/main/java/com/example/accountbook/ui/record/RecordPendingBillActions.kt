package com.example.accountbook.ui.record

import androidx.lifecycle.viewModelScope
import com.example.accountbook.domain.usecase.RecordWriter
import com.example.accountbook.util.Formatters
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * 待确认账单的装载与保存（2026-11-27 从 [RecordViewModel] 抽出，P2-2）。
 *
 * 只读写 pending_bills，不写 records、不动余额；普通账单保存仍在 RecordViewModel。
 */

/**
 * 装载待确认账单（2026-10-06 批次 24 / R6）：与记账页共用同一套表单状态，但只读 pending_bills。
 */
internal suspend fun RecordViewModel.loadPendingBill(id: Long) {
    val bill = pendingBillRepository?.getById(id) ?: return
    _state.update { state ->
        state.copy(
            isEditing = true,
            isPendingBill = true,
            recordType = bill.type,
            amountText = Formatters.formatAmountForInput(bill.amountFen),
            categoryId = bill.categoryId,
            recordTime = bill.recordTime.atZone(ZoneId.systemDefault()).toLocalDateTime(),
            remark = bill.remark.orEmpty(),
            accountId = bill.accountId
        )
    }
}

/**
 * 保存待确认账单：**只更新 pending_bills**（不写 records、不动余额、不出目标提示）。
 * 分类 / 账户缺失时就地报错，禁止静默丢弃。
 */
internal fun RecordViewModel.savePendingBill(amountFen: Long, onResult: (String?) -> Unit) {
    val repository = pendingBillRepository
    val id = pendingBillId
    if (repository == null || id == null) {
        _saving.value = false
        _state.update { it.copy(errorMessage = "待确认账单不存在，请返回") }
        return
    }
    val categoryId = _state.value.categoryId
    if (categoryId == null) {
        _saving.value = false
        _state.update { it.copy(errorMessage = "请选择分类") }
        return
    }
    val accountId = _state.value.accountId
    if (accountId == null) {
        _saving.value = false
        _state.update { it.copy(errorMessage = "请选择账户") }
        return
    }
    val type = _state.value.recordType
    val time = _state.value.recordTime.atZone(ZoneId.systemDefault()).toInstant()
    val remark = _state.value.remark.trim().ifEmpty { null }
    viewModelScope.launch {
        try {
            val current = repository.getById(id)
            if (current == null) {
                _state.update { it.copy(errorMessage = "该待确认账单已被处理，请返回") }
                return@launch
            }
            repository.update(
                current.copy(
                    amountFen = amountFen,
                    type = type,
                    categoryId = categoryId,
                    accountId = accountId,
                    recordTime = time,
                    remark = remark
                )
            )
            onResult("已保存待确认账单")
        } catch (e: Exception) {
            _state.update { it.copy(errorMessage = RecordWriter.saveFailureMessage(e)) }
        } finally {
            _saving.value = false
        }
    }
}

