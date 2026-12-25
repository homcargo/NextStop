package com.trackr.ui.screens.search

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Android 与 iOS 一样直用 v3 页面（Legacy 搜索页已删除） */
@Composable
actual fun PlatformSearchScreen(
    state: SearchUiState,
    queryText: String,
    onEvent: (SearchEvent) -> Unit,
    modifier: Modifier
) {
    SearchScreen(state = state, queryText = queryText, onEvent = onEvent, modifier = modifier)
}
