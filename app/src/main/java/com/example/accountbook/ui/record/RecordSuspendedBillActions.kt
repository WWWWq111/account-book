package com.example.accountbook.ui.record

import androidx.lifecycle.viewModelScope
import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.RecordType
import com.example.accountbook.domain.usecase.RecordWriter
import com.example.accountbook.util.Formatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * 暂存账单的装载与转正（2026-12-03 批次 39 / R5）。
 *
 * 装载只读 suspended_bills；保存 = **转正**：先按普通账单走 [RecordWriter] / TransferManager 入账，
 * 成功后才删暂存行；失败就地更新暂存原因并留在本页（绝不静默、也不丢用户备注）。
 */

/** 把暂存账单装进记账表单（可改金额 / 类型 / 分类 / 账户 / 时间 / 备注） */
internal suspend fun RecordViewModel.loadSuspendedBill(id: Long) {
    val bill = suspendedBillRepository?.getById(id) ?: return
    _state.update { state ->
        state.copy(
            isEditing = true,
            isSuspendedBill = true,
            suspendedReason = bill.reason,
            recordType = bill.type,
            amountText = Formatters.formatAmountForInput(bill.amountFen),
            categoryId = bill.categoryId,
            recordTime = bill.recordTime.atZone(ZoneId.systemDefault()).toLocalDateTime(),
            remark = bill.remark.orEmpty(),
            accountId = bill.accountId,
            toAccountId = bill.toAccountId,
            isTransferBill = bill.type == RecordType.TRANSFER
        )
    }
}

/**
 * 保存暂存账单 = **转为正式账单**。
 *
 * - 成功：写 records + 联动余额 + **删暂存行**（同一事务，[RecordWriter] / [TransferManager]）→ 提示「已转为正式账单」；
 * - 失败：把原因写回暂存行（[reason]，不动用户备注）并在本页就地展示，弹窗/表单不关闭。
 */
internal fun RecordViewModel.saveSuspendedBill(amountFen: Long, onResult: (String?) -> Unit) {
    val repository = suspendedBillRepository
    val id = suspendedBillId
    if (repository == null || id == null) {
        _saving.value = false
        _state.update { it.copy(errorMessage = "暂存账单不存在，请返回") }
        return
    }
    val state = _state.value
    // 2026-12-06 发布前审查：把这些值先落成本地 val 再进协程。协程真正执行时页面状态可能已变
    // （setRecordType 会重选账户 / 分类），用 state.xxx!! 会在协程里抛 NPE 只显示「保存失败」。
    val transferring = state.isTransfer
    val fromAccountId = state.accountId
    val toAccountIdValue = state.toAccountId
    val categoryIdValue = state.categoryId
    if (transferring) {
        if (fromAccountId == null || toAccountIdValue == null) {
            _saving.value = false
            _state.update { it.copy(errorMessage = "请选择转出与转入账户") }
            return
        }
    } else if (fromAccountId == null || categoryIdValue == null) {
        _saving.value = false
        _state.update { it.copy(errorMessage = "请选择分类与账户") }
        return
    }
    val time = state.recordTime.atZone(ZoneId.systemDefault()).toInstant()
    val remark = state.remark.trim().ifEmpty { null }
    val type = state.recordType
    val now = Instant.now()
    viewModelScope.launch {
        try {
            if (repository.getById(id) == null) {
                _state.update { it.copy(errorMessage = "该暂存账单已被处理，请返回") }
                return@launch
            }
            // 暂存行的删除与入账**必须在同一事务内**（2026-12-03 审查 C1）：
            // 否则进程在「记录已写、余额已扣」之后、「删暂存行」之前死掉，用户再点一次就会重复入账 + 二次扣款。
            val error: String? = if (transferring) {
                transferManager.create(
                    fromAccountId = fromAccountId!!,
                    toAccountId = toAccountIdValue!!,
                    amount = amountFen,
                    recordTime = time,
                    remark = remark,
                    alsoInTransaction = { repository.deleteById(id) }
                )
            } else {
                writer.save(
                    null,
                    Record(
                        type = type,
                        amount = amountFen,
                        categoryId = categoryIdValue!!,
                        recordTime = time,
                        remark = remark,
                        createdAt = now,
                        updatedAt = now,
                        accountId = fromAccountId
                    ),
                    // 转正写的是最终记录：标签按记账页同一口径传（读取失败才传 null）
                    tagIds = if (tagsLoaded) state.tagIds else null,
                    alsoInTransaction = { repository.deleteById(id) }
                )
            }
            if (error != null) {
                // 失败：只更新原因，保留用户备注与其它字段，表单保持打开（硬规则：不许静默失败）
                repository.updateReason(id, error)
                _state.update { it.copy(suspendedReason = error, errorMessage = error) }
                return@launch
            }
            // 暂存行已在事务内删除，这里不再单独删除
            // W6（2026-12-06 brooks 审查）：目标提醒要读目标 / 写偏好，它抛异常不能把「已入账」报成失败
            try {
                notifyGoalReached(type)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 忽略：账已入账，提醒没弹不影响数据
            }
            onResult("已转为正式账单")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(errorMessage = RecordWriter.saveFailureMessage(e)) }
        } finally {
            _saving.value = false
        }
    }
}
