package com.trackr.ui.screens.stopdetail

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Android 与 iOS 一样直用 v3 页面（Legacy 站点页已删除） */
@Composable
actual fun PlatformStopDetailScreen(
    state: StopDetailUiState,
    onEvent: (StopDetailEvent) -> Unit,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier
) {
    StopDetailScreen(
        state = state,
        onEvent = onEvent,
        snackbarHostState = snackbarHostState,
        modifier = modifier
    )
}
