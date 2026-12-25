package com.trackr.core.data.provider

import com.trackr.core.domain.math.RouteProjectionMath
import com.trackr.core.model.BusLineDetail
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.EngineMode
import com.trackr.core.model.TrackPoint
import com.trackr.core.model.LineTimetable
import com.trackr.core.model.NearbyStop
import com.trackr.core.model.ProvinceCityCatalog
import com.trackr.core.model.TransitCity
import com.trackr.core.model.TransitNotice
import com.trackr.core.model.TransitSearchResult
import com.trackr.core.model.isPureSubwayStation
import com.trackr.core.network.provider.ITransitProvider
import com.trackr.core.network.provider.model.LineDetailRequest
import com.trackr.core.network.provider.model.StopDetailRequest
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** 数据源模式对应的数据源 */
val EngineMode.dataSource: DataSourceType
    get() = when (this) {
        EngineMode.CHELAILE -> DataSourceType.CHELAILE
        EngineMode.MYGOLBS -> DataSourceType.MYGOLBS
        EngineMode.SMARTBUS -> DataSourceType.SMARTBUS
    }

/**
 * 实时公交数据源分发协调器（D1：数据源三选一，不做聚合）
 *
 * 搜索、附近站、站点详情按当前数据源（[EngineMode]）选一个 Provider；线路详情、时刻表按线路自带的来源或 id 前缀选，
 * 认不出来才用当前数据源。城市列表仍合并几家（各源的编码要补到车来了城市上）。
 */
