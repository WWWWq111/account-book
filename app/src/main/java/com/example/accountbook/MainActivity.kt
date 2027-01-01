package com.example.accountbook

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.fragment.app.FragmentActivity
import com.example.accountbook.ui.AppRoot
import com.example.accountbook.util.findModeIdAtRefreshRate

class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 高刷屏（≥120Hz）锁帧 60：帧预算翻倍，列表滑动更稳定；找不到 60Hz 模式时自动跳过
        applyPreferredRefreshRate()
        setContent {
            val app = application as AccountBookApp
            AppRoot(container = app.container)
        }
    }

    /** 高刷屏（刷新率 ≥120Hz）时将窗口固定到 60Hz 显示模式，降低单帧渲染预算压力 */
    private fun applyPreferredRefreshRate() {
        val display = windowManager.defaultDisplay ?: return
        if (display.refreshRate < 119f) return
        val modeId = findModeIdAtRefreshRate(
            modes = display.supportedModes.map { it.modeId to it.refreshRate },
            refreshRate = 60f
        ) ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = modeId }
    }
}