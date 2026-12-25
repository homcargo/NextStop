package com.trackr.ui.screens.linedetail

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.trackr.core.domain.platform.MapTileFetcher

/**
 * 线路详情页实现（v4 站牌仪表台，Android / iOS 共用 commonMain）。
 */
@Composable
expect fun PlatformLineDetailScreen(
    state: LineDetailUiState,
    onEvent: (LineDetailEvent) -> Unit,
    tileFetcher: MapTileFetcher = MapTileFetcher.None,
    modifier: Modifier = Modifier
)
