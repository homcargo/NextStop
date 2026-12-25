package com.trackr.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.ic_bus
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.designsystem.theme.busColors
import com.trackr.core.domain.math.RouteProjectionMath
import com.trackr.core.model.BusStop
import com.trackr.core.model.LiveBus
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.vectorResource
import kotlin.math.abs
import kotlin.math.roundToInt

private val HorizontalStopPitch = 56.dp
private val HorizontalEdgePadding = 20.dp
private val HorizontalBusMinGap = 72.dp
private val HorizontalBusTierStep = 26.dp

/** 横向站牌滚动控制器：让外部（顶部定位图标、焦点卡站名、切换方向）平滑居中到任意站序。 */
@Stable
class HorizontalRailScrollController(
    val scrollState: ScrollState = ScrollState(0)
) {
    internal var viewportWidthPx by mutableIntStateOf(0)
    internal var stopPitchPx: Float = 0f
    internal var startPadPx: Float = 0f
    internal var stopCount: Int = 0

    /**
     * 将下标 [index] 对应的站点（或驶向该站途中的 [segmentProgress] 车位）平滑居中到横向视口中央。
     *
     * @param segmentProgress 非空且在 0..1 之间时，按车辆实际站间投影坐标居中，否则居中在站点节点上。
     */
    suspend fun centerOnIndex(
        index: Int,
        segmentProgress: Float? = null,
        animate: Boolean = true
    ) {
        if (stopCount <= 0 || stopPitchPx <= 0f) return
        val clamped = index.coerceIn(0, stopCount - 1)
        val stopCenterX = startPadPx + clamped * stopPitchPx + stopPitchPx / 2f
        val centerX = if (segmentProgress != null && clamped > 0) {
            stopCenterX - (1f - segmentProgress.coerceIn(0f, 1f)) * stopPitchPx
        } else {
            stopCenterX
        }
        val target = (centerX - viewportWidthPx / 2f).roundToInt().coerceAtLeast(0)
        val maxScroll = scrollState.maxValue
        val finalTarget = if (maxScroll != Int.MAX_VALUE) target.coerceIn(0, maxScroll) else target
        if (animate) {
            scrollState.animateScrollTo(finalTarget)
        } else {
            scrollState.scrollTo(finalTarget)
        }
    }

    /** 按站序 [order]（可选叠加站间进度 [segmentProgress]）定位居中。 */
    suspend fun centerOnOrder(
        stops: List<BusStop>,
        order: Int,
        segmentProgress: Float? = null,
        animate: Boolean = true
    ) {
        if (stops.isEmpty()) return
        centerOnIndex(routeRailItemIndex(stops, order), segmentProgress, animate)
    }
}

@Composable
fun rememberHorizontalRailScrollController(): HorizontalRailScrollController {
    return remember { HorizontalRailScrollController() }
}

/**
 * 将中文站名格式化为实体公交站牌风格的竖排字符串：
 * - 中文单字逐行竖排；
 * - 连续 1~3 位数字或英文字母（如 `16`、`B1`、`A`）保留在同一行便于阅读；
 * - 括号映射为竖排形态 `︵` / `︶`。
 */
internal fun formatVerticalStopName(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val lines = ArrayList<String>(trimmed.length)
    var i = 0
    while (i < trimmed.length) {
        val ch = trimmed[i]
        when {
            ch == '(' || ch == '（' -> {
                lines.add("︵")
                i++
            }
            ch == ')' || ch == '）' -> {
                lines.add("︶")
                i++
            }
            ch.isAsciiAlnum() -> {
                val start = i
                while (i < trimmed.length && trimmed[i].isAsciiAlnum() && i - start < 3) {
                    i++
                }
                lines.add(trimmed.substring(start, i))
            }
            ch.isWhitespace() -> i++
            else -> {
                lines.add(ch.toString())
                i++
            }
        }
    }
    return lines.joinToString("\n")
}

private fun Char.isAsciiAlnum(): Boolean =
    (this in '0'..'9') || (this in 'A'..'Z') || (this in 'a'..'z')

private data class PositionedHorizontalBus(
    val bus: LiveBus,
    val centerXPx: Float,
    val tier: Int,
    val isLocked: Boolean,
    val isArrivedAtSelected: Boolean
)

/**
 * 横向实体站牌走向条（验收原型 line_rail_layout_prototype.html）：
 * - 上方悬浮车流通道：车辆按真实 `segmentProgress` 连续定位，相邻车自动分层防重叠，点按打开遥测弹层；
 * - 中部连续横向轨道 + 方向微箭头 + 竖排中文站名 + 选中站高亮胶囊；
 * - 底部所选站完整横排名称、站间距与全线微缩进度条（支持点按 / 拖动跨段快跳）。
 */
