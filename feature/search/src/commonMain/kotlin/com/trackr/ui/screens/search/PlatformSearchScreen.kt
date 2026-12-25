package com.trackr.ui.screens.search

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 搜索页实现：Android 用 v0.0.3 逆向版本的布局，iOS 继续用 v3 布局。
 */
@Composable
expect fun PlatformSearchScreen(
    state: SearchUiState,
    queryText: String,
    onEvent: (SearchEvent) -> Unit,
    modifier: Modifier = Modifier
)
