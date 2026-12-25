package com.trackr.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.designsystem.rail.RouteRailArrowArm
import com.trackr.core.designsystem.rail.RouteRailArrowGap
import com.trackr.core.designsystem.rail.RouteRailArrowSpread
import com.trackr.core.designsystem.rail.RouteRailArrowStrokeWidth
import com.trackr.core.designsystem.rail.RouteRailStrokeWidth
import com.trackr.core.designsystem.rail.drawVerticalTrackSegment
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.ic_bus
import com.trackr.core.designsystem.theme.BusSemanticColors
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.designsystem.theme.busColors
import com.trackr.core.domain.math.RouteProjectionMath
import com.trackr.core.model.BusStop
import com.trackr.core.model.LiveBus
import com.trackr.core.model.sanitizePlateOrFleetNo
import com.trackr.ui.components.common.CrowdingGauge
import com.trackr.ui.components.common.PlateBadge
import org.jetbrains.compose.resources.vectorResource

// 第 20 步：挪到 commonMain，只保留纵向时间轴（横向走向条与 RouteRailLayoutMode 已删除）

/**
 * 车牌简写转换函数：
 * 车牌号（如“桂K03853D”）在窄列宽走向条上提取核心号码（如“3853”），自编号（如“430”）保留；
 * 若无有效车牌/自编号则显示“在途”。
 */
fun formatBusChipShortText(plateOrFleetNo: String): String {
    val clean = sanitizePlateOrFleetNo(plateOrFleetNo)
    if (clean.isBlank()) return "在途"
    val hasChinese = clean.any { it in '\u4e00'..'\u9fa5' }
    return if (hasChinese) {
        val alphanum = clean.filter { it.isLetterOrDigit() }
        val suffix = alphanum.dropWhile { it.isLetter() }
        suffix.trimStart('0').ifEmpty { clean }
    } else {
        clean
    }
}

/**
 * 纵向时间轴实时公交走向条（普通 Column 版，站点不多或外层不需要懒加载时用）
 *
 * - 候车站呼吸高亮胶囊与「候车中」标签，条件停靠站空心描边节点
 * - 每站右侧展示停靠/接近本站的车辆小标签
 * - 外层是 LazyColumn 时请改用 [routeRailItems]
 */
@Composable
fun ExpressiveRouteRail(
    stops: List<BusStop>,
    buses: List<LiveBus>,
    selectedStop: BusStop?,
    selectedBusId: String? = null,
    onSelectStop: (BusStop) -> Unit,
    onSelectBus: (LiveBus) -> Unit,
    modifier: Modifier = Modifier
) {
    if (stops.isEmpty()) return

    // 循环前一次性对车辆按站序分组，实现 O(1) 查找并避免在 50+ 站点循环中重复 filter 与 remember 槽位开销
    val busesByOrder = remember(buses) {
        buses.groupBy { it.order }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        stops.indices.forEach { index ->
            RouteRailStopItem(
                stops = stops,
                index = index,
                busesByOrder = busesByOrder,
                selectedOrder = selectedStop?.order,
                selectedBusId = selectedBusId,
                onSelectStop = onSelectStop,
                onSelectBus = onSelectBus
            )
        }
    }
}

/**
 * 纵向时间轴走向条的 LazyList 版：一站一个 item（站行 + 到下一站的轨道段），
 * 让整页 LazyColumn 只组合可见站点。
 *
 * @param busesByOrder 车辆按 [LiveBus.order] 分组（调用方 remember 好再传）
 * @param selectedOrder 候车站站序，null 视为未选（轨道全绿）
 */
