package com.trackr.ui.screens.linedetail

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.designsystem.component.FullscreenErrorView
import com.trackr.core.designsystem.component.FullscreenLoadingView
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.ic_arrow_drop_down
import com.trackr.core.designsystem.resources.ic_back
import com.trackr.core.designsystem.resources.ic_my_location
import com.trackr.core.designsystem.resources.ic_play
import com.trackr.core.designsystem.resources.ic_qr_code
import com.trackr.core.designsystem.resources.ic_rail_horizontal
import com.trackr.core.designsystem.resources.ic_rail_vertical
import com.trackr.core.designsystem.resources.ic_star
import com.trackr.core.designsystem.resources.ic_star_filled
import com.trackr.core.designsystem.resources.ic_stop_pin
import com.trackr.core.designsystem.resources.ic_swap
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.designsystem.theme.eta
import com.trackr.core.designsystem.theme.expressiveRotateSpringSpec
import com.trackr.core.domain.arrival.ArrivalState
import com.trackr.core.domain.arrival.ArrivalText
import com.trackr.core.domain.math.RouteProjectionMath
import com.trackr.core.domain.platform.MapTileFetcher
import com.trackr.core.model.BusLineDetail
import com.trackr.core.model.BusStop
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.LineOperatingState
import com.trackr.core.model.LiveBus
import com.trackr.core.model.TransitCodeProvider
import com.trackr.ui.components.HorizontalRouteRail
import com.trackr.ui.components.TransitCodeBottomSheet
import com.trackr.ui.components.common.CrowdingGauge
import com.trackr.ui.components.common.PlateBadge
import com.trackr.ui.components.common.arrivalToneColor
import com.trackr.ui.components.map.LineTrackMapView
import com.trackr.ui.components.rememberHorizontalRailScrollController
import com.trackr.ui.components.routeRailItemIndex
import com.trackr.ui.components.routeRailItems
import com.trackr.ui.components.timetable.TimetableBottomSheet
import com.trackr.ui.screens.linedetail.components.BusFollowContent
import com.trackr.ui.screens.linedetail.components.BusListContent
import com.trackr.ui.screens.linedetail.components.BusTelemetryBottomSheet
import com.trackr.ui.screens.linedetail.components.FavoriteGroupPickerSheet
import com.trackr.ui.screens.linedetail.components.followingBusText
import org.jetbrains.compose.resources.vectorResource
import kotlin.math.abs

/** 线路详情页发出的事件（无状态页面只发事件，见 [LineDetailRoute]） */
sealed interface LineDetailEvent {
    data object Back : LineDetailEvent
    data class Refresh(val fromPull: Boolean) : LineDetailEvent
    data class SelectStop(val stop: BusStop) : LineDetailEvent
    data class SelectTab(val tab: LineContentTab) : LineDetailEvent
    data object ToggleRailOrientation : LineDetailEvent
    data class InspectBus(val bus: LiveBus) : LineDetailEvent
    data object DismissBusInspector : LineDetailEvent
    data class FollowBus(val bus: LiveBus) : LineDetailEvent
    data object OpenBusList : LineDetailEvent
    data object BackToStationCard : LineDetailEvent
    data object SwitchDirection : LineDetailEvent
    data object ToggleFavorite : LineDetailEvent
    data class SetAlertThreshold(val stops: Int) : LineDetailEvent
    data class SelectAlertRule(val minutes: Int, val stops: Int) : LineDetailEvent
    data object OpenGroupPicker : LineDetailEvent
    data object DismissGroupPicker : LineDetailEvent
    data class MoveToGroup(val groupId: String?) : LineDetailEvent
    data object OpenTimetable : LineDetailEvent
    data object DismissTimetable : LineDetailEvent
    data object ToggleTracking : LineDetailEvent
    data class ConfirmBoarded(val preferredBus: LiveBus? = null) : LineDetailEvent
    data object StopTracking : LineDetailEvent
    data object OpenTransitCode : LineDetailEvent
    data object DismissTransitCodeSheet : LineDetailEvent
    data class PickTransitCode(val provider: TransitCodeProvider, val saveAsDefault: Boolean) : LineDetailEvent
    data class MessageShown(val id: Long) : LineDetailEvent
}

private fun railStartIndex(
    hasError: Boolean,
    hasFollowCard: Boolean
): Int {
    var count = 3 // overview + focus + subtabs
    if (hasError) count++
    if (hasFollowCard) count++
    return count
}

