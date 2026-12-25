package com.trackr.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.ic_bus
import com.trackr.core.designsystem.resources.ic_more
import com.trackr.core.navigation.ScreenKey
import org.jetbrains.compose.resources.vectorResource

@Composable
internal actual fun PermissionOnboarding() = Unit

@Composable
internal actual fun bottomTabIcon(key: ScreenKey): ImageVector = when (key) {
    ScreenKey.Home -> vectorResource(Res.drawable.ic_bus)
    else -> vectorResource(Res.drawable.ic_more)
}
