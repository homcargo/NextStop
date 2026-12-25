package com.trackr.ui.components.map

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.domain.platform.MapTileFetcher
import com.trackr.core.model.BusStop
import com.trackr.core.model.TrackPoint
import com.trackr.core.model.LiveBus
import com.trackr.ui.icons.TrackrIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 方案 B：轻量在线栅格瓦片底图 + Jetpack Compose Canvas 矢量线路轨迹（零 .so）。
 *
 * - 支持双指捏合缩放、单指拖拽平移、点击站牌选站、点击车标查看遥测详情；
 * - 优先绘制 `/GetXL/LineJDWD` 精细轨迹点，缺省自动用站表经纬度连接；
 * - 默认叠加 GCJ-02 路网栅格瓦片，离线或拉取失败时无缝降级为站牌仪表台矢量网格底图；
 * - 右上角可一键切换「实景底图 / 纯轨迹」与 `+ / − / 居中` 缩放控制。
 */
@Composable
fun LineTrackMapView(
    stops: List<BusStop>,
    trackPoints: List<TrackPoint>,
    buses: List<LiveBus>,
    selectedStopOrder: Int?,
    isOnBoard: Boolean,
    lockedBusId: String?,
    tileFetcher: MapTileFetcher,
    onSelectStop: (BusStop) -> Unit,
    onSelectBus: (LiveBus) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val darkTheme = isSystemInDarkTheme()
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()

    // 预投影静态轨迹与站点（WGS-84 → GCJ-02 归一化 Mercator）
    val projectedStops = remember(stops) {
        stops.mapNotNull { stop ->
            if (TileProjection.isValidCoord(stop.wgsLat, stop.wgsLng)) {
                stop to TileProjection.wgs84ToMercator(stop.wgsLat, stop.wgsLng)
            } else null
        }
    }

    val projectedTrack = remember(trackPoints, projectedStops) {
        val fromApi = trackPoints
            .filter { TileProjection.isValidCoord(it.wgsLat, it.wgsLng) }
            .map { TileProjection.wgs84ToMercator(it.wgsLat, it.wgsLng) }
        if (fromApi.size >= 2) fromApi else projectedStops.map { it.second }
    }

    val projectedBuses = remember(buses, projectedStops) {
        val stopByOrder = projectedStops.associate { it.first.order to it.second }
        buses.mapNotNull { bus ->
            val pt = when {
                TileProjection.isValidCoord(bus.wgsLat, bus.wgsLng) ->
                    TileProjection.wgs84ToMercator(bus.wgsLat, bus.wgsLng)
                else -> {
                    val target = stopByOrder[bus.order]
                    val prev = stopByOrder[bus.order - 1]
                    when {
                        target != null && prev != null && !bus.isArrived -> {
                            val p = bus.segmentProgress.coerceIn(0f, 1f).toDouble()
                            MercatorPoint(
                                nx = prev.nx + (target.nx - prev.nx) * p,
                                ny = prev.ny + (target.ny - prev.ny) * p
                            )
                        }
                        target != null -> target
                        else -> null
                    }
                }
            }
            pt?.let { bus to it }
        }
    }

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var camera by remember { mutableStateOf<TileCamera?>(null) }
    var showBasemap by remember { mutableStateOf(true) }

    // 瓦片解码缓存（随组件生命周期，按需清理超量旧瓦片）
    val tileBitmaps = remember { mutableStateMapOf<TileCoord, ImageBitmap>() }
    val failedTiles = remember { mutableStateMapOf<TileCoord, Boolean>() }

    val tileSizePx = remember(density) { (256.dp.value * density.density).toDouble() }
    val allPointsForFit = remember(projectedTrack, projectedStops) {
        if (projectedTrack.isNotEmpty()) projectedTrack else projectedStops.map { it.second }
    }

    // 首次拿到视口尺寸或切换线路时自动居中全览
    val routeIdentity = remember(stops, trackPoints.size) {
        "${stops.firstOrNull()?.stopId}_${stops.lastOrNull()?.stopId}_${stops.size}_${trackPoints.size}"
    }
    LaunchedEffect(viewportSize, routeIdentity) {
        if (viewportSize.width > 0 && viewportSize.height > 0 && allPointsForFit.isNotEmpty()) {
            camera = TileProjection.fitBounds(
                points = allPointsForFit,
                viewportWidth = viewportSize.width.toDouble(),
                viewportHeight = viewportSize.height.toDouble(),
                paddingPx = with(density) { 44.dp.toPx().toDouble() },
                tileSizePx = tileSizePx
            )
        }
    }

    val activeCamera = camera
    val visibleTiles = remember(activeCamera, viewportSize, showBasemap, tileSizePx) {
        if (!showBasemap || activeCamera == null || viewportSize.width <= 0 || viewportSize.height <= 0) {
            emptyList()
        } else {
            TileProjection.visibleTiles(
                camera = activeCamera,
                viewportWidth = viewportSize.width.toDouble(),
                viewportHeight = viewportSize.height.toDouble(),
                tileSizePx = tileSizePx
            )
        }
    }

    // 异步并发拉取当前视口内未缓存的栅格瓦片
    LaunchedEffect(visibleTiles, showBasemap) {
        if (!showBasemap || visibleTiles.isEmpty()) return@LaunchedEffect
        for (coord in visibleTiles) {
            if (tileBitmaps.containsKey(coord) || failedTiles.containsKey(coord)) continue
            launch {
                val bytes = tileFetcher.fetchTile(coord.z, coord.x, coord.y)
                val decoded = if (bytes != null) {
                    withContext(Dispatchers.Default) { decodeTileBitmap(bytes) }
                } else null
                if (decoded != null) {
                    if (tileBitmaps.size > 48) {
                        val keep = visibleTiles.toSet()
                        val toRemove = tileBitmaps.keys.filterNot { it in keep }.take(20)
                        toRemove.forEach { tileBitmaps.remove(it) }
                    }
                    tileBitmaps[coord] = decoded
                } else {
                    failedTiles[coord] = true
                }
            }
        }
    }

    // 线路地图语义配色：线路蓝色、在途车橙色、已到站红色、候车站绿色
    val routeBlue = if (darkTheme) Color(0xFF5CA0FF) else Color(0xFF1664D8)
    val inTransitOrange = if (darkTheme) Color(0xFFFFA726) else Color(0xFFF57C00)
    val arrivedRed = if (darkTheme) Color(0xFFFF5252) else Color(0xFFD93025)
    val boardingStopGreen = if (darkTheme) Color(0xFF34D399) else Color(0xFF129A63)
    val gridBgColor = if (darkTheme) Color(0xFF0E1520) else Color(0xFFEEF4FB)
    val gridLineColor = if (darkTheme) Color(0xFF1D2B3D) else Color(0xFFD6E3F2)

    if (allPointsForFit.isEmpty()) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colorScheme.surface,
            border = BorderStroke(1.dp, colorScheme.outlineVariant),
            modifier = modifier
                .fillMaxWidth()
                .height(340.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = TrackrIcons.Map,
                        contentDescription = null,
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "当前线路暂无经纬度坐标数据",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    val hitRadiusPx = with(density) { 26.dp.toPx() }
    val hasAnyLoadedTile = visibleTiles.any { tileBitmaps.containsKey(it) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = gridBgColor,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .height(380.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(16.dp))
                .onSizeChanged { viewportSize = it }
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, zoomChange, _ ->
                        val cam = camera ?: return@detectTransformGestures
                        val w = viewportSize.width.toDouble()
                        val h = viewportSize.height.toDouble()
                        if (w <= 0.0 || h <= 0.0) return@detectTransformGestures

                        val oldWorld = tileSizePx * 2.0.pow(cam.zoom)
                        val newZoom = (cam.zoom + log2(zoomChange.toDouble()))
                            .coerceIn(TileProjection.MIN_ZOOM, TileProjection.MAX_ZOOM)
                        val newWorld = tileSizePx * 2.0.pow(newZoom)

                        // 以手势中心点为基准做缩放并叠加拖拽平移
                        val focusNx = cam.center.nx + (centroid.x - w * 0.5) / oldWorld
                        val focusNy = cam.center.ny + (centroid.y - h * 0.5) / oldWorld
                        val nextCenterNx = (focusNx - (centroid.x - w * 0.5) / newWorld - pan.x / newWorld)
                            .coerceIn(0.0, 1.0)
                        val nextCenterNy = (focusNy - (centroid.y - h * 0.5) / newWorld - pan.y / newWorld)
                            .coerceIn(0.0, 1.0)

                        camera = TileCamera(MercatorPoint(nextCenterNx, nextCenterNy), newZoom)
                    }
                }
                .pointerInput(projectedBuses, projectedStops) {
                    detectTapGestures { tapOffset ->
                        val cam = camera ?: return@detectTapGestures
                        val w = viewportSize.width.toDouble()
                        val h = viewportSize.height.toDouble()
                        if (w <= 0.0 || h <= 0.0) return@detectTapGestures

                        // 优先命中在途车标
                        val hitBus = projectedBuses.minByOrNull { (_, pt) ->
                            val (sx, sy) = TileProjection.mercatorToScreen(pt, cam, w, h, tileSizePx)
                            hypot(tapOffset.x - sx, tapOffset.y - sy)
                        }
                        if (hitBus != null) {
                            val (sx, sy) = TileProjection.mercatorToScreen(hitBus.second, cam, w, h, tileSizePx)
                            if (hypot(tapOffset.x - sx, tapOffset.y - sy) <= hitRadiusPx) {
                                onSelectBus(hitBus.first)
                                return@detectTapGestures
                            }
                        }

                        // 次选命中站点节点
                        val hitStop = projectedStops.minByOrNull { (_, pt) ->
                            val (sx, sy) = TileProjection.mercatorToScreen(pt, cam, w, h, tileSizePx)
                            hypot(tapOffset.x - sx, tapOffset.y - sy)
                        }
                        if (hitStop != null) {
                            val (sx, sy) = TileProjection.mercatorToScreen(hitStop.second, cam, w, h, tileSizePx)
                            if (hypot(tapOffset.x - sx, tapOffset.y - sy) <= hitRadiusPx) {
                                onSelectStop(hitStop.first)
                            }
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                // 1. 矢量网格底纹（离线兜底 & 瓦片加载过渡）
                drawRect(color = gridBgColor)
                drawSchematicGrid(gridLineColor, spacingPx = 36.dp.toPx())

                val cam = camera ?: return@Canvas
                val w = size.width.toDouble()
                val h = size.height.toDouble()
                val worldSize = tileSizePx * 2.0.pow(cam.zoom)

                // 2. 在线栅格路网瓦片层（方案 B）
                if (showBasemap) {
                    for (coord in visibleTiles) {
                        val bmp = tileBitmaps[coord] ?: continue
                        val tileSpanNorm = 1.0 / (1 shl coord.z)
                        val left = (w * 0.5 + (coord.x * tileSpanNorm - cam.center.nx) * worldSize).roundToInt()
                        val top = (h * 0.5 + (coord.y * tileSpanNorm - cam.center.ny) * worldSize).roundToInt()
                        val drawSize = (tileSpanNorm * worldSize).roundToInt() + 1
                        drawImage(
                            image = bmp,
                            dstOffset = IntOffset(left, top),
                            dstSize = IntSize(drawSize, drawSize)
                        )
                    }
                    if (darkTheme && hasAnyLoadedTile) {
                        drawRect(color = Color(0xFF0E1316).copy(alpha = 0.30f))
                    }
                }

                // 3. 线路矢量轨迹（白色描边护套 + 主题主线 + 方向箭头）
                if (projectedTrack.size >= 2) {
                    val path = Path()
                    val screenTrack = ArrayList<Offset>(projectedTrack.size)
                    projectedTrack.forEachIndexed { idx, pt ->
                        val (sx, sy) = TileProjection.mercatorToScreen(pt, cam, w, h, tileSizePx)
                        val off = Offset(sx.toFloat(), sy.toFloat())
                        screenTrack.add(off)
                        if (idx == 0) path.moveTo(off.x, off.y) else path.lineTo(off.x, off.y)
                    }
                    drawPath(
                        path = path,
                        color = Color.White.copy(alpha = if (darkTheme) 0.85f else 0.96f),
                        style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = path,
                        color = routeBlue,
                        style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawDirectionChevrons(screenTrack, Color.White.copy(alpha = 0.92f), spacingPx = 76.dp.toPx())
                }

                // 4. 站点节点与防重叠标签
                val labelBoxes = ArrayList<Pair<Offset, Size>>()
                val labelStyle = TextStyle(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (darkTheme) Color(0xFFEAF0F2) else Color(0xFF12171A)
                )
                val selectedLabelStyle = labelStyle.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )

                projectedStops.forEachIndexed { idx, (stop, pt) ->
                    val (sx, sy) = TileProjection.mercatorToScreen(pt, cam, w, h, tileSizePx)
                    val center = Offset(sx.toFloat(), sy.toFloat())
                    if (center.x < -40f || center.x > size.width + 40f || center.y < -40f || center.y > size.height + 40f) {
                        return@forEachIndexed
                    }
                    val isStart = idx == 0
                    val isEnd = idx == projectedStops.lastIndex
                    val isSelected = stop.order == selectedStopOrder

                    when {
                        isSelected -> {
                            drawCircle(color = boardingStopGreen.copy(alpha = 0.24f), radius = 14.dp.toPx(), center = center)
                            drawCircle(color = Color.White, radius = 8.dp.toPx(), center = center)
                            drawCircle(color = boardingStopGreen, radius = 5.5.dp.toPx(), center = center)
                        }
                        isStart || isEnd -> {
                            val badgeColor = if (isStart) routeBlue else colorScheme.onSurface
                            drawCircle(color = Color.White, radius = 7.5.dp.toPx(), center = center)
                            drawCircle(color = badgeColor, radius = 5.5.dp.toPx(), center = center)
                        }
                        else -> {
                            drawCircle(color = routeBlue, radius = 4.5.dp.toPx(), center = center)
                            drawCircle(color = Color.White, radius = 2.6.dp.toPx(), center = center)
                        }
                    }

                    // 优先标注起终点与选中站，其余站点按空间防重叠自动标注
                    val mustShow = isStart || isEnd || isSelected
                    val showIntermediate = cam.zoom >= 13.5 || idx % 3 == 0
                    if (mustShow || showIntermediate) {
                        val text = when {
                            isSelected -> if (isOnBoard) "下车·${stop.name}" else "候车·${stop.name}"
                            isStart -> "起·${stop.name}"
                            isEnd -> "终·${stop.name}"
                            else -> stop.name
                        }
                        drawSmartMapLabel(
                            textMeasurer = textMeasurer,
                            text = text,
                            anchor = Offset(center.x, center.y - if (isSelected) 16.dp.toPx() else 10.dp.toPx()),
                            style = if (isSelected) selectedLabelStyle else labelStyle,
                            bgColor = if (isSelected) boardingStopGreen else (if (darkTheme) Color(0xCC141C27) else Color(0xEEFFFFFF)),
                            borderColor = if (isSelected) boardingStopGreen else colorScheme.outlineVariant,
                            occupied = labelBoxes,
                            forceDraw = mustShow
                        )
                    }
                }

                // 5. 实时在途公交车标（在途橙色 / 已到站红色，含航向锥与车牌气泡）
                val busLabelStyle = TextStyle(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                projectedBuses.forEach { (bus, pt) ->
                    val (sx, sy) = TileProjection.mercatorToScreen(pt, cam, w, h, tileSizePx)
                    val center = Offset(sx.toFloat(), sy.toFloat())
                    if (center.x < -40f || center.x > size.width + 40f || center.y < -40f || center.y > size.height + 40f) {
                        return@forEach
                    }
                    val isLocked = lockedBusId != null && bus.busId == lockedBusId
                    val busColor = if (bus.isArrived) arrivedRed else inTransitOrange

                    // 航向锥形指针（有航向数据时绘制）
                    if (bus.bearing > 0.0) {
                        drawHeadingPointer(center, bus.bearing, busColor, radiusPx = 12.dp.toPx())
                    }
                    if (isLocked) {
                        drawCircle(color = routeBlue.copy(alpha = 0.28f), radius = 16.dp.toPx(), center = center)
                    } else {
                        drawCircle(color = busColor.copy(alpha = 0.24f), radius = 11.dp.toPx(), center = center)
                    }
                    drawCircle(color = Color.White, radius = 8.dp.toPx(), center = center)
                    drawCircle(color = busColor, radius = 6.dp.toPx(), center = center)

                    val tag = if (isLocked) "我乘坐" else bus.friendlyPlate.take(9)
                    drawSmartMapLabel(
                        textMeasurer = textMeasurer,
                        text = tag,
                        anchor = Offset(center.x, center.y + 18.dp.toPx()),
                        style = busLabelStyle,
                        bgColor = busColor,
                        borderColor = Color.White,
                        occupied = labelBoxes,
                        forceDraw = true
                    )
                }
            }

            // 左上角：轨迹状态徽章
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colorScheme.surface.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, colorScheme.outlineVariant),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(routeBlue, CircleShape)
                    )
                    val sourceTag = when {
                        !showBasemap -> "纯矢量轨迹"
                        hasAnyLoadedTile -> "路网底图"
                        else -> "矢量轨迹"
                    }
                    Text(
                        text = "$sourceTag · ${stops.size} 站 · ${buses.size} 辆在途",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colorScheme.onSurface
                    )
                }
            }

            // 右上角：底图切换 + 缩放控制
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    onClick = { showBasemap = !showBasemap },
                    shape = RoundedCornerShape(999.dp),
                    color = if (showBasemap) colorScheme.primary else colorScheme.surface.copy(alpha = 0.94f),
                    contentColor = if (showBasemap) colorScheme.onPrimary else colorScheme.onSurface,
                    border = BorderStroke(1.dp, if (showBasemap) colorScheme.primary else colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = TrackrIcons.Layers,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (showBasemap) "底图开" else "纯轨迹",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                }

                MapZoomButton(
                    icon = TrackrIcons.Plus,
                    contentDescription = "放大",
                    onClick = {
                        camera = camera?.let {
                            it.copy(zoom = (it.zoom + 1.0).coerceAtMost(TileProjection.MAX_ZOOM))
                        }
                    }
                )
                MapZoomButton(
                    icon = TrackrIcons.Minus,
                    contentDescription = "缩小",
                    onClick = {
                        camera = camera?.let {
                            it.copy(zoom = (it.zoom - 1.0).coerceAtLeast(TileProjection.MIN_ZOOM))
                        }
                    }
                )
                MapZoomButton(
                    icon = TrackrIcons.MyLocation,
                    contentDescription = "居中全览",
                    onClick = {
                        if (viewportSize.width > 0 && viewportSize.height > 0) {
                            camera = TileProjection.fitBounds(
                                points = allPointsForFit,
                                viewportWidth = viewportSize.width.toDouble(),
                                viewportHeight = viewportSize.height.toDouble(),
                                paddingPx = with(density) { 44.dp.toPx().toDouble() },
                                tileSizePx = tileSizePx
                            )
                        }
                    }
                )
            }

            // 左下角：图例提示
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colorScheme.surface.copy(alpha = 0.90f),
                border = BorderStroke(1.dp, colorScheme.outlineVariant),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LegendDot(color = routeBlue, label = "线路")
                    LegendDot(color = inTransitOrange, label = "在途车")
                    LegendDot(color = arrivedRed, label = "已到站")
                    LegendDot(color = boardingStopGreen, label = if (isOnBoard) "下车站" else "候车站")
                }
            }
        }
    }
}