class TransitProviderCoordinator(
    val providers: Map<DataSourceType, ITransitProvider>
) {
    constructor(
        chelaileProvider: ITransitProvider,
        mygolbsProvider: ITransitProvider,
        smartbusProvider: ITransitProvider? = null
    ) : this(
        buildMap {
            put(DataSourceType.CHELAILE, chelaileProvider)
            put(DataSourceType.MYGOLBS, mygolbsProvider)
            if (smartbusProvider != null) put(DataSourceType.SMARTBUS, smartbusProvider)
        }
    )

    @kotlin.concurrent.Volatile
    private var cachedCities: List<TransitCity> = emptyList()

    /**
     * 并发获取各数据源支持的城市列表，并进行编码与独有城市多源融合
     */
    suspend fun getSupportedCities(forceRefresh: Boolean = false): List<TransitCity> {
        if (!forceRefresh && cachedCities.isNotEmpty()) {
            return cachedCities
        }

        val (chelaileCities, mygolbsCities, smartbusCities) = coroutineScope {
            val clDeferred = async {
                runCatching { providers[DataSourceType.CHELAILE]?.getSupportedCities().orEmpty() }
                    .getOrDefault(emptyList())
            }
            val mgDeferred = async {
                runCatching { providers[DataSourceType.MYGOLBS]?.getSupportedCities().orEmpty() }
                    .getOrDefault(emptyList())
            }
            val sbDeferred = async {
                runCatching { providers[DataSourceType.SMARTBUS]?.getSupportedCities().orEmpty() }
                    .getOrDefault(emptyList())
            }
            Triple(clDeferred.await(), mgDeferred.await(), sbDeferred.await())
        }

        // 构建各源映射 cleanName -> TransitCity
        val mgMap = indexByCleanName(mygolbsCities)
        val sbMap = indexSmartbusCities(smartbusCities)

        val matchedMgKeys = HashSet<String>()
        val matchedSbKeys = HashSet<String>()
        val result = ArrayList<TransitCity>()

        // 1. 以车来了城市为主干进行聚合去重，统一采用前者简洁名称（如“上海”而非“上海市”）
        for (cCity in chelaileCities) {
            val cleanName = ProvinceCityCatalog.cleanCityName(cCity.cityName)
            val mgMatch = mgMap[cleanName]
            val sbMatch = sbMap[cleanName]
            val effectiveProv = if (cCity.province.isNotBlank()) {
                cCity.province
            } else {
                ProvinceCityCatalog.inferProvince(cCity.cityName)
            }
            if (mgMatch != null) {
                matchedMgKeys.add(cleanName)
            }
            if (sbMatch != null) {
                matchedSbKeys.add(cleanName)
            }
            val displayName = cleanName.ifBlank { cCity.cityName }
            result.add(
                cCity.copy(
                    cityName = displayName,
                    province = effectiveProv,
                    mygolbsCityCode = mgMatch?.mygolbsCityCode,
                    smartbusCityCode = sbMatch?.smartbusCityCode
                )
            )
        }

        // 2. 掌上公交独有的城市列表追加合入（只留简洁名称，顺带补公交e出行编码）
        for ((cleanName, mgCity) in mgMap) {
            if (!matchedMgKeys.contains(cleanName)) {
                val sbMatch = sbMap[cleanName]
                if (sbMatch != null) {
                    matchedSbKeys.add(cleanName)
                }
                val effectiveProv = if (mgCity.province.isNotBlank()) {
                    mgCity.province
                } else {
                    ProvinceCityCatalog.inferProvince(mgCity.cityName)
                }
                val displayName = cleanName.ifBlank { mgCity.cityName }
                result.add(
                    mgCity.copy(
                        cityId = "",
                        cityName = displayName,
                        province = effectiveProv,
                        smartbusCityCode = sbMatch?.smartbusCityCode
                    )
                )
            }
        }

        // 3. 公交e出行独有的城市列表追加合入（多是县级市 / 县城，正是另外两家的盲区）
        for ((cleanName, sbCity) in sbMap) {
            if (!matchedSbKeys.contains(cleanName)) {
                val effectiveProv = if (sbCity.province.isNotBlank()) {
                    sbCity.province
                } else {
                    ProvinceCityCatalog.inferProvince(sbCity.cityName)
                }
                val displayName = cleanName.ifBlank { sbCity.cityName }
                result.add(
                    sbCity.copy(
                        cityId = "",
                        cityName = displayName,
                        province = effectiveProv
                    )
                )
            }
        }

        cachedCities = result
        return result
    }

    /** 城市名（去掉“市/县/区”等后缀）→ 城市，同名只留第一条 */
    private fun indexByCleanName(cities: List<TransitCity>): Map<String, TransitCity> {
        val map = LinkedHashMap<String, TransitCity>()
        for (city in cities) {
            val cleanName = ProvinceCityCatalog.cleanCityName(city.cityName)
            if (cleanName.isNotBlank() && !map.containsKey(cleanName)) {
                map[cleanName] = city
            }
        }
        return map
    }

    /**
     * 公交e出行的城市名常带运营方后缀（`白城公交`、`滨州交运`、`安庆公交集团`），
     * 直接按原名校验会和车来了 / 掌上公交的 `白城` / `滨州` / `安庆` 对不上，
     * 切到公交e出行后城市没有编码，搜索和附近站就都是空的。
     *
     * 这里去掉承运方后缀后再建索引；同一城市同时有 `安庆市` 和 `安庆公交集团` 时优先保留不带运营方后缀的那条。
     */
    private fun indexSmartbusCities(cities: List<TransitCity>): Map<String, TransitCity> {
        val map = LinkedHashMap<String, TransitCity>()
        for (city in cities) {
            val key = smartbusMatchName(city.cityName)
            if (key.isBlank()) continue
            val current = map[key]
            if (current == null ||
                (isOperatorCityName(current.cityName) && !isOperatorCityName(city.cityName))
            ) {
                map[key] = city
            }
        }
        return map
    }

    private fun smartbusMatchName(raw: String): String {
        var name = ProvinceCityCatalog.cleanCityName(raw)
        if (name.isBlank()) return name
        for (suffix in SMARTBUS_OPERATOR_SUFFIXES) {
            if (name.length > suffix.length && name.endsWith(suffix)) {
                name = name.removeSuffix(suffix).trim()
                break
            }
        }
        return name
    }

    private fun isOperatorCityName(raw: String): Boolean =
        SMARTBUS_OPERATOR_SUFFIXES.any { raw.trim().endsWith(it) }

    /** 逆地理先问车来了、再问掌上公交（和数据源选哪个无关，只用来定城市） */
    private val geocodeProviders: List<ITransitProvider>
        get() = GEOCODE_ORDER.mapNotNull { providers[it] } +
                providers.values.filter { it.sourceType !in GEOCODE_ORDER }

    /**
     * 逆地理定位：依次查询具备雷达能力的 Provider，返回第一个非空城市名
     */
    suspend fun resolveCityByLocation(
        wgsLat: Double,
        wgsLng: Double
    ): String? {
        for (provider in geocodeProviders) {
            if (provider.supportsLocationRadar()) {
                val resolved = runCatching { provider.resolveCityByLocation(wgsLat, wgsLng) }.getOrNull()
                if (!resolved.isNullOrBlank()) {
                    return resolved
                }
            }
        }
        return null
    }

    /**
     * 逆地理区县：依次查询，返回第一个非空的区县名（未清洗）
     */
    suspend fun resolveDistrictByLocation(
        wgsLat: Double,
        wgsLng: Double
    ): String? {
        for (provider in geocodeProviders) {
            if (provider.supportsLocationRadar()) {
                val resolved = runCatching { provider.resolveDistrictByLocation(wgsLat, wgsLng) }.getOrNull()
                if (!resolved.isNullOrBlank()) {
                    return resolved
                }
            }
        }
        return null
    }

    /**
     * 获取周边站点：根据 EngineMode 单源路由。
     *
     * 没有逆地理能力的源（如公交e出行）也能用自己城市的站表按坐标就近排序，所以这里不按
     * [ITransitProvider.supportsLocationRadar] 过滤，直接问当前源；不支持时实现自己返回空。
     */
    suspend fun getNearbyStops(
        city: TransitCity,
        wgsLat: Double,
        wgsLng: Double,
        limit: Int = 4,
        mode: EngineMode = EngineMode.CHELAILE
    ): List<NearbyStop> {
        val targetProvider = providers[mode.dataSource] ?: return emptyList()
        return runCatching {
            targetProvider.getNearbyStops(city, wgsLat, wgsLng, limit)
        }.getOrDefault(emptyList())
    }

    /**
     * 搜索：只查当前数据源，去掉地铁线路和纯地铁站，线路按名字自然排序
     */
    suspend fun search(
        city: TransitCity,
        keyword: String,
        mode: EngineMode,
        userLat: Double? = null,
        userLng: Double? = null
    ): TransitSearchResult {
        val raw = providers[mode.dataSource]?.let {
            runCatching { it.search(city, keyword, userLat, userLng) }.getOrNull()
        }
        // 第三方源没有地铁的在途实时数据，地铁线路和纯地铁站不展示
        val lines = raw?.lines.orEmpty()
            .filterNot { it.isSubway || it.name.contains("地铁") }
            .sortedWith { a, b -> RouteProjectionMath.compareLineNames(a.name, b.name) }
        val stops = raw?.stops.orEmpty().filterNot { it.isPureSubwayStation }
        return TransitSearchResult(keyword = keyword, lines = lines, stops = stops)
    }

    /**
     * 站点详情：根据请求显式前缀特征或当前 [EngineMode] 精准单源路由。
     *
     * 除车来了以外的源都用自己独有的 id 前缀声明归属（`mg:` / `sb:`），车来了是兜底的那家。
     */
    suspend fun getStopDetail(
        city: TransitCity,
        request: StopDetailRequest,
        mode: EngineMode
    ): List<NearbyStop> {
        val explicit = providers.values
            .filter { it.sourceType != DataSourceType.CHELAILE }
            .firstOrNull { it.supportsStop(request) }
        if (explicit != null) {
            return explicit.getStopDetail(city, request).orEmpty()
        }

        val target = providers[mode.dataSource] ?: providers[DataSourceType.CHELAILE]
        return target?.getStopDetail(city, request).orEmpty()
    }

    /** 认不出线路来源时用的 Provider：当前数据源，没有就随便一个 */
    private fun fallbackProvider(mode: EngineMode): ITransitProvider? =
        providers[mode.dataSource] ?: providers.values.firstOrNull()

    /**
     * 按 id 前缀找认领这条线的 Provider（车来了是兜底，放最后）
     */
    private fun providerForLine(lineId: String): ITransitProvider? =
        providers.values
            .filter { it.sourceType != DataSourceType.CHELAILE }
            .firstOrNull { it.supportsLine(lineId) }
            ?: providers[DataSourceType.CHELAILE]?.takeIf { it.supportsLine(lineId) }
            ?: providers.values.firstOrNull { it.supportsLine(lineId) }

    /**
     * 线路详情：根据请求显式 source 或 lineId 前缀特征精准路由，认不出来走当前数据源
     */
    suspend fun getLineDetail(
        city: TransitCity,
        request: LineDetailRequest,
        mode: EngineMode = EngineMode.CHELAILE
    ): BusLineDetail {
        val targetProvider = request.source?.let { providers[it] }
            ?: providerForLine(request.lineId)
            ?: fallbackProvider(mode)
            ?: throw IllegalStateException("No provider found for lineId: ${request.lineId}")

        return targetProvider.getLineDetail(city, request)
    }

    /**
     * 运营时刻表：根据线路显式 source 或 lineId 前缀特征精准路由，认不出来走当前数据源
     */
    suspend fun getTimetable(
        city: TransitCity,
        line: BusLineDirection,
        atTimeHHMM: String? = null,
        mode: EngineMode = EngineMode.CHELAILE
    ): LineTimetable {
        // 显式声明的非车来了来源优先，其次是 id 前缀，最后才按当前模式兜底
        val explicitSource = providers[line.source]?.takeIf { line.source != DataSourceType.CHELAILE }
        val targetProvider = explicitSource
            ?: providerForLine(line.lineId)
            ?: fallbackProvider(mode)
            ?: throw IllegalStateException("No provider found for timetable: ${line.lineId}")

        return targetProvider.getTimetable(city, line, atTimeHHMM)
    }

    /** 线路轨迹点集（按来源路由；不支持的数据源返回空） */
    suspend fun getLineTrack(
        city: TransitCity,
        line: BusLineDirection,
        mode: EngineMode = EngineMode.CHELAILE
    ): List<TrackPoint> {
        val explicitSource = providers[line.source]?.takeIf { line.source != DataSourceType.CHELAILE }
        val targetProvider = explicitSource
            ?: providerForLine(line.lineId)
            ?: fallbackProvider(mode)
            ?: return emptyList()
        return runCatching { targetProvider.getLineTrack(city, line) }.getOrDefault(emptyList())
    }

    /** 当前数据源的城市公告（不支持的数据源返回空） */
    suspend fun getCityNotices(
        city: TransitCity,
        mode: EngineMode = EngineMode.CHELAILE
    ): List<TransitNotice> {
        val targetProvider = providers[mode.dataSource] ?: return emptyList()
        return runCatching { targetProvider.getCityNotices(city) }.getOrDefault(emptyList())
    }

    private companion object {
        val GEOCODE_ORDER = listOf(DataSourceType.CHELAILE, DataSourceType.MYGOLBS)

        /** 公交e出行城市名里的运营方后缀，长的放前面，避免只去掉“公交”留下“交投” */
        val SMARTBUS_OPERATOR_SUFFIXES = listOf(
            "交投公交",
            "城乡公交",
            "公交集团",
            "公交公司",
            "交运集团",
            "交运公司",
            "客运集团",
            "客运公司",
            "运输集团",
            "运输公司",
            "公交",
            "交运",
            "客运",
            "运输",
            "汽运"
        )
    }
}
