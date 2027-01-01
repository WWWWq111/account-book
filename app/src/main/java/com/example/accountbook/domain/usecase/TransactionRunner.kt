package com.example.accountbook.domain.usecase

/**
 * 事务执行器：把「多表写入 + 余额联动」包在一次数据库事务里，任一失败整体回滚。
 *
 * 领域层只依赖这个抽象；数据层用 Room 的 `withTransaction` 实现（`RoomTransactionRunner`），
 * 单测可注入「直接执行」的假实现，从而在没有真实数据库的情况下验证事务内的业务规则。
 */
interface TransactionRunner {
    suspend fun <T> run(block: suspend () -> T): T
}

/** 测试/无事务环境用：直接执行（不提供回滚能力，仅供单测） */
object DirectTransactionRunner : TransactionRunner {
    override suspend fun <T> run(block: suspend () -> T): T = block()
}
