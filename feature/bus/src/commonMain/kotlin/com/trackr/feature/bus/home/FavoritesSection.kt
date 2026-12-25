package com.trackr.feature.bus.home

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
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
import com.trackr.core.model.FavoriteItem
import com.trackr.ui.components.arrival.ArrivalTrailing
import com.trackr.ui.components.arrival.LineBadge
import com.trackr.ui.components.common.CrowdingGauge
import com.trackr.ui.components.common.PlateBadge
import com.trackr.ui.icons.TrackrIcons
import org.jetbrains.compose.resources.vectorResource

/**
 * 「常用通勤」：仅保留常坐的单线候车卡（多段通勤路线已归入底部独立「通勤路线」页签），
 * 通过「编辑标签」管理标签与归组。
 */
internal fun LazyListScope.favoritesSection(state: BusHomeUiState, onEvent: (BusHomeEvent) -> Unit) {
    val favoriteStops = state.favoriteItems.filterIsInstance<FavoriteItem.Stop>()
    val hasAny = favoriteStops.isNotEmpty() || state.favoriteGroups.isNotEmpty()

    item(key = "fav_header", contentType = "section_header") {
        SectionHeader(
            title = "常用通勤",
            trailing = if (hasAny) {
                {
                    TextButton(
                        onClick = { onEvent(BusHomeEvent.OpenTagManager) },
                        modifier = Modifier.testTag(BusHomeTags.EDIT_FAVORITES)
                    ) {
                        Icon(
                            imageVector = TrackrIcons.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("编辑标签")
                    }
                }
            } else null
        )
    }

    if (state.favoriteGroups.isNotEmpty()) {
        item(key = "fav_chips", contentType = "fav_chips") {
            GroupChips(
                state = state,
                onSelect = { onEvent(BusHomeEvent.SelectGroup(it)) }
            )
        }
    }

    if (state.favoriteRows.isEmpty()) {
        item(key = "fav_empty", contentType = "empty_hint") {
            EmptyHint(
                text = when {
                    !state.isFavoritesLoaded -> "正在加载常用通勤…"
                    favoriteStops.isEmpty() -> "在线路页点 ☆，常坐的线路会出现在这里"
                    else -> "这个标签下还没有常坐线路"
                }
            )
        }
    } else {
        items(
            items = state.favoriteRows,
            key = { it.key },
            contentType = { "fav_stop" }
        ) { row ->
            when (row) {
                is FavoriteRowUi.Stop -> FavoriteStopRow(row, onClick = { onEvent(BusHomeEvent.OpenLine(row.open)) })
                is FavoriteRowUi.Route -> FavoriteRouteRow(row, onClick = { onEvent(BusHomeEvent.OpenRoute(row.routeId)) })
            }
        }
    }
}

@Composable
private fun GroupChips(
    state: BusHomeUiState,
    onSelect: (String?) -> Unit
) {
    val dimens = TrackrTheme.dimens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = dimens.screenPadding),
        horizontalArrangement = Arrangement.spacedBy(dimens.spaceS),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterChip(
            selected = state.selectedGroupId == null,
            onClick = { onSelect(null) },
            label = { Text("全部") },
            modifier = Modifier.testTag(BusHomeTags.groupChip(null))
        )
        state.favoriteGroups.forEach { group ->
            FilterChip(
                selected = state.selectedGroupId == group.id,
                onClick = { onSelect(group.id) },
                label = { Text(group.name) },
                modifier = Modifier.testTag(BusHomeTags.groupChip(group.id))
            )
        }
    }
}

/** 常用通勤单线卡：线路号 | 候车站 + 方向 + 实时车牌/拥挤度 | 右侧到站 */
@Composable
private fun FavoriteStopRow(row: FavoriteRowUi.Stop, onClick: () -> Unit) {
    RowCard(onClick = onClick, testTag = BusHomeTags.favoriteRow(row.key)) {
        LineBadge(name = row.lineName)
        Spacer(modifier = Modifier.width(TrackrTheme.dimens.spaceM))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.boardText,
                style = MaterialTheme.typography.item,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = row.direction,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (row.plateOrFleetNo.isNotBlank() || row.capacityLevel in 0..2 || row.speedKmh > 0) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (row.plateOrFleetNo.isNotBlank()) {
                        PlateBadge(plateOrFleetNo = row.plateOrFleetNo)
                    }
                    if (row.speedKmh > 0) {
                        Text(
                            text = "${row.speedKmh.toInt()} km/h",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (row.capacityLevel in 0..2) {
                        CrowdingGauge(capacityLevel = row.capacityLevel, showLabel = false)
                    }
                }
            }
        }
        Spacer(modifier = Modifier.width(TrackrTheme.dimens.spaceS))
        ArrivalTrailing(arrival = row.arrival)
        Spacer(modifier = Modifier.width(2.dp))
        Icon(
            imageVector = vectorResource(Res.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun FavoriteRouteRow(row: FavoriteRowUi.Route, onClick: () -> Unit) {
    RowCard(onClick = onClick, testTag = BusHomeTags.favoriteRow(row.key)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = row.title, style = MaterialTheme.typography.item, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (row.linesText.isNotBlank()) {
                Text(
                    text = row.linesText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = vectorResource(Res.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun RowCard(
    onClick: () -> Unit,
    testTag: String,
    content: @Composable RowScope.() -> Unit
) {
    val dimens = TrackrTheme.dimens
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dimens.screenPadding)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = dimens.cardPadding, vertical = dimens.spaceM),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

@Composable
internal fun EmptyHint(text: String, action: (@Composable () -> Unit)? = null) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = TrackrTheme.dimens.screenPadding + 4.dp, vertical = TrackrTheme.dimens.spaceS)
    ) {
        Text(text = text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action?.invoke()
    }
}
