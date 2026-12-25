package com.trackr.ui.screens.linedetail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.data.local.LineStopsCache
import com.trackr.core.data.local.NoLineStopsCache
import com.trackr.core.data.repository.FavoritesRepository
import com.trackr.core.data.repository.RealtimeRepository
import com.trackr.core.data.repository.SettingsRepository
import com.trackr.core.data.repository.TrackingRepository
import com.trackr.core.domain.math.RouteProjectionMath
import com.trackr.core.domain.platform.ProcessMonotonicClock
import com.trackr.core.domain.platform.TrackingController
import com.trackr.core.model.BusLineDetail
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.BusStop
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.FavoriteGroup
import com.trackr.core.model.FavoriteItem
import com.trackr.core.model.FavoriteStationLine
import com.trackr.core.model.LegPhase
import com.trackr.core.model.LineOperatingState
import com.trackr.core.model.LineTimetable
import com.trackr.core.model.LiveBus
import com.trackr.core.model.ScheduledReminder
import com.trackr.core.model.TrackPoint
import com.trackr.core.model.TrackingSessionState
import com.trackr.core.model.TrackingTarget
import com.trackr.core.model.TransitCodeProvider
import com.trackr.data.repository.IScheduledReminderRepository
import com.trackr.ui.util.FixedDelayPollingStrategy
import com.trackr.ui.util.PollingCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.decrementAndFetch
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * 主卡的三种内容
 */
enum class PanelMode {
    STATION_CARD, // 站点到站
    BUS_LIST,     // 到本站的全部车辆
    BUS_FOLLOW    // 单车跟随
}

/**
 * 线路详情主体三标签（v4 站牌仪表台）：实时走向条 / 全线车辆 / 线路轨迹（方案 B 栅格底图）
 */
enum class LineContentTab {
    RAIL,
    BUSES,
    TRACK
}

/**
 * 几乎不变的部分（重构计划 §4.4「状态按变化频率拆」）：线路、反向线路、站表。
 * 内容没变时沿用旧实例，头部和走向条的站序不跟着轮询重组。
 */
data class LineStatic(
    val line: BusLineDirection,
    val reverseDirection: BusLineDirection?,
    val stops: List<BusStop>
)

/**
 * 每 10 秒变的部分：车辆、运营状态、下一班。
 * @param fallbackNextDeparture 实时接口没给下一班时，从时刻表补的下一班始发时间（HH:mm）
 */
data class LineLive(
    val buses: List<LiveBus>,
    val operatingState: LineOperatingState = LineOperatingState.RUNNING,
    val statusDescription: String = "",
    val nextDepartureFromStart: String? = null,
    val updatedAtMillis: Long = 0L,
    val fallbackNextDeparture: String? = null
)

/**
 * 一次性提示（提示条），页面显示后调 [LineDetailViewModel.onMessageShown]。
 * @param action 提示条上的按钮；null = 没有按钮
 */
data class LineUserMessage(
    val id: Long,
    val text: String,
    val action: Action? = null
) {
    enum class Action(val label: String) {
        /** 「换分组」：打开分组选择 */
        CHANGE_GROUP("换分组")
    }
}

/**
 * 线路详情页 UI 状态。高频部分只在 [live] 里。
 */