fun LazyListScope.routeRailItems(
    stops: List<BusStop>,
    busesByOrder: Map<Int, List<LiveBus>>,
    selectedOrder: Int?,
    selectedBusId: String?,
    onSelectStop: (BusStop) -> Unit,
    onSelectBus: (LiveBus) -> Unit,
    isOnBoard: Boolean = false,
    lockedBusId: String? = null
) {
    items(
        count = stops.size,
        // 按下标做 key：个别数据源的站表可能有重复站序，用站序做 key 会让 LazyColumn 崩溃
        key = { index -> "rail_$index" },
        contentType = { "rail_stop" }
    ) { index ->
        RouteRailStopItem(
            stops = stops,
            index = index,
            busesByOrder = busesByOrder,
            selectedOrder = selectedOrder,
            selectedBusId = selectedBusId,
            onSelectStop = onSelectStop,
            onSelectBus = onSelectBus,
            isOnBoard = isOnBoard,
            lockedBusId = lockedBusId,
            modifier = Modifier.padding(
                start = 16.dp,
                end = 16.dp,
                top = if (index == 0) 8.dp else 0.dp,
                bottom = if (index == stops.size - 1) 8.dp else 0.dp
            )
        )
    }
}

/**
 * 站序 [order] 在 [routeRailItems] 里的 0-based item 下标（不含调用方在前面放的其他 item）。
 * 找不到该站序时按 order - 1 夹到合法范围。
 */
fun routeRailItemIndex(stops: List<BusStop>, order: Int): Int {
    val index = stops.indexOfFirst { it.order == order }
    if (index >= 0) return index
    return (order - 1).coerceIn(0, (stops.size - 1).coerceAtLeast(0))
}

/**
 * 走向条单站 item：站行 + 到下一站的轨道连接段（末站没有）
 */
@Composable
private fun RouteRailStopItem(
    stops: List<BusStop>,
    index: Int,
    busesByOrder: Map<Int, List<LiveBus>>,
    selectedOrder: Int?,
    selectedBusId: String?,
    onSelectStop: (BusStop) -> Unit,
    onSelectBus: (LiveBus) -> Unit,
    isOnBoard: Boolean = false,
    lockedBusId: String? = null,
    modifier: Modifier = Modifier
) {
    val busColors = MaterialTheme.busColors
    val trackrColors = TrackrTheme.colors
    val activeAccent = if (isOnBoard) trackrColors.rail else MaterialTheme.colorScheme.primary
    val stop = stops[index]
    val nextStop = stops.getOrNull(index + 1)
    val currentSelectedOrder = selectedOrder ?: 1
    val isSelected = stop.order == selectedOrder
    val isPassed = stop.order < currentSelectedOrder
    val isLast = index == stops.size - 1

    val segmentMeters = remember(stop, nextStop) {
        when {
            nextStop == null -> null
            stop.segmentDistanceMeters > 0.0 -> stop.segmentDistanceMeters.toInt()
            stop.wgsLat != 0.0 && stop.wgsLng != 0.0 && nextStop.wgsLat != 0.0 && nextStop.wgsLng != 0.0 ->
                RouteProjectionMath.calculateDistanceMeters(stop.wgsLat, stop.wgsLng, nextStop.wgsLat, nextStop.wgsLng)
            else -> null
        }
    }

    val topTrackColor = if (index > 0) {
        val raw = getRouteSegmentColor(stops[index - 1].order, stop.order, currentSelectedOrder, busColors)
        if (isOnBoard && raw == busColors.routeTrackActive) trackrColors.rail else raw
    } else {
        activeAccent
    }
    val bottomTrackColor = if (!isLast) {
        val raw = getRouteSegmentColor(stop.order, stops[index + 1].order, currentSelectedOrder, busColors)
        if (isOnBoard && raw == busColors.routeTrackActive) trackrColors.rail else raw
    } else {
        activeAccent
    }

    // 停靠在本站的车展示在站行，正在驶向下一站（in-transit）的车以独立车标条展示在两站之间（与验收原型一致）
    val arrivedHere = busesByOrder[stop.order].orEmpty().filter { it.isArrived }
    val inTransitToNext = if (nextStop != null) {
        busesByOrder[nextStop.order].orEmpty().filter { !it.isArrived }
    } else emptyList()
    // 第 1 站前未到站的车也挂在首站
    val leadingBuses = if (index == 0) {
        busesByOrder[stop.order].orEmpty().filter { !it.isArrived }
    } else emptyList()

    Column(modifier = modifier.fillMaxWidth()) {
        VerticalTimelineRow(
            stop = stop,
            segmentMeters = segmentMeters,
            isSelected = isSelected,
            isPassed = isPassed,
            isFirst = index == 0,
            isLast = isLast,
            isOnBoard = isOnBoard,
            activeAccent = activeAccent,
            topTrackColor = topTrackColor,
            bottomTrackColor = bottomTrackColor,
            stationBuses = arrivedHere + leadingBuses,
            selectedBusId = selectedBusId,
            lockedBusId = lockedBusId,
            onSelectStop = { onSelectStop(stop) },
            onSelectBus = onSelectBus
        )

        if (!isLast) {
            if (inTransitToNext.isNotEmpty()) {
                inTransitToNext.forEach { bus ->
                    InlineInTransitBusRow(
                        bus = bus,
                        isLocked = lockedBusId != null && bus.busId == lockedBusId,
                        segmentColor = bottomTrackColor,
                        onSelectBus = { onSelectBus(bus) }
                    )
                }
            } else {
                VerticalTrackSegment(
                    segmentColor = bottomTrackColor,
                    hasArrow = (index % 3 == 0)
                )
            }
        }
    }
}