@Composable
fun HorizontalRouteRail(
    stops: List<BusStop>,
    buses: List<LiveBus>,
    selectedStop: BusStop?,
    isOnBoard: Boolean,
    lockedBusId: String?,
    controller: HorizontalRailScrollController,
    onSelectStop: (BusStop) -> Unit,
    onSelectBus: (LiveBus) -> Unit,
    modifier: Modifier = Modifier
) {
    if (stops.isEmpty()) return

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val busColors = MaterialTheme.busColors
    val trackrColors = TrackrTheme.colors
    val colorScheme = MaterialTheme.colorScheme

    val activeAccent = if (isOnBoard) trackrColors.rail else trackrColors.go
    val accentTint = if (isOnBoard) trackrColors.railContainer else trackrColors.goContainer
    val accentInk = if (isOnBoard) trackrColors.onRailContainer else colorScheme.onPrimaryContainer
    val passedColor = busColors.busPassedGray
    val surfaceColor = colorScheme.surface

    val stopPitchPx = with(density) { HorizontalStopPitch.toPx() }
    val edgePadPx = with(density) { HorizontalEdgePadding.toPx() }
    val busMinGapPx = with(density) { HorizontalBusMinGap.toPx() }
    val busTierStepPx = with(density) { HorizontalBusTierStep.toPx() }
    val totalCanvasWidth = HorizontalStopPitch * stops.size + HorizontalEdgePadding * 2
    val totalCanvasWidthPx = with(density) { totalCanvasWidth.toPx() }

    controller.stopPitchPx = stopPitchPx
    controller.startPadPx = edgePadPx
    controller.stopCount = stops.size

    val selectedOrder = selectedStop?.order ?: stops.first().order
    val selectedIndex = routeRailItemIndex(stops, selectedOrder)
    val effectiveSelectedStop = stops.getOrNull(selectedIndex) ?: stops.first()
    val nextStop = stops.getOrNull(selectedIndex + 1)

    val selectedSegmentMeters = remember(effectiveSelectedStop, nextStop) {
        when {
            nextStop == null -> null
            effectiveSelectedStop.segmentDistanceMeters > 0.0 -> effectiveSelectedStop.segmentDistanceMeters.toInt()
            effectiveSelectedStop.wgsLat != 0.0 && effectiveSelectedStop.wgsLng != 0.0 &&
                nextStop.wgsLat != 0.0 && nextStop.wgsLng != 0.0 ->
                RouteProjectionMath.calculateDistanceMeters(
                    effectiveSelectedStop.wgsLat, effectiveSelectedStop.wgsLng,
                    nextStop.wgsLat, nextStop.wgsLng
                )
            else -> null
        }
    }

    // 计算所有在途车辆的连续水平位置与防碰撞分层
    val positionedBuses = remember(buses, stops, selectedOrder, isOnBoard, lockedBusId, stopPitchPx, edgePadPx, busMinGapPx) {
        val raw = buses.map { bus ->
            val idx = routeRailItemIndex(stops, bus.order)
            val stopCenter = edgePadPx + idx * stopPitchPx + stopPitchPx / 2f
            val x = if (bus.isArrived || idx == 0) {
                stopCenter
            } else {
                stopCenter - (1f - bus.segmentProgress.coerceIn(0f, 1f)) * stopPitchPx
            }
            bus to x
        }.sortedBy { it.second }

        val placed = ArrayList<Pair<Float, Int>>(raw.size)
        raw.map { (bus, x) ->
            var tier = 0
            while (placed.any { (px, pt) -> pt == tier && abs(px - x) < busMinGapPx }) {
                tier++
            }
            placed.add(x to tier)
            PositionedHorizontalBus(
                bus = bus,
                centerXPx = x,
                tier = tier,
                isLocked = isOnBoard && lockedBusId != null && bus.busId == lockedBusId,
                isArrivedAtSelected = bus.isArrived && bus.order == selectedOrder
            )
        }
    }
    val maxTier = positionedBuses.maxOfOrNull { it.tier } ?: 0
    val busLaneHeight = if (positionedBuses.isEmpty()) 14.dp else (46.dp + HorizontalBusTierStep * maxTier)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .testTag("horizontal_route_rail")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 横向可滚动视口（带左右渐隐边缘提示）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { controller.viewportWidthPx = it.width }
                    .drawWithContent {
                        drawContent()
                        val fadeW = 16.dp.toPx()
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(surfaceColor, Color.Transparent),
                                startX = 0f,
                                endX = fadeW
                            ),
                            size = Size(fadeW, size.height)
                        )
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, surfaceColor),
                                startX = size.width - fadeW,
                                endX = size.width
                            ),
                            topLeft = Offset(size.width - fadeW, 0f),
                            size = Size(fadeW, size.height)
                        )
                    }
            ) {
                Column(
                    modifier = Modifier
                        .horizontalScroll(controller.scrollState)
                        .width(totalCanvasWidth)
                        .padding(top = 10.dp, bottom = 12.dp)
                ) {
                    // 1. 轨道上方悬浮车流通道
                    if (positionedBuses.isNotEmpty()) {
                        HorizontalBusLane(
                            buses = positionedBuses,
                            tierStepPx = busTierStepPx,
                            onSelectBus = onSelectBus,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(busLaneHeight)
                        )
                    } else {
                        Spacer(modifier = Modifier.height(busLaneHeight))
                    }

                    // 2. 横向轨道 + 站序 + 竖排中文站名列
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HorizontalEdgePadding),
                        verticalAlignment = Alignment.Top
                    ) {
                        stops.forEachIndexed { index, stop ->
                            val isSelected = stop.order == selectedOrder
                            val isPassed = stop.order < selectedOrder
                            val isFirst = index == 0
                            val isLast = index == stops.lastIndex
                            val leftPassed = stop.order <= selectedOrder
                            val rightPassed = stop.order < selectedOrder

                            HorizontalStopColumn(
                                stop = stop,
                                isSelected = isSelected,
                                isPassed = isPassed,
                                isFirst = isFirst,
                                isLast = isLast,
                                isOnBoard = isOnBoard,
                                leftColor = if (leftPassed) passedColor else activeAccent,
                                rightColor = if (rightPassed) passedColor else activeAccent,
                                activeAccent = activeAccent,
                                accentTint = accentTint,
                                accentInk = accentInk,
                                passedColor = passedColor,
                                surfaceColor = surfaceColor,
                                onClick = { onSelectStop(stop) }
                            )
                        }
                    }
                }
            }

            // 3. 底部所选站完整横排名称 + 站间距 + 全线微缩定位条
            HorizontalDivider(color = colorScheme.outlineVariant)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colorScheme.surfaceContainer)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "第 ${effectiveSelectedStop.order} 站 · ${effectiveSelectedStop.name}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    val distLabel = when {
                        nextStop == null -> "终点站"
                        selectedSegmentMeters != null && selectedSegmentMeters > 0 ->
                            "至下一站 ${RouteProjectionMath.formatDistanceText(selectedSegmentMeters)}"
                        else -> ""
                    }
                    if (distLabel.isNotEmpty()) {
                        Text(
                            text = distLabel,
                            fontSize = 11.5.sp,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }

                HorizontalRouteMinimap(
                    stopCount = stops.size,
                    selectedIndex = selectedIndex,
                    busIndices = remember(buses, stops) {
                        buses.map { routeRailItemIndex(stops, it.order) }
                    },
                    scrollValue = controller.scrollState.value,
                    maxScroll = controller.scrollState.maxValue,
                    viewportWidthPx = controller.viewportWidthPx,
                    totalWidthPx = totalCanvasWidthPx,
                    activeAccent = activeAccent,
                    passedColor = passedColor,
                    alertColor = trackrColors.alert,
                    trackBgColor = colorScheme.outlineVariant,
                    surfaceColor = surfaceColor,
                    onScrubFraction = { fraction ->
                        val target = (fraction * controller.scrollState.maxValue).roundToInt()
                            .coerceIn(0, controller.scrollState.maxValue.coerceAtLeast(0))
                        scope.launch { controller.scrollState.scrollTo(target) }
                    }
                )
            }
        }
    }
}

