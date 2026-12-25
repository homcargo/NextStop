package com.trackr.core.data.repository

import com.trackr.core.domain.tracking.LocationCadence
import com.trackr.core.model.BusLineDetail
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.EngineMode
import com.trackr.core.model.FavoriteGroup
import com.trackr.core.model.FavoriteItem
import com.trackr.core.model.FavoriteStationLine
import com.trackr.core.model.TrackPoint
import com.trackr.core.model.LineTimetable
import com.trackr.core.model.NearbyStop
import com.trackr.core.model.TransitCity
import com.trackr.core.model.TransitCodeProvider
import com.trackr.core.model.TransitGroup
import com.trackr.core.model.TransitNotice
import com.trackr.core.model.TransitSearchResult
import com.trackr.core.model.UserFix
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/*
 * 原来的上帝接口 ITransitRepository 按职责拆成下面几个（重构计划 §2.5）。
 *
 * 第 8 步：:androidApp 的 TransitRepository 先同时实现设置 / 收藏 / 实时查询 / 搜索历史四个接口
 * （实时查询那部分委托给 commonMain 的 [DefaultRealtimeRepository]），定位由 [DefaultLocationRepository] 实现；
 * ViewModel 仍然拿 ITransitRepository，第 17 步搬进各 feature 时改成只拿要用的接口。
 * 第 9 步：存储换成 DataStore / Room（`local/` 下的 Store），由运行时开关 USE_NEW_STORE 选新旧实现，仓库逻辑只有一份。
 * 第 14 步：收藏（车 + 路线 + 分组）合一，由 [DefaultFavoritesRepository] 实现；TransitRepository 和 RouteGroupRepository 都转调它。
 */

/**
 * 设置：城市、数据源、乘车码渠道、附近站数量、实时通知开关。
 */
interface SettingsRepository {
    val selectedCity: StateFlow<TransitCity>

    /** 用户是否曾经选过/存过城市（首次安装为 false，此时才允许定位自动切换城市）。第 9 步起是 Flow */
    val hasSavedCity: StateFlow<Boolean>
    /** 实时数据源，二选一（D1） */
    val engineMode: StateFlow<EngineMode>
    val preferredTransitCodeProvider: StateFlow<TransitCodeProvider>
    val nearbyStopsCount: StateFlow<Int>
    val isLiveNotificationEnabled: StateFlow<Boolean>

    /** 追踪通知在锁屏显示全部内容（D3），默认开；关了锁屏只显示「NextStop · 追踪中」 */
    val showOnLockScreen: StateFlow<Boolean>

    /** 下车前震动提醒（分钟，1..5；0 = 仅按站数），默认 1 分钟 */
    val alightAlertMinutes: StateFlow<Int>

    /** 候车前震动提醒（分钟，1..5；0 = 仅按站数），默认 2 分钟 */
    val waitAlertMinutes: StateFlow<Int>

    /** 无分钟预测时的提前提醒站数兜底（1..3 站），默认 1 站 */
    val alertThresholdStops: StateFlow<Int>

    /** 线路详情页站牌排列方向：true = 横向实体站牌，false = 竖向列表 */
    val isHorizontalRail: StateFlow<Boolean>

    fun setEngineMode(mode: EngineMode)
    fun setNearbyStopsCount(count: Int)
    fun setLiveNotificationEnabled(enabled: Boolean)
    fun setShowOnLockScreen(enabled: Boolean)
    fun setAlightAlertMinutes(minutes: Int)
    fun setWaitAlertMinutes(minutes: Int)
    fun setAlertThresholdStops(stops: Int)
    fun setHorizontalRail(enabled: Boolean)
    suspend fun selectCity(city: TransitCity)
    suspend fun setPreferredTransitCodeProvider(provider: TransitCodeProvider)
}

/**
 * 收藏合一（第 14 步，重构计划 §2.5）：收藏的车（站 + 线）和路线排在一个列表里（[favoriteItems]），共用顺序和收藏分组。
 *
 * - 新收藏的车加到最前，新路线加到最后；[move] 拖动排序，[setGroup] 改分组。
 * - 删分组（[deleteGroup]）不删收藏，组里的车和路线都变成不分组，一个事务。
 * - [favorites] / [routes] 是同一份数据按类型分开的视图，顺序和 [favoriteItems] 一致（旧页面用）。
 * - 路线的「场景」`GroupCategory` 不再给用户选，分组只看 groupId。
 */
interface FavoritesRepository {
    /** 收藏的车，按合一顺序 */
    val favorites: StateFlow<List<FavoriteStationLine>>

    /** 合一列表：车 + 路线，按 sortOrder */
    val favoriteItems: StateFlow<List<FavoriteItem>>

    /** 路线，按合一顺序；每条的 `customGroupId` 和它在 [favoriteItems] 里的分组一致（`sortOrder` 是路线之间的旧排序字段） */
    val routes: StateFlow<List<TransitGroup>>

    /** 收藏分组，按 sortOrder */
    val favoriteGroups: StateFlow<List<FavoriteGroup>>

    /** 有就删、没有就加到最前；返回 true 表示这次是加 */
    suspend fun toggleFavorite(item: FavoriteStationLine): Boolean
    suspend fun removeFavorite(id: String)

