package com.example.accountbook.data.local

import androidx.room.withTransaction
import com.example.accountbook.domain.usecase.TransactionRunner

/** [TransactionRunner] 的 Room 实现：把一组写库操作放进同一个事务。 */
class RoomTransactionRunner(private val database: AppDatabase) : TransactionRunner {
    override suspend fun <T> run(block: suspend () -> T): T = database.withTransaction { block() }
}
