package com.trackr.feature.bus.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 首页页面实现：Android 用 v0.0.3 逆向版本的「车在路上」布局，iOS 继续用 v3 布局。
 */
@Composable
expect fun PlatformBusHomeScreen(
    state: BusHomeUiState,
    onEvent: (BusHomeEvent) -> Unit,
    modifier: Modifier = Modifier
)