@Composable
private fun HorizontalBusLane(
    buses: List<PositionedHorizontalBus>,
    tierStepPx: Float,
    onSelectBus: (LiveBus) -> Unit,
    modifier: Modifier = Modifier
) {
    Layout(
        modifier = modifier,
        content = {
            buses.forEach { item ->
                HorizontalBusBadge(
                    item = item,
                    onClick = { onSelectBus(item.bus) }
                )
            }
        }
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        layout(width, height) {
            // 先画高层再画底层，让靠近轨道的车辆自然浮在最前
            val indices = placeables.indices.sortedByDescending { buses[it].tier }
            indices.forEach { i ->
                val placeable = placeables[i]
                val item = buses[i]
                val x = (item.centerXPx - placeable.width / 2f)
                    .roundToInt()
                    .coerceIn(0, (width - placeable.width).coerceAtLeast(0))
                val y = (height - placeable.height - (item.tier * tierStepPx).roundToInt())
                    .coerceAtLeast(0)
                placeable.placeRelative(x, y)
            }
        }
    }
}

@Composable
private fun HorizontalBusBadge(
    item: PositionedHorizontalBus,
    onClick: () -> Unit
) {
    val trackrColors = TrackrTheme.colors
    val badgeBg = when {
        item.isLocked -> trackrColors.rail
        item.isArrivedAtSelected -> trackrColors.alert
        else -> trackrColors.go
    }
    val shortPlate = formatBusChipShortText(item.bus.plateOrFleetNo)
    val stateLabel = if (item.bus.isArrived) "到站" else "${(item.bus.segmentProgress.coerceIn(0f, 1f) * 100).toInt()}%"

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(
                role = Role.Button,
                onClickLabel = "查看车辆 $shortPlate 详情",
                onClick = onClick
            )
            .semantics(mergeDescendants = true) {
                contentDescription = "车辆 $shortPlate $stateLabel"
            }
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = badgeBg,
            shadowElevation = 2.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = vectorResource(Res.drawable.ic_bus),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = shortPlate,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1
                )
                Text(
                    text = stateLabel,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.88f),
                    maxLines = 1
                )
            }
        }
        // 向下小三角指向轨道位置
        Canvas(modifier = Modifier.size(width = 10.dp, height = 5.dp)) {
            val path = Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width, 0f)
                lineTo(size.width / 2f, size.height)
                close()
            }
            drawPath(path = path, color = badgeBg)
        }
    }
}

