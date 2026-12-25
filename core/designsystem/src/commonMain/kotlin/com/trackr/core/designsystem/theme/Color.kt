package com.trackr.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * 设计稿 v4「站牌仪表台 · Transit Platform Instrument」语义色（docs/design/redesign_v4_prototype.html）。
 *
 * 颜色编码通勤阶段：
 * - 信号翠绿（`colorScheme.primary` / [go]）：候车 / 预约等车 / 车快到了
 * - 搪瓷钴蓝（[rail]）：在途乘车 / 已锁车 / 下车预约
 * - 信号朱红（[alert] / `colorScheme.error`）：即将进站 / 1 分钟震动提醒 / 结束与删除
 * - 琥珀黄（[warn]）：公交公告 / 末班已过 / 停运 / 条件停靠
 * - 石墨灰（[walk]）：已过站、步行、次要说明
 *
 * 通过 `TrackrTheme.colors` 读取，随深浅色切换。
 */
@Immutable
data class TrackrColors(
    /** 已到站 / ≤ 1 站 / ≤ 3 分钟 / 候车状态。 */
    val go: Color,
    val goContainer: Color,
    /** 末班已过 / 停运 / 公告 / 条件停靠。 */
    val warn: Color,
    val warnContainer: Color,
    /** 已过站、步行段、次要说明。 */
    val walk: Color,
    /** 乘车中 / 下车提醒（搪瓷钴蓝）。 */
    val rail: Color,
    val railContainer: Color,
    val onRailContainer: Color,
    /** 强震动提醒 / 即将进站（信号朱红）。 */
    val alert: Color,
    val alertContainer: Color,
    val onAlertContainer: Color,
    /** 新能源绿牌背景、边框、文字。 */
    val evPlateBg: Color,
    val evPlateBorder: Color,
    val evPlateInk: Color,
    /** 普通蓝/白牌与自编号胶囊。 */
    val stdPlateBg: Color,
    val stdPlateBorder: Color,
)

val LocalTrackrColors = staticCompositionLocalOf { LightTrackrColors }

internal val LightTrackrColors = TrackrColors(
    go = Color(0xFF006B54),             // --signal
    goContainer = Color(0xFFDFF2EC),    // --signal-tint
    warn = Color(0xFF905500),           // --amber
    warnContainer = Color(0xFFFDF2DA),  // --amber-tint
    walk = Color(0xFF78848C),           // --ink-3
    rail = Color(0xFF1C4D8C),           // --rail
    railContainer = Color(0xFFE1ECFA),  // --rail-tint
    onRailContainer = Color(0xFF0F3161),// --rail-ink
    alert = Color(0xFFD84315),          // --alert
    alertContainer = Color(0xFFFDEAE3), // --alert-tint
    onAlertContainer = Color(0xFF8E2506),// --alert-ink
    evPlateBg = Color(0xFFE5F6EB),      // --ev-plate-bg
    evPlateBorder = Color(0xFF6BC28F),  // --ev-plate-border
    evPlateInk = Color(0xFF0E5831),     // --ev-plate-ink
    stdPlateBg = Color(0xFFEEF1F4),     // --std-plate-bg
    stdPlateBorder = Color(0xFFC4CDD4), // --std-plate-border
)

internal val DarkTrackrColors = TrackrColors(
    go = Color(0xFF2BD4A3),
    goContainer = Color(0xFF0E3129),
    warn = Color(0xFFFFB74D),
    warnContainer = Color(0xFF38270A),
    walk = Color(0xFF687680),
    rail = Color(0xFF68A8FF),
    railContainer = Color(0xFF132A4A),
    onRailContainer = Color(0xFFC5DFFF),
    alert = Color(0xFFFF7043),
    alertContainer = Color(0xFF3D1C12),
    onAlertContainer = Color(0xFFFFC4B0),
    evPlateBg = Color(0xFF113022),
    evPlateBorder = Color(0xFF2B7A54),
    evPlateInk = Color(0xFF8CE8B7),
    stdPlateBg = Color(0xFF1E272D),
    stdPlateBorder = Color(0xFF33414A),
)

