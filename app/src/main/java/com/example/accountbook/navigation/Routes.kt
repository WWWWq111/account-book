package com.example.accountbook.navigation

import com.example.accountbook.domain.model.RecordType
import java.time.LocalDate

/** 路由定义 */
object Routes {
    const val HOME = "home"
    const val BILLS = "bills"
    const val ACCOUNTS = "accounts"
    const val STATISTICS = "statistics"
    const val SETTINGS = "settings"

    const val RECORD = "record"
    const val RECORD_ARG_ID = "recordId"

    /** 带预填日期的新建账单（账单页日期分组标题点入）；date 为 ISO yyyy-MM-dd */
    const val RECORD_ARG_DATE = "date"
    const val RECORD_NEW = "record/new/{date}"

    const val RECORD_EDIT = "record/{recordId}"

    /** 暂存账单编辑（2026-12-03 批次 39 / R5）：保存即转正，成功后才删暂存行 */
    const val RECORD_ARG_SUSPENDED_ID = "suspendedId"
    const val RECORD_SUSPENDED = "record/suspended/{suspendedId}"

    /** 分类管理页；`{recordType}` 为进入时的收/支选择，决定「支出分类 / 收入分类」两区的先后顺序 */
    const val CATEGORIES = "categories/{recordType}"
    const val CATEGORIES_ARG_TYPE = "recordType"

    /** 账户管理页（名称编辑 / 删除 / 拖动排序） */
    const val ACCOUNT_MANAGE = "account_manage"

    /** 编辑账户页（2026-09-24 批次 17 R5）：记账页账户选择器的显示 / 隐藏 + 拖动排序，不提供名称 / 图标 / 余额编辑 */
    const val ACCOUNT_EDIT = "account_edit"

    /** 通知栏记账权限页（2026-10-06 追加）：设备侧权限自查与引导 */
    const val NOTIFICATION_PERMISSIONS = "notification_permissions"

    /** 目标管理页（2026-09-16 需求 2） */
    const val GOAL = "goal"

    /** 底部导航包含的路由 */
    val bottomBarRoutes = listOf(HOME, BILLS, ACCOUNTS, STATISTICS, SETTINGS)

    fun recordEdit(recordId: Long) = "record/$recordId"

    fun recordNew(date: LocalDate) = "record/new/$date"

    fun recordSuspended(suspendedId: Long) = "record/suspended/$suspendedId"

    fun categories(recordType: RecordType) = "categories/${recordType.name}"
}