@Composable
private fun HorizontalStopColumn(
    stop: BusStop,
    isSelected: Boolean,
    isPassed: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    isOnBoard: Boolean,
    leftColor: Color,
    rightColor: Color,
    activeAccent: Color,
    accentTint: Color,
    accentInk: Color,
    passedColor: Color,
    surfaceColor: Color,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val verticalName = remember(stop.name) { formatVerticalStopName(stop.name) }
    val orderText = stop.order.toString().padStart(2, '0')
    val roleLabel = when {
        isSelected && isOnBoard -> "下车"
        isSelected -> "候车"
        isFirst -> "起"
        isLast -> "终"
        else -> null
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(HorizontalStopPitch)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .semantics(mergeDescendants = true) {
                contentDescription = "第 ${stop.order} 站 ${stop.name}" + if (isSelected) "，已选中" else ""
            }
    ) {
        // 水平轨道 + 方向箭头 + 站点圆点
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .drawBehind {
                    val cy = size.height / 2f
                    val cx = size.width / 2f
                    val strokeW = 3.5.dp.toPx()

                    if (!isFirst) {
                        drawLine(
                            color = leftColor,
                            start = Offset(0f, cy),
                            end = Offset(cx, cy),
                            strokeWidth = strokeW,
                            cap = StrokeCap.Butt
                        )
                    }
                    if (!isLast) {
                        drawLine(
                            color = rightColor,
                            start = Offset(cx, cy),
                            end = Offset(size.width, cy),
                            strokeWidth = strokeW,
                            cap = StrokeCap.Butt
                        )
                        // 段间微箭头
                        val arm = 3.2.dp.toPx()
                        val tipX = size.width - 1.dp.toPx()
                        val chevron = Path().apply {
                            moveTo(tipX - arm, cy - arm)
                            lineTo(tipX, cy)
                            lineTo(tipX - arm, cy + arm)
                        }
                        drawPath(
                            path = chevron,
                            color = rightColor,
                            style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }

                    when {
                        isSelected -> {
                            drawCircle(color = accentTint, radius = 11.dp.toPx(), center = Offset(cx, cy))
                            drawCircle(color = activeAccent, radius = 8.dp.toPx(), center = Offset(cx, cy))
                            drawCircle(color = surfaceColor, radius = 5.5.dp.toPx(), center = Offset(cx, cy))
                            drawCircle(color = activeAccent, radius = 3.8.dp.toPx(), center = Offset(cx, cy))
                        }
                        isPassed -> {
                            drawCircle(color = passedColor, radius = 4.dp.toPx(), center = Offset(cx, cy))
                        }
                        else -> {
                            drawCircle(color = surfaceColor, radius = 5.dp.toPx(), center = Offset(cx, cy))
                            drawCircle(
                                color = activeAccent,
                                radius = 5.dp.toPx(),
                                center = Offset(cx, cy),
                                style = Stroke(width = 2.4.dp.toPx())
                            )
                        }
                    }
                }
        )

        Spacer(modifier = Modifier.height(3.dp))

        Text(
            text = orderText,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = if (isSelected) activeAccent else colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            maxLines = 1
        )

        Spacer(modifier = Modifier.height(4.dp))

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .defaultMinSize(minWidth = 34.dp, minHeight = 112.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (isSelected) accentTint else Color.Transparent)
                .padding(horizontal = 6.dp, vertical = 6.dp)
        ) {
            Text(
                text = verticalName,
                fontSize = 13.sp,
                lineHeight = 15.sp,
                fontWeight = when {
                    isSelected -> FontWeight.ExtraBold
                    isPassed -> FontWeight.Normal
                    else -> FontWeight.SemiBold
                },
                color = when {
                    isSelected -> accentInk
                    isPassed -> colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    else -> colorScheme.onSurface
                },
                textAlign = TextAlign.Center,
                maxLines = 10,
                overflow = TextOverflow.Ellipsis
            )

            if (roleLabel != null) {
                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = if (isSelected) activeAccent else colorScheme.surfaceVariant
                ) {
                    Text(
                        text = roleLabel,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) Color.White else colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun HorizontalRouteMinimap(
    stopCount: Int,
    selectedIndex: Int,
    busIndices: List<Int>,
    scrollValue: Int,
    maxScroll: Int,
    viewportWidthPx: Int,
    totalWidthPx: Float,
    activeAccent: Color,
    passedColor: Color,
    alertColor: Color,
    trackBgColor: Color,
    surfaceColor: Color,
    onScrubFraction: (Float) -> Unit
) {
    var widthPx by remember { mutableIntStateOf(1) }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(18.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    onScrubFraction((offset.x / widthPx.toFloat()).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    onScrubFraction((change.position.x / widthPx.toFloat()).coerceIn(0f, 1f))
                }
            }
    ) {
        val cy = size.height / 2f
        val barH = 4.dp.toPx()
        val barR = CornerRadius(barH / 2f, barH / 2f)
        val denom = (stopCount - 1).coerceAtLeast(1).toFloat()

        // 1. 全线轨道底条
        drawRoundRect(
            color = trackBgColor,
            topLeft = Offset(0f, cy - barH / 2f),
            size = Size(size.width, barH),
            cornerRadius = barR
        )

        // 2. 已过站段填充
        val selFraction = (selectedIndex / denom).coerceIn(0f, 1f)
        if (selFraction > 0f) {
            drawRoundRect(
                color = passedColor,
                topLeft = Offset(0f, cy - barH / 2f),
                size = Size(size.width * selFraction, barH),
                cornerRadius = barR
            )
        }

        // 3. 当前横向视口窗口框
        if (totalWidthPx > 0f && viewportWidthPx > 0) {
            val vpRatio = (viewportWidthPx / totalWidthPx).coerceIn(0.08f, 1f)
            val vpW = size.width * vpRatio
            val scrollRatio = if (maxScroll > 0) (scrollValue.toFloat() / maxScroll).coerceIn(0f, 1f) else 0f
            val vpLeft = scrollRatio * (size.width - vpW)
            val vpH = 11.dp.toPx()
            val vpR = CornerRadius(vpH / 2f, vpH / 2f)
            drawRoundRect(
                color = activeAccent.copy(alpha = 0.16f),
                topLeft = Offset(vpLeft, cy - vpH / 2f),
                size = Size(vpW, vpH),
                cornerRadius = vpR
            )
            drawRoundRect(
                color = activeAccent,
                topLeft = Offset(vpLeft, cy - vpH / 2f),
                size = Size(vpW, vpH),
                cornerRadius = vpR,
                style = Stroke(width = 1.4.dp.toPx())
            )
        }

        // 4. 所选站点标记圆点
        val selX = size.width * selFraction
        drawCircle(color = surfaceColor, radius = 4.6.dp.toPx(), center = Offset(selX, cy))
        drawCircle(color = activeAccent, radius = 3.4.dp.toPx(), center = Offset(selX, cy))

        // 5. 在途车辆菱形标记
        val r = 3.2.dp.toPx()
        busIndices.forEach { bIdx ->
            val bx = size.width * (bIdx / denom).coerceIn(0f, 1f)
            val diamond = Path().apply {
                moveTo(bx, cy - r)
                lineTo(bx + r, cy)
                lineTo(bx, cy + r)
                lineTo(bx - r, cy)
                close()
            }
            drawPath(path = diamond, color = alertColor)
        }
    }
}