/**
 * 候车站高亮呼吸脉冲光晕子组件（仅在 isSelected == true 时实例化与运行动画，隔离动画开销）
 */
@Composable
private fun SelectedStationPulseHalo() {
    val pulseTransition = rememberInfiniteTransition(label = "node_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    Box(
        modifier = Modifier
            .size(22.dp)
            .graphicsLayer {
                scaleX = pulseScale
                scaleY = pulseScale
            }
            .background(
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                shape = CircleShape
            )
    )
}

/**
 * 走向条站点节点（支持呼吸光晕高亮胶囊与条件停靠站空心描边）
 */
@Composable
internal fun StationNode(
    isSelected: Boolean,
    isPassed: Boolean,
    isConditionStop: Boolean = false,
    onClick: () -> Unit = {}
) {
    val busColors = MaterialTheme.busColors

    Box(
        modifier = Modifier
            .size(24.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        if (isSelected) {
            // 外层呼吸光晕（仅在选中时才创建并执行动画，避免 50+ 站点全部无休止运行动画时钟）
            SelectedStationPulseHalo()
            // 内层高亮核心胶囊
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .background(
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape
                    )
                    .border(2.dp, Color.White, CircleShape)
            )
        } else if (isConditionStop) {
            // 条件启用站：醒目描边空心节点
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .background(MaterialTheme.colorScheme.surface, CircleShape)
                    .border(2.dp, busColors.conditionStopBorder, CircleShape)
            )
        } else {
            // 普通站：实心节点
            val dotColor = if (isPassed) busColors.busPassedGray else busColors.routeTrackActive
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(dotColor, CircleShape)
                    .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape)
            )
        }
    }
}

/**
 * 计算两个连续站点之间的轨道颜色：
 * 保证整段轨道在相邻 Station 之间颜色统一，不会在中间出现截断或突变
 */
internal fun getRouteSegmentColor(
    fromOrder: Int,
    toOrder: Int,
    currentSelectedOrder: Int,
    busColors: BusSemanticColors
): Color {
    // 初始状态（选中第一站或默认全览），整条轨道均为连续的活跃翡翠绿
    if (currentSelectedOrder <= 1) {
        return busColors.routeTrackActive
    }
    // 候车站之前的区间（发车站到候车站之间的路段）渲染为已过站灰色，候车站出发及后续乘车区间为活跃绿
    return if (fromOrder < currentSelectedOrder) {
        busColors.busPassedGray
    } else {
        busColors.routeTrackActive
    }
}

/**
 * 绘制纵向时间轴单站行轨道连接线（消除浮点接缝，统一轨道宽度与连贯色）
 */