@Composable
private fun MapZoomButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.size(34.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun DrawScope.drawSchematicGrid(color: Color, spacingPx: Float) {
    var x = 0f
    while (x <= size.width) {
        drawLine(color = color, start = Offset(x, 0f), end = Offset(x, size.height), strokeWidth = 1f)
        x += spacingPx
    }
    var y = 0f
    while (y <= size.height) {
        drawLine(color = color, start = Offset(0f, y), end = Offset(size.width, y), strokeWidth = 1f)
        y += spacingPx
    }
}

private fun DrawScope.drawDirectionChevrons(points: List<Offset>, color: Color, spacingPx: Float) {
    var acc = spacingPx * 0.5f
    val arm = 4.dp.toPx()
    for (i in 0 until points.lastIndex) {
        val a = points[i]
        val b = points[i + 1]
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        if (len < 1f) continue
        var dist = acc
        while (dist < len) {
            val t = dist / len
            val px = a.x + dx * t
            val py = a.y + dy * t
            val angle = atan2(dy, dx)
            val leftAngle = angle + (PI * 0.78).toFloat()
            val rightAngle = angle - (PI * 0.78).toFloat()
            val path = Path().apply {
                moveTo(px + cos(leftAngle) * arm, py + sin(leftAngle) * arm)
                lineTo(px, py)
                lineTo(px + cos(rightAngle) * arm, py + sin(rightAngle) * arm)
            }
            drawPath(path, color = color, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            dist += spacingPx
        }
        acc = dist - len
    }
}

private fun DrawScope.drawHeadingPointer(center: Offset, bearingDeg: Double, color: Color, radiusPx: Float) {
    // 0° = 正北（画布 -Y 方向），顺时针递增
    val rad = (bearingDeg - 90.0) * PI / 180.0
    val tip = Offset(
        center.x + (cos(rad) * radiusPx * 1.45).toFloat(),
        center.y + (sin(rad) * radiusPx * 1.45).toFloat()
    )
    val left = Offset(
        center.x + (cos(rad + 0.55) * radiusPx * 0.75).toFloat(),
        center.y + (sin(rad + 0.55) * radiusPx * 0.75).toFloat()
    )
    val right = Offset(
        center.x + (cos(rad - 0.55) * radiusPx * 0.75).toFloat(),
        center.y + (sin(rad - 0.55) * radiusPx * 0.75).toFloat()
    )
    val path = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(left.x, left.y)
        lineTo(right.x, right.y)
        close()
    }
    drawPath(path = path, color = color)
}

private fun DrawScope.drawSmartMapLabel(
    textMeasurer: TextMeasurer,
    text: String,
    anchor: Offset,
    style: TextStyle,
    bgColor: Color,
    borderColor: Color,
    occupied: MutableList<Pair<Offset, Size>>,
    forceDraw: Boolean
) {
    val measured = textMeasurer.measure(text = text, style = style)
    val padH = 5.dp.toPx()
    val padV = 2.dp.toPx()
    val boxW = measured.size.width + padH * 2f
    val boxH = measured.size.height + padV * 2f
    val left = (anchor.x - boxW * 0.5f).coerceIn(4f, (size.width - boxW - 4f).coerceAtLeast(4f))
    val top = (anchor.y - boxH * 0.5f).coerceIn(4f, (size.height - boxH - 4f).coerceAtLeast(4f))

    if (!forceDraw) {
        val margin = 4f
        val overlaps = occupied.any { (pos, sz) ->
            left < pos.x + sz.width + margin &&
                left + boxW + margin > pos.x &&
                top < pos.y + sz.height + margin &&
                top + boxH + margin > pos.y
        }
        if (overlaps) return
    } else {
        // 强制展示的气泡（多辆相邻车辆/起终点）若碰撞，尝试沿上下偏移错开，减少车牌遮挡
        val margin = 3f
        val candidates = listOf(0f, -(boxH + margin), (boxH + margin), -(boxH + margin) * 2f)
        var chosenTop = top
        for (dy in candidates) {
            val tryTop = (top + dy).coerceIn(4f, (size.height - boxH - 4f).coerceAtLeast(4f))
            val collides = occupied.any { (pos, sz) ->
                left < pos.x + sz.width + margin &&
                    left + boxW + margin > pos.x &&
                    tryTop < pos.y + sz.height + margin &&
                    tryTop + boxH + margin > pos.y
            }
            if (!collides) {
                chosenTop = tryTop
                break
            }
        }
        val finalTop = chosenTop
        occupied.add(Offset(left, finalTop) to Size(boxW, boxH))
        val radius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
        drawRoundRect(
            color = bgColor,
            topLeft = Offset(left, finalTop),
            size = Size(boxW, boxH),
            cornerRadius = radius
        )
        drawRoundRect(
            color = borderColor,
            topLeft = Offset(left, finalTop),
            size = Size(boxW, boxH),
            cornerRadius = radius,
            style = Stroke(width = 0.8.dp.toPx())
        )
        drawText(
            textLayoutResult = measured,
            topLeft = Offset(left + padH, finalTop + padV)
        )
        return
    }

    occupied.add(Offset(left, top) to Size(boxW, boxH))
    val radius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
    drawRoundRect(
        color = bgColor,
        topLeft = Offset(left, top),
        size = Size(boxW, boxH),
        cornerRadius = radius
    )
    drawRoundRect(
        color = borderColor,
        topLeft = Offset(left, top),
        size = Size(boxW, boxH),
        cornerRadius = radius,
        style = Stroke(width = 0.8.dp.toPx())
    )
    drawText(
        textLayoutResult = measured,
        topLeft = Offset(left + padH, top + padV)
    )
}
