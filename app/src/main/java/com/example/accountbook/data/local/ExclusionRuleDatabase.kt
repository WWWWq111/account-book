package com.example.accountbook.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.accountbook.data.local.entities.ExclusionRuleEntity

/**
 * 排除清单的**独立** Room 库（2026-12-06 重构）。
 *
 * 为什么不并进主库 `account_book.db`：主库在 `res/xml/backup_rules.xml` 与 `data_extraction_rules.xml`
 * 的自动备份白名单里，而排除规则由通知内容推导（含 ≤40 字证据）。并进去会让这些文本随系统云备份 /
 * 设备迁移离开本机，扩大既有的 D9 隐私偏差；独立库文件不在白名单内，与 DataStore 时代的边界一致。
 *
 * 版本从 1 起：这是新库，没有历史迁移；旧 DataStore JSON 的搬运由
 * [com.example.accountbook.data.repository.ExclusionRuleRepository.importLegacy] 完成。
 */
@Database(
    entities = [ExclusionRuleEntity::class],
    version = 1,
    exportSchema = true
)
abstract class ExclusionRuleDatabase : RoomDatabase() {

    abstract fun exclusionRuleDao(): ExclusionRuleDao

    companion object {
        const val DATABASE_NAME = "exclusion_rules.db"

        @Volatile
        private var instance: ExclusionRuleDatabase? = null

        fun getInstance(context: Context): ExclusionRuleDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ExclusionRuleDatabase::class.java,
                    DATABASE_NAME
                ).build().also { instance = it }
            }
    }
}
