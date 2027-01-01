package com.example.accountbook.ui.account

import com.example.accountbook.ui.components.ConfirmLine
import com.example.accountbook.ui.components.ConfirmMark
import com.example.accountbook.ui.components.ConfirmSymbol
import com.example.accountbook.util.Formatters

/**
 * 还款与结清分期共用的「改后状态」行（**纯函数**，2026-09-13 抽取）。
 *
 * 两处弹窗的前两条本来就逐字相同（信用侧「待还 现在 → 之后」、来源侧「余额 现在 → 之后」），
 * 分开写会在加字段 / 改口径时漏改一处——本项目历史上「同一概念两套口径」直接产出过金额缺陷。
 *
 * ⚠️ 账户名长度不受限，本函数**不做任何截断**（不 take(n)、不拼省略号）：完整性由渲染侧保证
 * （ConfirmActionDialog.ConfirmResultRow 让「符号 + 改后金额」先按自然宽度占位、名称换行），
 * 长名称下金额恒可见（2026-09-23 批次 15）。改动本函数时不要引入截断，否则渲染侧再正确也会丢信息。
 *
 * @param sourceBalance 来源账户当前余额；账户已不在列表里时传 null，该行不出现
 */
internal fun creditTransferLines(
    creditAccountName: String,
    creditBalance: Long,
    amount: Long,
    sourceLabel: String,
    sourceBalance: Long?
): List<ConfirmLine> = buildList {
    add(
        ConfirmLine(
            text = "「$creditAccountName」待还 ¥${Formatters.formatAmount(creditBalance)}",
            mark = ConfirmMark(
                text = "¥${Formatters.formatAmount(creditBalance - amount)}",
                symbol = ConfirmSymbol.ARROW
            )
        )
    )
    if (sourceBalance != null) {
        add(
            ConfirmLine(
                text = "「$sourceLabel」余额 ¥${Formatters.formatAmount(sourceBalance)}",
                mark = ConfirmMark(
                    text = "¥${Formatters.formatAmount(sourceBalance - amount)}",
                    symbol = ConfirmSymbol.ARROW
                )
            )
        )
    }
}