data class LineDetailUiState(
    /** 进页面时带来的线路名（数据回来前顶栏先显示它） */
    val lineNameHint: String = "",
    /** 第一次网络请求还没回来 */
    val isLoading: Boolean = true,
    /** 有请求在进行（轮询、选站、手动刷新）；不用来画下拉圈 */
    val isRefreshing: Boolean = false,
    /** 用户下拉触发的刷新还没完成（只有它画下拉圈） */
    val isPullRefreshing: Boolean = false,
    val static: LineStatic? = null,
    val live: LineLive? = null,
    val selectedStop: BusStop? = null,
    val panelMode: PanelMode = PanelMode.STATION_CARD,
    val activeTab: LineContentTab = LineContentTab.RAIL,
    /** 站牌排列方向：true = 横向实体站牌，false = 竖向列表（持久化到 SettingsRepository） */
    val isHorizontalRail: Boolean = false,
    val followedBusId: String? = null,
    /** 点击车辆打开的遥测详情弹层对应的 busId */
    val inspectedBusId: String? = null,
    /** 按需拉取的线路轨迹点集（WGS-84，公交e出行 /GetXL/LineJDWD；空时地图用站点经纬度兜底） */
    val trackPoints: List<TrackPoint> = emptyList(),
    val isLoadingTrack: Boolean = false,
    val timetable: LineTimetable? = null,
    val isTimetableSheetOpen: Boolean = false,
    val errorMessage: String? = null,
    val isFavorite: Boolean = false,
    /** 提前几站震动预警兜底 */
    val alertThresholdStops: Int = 2,
    /** 提前几分钟震动预警（0 = 仅按站数，>0 = 分钟优先） */
    val alertBeforeMinutes: Int = 1,
    val defaultAlightAlertMinutes: Int = 1,
    val defaultWaitAlertMinutes: Int = 2,
    /** 收藏分组（「换分组」弹层用） */
    val favoriteGroups: List<FavoriteGroup> = emptyList(),
    /** 当前「线路 + 候车站」收藏所在分组；null = 不分组或没收藏 */
    val favoriteGroupId: String? = null,
    val isGroupPickerOpen: Boolean = false,
    val isReminderDialogOpen: Boolean = false,
    val preferredTransitCodeProvider: TransitCodeProvider = TransitCodeProvider.ASK_ALWAYS,
    val isTransitCodeSheetOpen: Boolean = false,
    /** 当前追踪会话（页面据此判断「本站是否正在追踪」） */
    val trackingSession: TrackingSessionState = TrackingSessionState(),
    val userMessages: List<LineUserMessage> = emptyList()
) {
    /** 正在追踪的就是这条线（等车或乘车中） */
    val isTrackingThisLine: Boolean
        get() = trackingSession.isActive &&
            static != null &&
            trackingSession.lineId == static.line.lineId

    /** 正在乘车中（已锁车 + 下车提醒模式） */
    val isOnBoardThisLine: Boolean
        get() = isTrackingThisLine && trackingSession.legPhase == LegPhase.ON_BOARD

    /** 正在候车追踪这条线 */
    val isWaitingThisLine: Boolean
        get() = isTrackingThisLine && trackingSession.legPhase != LegPhase.ON_BOARD

    /** 正在追踪的就是这条线的这个候车站 */
    val isTrackingThisStop: Boolean
        get() = isTrackingThisLine &&
            trackingSession.targetOrder == selectedStop?.order

    /** 当前生效的分钟震动阈值 */
    val activeAlertBeforeMinutes: Int
        get() = if (isTrackingThisLine) trackingSession.alertBeforeMinutes else alertBeforeMinutes

    /** 当前生效的站数震动阈值 */
    val activeAlertThresholdStops: Int
        get() = if (isTrackingThisLine) trackingSession.alertThresholdStops else alertThresholdStops
}

/**
 * 线路详情 ViewModel：
 * 站表先读磁盘缓存再等网络；每 10 秒轮询（只在页面 RESUMED 时）；选站后按该站拿精确 ETA；单车跟随；换向找同名站；
 * ☆ 一点即收藏（提示条可「换分组」）；定时提醒；追踪本站。
 */
