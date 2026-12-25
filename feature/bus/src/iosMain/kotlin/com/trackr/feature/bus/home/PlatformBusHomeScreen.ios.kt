package com.trackr.feature.bus.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
actual fun PlatformBusHomeScreen(
    state: BusHomeUiState,
    onEvent: (BusHomeEvent) -> Unit,
    modifier: Modifier
) {
    BusHomeScreen(state = state, onEvent = onEvent, modifier = modifier)
}
