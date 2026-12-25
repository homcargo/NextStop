package com.trackr.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * NextStop 蓝白主题（晴空钴蓝 + 纯净釉白）语义色体系。
 *
 * 颜色编码通勤阶段：
 * - 晴空钴蓝（`colorScheme.primary` / [go]）：品牌主色、候车状态、预约等车、车快到了
 * - 深海靛蓝（[rail]）：在途乘车、已锁车、下车预约（与候车蓝形成明度与色相层次区分）
 * - 信号朱红（[alert] / `colorScheme.error`）：即将进站、强震动提醒、结束与删除
 * - 琥珀橙（[warn]）：公交公告、末班已过、停运、条件停靠
 * - 石墨冷灰（[walk]）：已过站、步行、次要说明
 *
 * 通过 `TrackrTheme.colors` 读取，随深浅色切换。
 */
@Immutable
data class TrackrColors(
    /** 已到站 / ≤ 1 站 / ≤ 3 分钟 / 候车状态（主题钴蓝）。 */
    val go: Color,
    val goContainer: Color,
    /** 末班已过 / 停运 / 公告 / 条件停靠（琥珀橙）。 */
    val warn: Color,
    val warnContainer: Color,
    /** 已过站、步行段、次要说明（冷灰）。 */
    val walk: Color,
    /** 乘车中 / 下车提醒（深海靛蓝）。 */
    val rail: Color,
    val railContainer: Color,
    val onRailContainer: Color,
    /** 强震动提醒 / 即将进站（信号红）。 */
    val alert: Color,
    val alertContainer: Color,
    val onAlertContainer: Color,
    /** 新能源绿牌背景、边框、文字（实体车牌色，保持绿牌辨识）。 */
    val evPlateBg: Color,
    val evPlateBorder: Color,
    val evPlateInk: Color,
    /** 普通蓝/白牌与自编号胶囊。 */
    val stdPlateBg: Color,
    val stdPlateBorder: Color,
)

val LocalTrackrColors = staticCompositionLocalOf { LightTrackrColors }

internal val LightTrackrColors = TrackrColors(
    go = Color(0xFF1664D8),             // 晴空钴蓝主色
    goContainer = Color(0xFFE6F0FF),    // 清透浅蓝底
    warn = Color(0xFFD97706),           // 琥珀橙
    warnContainer = Color(0xFFFEF3C7),  // 浅琥珀底
    walk = Color(0xFF7B8B9E),           // 冷石板灰
    rail = Color(0xFF0F3D8C),           // 深海靛蓝（乘车中）
    railContainer = Color(0xFFD8E6FF),  // 深蓝浅底
    onRailContainer = Color(0xFF082559),// 深蓝文字
    alert = Color(0xFFD93025),          // 信号红
    alertContainer = Color(0xFFFCE8E6), // 浅红底
    onAlertContainer = Color(0xFF8C1D18),
    evPlateBg = Color(0xFFE5F6EB),
    evPlateBorder = Color(0xFF6BC28F),
    evPlateInk = Color(0xFF0E5831),
    stdPlateBg = Color(0xFFEEF3F9),
    stdPlateBorder = Color(0xFFC5D4E8),
)

internal val DarkTrackrColors = TrackrColors(
    go = Color(0xFF5CA0FF),
    goContainer = Color(0xFF132B4D),
    warn = Color(0xFFFFB74D),
    warnContainer = Color(0xFF38270A),
    walk = Color(0xFF74869B),
    rail = Color(0xFF82B8FF),
    railContainer = Color(0xFF19335C),
    onRailContainer = Color(0xFFDAE9FF),
    alert = Color(0xFFFF6B60),
    alertContainer = Color(0xFF3D1917),
    onAlertContainer = Color(0xFFFFC4BF),
    evPlateBg = Color(0xFF113022),
    evPlateBorder = Color(0xFF2B7A54),
    evPlateInk = Color(0xFF8CE8B7),
    stdPlateBg = Color(0xFF1A2533),
    stdPlateBorder = Color(0xFF2F4057),
)

/**
 * 蓝白浅色：冰白画布 `#F4F7FC` + 纯白卡片 `#FFFFFF` + 晴空钴蓝 `#1664D8` 主色 + 深海靛蓝 `#0F3D8C` 乘车色。不用动态取色。
 */