@OptIn(ExperimentalAtomicApi::class)
class LineDetailViewModel(
    val cityId: String,
    initialLineId: String,
    private val initialTargetOrder: Int? = null,
    private val initialStationId: String? = null,
    private val initialSource: DataSourceType = if (initialLineId.startsWith("mg:")) DataSourceType.MYGOLBS else DataSourceType.CHELAILE,
    private val lineNameHint: String = "",
    private val settings: SettingsRepository,
    private val favorites: FavoritesRepository,
    private val realtime: RealtimeRepository,
    /** 定时提醒仓库（顶栏时钟 → 定时提醒弹窗保存用） */
    private val reminderRepository: IScheduledReminderRepository,
    /** 追踪会话（页面据此判断「本站是否正在追踪」） */
    private val trackingRepository: TrackingRepository,
    /** 追踪命令入口（开始 / 结束追踪本站） */
    private val trackingController: TrackingController,
    /** 线路站表磁盘缓存（只用来先显示，§2.4） */
    private val lineStopsCache: LineStopsCache = NoLineStopsCache,
    private val enableAutoPolling: Boolean = true,
    private val nowHHmm: () -> String = { shanghaiNowHHmm() },
    /** 单调时钟（毫秒），用于判断恢复页面时数据是否过期；测试可注入 */
    private val clockMillis: () -> Long = { ProcessMonotonicClock.elapsedMillis() }
) : ViewModel() {

    private val _uiState = MutableStateFlow(LineDetailUiState(lineNameHint = lineNameHint))
    val uiState: StateFlow<LineDetailUiState> = _uiState.asStateFlow()

    private var currentLineId: String = initialLineId
    private var currentSource: DataSourceType = initialSource

    /** 最近一次成功拿到的整份数据（换向、收藏、时刻表要用） */
    @Volatile
    private var currentDetail: BusLineDetail? = null

    /** 用户自己点过站：初次请求晚回来时不再改成默认候车站 */
    @Volatile
    private var userPickedStop = false

    /** 最近一次写进磁盘缓存的站表，没变就不重复写 */
    @Volatile
    private var lastCachedStatic: LineStatic? = null

    /** 进行中的线路请求数（含手动刷新、选站、轮询） */
    private val activeLoads = AtomicInt(0)

    // 收藏线路可能命中内存缓存，首次加载会在 init 返回前同步查询下一班。
    private val timetableCache = mutableMapOf<String, LineTimetable>()

    private val lastMessageId = AtomicLong(0L)

    /** 最近一次发起刷新的时刻（[clockMillis]），null 表示尚未请求过 */
    @Volatile
    private var lastRefreshAtMillis: Long? = null

    // C1：不再每秒倒计时，固定 10 秒一轮；手动刷新 / 选站后用 restart() 从现在起重新计时（e683286）
    internal val pollingCoordinator = PollingCoordinator(
        scope = viewModelScope,
        strategy = FixedDelayPollingStrategy(delayMs = POLL_INTERVAL_SECONDS * 1000L),
        initialEnabled = enableAutoPolling
    ) {
        // 直接在轮询协程内挂起执行：暂停轮询时请求随之取消；上一轮未完成就跳过
        if (activeLoads.load() == 0) {
            fetchLineDetail(isInitial = false)
        }
    }

    /** 当前是否有线路请求在进行（测试用） */
    internal val isLoadInFlight: Boolean
        get() = activeLoads.load() > 0

    val isPollingActive: Boolean
        get() = pollingCoordinator.isPollingActive

    /** 当前追踪会话 */
    val activeTrackingSession: StateFlow<TrackingSessionState> = trackingRepository.legState

    init {
        viewModelScope.launch {
            favorites.favorites.collectLatest { checkFavoriteState(it) }
        }
        viewModelScope.launch {
            favorites.favoriteItems.collectLatest { refreshFavoriteGroup(it) }
        }
        viewModelScope.launch {
            favorites.favoriteGroups.collectLatest { groups ->
                _uiState.update { it.copy(favoriteGroups = groups) }
            }
        }
        viewModelScope.launch {
            settings.preferredTransitCodeProvider.collectLatest { provider ->
                _uiState.update { it.copy(preferredTransitCodeProvider = provider) }
            }
        }
        viewModelScope.launch {
            trackingRepository.legState.collectLatest { session ->
                _uiState.update { it.copy(trackingSession = session) }
            }
        }
        viewModelScope.launch {
            settings.alightAlertMinutes.collectLatest { mins ->
                _uiState.update { it.copy(defaultAlightAlertMinutes = mins) }
            }
        }
        viewModelScope.launch {
            settings.waitAlertMinutes.collectLatest { mins ->
                _uiState.update { state ->
                    state.copy(
                        defaultWaitAlertMinutes = mins,
                        alertBeforeMinutes = if (!state.isTrackingThisLine) mins else state.alertBeforeMinutes
                    )
                }
            }
        }
        viewModelScope.launch {
            settings.alertThresholdStops.collectLatest { stops ->
                _uiState.update { state ->
                    state.copy(
                        alertThresholdStops = if (!state.isTrackingThisLine) stops else state.alertThresholdStops
                    )
                }
            }
        }
        viewModelScope.launch {
            settings.isHorizontalRail.collectLatest { horizontal ->
                _uiState.update { it.copy(isHorizontalRail = horizontal) }
            }
        }

        // 站表先读磁盘缓存：网络还没回来时先画站序（只用来先显示，不挡请求）
        viewModelScope.launch { showCachedStops() }

        loadLineDetail(isInitial = true)
    }

    private suspend fun showCachedStops() {
        val city = settings.selectedCity.value
        val key = LineStopsCache.keyOf(currentSource, city.cityId, city.mygolbsCityCode.orEmpty(), currentLineId)
        val cached = lineStopsCache.read(key) ?: return
        val static = LineStatic(cached.line, cached.reverseDirection, cached.stops)
        lastCachedStatic = static
        _uiState.update { state ->
            if (state.static != null) {
                state
            } else {
                state.copy(
                    static = static,
                    selectedStop = state.selectedStop
                        ?: initialTargetOrder?.takeIf { it > 0 }?.let { order -> cached.stops.find { it.order == order } }
                )
            }
        }
        checkFavoriteState(favorites.favorites.value)
    }

    /**
     * 开始追踪 [line] 上的 [targetStop]（替换掉正在进行的追踪）。
     * @return 是否启动成功（后台不允许启动前台服务时为 false）
     */
    fun startTracking(
        line: BusLineDirection,
        targetStop: BusStop,
        totalStops: Int,
        alertThresholdStops: Int,
        alertBeforeMinutes: Int = _uiState.value.alertBeforeMinutes
    ): Boolean = trackingController.start(
        TrackingTarget.SingleLine(
            cityId = cityId,
            lineId = line.lineId,
            lineName = line.name,
            lineNo = line.lineNo,
            endStopName = line.endStop,
            targetStopId = targetStop.stopId,
            targetStopName = targetStop.name,
            targetOrder = targetStop.order,
            totalStops = totalStops,
            alertThresholdStops = alertThresholdStops,
            alertBeforeMinutes = alertBeforeMinutes,
            source = line.source,
            mygolbsCityCode = line.mygolbsCityCode,
            direction = line.direction
        )
    )

    /**
     * 预约等车（追踪当前候车站）。按当前选中的分钟/站数震动规则触发。
     */
    fun startTrackingSelectedStop(): Boolean {
        val state = _uiState.value
        val static = state.static ?: return false
        val stop = state.selectedStop ?: return false
        val ok = startTracking(
            line = static.line,
            targetStop = stop,
            totalStops = static.stops.size,
            alertThresholdStops = state.alertThresholdStops,
            alertBeforeMinutes = state.alertBeforeMinutes
        )
        if (ok) {
            val rule = if (state.alertBeforeMinutes > 0) {
                "提前 ${state.alertBeforeMinutes} 分钟震动"
            } else {
                "提前 ${state.alertThresholdStops} 站震动"
            }
            postMessage("已预约等车：${stop.name}（$rule）")
        }
        return ok
    }

    /**
     * 我上车了：锁车并切入「下车提醒」模式（默认取设置里的下车前 N 分钟震动，默认选前方 2 站或终点站，随时可在走向条点选下车站）。
     */
    fun confirmBoardedOnLine(preferredBus: LiveBus? = null): Boolean {
        val state = _uiState.value
        val static = state.static ?: return false
        val stops = static.stops
        if (stops.isEmpty()) return false
        val boardStop = state.selectedStop ?: stops.first()
        val buses = state.live?.buses.orEmpty()
        val pickedBus = preferredBus
            ?: state.followedBusId?.let { id -> buses.find { it.busId == id } }
            ?: buses.filter { it.order in (boardStop.order - 1)..(boardStop.order + 1) }
                .minByOrNull { kotlin.math.abs(it.order - boardStop.order) }
            ?: buses.filter { it.order <= boardStop.order }.maxByOrNull { it.order + it.segmentProgress }
            ?: buses.firstOrNull()

        val alightStop = stops.firstOrNull { it.order == (boardStop.order + 2).coerceAtMost(stops.last().order) }
            ?: stops.last()
        val alightMins = state.defaultAlightAlertMinutes
        val fallbackStops = settings.alertThresholdStops.value

        val started = if (state.isWaitingThisLine) {
            trackingController.boardSingleLine(
                alightStopId = alightStop.stopId,
                alightStopName = alightStop.name,
                alightOrder = alightStop.order,
                lockedBusId = pickedBus?.busId,
                lockedBusPlate = pickedBus?.friendlyPlate.orEmpty(),
                alertBeforeMinutes = alightMins,
                alertThresholdStops = fallbackStops
            )
            true
        } else {
            trackingController.start(
                TrackingTarget.SingleLine(
                    cityId = cityId,
                    lineId = static.line.lineId,
                    lineName = static.line.name,
                    lineNo = static.line.lineNo,
                    endStopName = static.line.endStop,
                    targetStopId = alightStop.stopId,
                    targetStopName = alightStop.name,
                    targetOrder = alightStop.order,
                    totalStops = stops.size,
                    alertThresholdStops = fallbackStops,
                    alertBeforeMinutes = alightMins,
                    source = static.line.source,
                    mygolbsCityCode = static.line.mygolbsCityCode,
                    direction = static.line.direction,
                    initialPhase = LegPhase.ON_BOARD,
                    boardStopOrder = boardStop.order,
                    boardStopName = boardStop.name,
                    lockedBusId = pickedBus?.busId,
                    lockedBusPlate = pickedBus?.friendlyPlate.orEmpty()
                )
            )
        }

        if (started) {
            userPickedStop = true
            _uiState.update {
                it.copy(
                    selectedStop = alightStop,
                    alertBeforeMinutes = alightMins,
                    alertThresholdStops = fallbackStops,
                    inspectedBusId = null
                )
            }
            val rule = if (alightMins > 0) "下车前 $alightMins 分钟震动" else "提前 $fallbackStops 站震动"
            postMessage("已上车，下车站：${alightStop.name}（$rule）")
            pollingCoordinator.restart()
            loadLineDetail(isInitial = false, targetOrderOverride = alightStop.order)
        }
        return started
    }

    /** 快捷切换震动提醒规则（分钟优先 / 站数模式），正在追踪时即时生效 */
    fun selectAlertRule(minutes: Int, stops: Int) {
        val clampedMins = minutes.coerceIn(0, 15)
        val clampedStops = stops.coerceIn(1, 5)
        _uiState.update {
            it.copy(
                alertBeforeMinutes = clampedMins,
                alertThresholdStops = clampedStops
            )
        }
        if (_uiState.value.isTrackingThisLine) {
            trackingController.updateAlertRule(clampedMins, clampedStops)
            val label = if (clampedMins > 0) "前 $clampedMins 分钟震动" else "提前 $clampedStops 站震动"
            postMessage("已切换为$label")
        }
    }

    /** 旧版线路页「提前 N 站」chips */
    fun setAlertThreshold(threshold: Int) {
        selectAlertRule(minutes = 0, stops = threshold)
    }

    /** 切换主体三标签（实时走向条 / 全线车辆 / 线路轨迹） */
    fun selectTab(tab: LineContentTab) {
        _uiState.update {
            it.copy(
                activeTab = tab,
                panelMode = if (tab == LineContentTab.RAIL) PanelMode.STATION_CARD else it.panelMode
            )
        }
        if (tab == LineContentTab.TRACK) {
            loadLineTrackIfNeeded()
        }
    }

    /** 打开车辆遥测详情弹层 */
    fun inspectBus(bus: LiveBus) {
        _uiState.update { it.copy(inspectedBusId = bus.busId) }
    }

    fun dismissBusInspector() {
        _uiState.update { it.copy(inspectedBusId = null) }
    }

    private var loadedTrackLineId: String? = null

    private fun loadLineTrackIfNeeded() {
        val static = _uiState.value.static ?: return
        val lineId = static.line.lineId
        if (loadedTrackLineId == lineId && _uiState.value.trackPoints.isNotEmpty()) return
        if (_uiState.value.isLoadingTrack) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingTrack = true) }
            val pts = realtime.getLineTrack(settings.selectedCity.value, static.line).getOrDefault(emptyList())
            if (_uiState.value.static?.line?.lineId == lineId) {
                loadedTrackLineId = lineId
                _uiState.update { it.copy(trackPoints = pts, isLoadingTrack = false) }
            } else {
                _uiState.update { it.copy(isLoadingTrack = false) }
            }
        }
    }

    /** 结束追踪 */
    fun stopTracking() {
        trackingController.stopTracking()
    }

    /** 当前所选城市名（保存定时提醒时写进提醒） */
    fun selectedCityName(): String = settings.selectedCity.value.cityName

    /**
     * 加载当前线路详情与实时车辆（在 viewModelScope 中发起）
     */
    fun loadLineDetail(isInitial: Boolean = false, targetOrderOverride: Int? = null) {
        viewModelScope.launch {
            fetchLineDetail(isInitial = isInitial, targetOrderOverride = targetOrderOverride)
        }
    }

    /**
     * 挂起执行一次线路详情请求并更新 UI 状态
     */
    private suspend fun fetchLineDetail(isInitial: Boolean = false, targetOrderOverride: Int? = null) {
        activeLoads.incrementAndFetch()
        lastRefreshAtMillis = clockMillis()
        try {
            if (isInitial) {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            } else {
                _uiState.update { it.copy(isRefreshing = true, errorMessage = null) }
            }

            val currentCity = settings.selectedCity.value
            val targetOrder = targetOrderOverride
                ?: _uiState.value.selectedStop?.order
                ?: initialTargetOrder

            val result = realtime.getLineDetail(
                city = currentCity,
                lineId = currentLineId,
                targetOrder = targetOrder,
                stationId = initialStationId,
                source = currentSource,
                lineNameHint = lineNameHint
            )

            result.onSuccess { detail ->
                val selected = _uiState.value.selectedStop
                // 初次加载或无选中站时，计算默认选中的候车站（首车前面一站）；用户已经在缓存的站表上点过站就保留
                val targetStop = if (selected == null || (isInitial && !userPickedStop)) {
                    if (initialTargetOrder != null && initialTargetOrder > 0) {
                        detail.stops.find { it.order == initialTargetOrder } ?: calculateDefaultStop(detail)
                    } else {
                        calculateDefaultStop(detail)
                    }
                } else {
                    detail.stops.find { it.order == selected.order } ?: calculateDefaultStop(detail)
                }

                applyDetail(detail, targetStop)

                refreshFallbackNextDeparture(detail, targetStop)

                // 初次加载未指定候车站时，需要再按默认候车站请求一次才能拿到到该站的精确 ETA；
                // 在同一协程内顺序执行并重新计时，避免轮询紧接着再发一次
                if (isInitial && targetStop != null && targetOrder == null) {
                    pollingCoordinator.restart()
                    fetchLineDetail(isInitial = false, targetOrderOverride = targetStop.order)
                }
            }.onFailure { ex ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = "获取实时公交数据失败，请检查网络后重试"
                    )
                }
            }
        } catch (ce: CancellationException) {
            // 轮询暂停等取消场景：复位加载指示，不显示错误
            _uiState.update { it.copy(isLoading = false, isRefreshing = false) }
            throw ce
        } finally {
            activeLoads.decrementAndFetch()
        }
    }

    /** 把一份新数据拆成静态 / 实时两半写进状态；静态没变就沿用旧实例 */
    private fun applyDetail(detail: BusLineDetail, targetStop: BusStop?) {
        currentDetail = detail
        val newStatic = LineStatic(detail.line, detail.reverseDirection, detail.stops)
        _uiState.update {
            val static = if (it.static == newStatic) it.static else newStatic
            val live = LineLive(
                buses = detail.buses,
                operatingState = detail.operatingState,
                statusDescription = detail.statusDescription,
                nextDepartureFromStart = detail.nextDepartureFromStart,
                updatedAtMillis = detail.updatedAtMillis,
                fallbackNextDeparture = it.live?.fallbackNextDeparture?.takeIf { _ -> it.static?.line?.lineId == detail.line.lineId }
            )
            it.copy(
                isLoading = false,
                isRefreshing = false,
                static = static,
                live = if (it.live == live) it.live else live,
                selectedStop = targetStop,
                errorMessage = null
            )
        }
        checkFavoriteState(favorites.favorites.value)
        refreshFavoriteGroup(favorites.favoriteItems.value)
        writeStopsCache(newStatic)
    }

    private fun writeStopsCache(static: LineStatic) {
        if (static.stops.isEmpty() || static == lastCachedStatic) return
        lastCachedStatic = static
        val city = settings.selectedCity.value
        val key = LineStopsCache.keyOf(static.line.source, city.cityId, city.mygolbsCityCode.orEmpty(), static.line.lineId)
        viewModelScope.launch {
            lineStopsCache.write(key, static.line, static.reverseDirection, static.stops)
        }
    }

    /**
     * 候车站前方无车且实时接口未给下一班时间时，用时刻表补出下一班始发时间。
     */
    private suspend fun refreshFallbackNextDeparture(detail: BusLineDetail, stop: BusStop?) {
        val order = stop?.order ?: run {
            setFallbackNextDeparture(detail.line.lineId, null)
            return
        }
        val hasUpcomingBus = detail.buses.any { it.order <= order }
        if (hasUpcomingBus || !detail.nextDepartureFromStart.isNullOrBlank()) {
            setFallbackNextDeparture(detail.line.lineId, null)
            return
        }

        val lineId = detail.line.lineId
        val timetable = timetableCache[lineId]
            ?: realtime.getTimetable(settings.selectedCity.value, detail.line)
                .getOrNull()
                ?.also { timetableCache[lineId] = it }

        val now = nowHHmm()
        val next = timetable?.let { tb ->
            tb.todayDepartures.firstOrNull { it >= now }
                ?: tb.yesterdayDepartures.firstOrNull { it >= now }
                ?: tb.nextDeparture?.takeIf { it >= now }
        }
        setFallbackNextDeparture(lineId, next)
    }

    /** 防止切线后旧请求覆盖新线路 */
    private fun setFallbackNextDeparture(lineId: String, value: String?) {
        _uiState.update {
            val live = it.live
            if (live == null || it.static?.line?.lineId != lineId || live.fallbackNextDeparture == value) {
                it
            } else {
                it.copy(live = live.copy(fallbackNextDeparture = value))
            }
        }
    }

    /**
     * 计算默认选中的候车站：
     * 取「首辆车前面一站」（若车辆已在第 N 站，则看第 N+1 站）；无在途车退回首站。
     */
    private fun calculateDefaultStop(detail: BusLineDetail): BusStop? {
        val stops = detail.stops
        if (stops.isEmpty()) return null
        val buses = detail.buses
        if (buses.isEmpty()) return stops.first()

        val leadOrder = buses.maxOfOrNull { it.order } ?: return stops.first()
        return stops.find { it.order == leadOrder + 1 }
            ?: stops.find { it.order == leadOrder }
            ?: stops.first()
    }

    /**
     * 设置轮询是否激活（生命周期感知或显式开关）
     */
    fun setPollingActive(active: Boolean) {
        pollingCoordinator.setActive(active)
    }

    /**
     * 页面回到前台（Lifecycle RESUMED）：恢复轮询；若距上次刷新已超过一个周期，立即刷新一次。
     * 测试或预览中 enableAutoPolling = false 时不做任何事。
     */
    fun onScreenResumed() {
        if (!enableAutoPolling) return
        pollingCoordinator.setActive(true)
        val last = lastRefreshAtMillis ?: return
        if (activeLoads.load() == 0 && clockMillis() - last >= POLL_INTERVAL_SECONDS * 1000L) {
            pollingCoordinator.restart()
            loadLineDetail(isInitial = false)
        }
    }

    /**
     * 页面离开前台（Lifecycle PAUSED / 移出组合）：停止轮询，进行中的轮询请求随之取消。
     */
    fun onScreenPaused() {
        pollingCoordinator.setActive(false)
    }

    /** 暂停后台轮询，安全取消当前轮询 Job */
    fun pausePolling() {
        pollingCoordinator.pause()
    }

    /** 恢复 / 启动 10 秒自动轮询（幂等） */
    fun resumePolling() {
        pollingCoordinator.resume()
    }

    /**
     * 立即刷新（错误条「重试」、下拉刷新），并从现在起重新计时。
     * @param fromPull 是下拉触发的：完成前画下拉圈
     */
    fun refreshNow(fromPull: Boolean = false) {
        pollingCoordinator.restart()
        if (fromPull) _uiState.update { it.copy(isPullRefreshing = true) }
        viewModelScope.launch {
            try {
                fetchLineDetail(isInitial = false)
            } finally {
                if (fromPull) _uiState.update { it.copy(isPullRefreshing = false) }
            }
        }
    }

    /**
     * 选中站点：以该站为 targetOrder 计算精确到站 ETA
     */
    fun selectStop(stop: BusStop) {
        userPickedStop = true
        val wasOnBoard = _uiState.value.isOnBoardThisLine
        _uiState.update {
            it.copy(
                selectedStop = stop,
                panelMode = PanelMode.STATION_CARD,
                followedBusId = null
            )
        }
        if (wasOnBoard) {
            trackingController.updateAlightStop(stop.stopId, stop.name, stop.order)
            postMessage("已更新下车站：${stop.name}")
        }
        checkFavoriteState(favorites.favorites.value)
        refreshFavoriteGroup(favorites.favoriteItems.value)
        // 选站即刷新，同时重新计时，避免紧接着轮询又发一次
        pollingCoordinator.restart()
        loadLineDetail(isInitial = false, targetOrderOverride = stop.order)
    }

    /** 选中并跟随某辆车 */
    fun selectBusToFollow(bus: LiveBus) {
        _uiState.update { it.copy(followedBusId = bus.busId, panelMode = PanelMode.BUS_FOLLOW) }
    }

    /** 展开全线车辆列表 */
    fun openBusList() {
        _uiState.update { it.copy(panelMode = PanelMode.BUS_LIST, followedBusId = null) }
    }

    /** 切换站牌横向 / 竖向排列，并记住用户偏好 */
    fun toggleRailOrientation() {
        val next = !_uiState.value.isHorizontalRail
        _uiState.update { it.copy(isHorizontalRail = next, activeTab = LineContentTab.RAIL) }
        settings.setHorizontalRail(next)
    }

    /** 从车辆列表或单车跟随返回站点到站卡 */
    fun backToStationCard() {
        _uiState.update { it.copy(panelMode = PanelMode.STATION_CARD, followedBusId = null) }
    }

    /**
     * 换向：用 RouteProjectionMath.findOppositeStop 找反向线路上的同名候车站。
     */
    fun switchOppositeDirection() {
        val detail = currentDetail ?: return
        val reverse = detail.reverseDirection ?: return
        val currentStop = _uiState.value.selectedStop ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }

            currentLineId = reverse.lineId
            currentSource = reverse.source

            val currentCity = settings.selectedCity.value
            val reverseResult = realtime.getLineDetail(
                city = currentCity,
                lineId = reverse.lineId,
                source = reverse.source,
                lineNameHint = reverse.name
            )

            reverseResult.onSuccess { revDetail ->
                val oppositeStop = RouteProjectionMath.findOppositeStop(
                    currentStop = currentStop,
                    reverseStops = revDetail.stops
                ) ?: calculateDefaultStop(revDetail)

                applyDetail(revDetail, oppositeStop)
                loadedTrackLineId = null
                _uiState.update {
                    it.copy(
                        panelMode = PanelMode.STATION_CARD,
                        followedBusId = null,
                        trackPoints = emptyList()
                    )
                }
                if (_uiState.value.activeTab == LineContentTab.TRACK) {
                    loadLineTrackIfNeeded()
                }

                // 若找到了对应站，立即拉取到该站的精确 ETA
                if (oppositeStop != null) {
                    loadLineDetail(isInitial = false, targetOrderOverride = oppositeStop.order)
                }
            }.onFailure { ex ->
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = "切换反向线路失败，请稍后重试")
                }
            }
        }
    }

    private fun favoriteIdOf(state: LineDetailUiState): String? {
        val static = state.static ?: return null
        val stop = state.selectedStop ?: return null
        return "${settings.selectedCity.value.cityId}_${static.line.lineId}_${stop.order}"
    }

    /**
     * ☆ 一点即收藏 / 取消收藏当前「线路 + 候车站」。收藏后提示条带「换分组」（有分组时）。
     */
    fun toggleFavoriteStop() {
        val state = _uiState.value
        val static = state.static ?: return
        val stop = state.selectedStop ?: return
        val line = static.line
        val city = settings.selectedCity.value

        val favItem = FavoriteStationLine(
            id = "${city.cityId}_${line.lineId}_${stop.order}",
            cityId = city.cityId,
            cityName = city.cityName,
            lineId = line.lineId,
            lineName = line.name,
            lineNo = line.lineNo,
            direction = line.direction,
            startStop = line.startStop,
            endStop = line.endStop,
            targetStopId = stop.stopId,
            targetStopName = stop.name,
            targetOrder = stop.order,
            totalStops = static.stops.size,
            wgsLat = stop.wgsLat,
            wgsLng = stop.wgsLng,
            source = line.source,
            mygolbsCityCode = line.mygolbsCityCode
        )

        viewModelScope.launch {
            val isNowFav = favorites.toggleFavorite(favItem)
            _uiState.update { it.copy(isFavorite = isNowFav) }
            if (isNowFav) {
                val canChangeGroup = favorites.favoriteGroups.value.isNotEmpty()
                postMessage("已收藏", if (canChangeGroup) LineUserMessage.Action.CHANGE_GROUP else null)
            } else {
                postMessage("已取消收藏")
            }
        }
    }

    /** 打开「换分组」弹层（提示条按钮） */
    fun openGroupPicker() {
        if (!_uiState.value.isFavorite) return
        _uiState.update { it.copy(isGroupPickerOpen = true) }
    }

    fun dismissGroupPicker() {
        _uiState.update { it.copy(isGroupPickerOpen = false) }
    }

    /** 把当前收藏移到 [groupId]（null = 不分组） */
    fun moveFavoriteToGroup(groupId: String?) {
        val favId = favoriteIdOf(_uiState.value) ?: return
        _uiState.update { it.copy(isGroupPickerOpen = false) }
        viewModelScope.launch {
            val moved = favorites.setGroup(FavoriteItem.stopKey(favId), groupId)
            if (moved) {
                val name = groupId?.let { id -> favorites.favoriteGroups.value.find { it.id == id }?.name } ?: "不分组"
                postMessage("已移到「$name」")
            }
        }
    }

    private fun checkFavoriteState(favList: List<FavoriteStationLine>) {
        val favId = favoriteIdOf(_uiState.value) ?: return
        val isFav = favList.any { it.id == favId }
        _uiState.update { if (it.isFavorite == isFav) it else it.copy(isFavorite = isFav) }
    }

    private fun refreshFavoriteGroup(items: List<FavoriteItem>) {
        val favId = favoriteIdOf(_uiState.value)
        val groupId = favId?.let { id -> items.find { it.key == FavoriteItem.stopKey(id) }?.groupId }
        _uiState.update { if (it.favoriteGroupId == groupId) it else it.copy(favoriteGroupId = groupId) }
    }

    /** 加载全天发车时刻表（信息行「时刻表 ›」） */
    fun loadTimetable() {
        val detail = currentDetail ?: return
        viewModelScope.launch {
            val city = settings.selectedCity.value
            realtime.getTimetable(city, detail.line)
                .onSuccess { tb ->
                    _uiState.update { it.copy(timetable = tb, isTimetableSheetOpen = true) }
                }.onFailure { ex ->
                    _uiState.update { it.copy(errorMessage = "获取发车时刻表失败，请稍后重试") }
                }
        }
    }

    fun dismissTimetable() {
        _uiState.update { it.copy(isTimetableSheetOpen = false) }
    }

    /** 顶栏时钟：定时提醒 */
    fun openReminderDialog() {
        if (_uiState.value.static == null || _uiState.value.selectedStop == null) return
        _uiState.update { it.copy(isReminderDialogOpen = true) }
    }

    fun dismissReminderDialog() {
        _uiState.update { it.copy(isReminderDialogOpen = false) }
    }

    /** 保存定时提醒（当前线路 + 候车站），保存后提示条报时间 */
    @OptIn(ExperimentalUuidApi::class)
    fun saveReminder(hour: Int, minute: Int, daysOfWeek: Set<Int>, autoStartTracking: Boolean) {
        val state = _uiState.value
        val static = state.static ?: return
        val stop = state.selectedStop ?: return
        _uiState.update { it.copy(isReminderDialogOpen = false) }
        val line = static.line
        val reminder = ScheduledReminder(
            id = Uuid.random().toString(),
            hour = hour,
            minute = minute,
            daysOfWeek = daysOfWeek,
            cityId = cityId,
            cityName = selectedCityName(),
            lineId = line.lineId,
            lineName = line.name,
            direction = line.direction,
            endStopName = line.endStop,
            targetStopId = stop.stopId,
            targetStopName = stop.name,
            targetOrder = stop.order,
            totalStops = static.stops.size,
            dataSourceType = line.source,
            mygolbsCityCode = line.mygolbsCityCode,
            autoStartLiveTracking = autoStartTracking
        )
        viewModelScope.launch {
            reminderRepository.saveReminder(reminder)
            postMessage("已设好定时提醒：${reminder.formatTime()}（${reminder.formatRepeatSummary()}）")
        }
    }

    fun openTransitCodeSheet() {
        _uiState.update { it.copy(isTransitCodeSheetOpen = true) }
    }

    fun dismissTransitCodeSheet() {
        _uiState.update { it.copy(isTransitCodeSheetOpen = false) }
    }

    /** 设置乘车码默认渠道 */
    fun setPreferredTransitCodeProvider(provider: TransitCodeProvider) {
        viewModelScope.launch {
            settings.setPreferredTransitCodeProvider(provider)
        }
    }

    /** 提示条显示过了 */
    fun onMessageShown(id: Long) {
        _uiState.update { state -> state.copy(userMessages = state.userMessages.filterNot { it.id == id }) }
    }

    private fun postMessage(text: String, action: LineUserMessage.Action? = null) {
        val message = LineUserMessage(id = lastMessageId.incrementAndFetch(), text = text, action = action)
        _uiState.update { it.copy(userMessages = it.userMessages + message) }
    }

    override fun onCleared() {
        super.onCleared()
        pausePolling()
    }

    companion object {
        /** 自动轮询周期（秒） */
        const val POLL_INTERVAL_SECONDS = 10

        /** 追踪时提前几站提醒（原预警 chips 的默认值；全局设置见第 25 步） */
        const val DEFAULT_ALERT_THRESHOLD_STOPS = 2
    }
}

/** 上海时间的「HH:mm」 */
private fun shanghaiNowHHmm(): String {
    val t = Clock.System.now().toLocalDateTime(TimeZone.of("Asia/Shanghai")).time
    return "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
}
