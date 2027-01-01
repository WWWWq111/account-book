package com.example.accountbook.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.CurrencyBitcoin
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.CurrencyYen
import androidx.compose.material.icons.filled.LocalMall
import androidx.compose.material.icons.filled.Loyalty
import androidx.compose.material.icons.filled.Money
import androidx.compose.material.icons.filled.Paid
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.RequestQuote
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Store
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Wallet
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.Account

/** 可选的账户图标项：key 落库持久化，label 供选择器展示 */
data class AccountIconOption(val key: String, val label: String)

/** 图标选择器可选集合（微信/支付宝/银行卡默认三类 + 常用资金/支付/卡券图标，来自 Material Icons） */
val ACCOUNT_ICON_OPTIONS: List<AccountIconOption> = listOf(
    AccountIconOption("wechat", "微信"),
    AccountIconOption("alipay", "支付宝"),
    AccountIconOption("bank", "银行卡"),
    AccountIconOption("cash", "现金"),
    AccountIconOption("credit", "信用卡"),
    AccountIconOption("savings", "储蓄"),
    AccountIconOption("wallet", "钱包"),
    AccountIconOption("paid", "付款"),
    AccountIconOption("money", "货币"),
    AccountIconOption("attach_money", "钱"),
    AccountIconOption("currency_yen", "日元"),
    AccountIconOption("currency_exchange", "换汇"),
    AccountIconOption("currency_bitcoin", "比特币"),
    AccountIconOption("store", "商店"),
    AccountIconOption("storefront", "店铺"),
    AccountIconOption("shopping_bag", "购物袋"),
    AccountIconOption("local_mall", "商城"),
    AccountIconOption("card_giftcard", "礼品卡"),
    AccountIconOption("loyalty", "会员"),
    AccountIconOption("request_quote", "报价"),
    AccountIconOption("receipt_long", "小票"),
    AccountIconOption("point_of_sale", "收银"),
    AccountIconOption("qr_code", "收款码"),
    AccountIconOption("smartphone", "手机"),
    AccountIconOption("phone_android", "安卓手机"),
    AccountIconOption("sell", "出售"),
    AccountIconOption("work", "工资")
)

/** 账户图标标识 -> Material 图标 */
fun accountImageVector(iconKey: String): ImageVector = when (iconKey) {
    "wechat" -> Icons.AutoMirrored.Filled.Chat
    "alipay" -> Icons.Filled.AccountBalanceWallet
    "bank" -> Icons.Filled.AccountBalance
    "cash" -> Icons.Filled.Payments
    "credit" -> Icons.Filled.CreditCard
    "savings" -> Icons.Filled.Savings
    "wallet" -> Icons.Filled.Wallet
    "paid" -> Icons.Filled.Paid
    "money" -> Icons.Filled.Money
    "attach_money" -> Icons.Filled.AttachMoney
    "currency_yen" -> Icons.Filled.CurrencyYen
    "currency_exchange" -> Icons.Filled.CurrencyExchange
    "currency_bitcoin" -> Icons.Filled.CurrencyBitcoin
    "store" -> Icons.Filled.Store
    "storefront" -> Icons.Filled.Storefront
    "shopping_bag" -> Icons.Filled.ShoppingBag
    "local_mall" -> Icons.Filled.LocalMall
    "card_giftcard" -> Icons.Filled.CardGiftcard
    "loyalty" -> Icons.Filled.Loyalty
    "request_quote" -> Icons.Filled.RequestQuote
    "receipt_long" -> Icons.AutoMirrored.Filled.ReceiptLong
    "point_of_sale" -> Icons.Filled.PointOfSale
    "qr_code" -> Icons.Filled.QrCode
    "smartphone" -> Icons.Filled.Smartphone
    "phone_android" -> Icons.Filled.PhoneAndroid
    "sell" -> Icons.Filled.Sell
    "work" -> Icons.Filled.Work
    else -> Icons.Filled.AccountBalanceWallet
}

/** 圆形底色 + 账户图标 */
@Composable
fun AccountIcon(
    account: Account,
    modifier: Modifier = Modifier,
    iconSize: Dp = 20.dp,
    boxSize: Dp = 40.dp
) {
    val color = remember(account.id, account.colorHex) { parseHexColor(account.colorHex) }
    Box(
        modifier = modifier
            .size(boxSize)
            .background(color.copy(alpha = 0.16f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = accountImageVector(account.icon),
            contentDescription = account.name,
            tint = color,
            modifier = Modifier.size(iconSize)
        )
    }
}