internal val LightColorScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF1664D8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE6F0FF),
    onPrimaryContainer = Color(0xFF0B3B8C),
    inversePrimary = Color(0xFF5CA0FF),
    secondary = Color(0xFF1664D8),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6F0FF),
    onSecondaryContainer = Color(0xFF0B3B8C),
    tertiary = Color(0xFF0F3D8C),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD8E6FF),
    onTertiaryContainer = Color(0xFF082559),
    background = Color(0xFFF4F7FC),
    onBackground = Color(0xFF111827),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFE8F0FA),
    onSurfaceVariant = Color(0xFF4B5B70),
    surfaceTint = Color(0xFF1664D8),
    inverseSurface = Color(0xFF1C2430),
    inverseOnSurface = Color(0xFFECF2FA),
    error = Color(0xFFD93025),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFCE8E6),
    onErrorContainer = Color(0xFF8C1D18),
    outline = Color(0xFFC5D4E8),
    outlineVariant = Color(0xFFDCE6F3),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFE5EEF8),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF7FAFE),
    surfaceContainerHigh = Color(0xFFE8F0FA),
    surfaceContainerHighest = Color(0xFFDDE8F6),
)

/** 蓝白深色：深海石板底 `#0C121A` + 天空亮蓝 `#5CA0FF`。 */
internal val DarkColorScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF5CA0FF),
    onPrimary = Color(0xFF06244F),
    primaryContainer = Color(0xFF132B4D),
    onPrimaryContainer = Color(0xFFCFE2FF),
    inversePrimary = Color(0xFF1664D8),
    secondary = Color(0xFF5CA0FF),
    onSecondary = Color(0xFF06244F),
    secondaryContainer = Color(0xFF132B4D),
    onSecondaryContainer = Color(0xFFCFE2FF),
    tertiary = Color(0xFF82B8FF),
    onTertiary = Color(0xFF072149),
    tertiaryContainer = Color(0xFF19335C),
    onTertiaryContainer = Color(0xFFDAE9FF),
    background = Color(0xFF0C121A),
    onBackground = Color(0xFFECF2FA),
    surface = Color(0xFF141C27),
    onSurface = Color(0xFFECF2FA),
    surfaceVariant = Color(0xFF1E2A3A),
    onSurfaceVariant = Color(0xFF9AAEC4),
    surfaceTint = Color(0xFF5CA0FF),
    inverseSurface = Color(0xFFECF2FA),
    inverseOnSurface = Color(0xFF141C27),
    error = Color(0xFFFF6B60),
    onError = Color(0xFF4F0E0A),
    errorContainer = Color(0xFF3D1917),
    onErrorContainer = Color(0xFFFFC4BF),
    outline = Color(0xFF2C3D52),
    outlineVariant = Color(0xFF223042),
    surfaceBright = Color(0xFF223044),
    surfaceDim = Color(0xFF0C121A),
    surfaceContainerLowest = Color(0xFF0C121A),
    surfaceContainerLow = Color(0xFF141C27),
    surfaceContainer = Color(0xFF141C27),
    surfaceContainerHigh = Color(0xFF1A2534),
    surfaceContainerHighest = Color(0xFF1E2A3A),
)

/**
 * 数据源标识专属色彩体系（蓝白协调版）
 * 车来了（天蓝）、掌上公交（琥珀橙）、公交e出行（深钴蓝）
 */
val DataSourceChelaileContainer = Color(0xFFE3F2FD)
val DataSourceChelaileContent = Color(0xFF0277BD)
val DataSourceMygolbsContainer = Color(0xFFFEF3C7)
val DataSourceMygolbsContent = Color(0xFFB45309)
val DataSourceSmartbusContainer = Color(0xFFE6F0FF)
val DataSourceSmartbusContent = Color(0xFF1664D8)

/**
 * 乘车码平台品牌色（官方品牌色，不随主题 / 明暗变化）
 */
val AlipayBrandBlue = Color(0xFF1677FF)
val UnionPayBrandRed = Color(0xFFE60012)

/** 收藏心形（M2 pink A200） */
val FavoriteHeartPink = Color(0xFFE91E63)