fun Modifier.drawVerticalTrackLine(
    isFirst: Boolean,
    isLast: Boolean,
    topTrackColor: Color,
    bottomTrackColor: Color,
    centerX: Dp = 14.dp,
    strokeWidth: Dp = 3.dp
): Modifier = this.drawBehind {
    val centerXPx = centerX.toPx()
    val centerY = size.height / 2f
    val overlap = 1.5f
    val strokeWidthPx = strokeWidth.toPx()

    if (!isFirst) {
        drawLine(
            color = topTrackColor,
            start = Offset(centerXPx, -overlap),
            end = Offset(centerXPx, centerY),
            strokeWidth = strokeWidthPx
        )
    }
    if (!isLast) {
        drawLine(
            color = bottomTrackColor,
            start = Offset(centerXPx, centerY),
            end = Offset(centerXPx, size.height + overlap),
            strokeWidth = strokeWidthPx
        )
    }
}

/**
 * 纵向时间轴单站行
 */
@Composable
private fun VerticalTimelineRow(
    stop: BusStop,
    segmentMeters: Int?,
    isSelected: Boolean,
    isPassed: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    isOnBoard: Boolean,
    activeAccent: Color,
    topTrackColor: Color,
    bottomTrackColor: Color,
    stationBuses: List<LiveBus>,
    selectedBusId: String?,
    lockedBusId: String?,
    onSelectStop: () -> Unit,
    onSelectBus: (LiveBus) -> Unit
) {
    val busColors = MaterialTheme.busColors
    val rowBg = if (isSelected) activeAccent.copy(alpha = 0.12f) else Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg, shape = RoundedCornerShape(10.dp))
            .clickable { onSelectStop() }
            .padding(horizontal = 8.dp)
            .drawVerticalTrackLine(
                isFirst = isFirst,
                isLast = isLast,
                topTrackColor = topTrackColor,
                bottomTrackColor = bottomTrackColor,
                centerX = 40.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 1. 站序号
        Text(
            text = stop.order.toString().padStart(2, '0'),
            fontSize = 12.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (isSelected) activeAccent else busColors.busPassedGray,
            modifier = Modifier.width(26.dp)
        )

        // 2. 纵向轴线节点
        Box(
            modifier = Modifier.width(28.dp),
            contentAlignment = Alignment.Center
        ) {
            StationNode(
                isSelected = isSelected,
                isPassed = isPassed,
                isConditionStop = !stop.statusNote.isNullOrEmpty(),
                onClick = onSelectStop
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        // 3. 站名、站间距与备注
        Column(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 46.dp)
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stop.name,
                    fontSize = if (isSelected) 15.sp else 14.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        isSelected -> activeAccent
                        isPassed -> busColors.busPassedGray
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isSelected) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = activeAccent
                    ) {
                        Text(
                            text = if (isOnBoard) "下车站" else "候车中",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            if (segmentMeters != null && segmentMeters > 0) {
                Text(
                    text = "至下一站 ${RouteProjectionMath.formatDistanceText(segmentMeters)}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
            }

            // 状态附注（如“响应式停靠”）或地铁换乘
            if (!stop.statusNote.isNullOrEmpty() || stop.metroTransfers.isNotEmpty()) {
                Row(
                    modifier = Modifier.padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (!stop.statusNote.isNullOrEmpty()) {
                        Text(
                            text = stop.statusNote.orEmpty(),
                            fontSize = 11.sp,
                            color = busColors.conditionStopBorder
                        )
                    }
                    stop.metroTransfers.forEach { transfer ->
                        Surface(
                            shape = RoundedCornerShape(3.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = transfer,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }
        }

        // 4. 已到站车辆徽标
        stationBuses.forEach { bus ->
            val isLocked = lockedBusId != null && bus.busId == lockedBusId
            val chipBg = when {
                isLocked -> TrackrTheme.colors.rail
                bus.isArrived -> TrackrTheme.colors.alert
                else -> busColors.busChipContainer
            }
            val chipFg = if (isLocked || bus.isArrived) Color.White else busColors.busChipContent
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = chipBg,
                onClick = { onSelectBus(bus) },
                modifier = Modifier.padding(start = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = vectorResource(Res.drawable.ic_bus),
                        contentDescription = "车辆",
                        tint = chipFg,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = when {
                            isLocked -> "我乘坐"
                            bus.isArrived -> "已到站"
                            else -> formatBusChipShortText(bus.plateOrFleetNo)
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = chipFg
                    )
                }
            }
        }
    }
}

/**
 * 两站之间在途车辆横幅条（与验收截图风格一致：绿牌/锁定车牌 + 在途进度% + 车速 + 详情 ›）
 */
@Composable
private fun InlineInTransitBusRow(
    bus: LiveBus,
    isLocked: Boolean,
    segmentColor: Color,
    onSelectBus: () -> Unit
) {
    val colors = TrackrTheme.colors
    val pct = (bus.segmentProgress.coerceIn(0f, 1f) * 100).toInt()
    val bannerBg = if (isLocked) colors.railContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    val bannerInk = if (isLocked) colors.onRailContainer else MaterialTheme.colorScheme.onSurface

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .drawVerticalTrackLine(
                isFirst = false,
                isLast = false,
                topTrackColor = segmentColor,
                bottomTrackColor = segmentColor,
                centerX = 40.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(modifier = Modifier.width(62.dp))
        Surface(
            onClick = onSelectBus,
            shape = RoundedCornerShape(10.dp),
            color = bannerBg,
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 3.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlateBadge(
                    plateOrFleetNo = formatBusChipShortText(bus.plateOrFleetNo).let {
                        sanitizePlateOrFleetNo(bus.plateOrFleetNo).ifBlank { it }
                    },
                    isLocked = isLocked
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isLocked) "我乘坐 $pct%" else "在途行驶 $pct%",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = bannerInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (bus.capacityLevel in 0..2) {
                    CrowdingGauge(capacityLevel = bus.capacityLevel, showLabel = false)
                    Spacer(modifier = Modifier.width(6.dp))
                }
                val speedText = if (bus.speedKmh > 0) "${bus.speedKmh.toInt()} km/h · 详情 ›" else "详情 ›"
                Text(
                    text = speedText,
                    fontSize = 11.sp,
                    color = if (isLocked) colors.rail else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

/**
 * 纵向时间轴站点之间的轨道连接段（含精准居中于两站正中间的行车方向箭头）
 */
@Composable
private fun VerticalTrackSegment(
    segmentColor: Color,
    hasArrow: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(16.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 与站序号 26.dp 严格对齐
        Spacer(modifier = Modifier.width(26.dp))

        // 纵向轨道段 (宽度 28.dp，严格对齐上下站点的轨道中心，复用 Path 缓冲区)
        Spacer(
            modifier = Modifier
                .width(28.dp)
                .fillMaxHeight()
                .drawWithCache {
                    val arrowPath = Path()
                    val arrowStroke = Stroke(
                        width = RouteRailArrowStrokeWidth.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                    val strokeWidthPx = RouteRailStrokeWidth.toPx()
                    val arrowGap = RouteRailArrowGap.toPx()
                    val arrowArm = RouteRailArrowArm.toPx()
                    val arrowSpread = RouteRailArrowSpread.toPx()
                    val overlap = 1.5f

                    onDrawBehind {
                        val centerX = size.width / 2f
                        drawVerticalTrackSegment(
                            x = centerX,
                            startY = -overlap,
                            endY = size.height + overlap,
                            color = segmentColor,
                            strokeWidth = strokeWidthPx,
                            hasArrow = hasArrow,
                            arrowPath = arrowPath,
                            arrowStroke = arrowStroke,
                            arrowGap = arrowGap,
                            arrowArm = arrowArm,
                            arrowSpread = arrowSpread
                        )
                    }
                }
        )
    }
}