/**
 * v4「站牌仪表台」浅色：浅雾灰底 `#F3F6F5` + 信号翠绿 `#006B54` 主色 + 搪瓷钴蓝 `#1C4D8C` 乘车色。不用动态取色。
 */
internal val LightColorScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF006B54),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDFF2EC),
    onPrimaryContainer = Color(0xFF004637),
    inversePrimary = Color(0xFF2BD4A3),
    secondary = Color(0xFF006B54),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDFF2EC),
    onSecondaryContainer = Color(0xFF004637),
    tertiary = Color(0xFF1C4D8C),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE1ECFA),
    onTertiaryContainer = Color(0xFF0F3161),
    background = Color(0xFFF3F6F5),
    onBackground = Color(0xFF12171A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF12171A),
    surfaceVariant = Color(0xFFE7EEEB),
    onSurfaceVariant = Color(0xFF4A555C),
    surfaceTint = Color(0xFF006B54),
    inverseSurface = Color(0xFF1E2529),
    inverseOnSurface = Color(0xFFEAF0F2),
    error = Color(0xFFD84315),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFDEAE3),
    onErrorContainer = Color(0xFF8E2506),
    outline = Color(0xFFC8D5D0),
    outlineVariant = Color(0xFFDCE6E2),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFE5ECE9),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF6F9F8),
    surfaceContainerHigh = Color(0xFFE7EEEB),
    surfaceContainerHighest = Color(0xFFDEE8E4),
)

/** v4「站牌仪表台」深色。 */
internal val DarkColorScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF2BD4A3),
    onPrimary = Color(0xFF052E24),
    primaryContainer = Color(0xFF0E3129),
    onPrimaryContainer = Color(0xFFA7F3DC),
    inversePrimary = Color(0xFF006B54),
    secondary = Color(0xFF2BD4A3),
    onSecondary = Color(0xFF052E24),
    secondaryContainer = Color(0xFF0E3129),
    onSecondaryContainer = Color(0xFFA7F3DC),
    tertiary = Color(0xFF68A8FF),
    onTertiary = Color(0xFF08254A),
    tertiaryContainer = Color(0xFF132A4A),
    onTertiaryContainer = Color(0xFFC5DFFF),
    background = Color(0xFF0E1316),
    onBackground = Color(0xFFEAF0F2),
    surface = Color(0xFF161D21),
    onSurface = Color(0xFFEAF0F2),
    surfaceVariant = Color(0xFF1F282E),
    onSurfaceVariant = Color(0xFF9AA7B0),
    surfaceTint = Color(0xFF2BD4A3),
    inverseSurface = Color(0xFFEAF0F2),
    inverseOnSurface = Color(0xFF161D21),
    error = Color(0xFFFF7043),
    onError = Color(0xFF4A1608),
    errorContainer = Color(0xFF3D1C12),
    onErrorContainer = Color(0xFFFFC4B0),
    outline = Color(0xFF2F3C44),
    outlineVariant = Color(0xFF253037),
    surfaceBright = Color(0xFF242E34),
    surfaceDim = Color(0xFF0E1316),
    surfaceContainerLowest = Color(0xFF0E1316),
    surfaceContainerLow = Color(0xFF161D21),
    surfaceContainer = Color(0xFF161D21),
    surfaceContainerHigh = Color(0xFF1B2328),
    surfaceContainerHighest = Color(0xFF1F282E),
)

/**
 * 数据源标识专属色彩体系
 * 车来了（信号绿）、掌上公交（琥珀橙）、公交e出行（搪瓷蓝）
 */
val DataSourceChelaileContainer = Color(0xFFDFF2EC)
val DataSourceChelaileContent = Color(0xFF006B54)
val DataSourceMygolbsContainer = Color(0xFFFDF2DA)
val DataSourceMygolbsContent = Color(0xFF905500)
val DataSourceSmartbusContainer = Color(0xFFE1ECFA)
val DataSourceSmartbusContent = Color(0xFF1C4D8C)

/**
 * 乘车码平台品牌色（官方品牌色，不随主题 / 明暗变化）
 */
val AlipayBrandBlue = Color(0xFF1677FF)
val UnionPayBrandRed = Color(0xFFE60012)

/** 收藏心形（M2 pink A200） */
val FavoriteHeartPink = Color(0xFFE91E63)
