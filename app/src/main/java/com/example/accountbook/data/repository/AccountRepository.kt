package com.example.accountbook.data.repository

import com.example.accountbook.data.local.AccountDao
import com.example.accountbook.domain.model.Account
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class AccountRepository(private val accountDao: AccountDao) : com.example.accountbook.domain.repository.AccountRepository {

    fun observeAll(): Flow<List<Account>> =
        accountDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeById(id: Long): Flow<Account?> =
        accountDao.observeById(id).map { it?.toDomain() }

    override suspend fun getById(id: Long): Account? = accountDao.getById(id)?.toDomain()

    suspend fun getAll(): List<Account> = accountDao.getAll().map { it.toDomain() }

    suspend fun insert(account: Account): Long = accountDao.insert(account.toEntity())

    override suspend fun update(account: Account) {
        accountDao.update(account.toEntity())
    }

    /** 批量更新（单事务）：排序等场景一次落库，避免逐行 update 造成多次表失效与重算 */
    suspend fun updateAll(accounts: List<Account>) {
        if (accounts.isEmpty()) return
        accountDao.updateAll(accounts.map { it.toEntity() })
    }

    override suspend fun delete(account: Account) {
        accountDao.delete(account.toEntity())
    }

    suspend fun count(): Long = accountDao.count()

    suspend fun countByParent(parentId: Long): Long = accountDao.countByParent(parentId)
}