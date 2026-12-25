package com.trackr.ui.screens.linedetail

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.trackr.core.domain.platform.MapTileFetcher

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
