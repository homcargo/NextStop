package com.trackr.ui.screens.search

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
actual fun PlatformSearchScreen(
    state: SearchUiState,
    queryText: String,
    onEvent: (SearchEvent) -> Unit,
    modifier: Modifier
) {
    SearchScreen(state = state, queryText = queryText, onEvent = onEvent, modifier = modifier)
}
