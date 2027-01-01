package com.example.accountbook.ui.components

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 应用图标（2026-12-03 批次 39 / R2）。
 *
 * 只用于**显示**：在排除清单里让用户一眼认出是哪个应用。
 * - 取不到图标（包名不可见 / 应用已卸载 / 加载抛错）时**不渲染**，由调用方回落文字名称；
 * - 不枚举安装清单、不上报（来源准入仍由 `NotificationSourcePolicy` 决定，纯函数不碰 PackageManager）；
 * - 不引 coil / accompanist：直接 PackageManager.loadIcon + asImageBitmap。
 */
@Composable
fun AppIcon(
    packageName: String,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp
) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val pm = context.packageManager
                val drawable = pm.getApplicationIcon(packageName)
                drawable.toBitmapBitmap()?.asImageBitmap()
            }.getOrNull()
        }
    }
    bitmap?.let { image ->
        Image(
            bitmap = image,
            contentDescription = null,
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(6.dp))
        )
    }
}

/** 图标在界面上只有 24dp：光栅化上限按 96px 收口，避免自适应图标按 192–512px 开会话期大图 */
private const val MAX_ICON_PX = 96

/** Drawable → Bitmap（BitmapDrawable 直接取；其它类型画到空白 Bitmap 上）；失败返回 null */
private fun Drawable.toBitmapBitmap(): Bitmap? {
    if (this is BitmapDrawable) return bitmap
    val rawWidth = intrinsicWidth.takeIf { it > 0 } ?: MAX_ICON_PX
    val rawHeight = intrinsicHeight.takeIf { it > 0 } ?: MAX_ICON_PX
    val scale = minOf(1f, MAX_ICON_PX.toFloat() / maxOf(rawWidth, rawHeight))
    val width = maxOf(1, (rawWidth * scale).toInt())
    val height = maxOf(1, (rawHeight * scale).toInt())
    return runCatching {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        setBounds(0, 0, canvas.width, canvas.height)
        draw(canvas)
        bitmap
    }.getOrNull()
}
