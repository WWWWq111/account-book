package com.example.accountbook.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.accountbook.domain.model.AccountKind

/**
 * 账户表（自引用两级：parentId 指向自身 id，null = 父级账户）。
 * 删除顺序由 AccountDeleter 保证（先删子再删父），FK RESTRICT 兜底。
 */
@Entity(
    tableName = "accounts",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["parentId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index("parentId")]
)
data class AccountEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "parentId")
    val parentId: Long? = null,
    @ColumnInfo(name = "icon")
    val icon: String,
    @ColumnInfo(name = "colorHex")
    val colorHex: String,
    @ColumnInfo(name = "sortOrder")
    val sortOrder: Int = 0,
    @ColumnInfo(name = "balance")
    val balance: Long? = null,
    @ColumnInfo(name = "kind")
    val kind: String = AccountKind.ASSET.name,
    /** 信用额度（分，仅信用账户；null = 未设置，界面不显示额度行） */
    @ColumnInfo(name = "creditLimit")
    val creditLimit: Long? = null
)