/** 一次性站牌定位请求：用单调递增 [token] 驱动 LaunchedEffect，避免在协程内清空 key 导致动画自取消 */
private data class RailScrollRequest(
    val token: Long,
    val order: Int,
    val busProgress: Float? = null
)

/**
 * v4「站牌仪表台」线路详情页（无状态）：
 * - 顶栏：线路号 · 数据源 + 运营/站数/在途车数副标题 + 定时提醒 + 收藏
 * - 运营概览卡：起终点 + 换向按钮 + 三栏指标（首末班 / 票价 / 始发时刻表 ›）
 * - 通勤焦点卡：随「候车中（信号绿）」/「乘车中（搪瓷蓝）」变色，大号等宽 ETA + 剩余站距 + 车牌/车速 + 快捷震动规则胶囊
 * - 三栏切换：「实时走向条」/「全线车辆 (N)」/「线路轨迹（方案 B 栅格地图底图 + 矢量轨迹）」
 * - 底部通勤动作栏：「预约等车 / 我上车了 / 下车提醒：XX站（下车前 N 分钟震动）+ 已下车」
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LineDetailScreen(
    state: LineDetailUiState,
    onEvent: (LineDetailEvent) -> Unit,
    tileFetcher: MapTileFetcher = MapTileFetcher.None,
    modifier: Modifier = Modifier
) {
    val currentOnEvent by rememberUpdatedState(onEvent)
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val horizontalRailController = rememberHorizontalRailScrollController()

    val static = state.static
    val live = state.live

    var focusingBus by remember(static?.line?.lineId) { mutableStateOf(false) }
    var scrollRequest by remember { mutableStateOf<RailScrollRequest?>(null) }
    var nextScrollToken by remember { mutableLongStateOf(0L) }
    var lastHandledScrollToken by remember { mutableLongStateOf(0L) }
    var swapRotationTarget by remember { mutableFloatStateOf(0f) }

    fun requestScroll(order: Int?, busProgress: Float? = null) {
        if (order == null) return
        nextScrollToken += 1L
        scrollRequest = RailScrollRequest(
            token = nextScrollToken,
            order = order,
            busProgress = busProgress
        )
    }

    val message = state.userMessages.firstOrNull()
    LaunchedEffect(message?.id) {
        if (message == null) return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = message.text,
            actionLabel = message.action?.label,
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed && message.action == LineUserMessage.Action.CHANGE_GROUP) {
            currentOnEvent(LineDetailEvent.OpenGroupPicker)
        }
        currentOnEvent(LineDetailEvent.MessageShown(message.id))
    }

    // 横向模式下：加载完毕、切换方向、切回横向或改选站点时自动平滑居中到当前站（不与主动「找车」冲突）
    LaunchedEffect(
        state.isHorizontalRail,
        state.activeTab,
        static?.line?.lineId,
        state.selectedStop?.order,
        horizontalRailController.viewportWidthPx > 0
    ) {
        val stops = static?.stops ?: return@LaunchedEffect
        val order = state.selectedStop?.order ?: return@LaunchedEffect
        val hasUnhandledRequest = scrollRequest != null && scrollRequest?.token != lastHandledScrollToken
        if (state.isHorizontalRail &&
            state.activeTab == LineContentTab.RAIL &&
            horizontalRailController.viewportWidthPx > 0 &&
            !focusingBus &&
            !hasUnhandledRequest
        ) {
            horizontalRailController.centerOnOrder(stops, order, animate = true)
        }
    }

    // 统一响应「找车 / 回本站 / 点选焦点卡站名 / 横切竖」的一次性滚动请求
    // 注意：只写 lastHandledScrollToken（非 key），绝不修改 key 本身，防止动画在首帧被 LaunchedEffect 自取消。
    LaunchedEffect(
        scrollRequest,
        state.activeTab,
        state.isHorizontalRail,
        horizontalRailController.viewportWidthPx > 0
    ) {
        val req = scrollRequest ?: return@LaunchedEffect
        if (req.token == lastHandledScrollToken) return@LaunchedEffect
        val stops = static?.stops ?: return@LaunchedEffect
        if (state.activeTab != LineContentTab.RAIL) return@LaunchedEffect
        if (state.isHorizontalRail) {
            if (horizontalRailController.viewportWidthPx <= 0) {
                val railIndex = railStartIndex(
                    hasError = state.errorMessage != null,
                    hasFollowCard = state.panelMode == PanelMode.BUS_FOLLOW && state.followedBusId != null
                )
                listState.animateScrollToItem((railIndex - 1).coerceAtLeast(0))
                return@LaunchedEffect
            }
            lastHandledScrollToken = req.token
            horizontalRailController.centerOnOrder(
                stops = stops,
                order = req.order,
                segmentProgress = req.busProgress,
                animate = true
            )
        } else {
            lastHandledScrollToken = req.token
            val idx = railStartIndex(
                hasError = state.errorMessage != null,
                hasFollowCard = state.panelMode == PanelMode.BUS_FOLLOW && state.followedBusId != null
            ) + routeRailItemIndex(stops, req.order)
            listState.animateScrollToItem((idx - 2).coerceAtLeast(0))
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            LineTopBar(
                title = static?.line?.name ?: state.lineNameHint,
                source = static?.line?.source,
                subtitle = if (static != null) {
                    val opLabel = when (live?.operatingState) {
                        LineOperatingState.ENDED -> "末班已过"
                        LineOperatingState.SUSPENDED -> "临时停运"
                        LineOperatingState.WAITING -> "等待发车"
                        LineOperatingState.NO_REALTIME -> "未开通实时"
                        else -> "正常运营中"
                    }
                    "$opLabel · 共 ${static.stops.size} 站 · 在途 ${live?.buses?.size ?: 0} 辆"
                } else "",
                isFavorite = state.isFavorite,
                actionsEnabled = static != null && state.selectedStop != null,
                onBack = { onEvent(LineDetailEvent.Back) },
                onToggleFavorite = { onEvent(LineDetailEvent.ToggleFavorite) }
            )
        },
        bottomBar = {
            if (static != null) {
                LineCommuterBottomBar(
                    state = state,
                    canTrack = state.selectedStop != null && state.live != null,
                    onReserveWait = { onEvent(LineDetailEvent.ToggleTracking) },
                    onBoard = { onEvent(LineDetailEvent.ConfirmBoarded()) },
                    onStop = { onEvent(LineDetailEvent.StopTracking) },
                    onScrollToRail = {
                        focusingBus = false
                        onEvent(LineDetailEvent.SelectTab(LineContentTab.RAIL))
                        requestScroll(state.selectedStop?.order)
                    },
                    onOpenTransitCode = { onEvent(LineDetailEvent.OpenTransitCode) }
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        when {
            static == null && state.isLoading -> FullscreenLoadingView(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                message = "正在连接实时公交数据…"
            )

            static == null -> FullscreenErrorView(
                errorMessage = state.errorMessage ?: "未获取到该线路信息",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                onRetry = { onEvent(LineDetailEvent.Refresh(fromPull = false)) }
            )

            else -> PullToRefreshBox(
                isRefreshing = state.isPullRefreshing,
                onRefresh = { onEvent(LineDetailEvent.Refresh(fromPull = true)) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
            ) {
                val buses = live?.buses.orEmpty()
                val busesByOrder = remember(buses) { buses.groupBy { it.order } }
                val hasError = state.errorMessage != null
                val hasFollowCard = state.panelMode == PanelMode.BUS_FOLLOW && state.followedBusId != null
                val lockedBusId = state.trackingSession.lockedBusId.takeIf { state.isOnBoardThisLine }
                val selectedOrder = state.selectedStop?.order ?: static.stops.firstOrNull()?.order ?: 1
                val locateTargetBus = remember(buses, selectedOrder, state.isOnBoardThisLine, lockedBusId) {
                    if (state.isOnBoardThisLine && lockedBusId != null) {
                        buses.firstOrNull { it.busId == lockedBusId }
                    } else {
                        null
                    } ?: ArrivalText.nearestBus(selectedOrder, buses)
                        ?: buses.minByOrNull { abs(it.order - selectedOrder) }
                }

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = innerPadding.calculateBottomPadding() + 20.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    // 1. 运营概览卡（起终点 + 右上三枚纯图标：[定位车辆/回本站] [切横/竖向] [换向] + 首末班/票价/时刻表）
                    item(key = "overview", contentType = "overview") {
                        OperatingOverviewCard(
                            static = static,
                            live = live,
                            isHorizontalRail = state.isHorizontalRail,
                            isOnBoard = state.isOnBoardThisLine,
                            hasLocateBus = locateTargetBus != null,
                            focusingBus = focusingBus,
                            swapRotationTarget = swapRotationTarget,
                            onToggleLocate = {
                                onEvent(LineDetailEvent.SelectTab(LineContentTab.RAIL))
                                if (focusingBus) {
                                    focusingBus = false
                                    requestScroll(state.selectedStop?.order)
                                } else {
                                    val bus = locateTargetBus ?: return@OperatingOverviewCard
                                    focusingBus = true
                                    requestScroll(
                                        order = bus.order,
                                        busProgress = if (bus.isArrived) null else bus.segmentProgress
                                    )
                                }
                            },
                            onToggleRailOrientation = {
                                focusingBus = false
                                val switchingToVertical = state.isHorizontalRail
                                onEvent(LineDetailEvent.ToggleRailOrientation)
                                if (switchingToVertical && selectedOrder > 4) {
                                    requestScroll(selectedOrder)
                                }
                            },
                            onSwitchDirection = {
                                focusingBus = false
                                swapRotationTarget += 180f
                                onEvent(LineDetailEvent.SwitchDirection)
                            },
                            onOpenTimetable = { onEvent(LineDetailEvent.OpenTimetable) }
                        )
                    }

                    if (hasError) {
                        item(key = "error", contentType = "error") {
                            ErrorBanner(
                                text = state.errorMessage.orEmpty(),
                                onRetry = { onEvent(LineDetailEvent.Refresh(fromPull = false)) }
                            )
                        }
                    }

                    // 2. 通勤焦点卡（候车信号绿 / 乘车搪瓷蓝 + 快捷震动规则胶囊）
                    item(key = "focus", contentType = "focus") {
                        CommuterFocusCard(
                            state = state,
                            static = static,
                            live = live,
                            onPickStop = {
                                focusingBus = false
                                onEvent(LineDetailEvent.SelectTab(LineContentTab.RAIL))
                                requestScroll(state.selectedStop?.order)
                            },
                            onSelectAlertRule = { mins, stops ->
                                onEvent(LineDetailEvent.SelectAlertRule(mins, stops))
                            }
                        )
                    }

                    // 3. 单车跟随行程轴（若用户从车辆详情切入单车跟随）
                    if (hasFollowCard) {
                        item(key = "bus_follow", contentType = "bus_follow") {
                            val detail = rememberLineDetail(static, live)
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                BusFollowContent(
                                    lineDetail = detail,
                                    followedBus = detail.buses.find { it.busId == state.followedBusId },
                                    onBack = { onEvent(LineDetailEvent.BackToStationCard) }
                                )
                            }
                        }
                    }

                    // 4. 三栏分段切换条：实时走向条 | 全线车辆 (N) | 线路轨迹
                    item(key = "subtabs", contentType = "subtabs") {
                        LineSubTabBar(
                            activeTab = state.activeTab,
                            busCount = buses.size,
                            onSelectTab = { onEvent(LineDetailEvent.SelectTab(it)) }
                        )
                    }

                    // 5. 对应内容区
                    when (state.activeTab) {
                        LineContentTab.RAIL -> {
                            if (state.isHorizontalRail) {
                                item(key = "horizontal_rail", contentType = "horizontal_rail") {
                                    HorizontalRouteRail(
                                        stops = static.stops,
                                        buses = buses,
                                        selectedStop = state.selectedStop,
                                        isOnBoard = state.isOnBoardThisLine,
                                        lockedBusId = lockedBusId,
                                        controller = horizontalRailController,
                                        onSelectStop = {
                                            focusingBus = false
                                            onEvent(LineDetailEvent.SelectStop(it))
                                        },
                                        onSelectBus = { onEvent(LineDetailEvent.InspectBus(it)) }
                                    )
                                }
                            } else {
                                routeRailItems(
                                    stops = static.stops,
                                    busesByOrder = busesByOrder,
                                    selectedOrder = state.selectedStop?.order,
                                    selectedBusId = state.followedBusId,
                                    isOnBoard = state.isOnBoardThisLine,
                                    lockedBusId = lockedBusId,
                                    onSelectStop = {
                                        focusingBus = false
                                        onEvent(LineDetailEvent.SelectStop(it))
                                    },
                                    onSelectBus = { onEvent(LineDetailEvent.InspectBus(it)) }
                                )
                            }
                        }

                        LineContentTab.BUSES -> {
                            item(key = "buses_list", contentType = "buses_list") {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 4.dp)
                                ) {
                                    BusListContent(
                                        lineDetail = rememberLineDetail(static, live),
                                        selectedStop = state.selectedStop,
                                        onBack = { onEvent(LineDetailEvent.SelectTab(LineContentTab.RAIL)) },
                                        onSelectBus = { onEvent(LineDetailEvent.InspectBus(it)) }
                                    )
                                }
                            }
                        }

                        LineContentTab.TRACK -> {
                            item(key = "track_map", contentType = "track_map") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 4.dp)
                                ) {
                                    if (state.isLoadingTrack) {
                                        LinearProgressIndicator(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(bottom = 6.dp)
                                        )
                                    }
                                    LineTrackMapView(
                                        stops = static.stops,
                                        trackPoints = state.trackPoints,
                                        buses = buses,
                                        selectedStopOrder = state.selectedStop?.order,
                                        isOnBoard = state.isOnBoardThisLine,
                                        lockedBusId = lockedBusId,
                                        tileFetcher = tileFetcher,
                                        onSelectStop = { onEvent(LineDetailEvent.SelectStop(it)) },
                                        onSelectBus = { onEvent(LineDetailEvent.InspectBus(it)) }
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = if (state.isOnBoardThisLine) {
                                            "提示：支持双指缩放与拖拽，点击任意站点可更改下车站，点击车标可查看车速与航向。"
                                        } else {
                                            "提示：支持双指缩放与拖拽，点击任意站点切换候车站，点击车标查看车辆实时详情。"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 车辆全字段遥测弹层
    val inspectedBus = remember(state.inspectedBusId, live?.buses) {
        state.inspectedBusId?.let { id -> live?.buses?.find { it.busId == id } }
    }
    if (inspectedBus != null && static != null) {
        BusTelemetryBottomSheet(
            bus = inspectedBus,
            stops = static.stops,
            selectedStop = state.selectedStop,
            isLockedBus = state.isOnBoardThisLine && state.trackingSession.lockedBusId == inspectedBus.busId,
            onBoardThisBus = { onEvent(LineDetailEvent.ConfirmBoarded(preferredBus = inspectedBus)) },
            onFollowThisBus = { onEvent(LineDetailEvent.FollowBus(inspectedBus)) },
            onDismiss = { onEvent(LineDetailEvent.DismissBusInspector) }
        )
    }

    // 时刻表
    val timetable = state.timetable
    if (state.isTimetableSheetOpen && timetable != null) {
        TimetableBottomSheet(
            timetable = timetable,
            line = static?.line,
            onDismiss = { onEvent(LineDetailEvent.DismissTimetable) }
        )
    }

    // 乘车码选择（只在「每次询问」时出现）
    if (state.isTransitCodeSheetOpen) {
        TransitCodeBottomSheet(
            onDismiss = { onEvent(LineDetailEvent.DismissTransitCodeSheet) },
            onSelectProvider = { provider, saveAsDefault ->
                onEvent(LineDetailEvent.PickTransitCode(provider, saveAsDefault))
            }
        )
    }

    // 换分组
    if (state.isGroupPickerOpen) {
        FavoriteGroupPickerSheet(
            groups = state.favoriteGroups,
            currentGroupId = state.favoriteGroupId,
            onPick = { onEvent(LineDetailEvent.MoveToGroup(it)) },
            onDismiss = { onEvent(LineDetailEvent.DismissGroupPicker) }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LineTopBar(
    title: String,
    source: DataSourceType?,
    subtitle: String,
    isFavorite: Boolean,
    actionsEnabled: Boolean,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    TopAppBar(
        title = {
            Column {
                val titleText = if (source != null) "$title · ${source.displayName}" else title
                Text(
                    text = titleText,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(imageVector = vectorResource(Res.drawable.ic_back), contentDescription = "返回")
            }
        },
        actions = {
            IconButton(onClick = onToggleFavorite, enabled = actionsEnabled) {
                Icon(
                    imageVector = vectorResource(if (isFavorite) Res.drawable.ic_star_filled else Res.drawable.ic_star),
                    contentDescription = if (isFavorite) "取消收藏" else "收藏",
                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
    )
}

/** 运营概览卡：起终点 + 右上三枚纯图标控制簇（定位车辆/回本站、切横/竖向站牌、换向）+ 三栏运营信息 */
@Composable
private fun OperatingOverviewCard(
    static: LineStatic,
    live: LineLive?,
    isHorizontalRail: Boolean,
    isOnBoard: Boolean,
    hasLocateBus: Boolean,
    focusingBus: Boolean,
    swapRotationTarget: Float,
    onToggleLocate: () -> Unit,
    onToggleRailOrientation: () -> Unit,
    onSwitchDirection: () -> Unit,
    onOpenTimetable: () -> Unit
) {
    val line = static.line
    val colors = TrackrTheme.colors
    val activeAccent = if (isOnBoard) colors.rail else colors.go
    val activeTint = if (isOnBoard) colors.railContainer else colors.goContainer
    val nextDep = live?.nextDepartureFromStart?.takeIf { it.isNotBlank() } ?: live?.fallbackNextDeparture
    val swapRotation by animateFloatAsState(
        targetValue = swapRotationTarget,
        animationSpec = expressiveRotateSpringSpec(),
        label = "swap_dir_rotation"
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${line.startStop} 至 ${line.endStop}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 1. 定位车辆 / 回本站（纯图标单钮）
                    val locateEnabled = hasLocateBus || focusingBus
                    val locateBg = if (focusingBus) activeTint else MaterialTheme.colorScheme.surfaceVariant
                    val locateFg = when {
                        focusingBus -> activeAccent
                        locateEnabled -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)
                    }
                    Surface(
                        onClick = onToggleLocate,
                        enabled = locateEnabled,
                        shape = RoundedCornerShape(10.dp),
                        color = locateBg,
                        contentColor = locateFg,
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("overview_locate_bus_btn")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = vectorResource(if (focusingBus) Res.drawable.ic_stop_pin else Res.drawable.ic_my_location),
                                contentDescription = if (focusingBus) "回到当前站" else "定位最近车辆",
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }

                    // 2. 横向 / 竖向站牌切换（纯图标单钮）
                    Surface(
                        onClick = onToggleRailOrientation,
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("overview_rail_orient_btn")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = vectorResource(
                                    if (isHorizontalRail) Res.drawable.ic_rail_vertical else Res.drawable.ic_rail_horizontal
                                ),
                                contentDescription = if (isHorizontalRail) "切换为竖向站牌" else "切换为横向站牌",
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }

                    // 3. 换向（纯图标）
                    if (static.reverseDirection != null) {
                        Surface(
                            onClick = onSwitchDirection,
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .size(34.dp)
                                .testTag("overview_swap_dir_btn")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = vectorResource(Res.drawable.ic_swap),
                                    contentDescription = "换向",
                                    modifier = Modifier
                                        .size(17.dp)
                                        .graphicsLayer { rotationZ = swapRotation }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1.1f)) {
                    Text(text = "首末班", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${line.firstTime.ifEmpty { "—" }} - ${line.lastTime.ifEmpty { "—" }}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Column(modifier = Modifier.weight(0.9f)) {
                    Text(text = "票价", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = line.price.ifBlank { "—" },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpenTimetable),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(text = "始发时刻表", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (!nextDep.isNullOrBlank()) "下一班 $nextDep" else "查看时刻表",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = TrackrTheme.colors.go
                    )
                }
            }
        }
    }
}

