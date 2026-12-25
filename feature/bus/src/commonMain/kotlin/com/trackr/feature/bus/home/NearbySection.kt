package com.trackr.feature.bus.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.ic_chevron_right
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.designsystem.theme.item
import com.trackr.ui.components.arrival.ArrivalTrailing
import com.trackr.ui.components.arrival.LineBadge
import com.trackr.ui.components.common.CrowdingGauge
import com.trackr.ui.components.common.PlateBadge
import org.jetbrains.compose.resources.vectorResource

/**
 * 「附近站点」（v4 站牌仪表台）：
 * - 按设置里的「附近站点显示上限」拉取周边站点；
 * - 每个站卡片内置单列纵向排列的途经线路班次表（不挤两排，无预约按钮），
 *   点击任意线路直接进入对应线路详情页并预选该站，点顶部「全站详情 ›」进入站点详情（支持选多线一起等）。
 */
internal fun LazyListScope.nearbySection(state: BusHomeUiState, onEvent: (BusHomeEvent) -> Unit) {
    item(key = "nearby_header", contentType = "section_header") {
        SectionHeader(
            title = "附近站点",
            modifier = Modifier.testTag(BusHomeTags.NEARBY_HEADER),
            trailing = {
                Text(
                    text = "显示前 ${state.nearbyStopsLimit} 站",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        )
    }

    when {
        state.nearbyCards.isEmpty() && state.isBusy -> item(key = "nearby_loading", contentType = "loading") {
            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(strokeWidth = 3.dp)
            }
        }
        state.nearbyCards.isEmpty() -> item(key = "nearby_empty", contentType = "empty_hint") {
            EmptyHint(text = "附近 1 公里内没找到公交站") {
                TextButton(onClick = { onEvent(BusHomeEvent.RetryLocation) }) { Text("重新定位") }
            }
        }
        else -> items(
            items = state.nearbyCards,
            key = { it.key },
            contentType = { "nearby_stop" }
        ) { stop ->
            NearbyStopCard(
                stop = stop,
                onOpenStop = { onEvent(BusHomeEvent.OpenStop(stop.open)) },
                onOpenLine = { line -> onEvent(BusHomeEvent.OpenLine(line.open)) }
            )
        }
    }
}

@Composable
private fun NearbyStopCard(
    stop: NearbyStopUi,
    onOpenStop: () -> Unit,
    onOpenLine: (NearbyLineUi) -> Unit
) {
    val dimens = TrackrTheme.dimens
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dimens.screenPadding)
            .testTag(BusHomeTags.nearbyStop(stop.key))
    ) {
        Column {
            // 站点头部：站名 + 距离/线路数 + 全站详情入口
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenStop)
                    .padding(start = dimens.cardPadding, end = dimens.spaceM, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stop.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (stop.meta.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stop.meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "全站详情",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Icon(
                    imageVector = vectorResource(Res.drawable.ic_chevron_right),
                    contentDescription = "站点详情",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                modifier = Modifier.padding(horizontal = dimens.cardPadding)
            )

            if (stop.lines.isEmpty()) {
                Text(
                    text = "正在查车…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = dimens.cardPadding, vertical = 14.dp)
                )
            } else {
                stop.lines.forEachIndexed { index, line ->
                    NearbyLineRow(line = line, onClick = { onOpenLine(line) })
                    if (index < stop.lines.lastIndex) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            modifier = Modifier.padding(horizontal = dimens.cardPadding)
                        )
                    }
                }
            }
        }
    }
}

/** 单列纵向站牌行：线路号 | 方向 + 实时车牌/车速/拥挤度 | 右侧 ETA + 钟点 + 箭头（无预约按钮，点击直达线路详情） */
@Composable
private fun NearbyLineRow(line: NearbyLineUi, onClick: () -> Unit) {
    val dimens = TrackrTheme.dimens
    val hasTelemetry = line.plateOrFleetNo.isNotBlank() ||
        line.speedKmh > 0 ||
        line.capacityLevel in 0..2 ||
        line.isAirConditioned

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = dimens.cardPadding, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LineBadge(name = line.lineName)
        Spacer(modifier = Modifier.width(dimens.spaceM))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = line.direction,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (hasTelemetry) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (line.plateOrFleetNo.isNotBlank()) {
                        PlateBadge(plateOrFleetNo = line.plateOrFleetNo)
                    }
                    if (line.speedKmh > 0) {
                        Text(
                            text = "${line.speedKmh.toInt()} km/h",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (line.isAirConditioned) {
                        Text(
                            text = "空调",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TrackrTheme.colors.rail
                        )
                    }
                    if (line.capacityLevel in 0..2) {
                        CrowdingGauge(capacityLevel = line.capacityLevel, showLabel = false)
                    }
                }
            }
        }
        Spacer(modifier = Modifier.width(dimens.spaceS))
        Column(horizontalAlignment = Alignment.End) {
            ArrivalTrailing(arrival = line.arrival)
            if (line.expectedClock.isNotBlank() && !line.arrival.small.contains(line.expectedClock)) {
                Text(
                    text = "${line.expectedClock} 到",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.width(2.dp))
        Icon(
            imageVector = vectorResource(Res.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(18.dp)
        )
    }
}
