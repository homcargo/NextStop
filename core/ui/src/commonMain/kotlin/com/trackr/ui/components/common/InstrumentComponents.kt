package com.trackr.ui.components.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.sanitizePlateOrFleetNo

/**
 * 判断车牌是否为新能源绿牌（8 位含省简称，如「湘F·03728D」「沪A·D8866」）。
 */
fun isEvGreenPlate(rawPlate: String): Boolean {
    val clean = sanitizePlateOrFleetNo(rawPlate)
    if (clean.isBlank()) return false
    val hasChinese = clean.any { it in '\u4e00'..'\u9fa5' }
    if (!hasChinese) return false
    val compact = clean.filter { it.isLetterOrDigit() || it in '\u4e00'..'\u9fa5' }
    if (compact.length >= 8) return true
    val tail = compact.drop(2)
    return compact.length >= 7 && (tail.startsWith('D', true) || tail.startsWith('F', true) || tail.endsWith('D', true) || tail.endsWith('F', true))
}

/**
 * 站牌仪表台风格车牌/自编号徽标：新能源自动渲染绿牌，普通蓝牌/自编号渲染钢灰标牌。
 */
@Composable
fun PlateBadge(
    plateOrFleetNo: String,
    modifier: Modifier = Modifier,
    isLocked: Boolean = false
) {
    val clean = sanitizePlateOrFleetNo(plateOrFleetNo)
    if (clean.isBlank()) return
    val colors = TrackrTheme.colors
    val isEv = isEvGreenPlate(clean)
    val bg = when {
        isLocked -> colors.railContainer
        isEv -> colors.evPlateBg
        else -> colors.stdPlateBg
    }
    val border = when {
        isLocked -> colors.rail
        isEv -> colors.evPlateBorder
        else -> colors.stdPlateBorder
    }
    val ink = when {
        isLocked -> colors.onRailContainer
        isEv -> colors.evPlateInk
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
        modifier = modifier
    ) {
        Text(
            text = clean,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = ink,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

/**
 * 车厢拥挤度 3 格仪表指示（车来了 capacityLevel：0=舒适，1=适中，2=拥挤；-1=无数据不显示）。
 */
@Composable
fun CrowdingGauge(
    capacityLevel: Int,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true
) {
    if (capacityLevel !in 0..2) return
    val colors = TrackrTheme.colors
    val activeBars = capacityLevel + 1
    val barColor = when (capacityLevel) {
        0 -> colors.go
        1 -> colors.warn
        else -> colors.alert
    }
    val label = when (capacityLevel) {
        0 -> "舒适"
        1 -> "适中"
        else -> "拥挤"
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        for (i in 1..3) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height((5 + i * 2).dp)
                    .background(
                        color = if (i <= activeBars) barColor else MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(1.5.dp)
                    )
            )
        }
        if (showLabel) {
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = barColor
            )
        }
    }
}

/** 将航向角（0..360°）转为 8 方位中文方向文本 */
fun formatCompassBearing(bearingDeg: Double): String {
    if (bearingDeg <= 0.0) return ""
    val normalized = ((bearingDeg % 360.0) + 360.0) % 360.0
    val dirs = arrayOf("正北", "东北", "正东", "东南", "正南", "西南", "正西", "西北")
    val index = (((normalized + 22.5) / 45.0).toInt()) % 8
    return "${dirs[index]} ${normalized.toInt()}°"
}
