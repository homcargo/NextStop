package com.trackr.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.trackr.core.navigation.ScreenKey

/** 首次打开时的定位 / 通知权限说明与申请。Android：原 MainActivity 里那段；iOS 阶段 G 再做 */
@Composable
internal expect fun PermissionOnboarding()

/** 底栏图标。Android 照旧用 Material 图标；iOS 用设计系统的 Compose 资源 */
@Composable
internal expect fun bottomTabIcon(key: ScreenKey): ImageVector
