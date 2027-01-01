package com.example.accountbook.ui.components

import com.example.accountbook.domain.model.Record
import com.example.accountbook.domain.model.SuspendedBill
import java.time.Instant

/**
 * 账单列表的一行：正式账单或暂存账单（2026-12-03 批次 39 / R5）。
 *
 * 暂存账单**不计入**余额 / 统计 / 目标 / 报表，只在列表（账单页、首页最近账单）里可见，
 * 因此与 records 分开存放、渲染时按时间合并排序。
 */
sealed interface BillRow {
    val sortTime: Instant
    val sortId: Long

    data class RecordRow(val record: Record) : BillRow {
        override val sortTime: Instant get() = record.recordTime
        override val sortId: Long get() = record.id
    }

    data class SuspendedRow(val bill: SuspendedBill) : BillRow {
        override val sortTime: Instant get() = bill.recordTime
        override val sortId: Long get() = bill.id
    }
}