    /**
     * 拖动排序：[keys]（[FavoriteItem.key]）按给的先后排，占用的还是这些收藏原来的位置，没列出的收藏不动。
     * 所以只给某个分组里的几条也行。认不出的 key 忽略。
     */
    suspend fun move(keys: List<String>)

    /** 改分组；[groupId] 为 null = 不分组。分组不存在或 key 认不出时什么都不做，返回 false */
    suspend fun setGroup(key: String, groupId: String?): Boolean

    /** 新路线加到最后；同 id 的路线已存在就替换内容（位置和分组按传进来的 sortOrder / customGroupId） */
    suspend fun saveRoute(route: TransitGroup)
    suspend fun removeRoute(routeId: String)

    suspend fun createGroup(name: String): FavoriteGroup
    suspend fun renameGroup(groupId: String, newName: String)

    /** 删分组：组里的收藏（车和路线）都变不分组，不删 */
    suspend fun deleteGroup(groupId: String)
    suspend fun reorderGroups(groupIds: List<String>)
}

/** 搜索历史：最近的在前，最多 20 条，不分大小写去重 */
interface SearchHistoryRepository {
    val searchHistory: StateFlow<List<String>>

    suspend fun addSearchHistory(query: String)
    suspend fun removeSearchHistory(query: String)
    suspend fun clearSearchHistory()
}

/**
 * 实时查询：城市列表、定位城市、附近、站点、线路、时刻表、搜索；按当前数据源选 Provider。
 * 线路详情按 key 合并并发请求、缓存 6 秒；`getStopDetail` / `getLineDetail` 被取消时照常抛出取消，不包成失败结果。
 */
interface RealtimeRepository {
    suspend fun getSupportedCities(forceRefresh: Boolean = false): Result<List<TransitCity>>
    suspend fun resolveCityByLocation(wgsLat: Double, wgsLng: Double): Result<TransitCity?>

    suspend fun getNearbyStops(
        city: TransitCity,
        wgsLat: Double,
        wgsLng: Double,
        limit: Int = 4
    ): Result<List<NearbyStop>>

    suspend fun getStopDetail(
        city: TransitCity,
        stopId: String? = null,
        stopName: String? = null,
        physicalStId: String? = null,
        namesakeStId: String? = null,
        stationLat: Double? = null,
        stationLng: Double? = null,
        userLat: Double? = null,
        userLng: Double? = null
    ): Result<List<NearbyStop>>

    /** 有结果时把关键字记进搜索历史 */
    suspend fun search(
        city: TransitCity,
        keyword: String,
        userLat: Double? = null,
        userLng: Double? = null
    ): Result<TransitSearchResult>

    suspend fun getLineDetail(
        city: TransitCity,
        lineId: String,
        targetOrder: Int? = null,
        stationId: String? = null,
        wgsLat: Double? = null,
        wgsLng: Double? = null,
        source: DataSourceType = when {
            lineId.startsWith("mg:") -> DataSourceType.MYGOLBS
            lineId.startsWith("sb:") -> DataSourceType.SMARTBUS
            else -> DataSourceType.CHELAILE
        },
        lineNameHint: String = "",
        directionHint: Int = 0
    ): Result<BusLineDetail>

    suspend fun getTimetable(
        city: TransitCity,
        line: BusLineDirection,
        atTimeHHMM: String? = null
    ): Result<LineTimetable>

    /** 按需拉取线路轨迹 WGS-84 点集（如公交e出行 /GetXL/LineJDWD） */
    suspend fun getLineTrack(
        city: TransitCity,
        line: BusLineDirection
    ): Result<List<TrackPoint>> = Result.success(emptyList())

    /** 获取当前城市及数据源的公交公告（如公交e出行 /GetInfo/Notice） */
    suspend fun getCityNotices(city: TransitCity): Result<List<TransitNotice>> = Result.success(emptyList())

    /** 收藏的每条线各查一次线路详情（命中 6 秒合并缓存），返回 收藏 id -> 站点 */
    suspend fun refreshFavoritesRealtime(): Result<Map<String, NearbyStop>>
}

/**
 * 手机定位（WGS-84），都带精度和单调时刻（[UserFix]）。实现经 `LocationSource`（Android / iOS 各一份）。
 */
interface LocationRepository {

    /** 最近一次拿到的定位（[bestFix] 的结果、[fixes] 收到的每个定位） */
    val latest: StateFlow<UserFix?>

    /**
     * 首页取一次定位：lastKnown 够新（默认 60 秒，[forceFresh] 时 10 秒）且精度 ≤100 m 就直接用；
     * 否则在 4.5 秒窗口内监听，拿到 ≤100 m 的提前结束，窗口结束取最准的；
     * 什么都没拿到时退回 10 分钟内最新的旧定位。没有定位权限时返回 null。
     */
    suspend fun bestFix(forceFresh: Boolean): UserFix?

    /** 系统缓存的定位里 [maxAgeMillis] 内、精度最高的一个；没有权限或没有时返回 null */
    fun lastKnown(maxAgeMillis: Long): UserFix?

    /** 按档位持续定位（追踪用），收到的每个定位都会更新 [latest] */
    fun fixes(tier: LocationCadence.Tier): Flow<UserFix>
}
