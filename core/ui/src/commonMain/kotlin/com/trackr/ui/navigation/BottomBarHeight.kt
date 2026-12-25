package com.trackr.ui.navigation

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

/**
 * 底部页签栏（NavigationBar）的实测高度，由 `TrackrRoot` 在 `NavDisplay` 外面提供。
 *
 * 根 Scaffold 的 `bottomBar` 不参与内容 padding（底栏收起/展开时内容不跳动），页面自己给列表末尾、
 * FAB、Snackbar 留出底栏的高度——都用这里读到的实测值，不再写死 80.dp：字体放大 / 长辈模式下
 * NavigationBar 实际更高，写死会遮住列表末尾。首帧（还没量到）回退 80.dp。
 */
val LocalBottomBarHeight = staticCompositionLocalOf { 80.dp }
