package com.example.accountbook.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 弹窗内容容器（v5.4.0）：内容超出屏幕高度时**只滚动内容**，弹窗标题与底部按钮位置固定。
 *
 * 用法：放在 `AlertDialog(text = { ... })` 里包裹所有字段即可。
 * 说明：字段较多的弹窗（如信用子账户的「性质 + 出账日 + 还款日 + 分期类型 + 期数 + 初始待还」）
 * 在小屏/横屏下会把弹窗撑变形，这里统一给出「最大高度 + 垂直滚动」的兜底。
 *
 * [errorBanner]（2026-09-11）：校验/失败提示渲染在**滚动区之外的顶部**（[DialogErrorBanner]）。
 * 早期实现把提示放在滚动内容末尾，字段多的弹窗（新增子账户选「信用/分期」时内容 >420dp）里
 * 错误被追加在视口之外、用户点「保存」后**屏幕上没有任何变化**——这正是「提交时没填某个框却看不到提示」
 * 的根因。放在顶部后无论滚到哪里都能第一眼看到。
 */
@Composable
fun DialogScrollColumn(
    modifier: Modifier = Modifier,
    maxHeight: Dp = 420.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    /** 顶部醒目错误提示（null/空白不渲染）；页面级居中提示在弹窗打开时会被弹窗挡住，故弹窗内必须有它 */
    errorBanner: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = modifier) {
        DialogErrorBanner(errorBanner)
        Column(
            modifier = Modifier
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = verticalArrangement,
            content = content
        )
    }
}