/** 通勤焦点卡：随「候车（信号绿）」/「乘车（搪瓷蓝）」自适应配色 + 快捷震动规则胶囊 */
@Composable
private fun CommuterFocusCard(
    state: LineDetailUiState,
    static: LineStatic,
    live: LineLive?,
    onPickStop: () -> Unit,
    onSelectAlertRule: (minutes: Int, stops: Int) -> Unit
) {
    val colors = TrackrTheme.colors
    val isOnBoard = state.isOnBoardThisLine
    val selectedStop = state.selectedStop
    val currentOrder = selectedStop?.order ?: 1
    val buses = live?.buses.orEmpty()

    val focusBus = remember(buses, currentOrder, isOnBoard, state.trackingSession.lockedBusId) {
        if (isOnBoard && !state.trackingSession.lockedBusId.isNullOrBlank()) {
            buses.find { it.busId == state.trackingSession.lockedBusId }
                ?: ArrivalText.nearestBus(currentOrder, buses)
        } else {
            ArrivalText.nearestBus(currentOrder, buses)
        }
    }

    val nowTime = remember(live?.updatedAtMillis) { live?.let { ArrivalText.localTimeOf(it.updatedAtMillis) } }
    val arrivalState = remember(static, live, currentOrder, nowTime, focusBus, isOnBoard) {
        when {
            live == null -> ArrivalState.Loading
            isOnBoard && focusBus != null -> ArrivalText.stateForBus(currentOrder, focusBus)
            else -> ArrivalText.stateFor(
                targetOrder = currentOrder,
                buses = live.buses,
                operatingState = live.operatingState,
                startStop = static.line.startStop,
                firstTime = static.line.firstTime,
                lastTime = static.line.lastTime,
                nextDeparture = live.nextDepartureFromStart?.takeIf { it.isNotBlank() } ?: live.fallbackNextDeparture,
                statusDescription = live.statusDescription,
                now = nowTime
            )
        }
    }
    val arrival = remember(arrivalState, static.line.name, selectedStop?.name) {
        ArrivalText.format(arrivalState, lineName = static.line.name, stopName = selectedStop?.name.orEmpty())
    }

    val followingText = remember(buses, currentOrder, focusBus, arrivalState, isOnBoard) {
        if (isOnBoard || arrivalState !is ArrivalState.OnTheWay || focusBus == null) {
            null
        } else {
            ArrivalText.nearestBus(currentOrder, buses - focusBus)?.let { followingBusText(currentOrder, it) }
        }
    }

    val cardBg = if (isOnBoard) colors.railContainer else MaterialTheme.colorScheme.surface
    val cardBorder = if (isOnBoard) BorderStroke(1.dp, colors.rail.copy(alpha = 0.45f)) else null
    val primaryAccent = if (isOnBoard) colors.rail else arrivalToneColor(arrival.tone)
    val lockedPlate = state.trackingSession.currentBusPlate.ifBlank { focusBus?.friendlyPlate.orEmpty() }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cardBg,
        border = cardBorder,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(15.dp)) {
            // 顶行：锁定车牌 + 候车/下车站 + 第 N 站
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isOnBoard) {
                    val headerText = buildString {
                        if (lockedPlate.isNotBlank()) append("已锁 $lockedPlate · ")
                        append("下车站：${selectedStop?.name ?: "选择下车站"}")
                    }
                    Text(
                        text = headerText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onRailContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onPickStop)
                    )
                } else {
                    Surface(
                        onClick = onPickStop,
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = selectedStop?.let { "候车站：${it.name}" } ?: "选择候车站",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = vectorResource(Res.drawable.ic_arrow_drop_down),
                                contentDescription = "换站",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                }
                if (selectedStop != null) {
                    Text(
                        text = "第 ${selectedStop.order} 站",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (isOnBoard) colors.onRailContainer.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 无车时的始发站和运营时段可能很长，单独占一行，给下一班发车时间留足空间。
            if (focusBus == null) {
                Text(
                    text = arrival.value,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = primaryAccent
                )
                if (arrival.detail.isNotBlank()) {
                    Text(
                        text = arrival.detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = arrival.value,
                            style = if (arrival.unit != null) MaterialTheme.typography.eta else MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Black),
                            color = primaryAccent,
                            maxLines = 1
                        )
                        val unit = arrival.unit
                        if (unit != null) {
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = unit,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = primaryAccent,
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        val stopsLeft = (currentOrder - focusBus.order).coerceAtLeast(0)
                        val rawDist = focusBus.distanceToTargetMeters
                        val validDist = when {
                            focusBus.isArrived -> null
                            stopsLeft == 0 && rawDist != null && rawDist > 2000 -> null
                            else -> rawDist
                        }
                        val distText = RouteProjectionMath.formatDistanceText(validDist)
                        val stopsLabel = when {
                            stopsLeft == 0 && focusBus.isArrived -> "已到站"
                            stopsLeft == 0 -> "即将进站"
                            else -> "还有 $stopsLeft 站"
                        }
                        val metricLine1 = listOfNotNull(
                            stopsLabel,
                            distText.takeIf { it.isNotBlank() }
                        ).joinToString(" · ")
                        Text(
                            text = metricLine1,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isOnBoard) colors.onRailContainer else MaterialTheme.colorScheme.onSurface
                        )
                        val metricLine2 = listOfNotNull(
                            if (focusBus.isArrived) "停靠在站" else "在途行驶",
                            focusBus.speedKmh.takeIf { it > 0 }?.let { "${it.toInt()} km/h" },
                            focusBus.expectedArrivalTimeText?.takeIf { it.isNotBlank() }?.let { "$it 到" }
                        ).joinToString(" · ")
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = metricLine2,
                            fontSize = 12.sp,
                            color = if (isOnBoard) colors.onRailContainer.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (!isOnBoard && focusBus != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PlateBadge(plateOrFleetNo = focusBus.friendlyPlate)
                    if (focusBus.capacityLevel in 0..2) {
                        CrowdingGauge(capacityLevel = focusBus.capacityLevel, showLabel = true)
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    if (!followingText.isNullOrBlank()) {
                        Text(
                            text = followingText,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            val activeMins = state.activeAlertBeforeMinutes
            val activeStops = state.activeAlertThresholdStops
            val options = listOf(
                Triple("1 分钟", 1, 1),
                Triple("2 分钟", 2, 1),
                Triple("1 站", 0, 1),
                Triple("2 站", 0, 2)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isOnBoard) "下车提醒" else "候车提醒",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                options.forEach { (label, mins, stops) ->
                    val selected = if (mins > 0) {
                        activeMins == mins
                    } else {
                        activeMins == 0 && activeStops == stops
                    }
                    val pillBg = when {
                        selected && isOnBoard -> colors.rail
                        selected -> colors.go
                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
                    }
                    val pillFg = when {
                        !selected -> MaterialTheme.colorScheme.onSurfaceVariant
                        isOnBoard -> MaterialTheme.colorScheme.onTertiary
                        else -> MaterialTheme.colorScheme.onPrimary
                    }
                    Surface(
                        onClick = { onSelectAlertRule(mins, stops) },
                        shape = RoundedCornerShape(10.dp),
                        color = pillBg
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = pillFg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

/** 三栏分段切换条：实时走向条 | 全线车辆 (N) | 线路轨迹 */
@Composable
private fun LineSubTabBar(
    activeTab: LineContentTab,
    busCount: Int,
    onSelectTab: (LineContentTab) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val tabs = listOf(
                LineContentTab.RAIL to "沿途站点",
                LineContentTab.BUSES to "车辆 ($busCount)",
                LineContentTab.TRACK to "线路地图"
            )
            tabs.forEach { (tab, label) ->
                val selected = tab == activeTab
                Surface(
                    onClick = { onSelectTab(tab) },
                    shape = RoundedCornerShape(9.dp),
                    color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                    shadowElevation = if (selected) 1.dp else 0.dp,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(text: String, onRetry: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = text,
                color = MaterialTheme.colorScheme.onErrorContainer,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onRetry) {
                Text(text = "重试", color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun rememberLineDetail(static: LineStatic, live: LineLive?): BusLineDetail = remember(static, live) {
    BusLineDetail(
        line = static.line,
        reverseDirection = static.reverseDirection,
        stops = static.stops,
        buses = live?.buses.orEmpty(),
        operatingState = live?.operatingState ?: LineOperatingState.RUNNING,
        statusDescription = live?.statusDescription.orEmpty(),
        nextDepartureFromStart = live?.nextDepartureFromStart,
        updatedAtMillis = live?.updatedAtMillis ?: 0L
    )
}

/** 底部通勤动作栏：严格匹配日常通勤流（预约等车 → 我上车了 → 下车提醒 + 已下车） */
@Composable
private fun LineCommuterBottomBar(
    state: LineDetailUiState,
    canTrack: Boolean,
    onReserveWait: () -> Unit,
    onBoard: () -> Unit,
    onStop: () -> Unit,
    onScrollToRail: () -> Unit,
    onOpenTransitCode: () -> Unit
) {
    val colors = TrackrTheme.colors
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when {
                state.isOnBoardThisLine -> {
                    val stopName = state.selectedStop?.name ?: state.trackingSession.targetStopName
                    val ruleText = if (state.activeAlertBeforeMinutes > 0) {
                        "下车前 ${state.activeAlertBeforeMinutes} 分钟震动"
                    } else {
                        "提前 ${state.activeAlertThresholdStops} 站震动"
                    }
                    Button(
                        onClick = onScrollToRail,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.rail,
                            contentColor = MaterialTheme.colorScheme.onTertiary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Text(
                            text = "下车提醒：$stopName（$ruleText）",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledTonalButton(
                        onClick = onStop,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Text(text = "已下车", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }

                state.isWaitingThisLine -> {
                    Button(
                        onClick = onBoard,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.rail,
                            contentColor = MaterialTheme.colorScheme.onTertiary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Text(text = "我上车了 · 设下车提醒", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onStop,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Text(text = "结束", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    FilledTonalIconButton(
                        onClick = onOpenTransitCode,
                        shape = CircleShape,
                        modifier = Modifier.size(50.dp)
                    ) {
                        Icon(
                            imageVector = vectorResource(Res.drawable.ic_qr_code),
                            contentDescription = "乘车码",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                else -> {
                    Button(
                        onClick = onReserveWait,
                        enabled = canTrack,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.go,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Icon(
                            imageVector = vectorResource(Res.drawable.ic_play),
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = "预约等车", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    FilledTonalButton(
                        onClick = onBoard,
                        enabled = canTrack,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.railContainer,
                            contentColor = colors.onRailContainer
                        ),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Text(text = "我已上车", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    FilledTonalIconButton(
                        onClick = onOpenTransitCode,
                        shape = CircleShape,
                        modifier = Modifier.size(50.dp)
                    ) {
                        Icon(
                            imageVector = vectorResource(Res.drawable.ic_qr_code),
                            contentDescription = "乘车码",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}
