package com.trackr.ui.screens.linedetail

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.trackr.core.domain.platform.MapTileFetcher

/** Android 与 iOS 一样直用 v4 线路详情页 */
@Composable
actual fun PlatformLineDetailScreen(
    state: LineDetailUiState,
    onEvent: (LineDetailEvent) -> Unit,
    tileFetcher: MapTileFetcher,
    modifier: Modifier
) {
    LineDetailScreen(
        state = state,
        onEvent = onEvent,
        tileFetcher = tileFetcher,
        modifier = modifier
    )
}
