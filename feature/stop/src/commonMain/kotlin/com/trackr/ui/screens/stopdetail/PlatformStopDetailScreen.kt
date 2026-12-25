package com.trackr.ui.screens.stopdetail

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 站点详情页实现：Android 用 v0.0.3 逆向版本的布局，iOS 继续用 v3 布局。
 */
@Composable
expect fun PlatformStopDetailScreen(
    state: StopDetailUiState,
    onEvent: (StopDetailEvent) -> Unit,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier
)
