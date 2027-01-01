package com.example.accountbook.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.DryCleaning
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.LocalGroceryStore
import androidx.compose.material.icons.filled.LocalPhone
import androidx.compose.material.icons.filled.LocalTaxi
import androidx.compose.material.icons.filled.Luggage
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Redeem
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SportsBasketball
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.accountbook.domain.model.Category

/** 图标标识 -> Material 图标 */
fun categoryImageVector(iconKey: String): ImageVector = when (iconKey) {
    // 内置「转账」分类图标（v5.2.0，不加入用户可选图标库）
    "swap_horiz" -> Icons.Filled.SwapHoriz
    "restaurant" -> Icons.Filled.Restaurant
    "directions_car" -> Icons.Filled.DirectionsCar
    "shopping_cart" -> Icons.Filled.ShoppingCart
    "sports_esports" -> Icons.Filled.SportsEsports
    "home" -> Icons.Filled.Home
    "phone_android" -> Icons.Filled.PhoneAndroid
    "medical_services" -> Icons.Filled.MedicalServices
    "school" -> Icons.Filled.School
    "redeem" -> Icons.Filled.Redeem
    "more_horiz" -> Icons.Filled.MoreHoriz
    "payments" -> Icons.Filled.Payments
    "stars" -> Icons.Filled.Stars
    "trending_up" -> Icons.AutoMirrored.Filled.TrendingUp
    "work" -> Icons.Filled.Work
    "local_cafe" -> Icons.Filled.LocalCafe
    "fastfood" -> Icons.Filled.Fastfood
    "cake" -> Icons.Filled.Cake
    "local_grocery_store" -> Icons.Filled.LocalGroceryStore
    "checkroom" -> Icons.Filled.Checkroom
    "dry_cleaning" -> Icons.Filled.DryCleaning
    "flight" -> Icons.Filled.Flight
    "train" -> Icons.Filled.Train
    "directions_bus" -> Icons.Filled.DirectionsBus
    "local_taxi" -> Icons.Filled.LocalTaxi
    "movie" -> Icons.Filled.Movie
    "music_note" -> Icons.Filled.MusicNote
    "sports_basketball" -> Icons.Filled.SportsBasketball
    "fitness_center" -> Icons.Filled.FitnessCenter
    "pets" -> Icons.Filled.Pets
    "brush" -> Icons.Filled.Brush
    "book" -> Icons.Filled.Book
    "computer" -> Icons.Filled.Computer
    "videogame_asset" -> Icons.Filled.VideogameAsset
    "water_drop" -> Icons.Filled.WaterDrop
    "bolt" -> Icons.Filled.Bolt
    "wifi" -> Icons.Filled.Wifi
    "local_phone" -> Icons.Filled.LocalPhone
    "luggage" -> Icons.Filled.Luggage
    "celebration" -> Icons.Filled.Celebration
    "favorite" -> Icons.Filled.Favorite
    else -> Icons.Filled.Category
}

/** 解析 "#RRGGBBAA" 或 "#AARRGGBB" 色值 */
fun parseHexColor(hex: String, fallback: Color = Color(0xFF6650A4)): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)

/** 圆形底色 + 分类图标 */
@Composable
fun CategoryIcon(
    category: Category,
    modifier: Modifier = Modifier,
    iconSize: Dp = 20.dp,
    boxSize: Dp = 40.dp
) {
    // 颜色解析缓存：避免列表滑动重组时每个 item 重复 parseColor
    val color = remember(category.id, category.colorHex) { parseHexColor(category.colorHex) }
    Box(
        modifier = modifier
            .size(boxSize)
            .background(color.copy(alpha = 0.16f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = categoryImageVector(category.icon),
            contentDescription = category.name,
            tint = color,
            modifier = Modifier.size(iconSize)
        )
    }
}
