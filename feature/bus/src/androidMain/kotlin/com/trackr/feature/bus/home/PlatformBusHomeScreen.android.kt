package com.trackr.feature.bus.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Android 与 iOS 一样直用 v3 页面（原 v0.0.3 逆向版 Legacy 首页已删除） */
@Composable
actual fun PlatformBusHomeScreen(
    state: BusHomeUiState,
    onEvent: (BusHomeEvent) -> Unit,
    modifier: Modifier
) {
    BusHomeScreen(state = state, onEvent = onEvent, modifier = modifier)
}
