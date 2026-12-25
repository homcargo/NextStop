package com.trackr.core.network.provider.smartbus

import com.trackr.core.domain.arrival.ArrivalRules
import com.trackr.core.domain.arrival.ArrivalText
import com.trackr.core.domain.math.RouteProjectionMath
import com.trackr.core.model.BusLineDetail
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.BusLineSummary
import com.trackr.core.model.BusStop
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.TrackPoint
import com.trackr.core.model.LineOperatingState
import com.trackr.core.model.LineTimetable
import com.trackr.core.model.LiveBus
import com.trackr.core.model.NearbyStop
import com.trackr.core.model.NearbyStopLineStatus
import com.trackr.core.model.ProvinceCityCatalog
import com.trackr.core.model.TransitCity
import com.trackr.core.model.TransitNotice
import com.trackr.core.model.TransitSearchResult
import com.trackr.core.network.provider.ITransitProvider
import com.trackr.core.network.provider.model.LineDetailRequest
import com.trackr.core.network.provider.model.StopDetailRequest
import com.trackr.core.network.remote.common.suspendRunCatching
import com.trackr.core.network.remote.smartbus.SmartBusApiClient
import com.trackr.core.network.remote.smartbus.SmartBusArrival
import com.trackr.core.network.remote.smartbus.SmartBusCityTable
import com.trackr.core.network.remote.smartbus.SmartBusLine
import com.trackr.core.network.remote.smartbus.SmartBusLiveVehicle
import com.trackr.core.network.remote.smartbus.SmartBusRunInfo
import com.trackr.core.network.remote.smartbus.SmartBusStation
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.datetime.TimeZone
import kotlin.math.roundToInt
import kotlin.time.Clock

/**
 * 公交e出行（山东恒宇）数据源 Provider。
 *
 * 完整接入官方客户端协议能力：
 * - **静态数据**：全城线路表（Go `AllLine` / Struts `getLineInfo`）、全城站表（Go `getStationList` / Struts `getZDXX`）、
 *   单线双向站表兜底（Struts `getLineStation`，含 WGS-84 坐标与站间距）、下行站号倒序自动归一；
 * - **实时数据**：全线多车实时位置（`POST /`，含 WGS-84 坐标、速度、车牌/自编号、`passStation`、`lx` 进出站状态）
 *   并与 `/SumComeTime` 预计到站钟点按 `busCode` 融合；不支持 `POST /` 的旧服务端自动回退纯 `/SumComeTime`；
 * - **运营信息**：首末班时间与票价（`/GetXL/RunInfo` + `/GetRunBusTime`）、始发站下一班发车时刻（`/GetNextBusTime`）。
 */
class SmartBusTransitProvider(
    private val client: SmartBusApiClient,
    /** 墙钟：线路详情的更新时间与末班判定；测试可注入 */
    private val wallClock: Clock = Clock.System,
    /** 时区：末班判定用的本地时区；测试可注入 */
    private val zone: TimeZone = TimeZone.currentSystemDefault()
) : ITransitProvider {

    companion object {
        /** 线路 id：`sb:{cityCode}:{lineCode}:{direction}:{lineName}` */
        private const val PREFIX = "sb:"

        /** 站点 id：`sb:{cityCode}:{站名}`（这个源没有物理站点 id，站名就是站点） */
        private const val STOP_PREFIX = "sb:"

        /** 附近站每个站最多查几条线的实时（控制首屏请求量） */
        const val MAX_LINES_PER_NEARBY_STOP = 3

        /** 站点详情页每个站最多查几条线 */
        const val MAX_LINES_PER_STOP_DETAIL = 12

        /** 实时查询并发上限 */
        const val MAX_CONCURRENT_ARRIVALS = 4

        /** 车辆速度接近 0 且距离最近经过站不超过该米数时，判定为停靠在站（含始发站待发车辆） */
        private const val PARKED_AT_STOP_METERS = 50
        private const val PARKED_SPEED_KMH = 2.0

        /** 拼线路 id */
        fun buildLineId(cityCode: String, lineCode: String, direction: Int, lineName: String): String =
            "$PREFIX$cityCode:$lineCode:$direction:$lineName"

        /** 拆线路 id；不是这个源的 id 返回 null */
        fun parseLineId(lineId: String): SmartBusLineRef? {
            if (!lineId.startsWith(PREFIX)) return null
            val parts = lineId.removePrefix(PREFIX).split(":")
            if (parts.size < 4) return null
            return SmartBusLineRef(
                cityCode = parts[0],
                lineCode = parts[1],
                direction = parts[2].toIntOrNull() ?: return null,
                lineName = parts.drop(3).joinToString(":")
            )
        }

        /** 拼站点 id */
        fun buildStopId(cityCode: String, stopName: String): String = "$STOP_PREFIX$cityCode:$stopName"

        /** 拆站点 id 里的站名 */
        fun parseStopName(stopId: String?): String? {
            val raw = stopId?.removePrefix(STOP_PREFIX) ?: return null
            val index = raw.indexOf(':')
            return if (index >= 0) raw.substring(index + 1) else raw
        }
    }

    override val sourceType: DataSourceType = DataSourceType.SMARTBUS

    private val arrivalsSemaphore = Semaphore(MAX_CONCURRENT_ARRIVALS)

    override fun supportsLine(lineId: String): Boolean = lineId.startsWith(PREFIX)

    override fun supportsStop(request: StopDetailRequest): Boolean =
        request.stopId?.startsWith(STOP_PREFIX) == true ||
            request.physicalStId?.startsWith(STOP_PREFIX) == true ||
            request.namesakeStId?.startsWith(STOP_PREFIX) == true

    /** 没有逆地理接口，引导表里的城市中心也不可靠（安庆的 Center 落在六安），不参与定位反查 */
    override fun supportsLocationRadar(): Boolean = false

    override suspend fun getSupportedCities(): List<TransitCity> =
        client.getCities().map { city ->
            TransitCity(
                cityId = "",
                cityName = city.cityName,
                smartbusCityCode = city.cityCode,
                province = ProvinceCityCatalog.inferProvince(city.cityName)
            )
        }

    override suspend fun resolveCityByLocation(wgsLat: Double, wgsLng: Double): String? = null

    /**
     * 城市编码兜底：旧版本保存的城市、或从定位兜底构造的城市可能没有 [TransitCity.smartbusCityCode]。
     * 先用城市名在引导表里精确匹配，再退回包含匹配（`白城` → `白城公交`）。
     */
    private suspend fun resolveCityCode(city: TransitCity): String {
        city.smartbusCityCode?.takeIf { it.isNotBlank() }?.let { return it }
        val cleanName = ProvinceCityCatalog.cleanCityName(city.cityName)
        if (cleanName.isBlank()) return ""
        val cities = suspendRunCatching { client.getCities() }.getOrDefault(emptyList())
        return cities.firstOrNull {
            ProvinceCityCatalog.cleanCityName(it.cityName) == cleanName
        }?.cityCode
            ?: cities.filter {
                val name = ProvinceCityCatalog.cleanCityName(it.cityName)
                name.length > cleanName.length && name.contains(cleanName)
            }.minByOrNull { it.cityName.length }?.cityCode
            .orEmpty()
    }

    // ---------------------------------------------------------------- 搜索

    override suspend fun search(
        city: TransitCity,
        keyword: String,
        userLat: Double?,
        userLng: Double?
    ): TransitSearchResult = coroutineScope {
        val cityCode = resolveCityCode(city)
        if (cityCode.isBlank() || keyword.isBlank()) {
            return@coroutineScope TransitSearchResult(keyword = keyword)
        }

        val linesDeferred = async {
            suspendRunCatching { client.searchLines(cityCode, keyword) }.getOrDefault(emptyList())
        }
        val stopsDeferred = async {
            suspendRunCatching { client.searchStations(cityCode, keyword) }.getOrDefault(emptyList())
        }

        val lines = linesDeferred.await()
            .groupBy { it.lineName }
            .map { (lineName, dirs) ->
                BusLineSummary(
                    name = lineName,
                    lineNo = lineName,
                    isSubway = false,
                    directions = dirs
                        .distinctBy { it.direction }
                        .sortedBy { it.direction }
                        .map { toDirection(cityCode, it) },
                    source = DataSourceType.SMARTBUS
                )
            }

        val stops = stopsDeferred.await().map { station ->
            NearbyStop(
                stopId = buildStopId(cityCode, station.name),
                name = station.name,
                wgsLat = station.wgsLat,
                wgsLng = station.wgsLng,
                physicalStId = buildStopId(cityCode, station.name),
                namesakeStId = buildStopId(cityCode, station.name),
                distanceMeters = resolveDistance(userLat, userLng, station.wgsLat, station.wgsLng),
                source = DataSourceType.SMARTBUS
            )
        }

        TransitSearchResult(keyword = keyword, lines = lines, stops = stops)
    }

    // -------------------------------------------------------------- 附近站

    override suspend fun getNearbyStops(
        city: TransitCity,
        wgsLat: Double,
        wgsLng: Double,
        limit: Int
    ): List<NearbyStop> {
        val cityCode = resolveCityCode(city)
        if (cityCode.isBlank()) return emptyList()
        val table = suspendRunCatching { client.getCityTable(cityCode) }.getOrNull() ?: return emptyList()

        // 同一站名在站表里会出现多次（每条途经线一次），按站名去重，坐标取第一条有效值
        val nearest = table.stationsByName.entries
            .mapNotNull { (name, stops) ->
                val withCoord = stops.firstOrNull { it.wgsLat != 0.0 && it.wgsLng != 0.0 }
                val anchor = withCoord ?: stops.firstOrNull() ?: return@mapNotNull null
                val distance = if (anchor.wgsLat != 0.0 && anchor.wgsLng != 0.0) {
                    RouteProjectionMath.calculateDistanceMeters(wgsLat, wgsLng, anchor.wgsLat, anchor.wgsLng)
                } else {
                    null
                }
                Triple(name, anchor, distance)
            }
            .sortedBy { it.third ?: Int.MAX_VALUE }
            .take(limit)

        if (nearest.isEmpty()) return emptyList()

        return coroutineScope {
            nearest.map { (name, anchor, distance) ->
                async {
                    buildStop(
                        cityCode = cityCode,
                        stopName = name,
                        table = table,
                        maxLines = MAX_LINES_PER_NEARBY_STOP
                    ).copy(
                        distanceMeters = distance,
                        wgsLat = anchor.wgsLat,
                        wgsLng = anchor.wgsLng
                    )
                }
            }.awaitAll()
        }
    }

    // -------------------------------------------------------------- 站点详情

    override suspend fun getStopDetail(
        city: TransitCity,
        request: StopDetailRequest
    ): List<NearbyStop> {
        val cityCode = resolveCityCode(city)
        if (cityCode.isBlank()) return emptyList()

        val stopName = request.stopName?.trim()?.takeIf { it.isNotBlank() }
            ?: parseStopName(request.stopId)
            ?: parseStopName(request.physicalStId)
            ?: parseStopName(request.namesakeStId)
            ?: return emptyList()

        val table = suspendRunCatching { client.getCityTable(cityCode) }.getOrNull() ?: return emptyList()
        val stop = suspendRunCatching {
            buildStop(cityCode, stopName, table, MAX_LINES_PER_STOP_DETAIL)
        }.getOrNull() ?: return emptyList()

        return listOf(
            stop.copy(
                distanceMeters = request.userLat?.let { lat ->
                    request.userLng?.let { lng -> resolveDistance(lat, lng, stop.wgsLat, stop.wgsLng) }
                }
            )
        )
    }

    /**
     * 组装一个站：站表里停靠的所有线，并发拉取实时车辆位置（`POST /`）与到站钟点（`/SumComeTime`）。
     * 即使某城市不支持 `/SumComeTime`（如安庆返回 404），仍能凭实时车辆位置给出距本站站数与到站状态。
     */
    private suspend fun buildStop(
        cityCode: String,
        stopName: String,
        table: SmartBusCityTable,
        maxLines: Int
    ): NearbyStop {
        val stopId = buildStopId(cityCode, stopName)
        val stations = table.linesAtStop(stopName)
            .distinctBy { "${it.lineCode}|${it.direction}" }
            .take(maxLines)

        val lineStatuses = coroutineScope {
            stations.map { station ->
                async {
                    val (liveVehicles, arrivals) = arrivalsSemaphore.withPermit {
                        coroutineScope {
                            val liveDeferred = async {
                                suspendRunCatching {
                                    client.getLiveBuses(cityCode, station.lineCode, station.direction)
                                }.getOrDefault(emptyList())
                            }
                            val arrivalDeferred = async {
                                suspendRunCatching {
                                    client.getArrivals(cityCode, station.lineCode, station.direction, station.rawOrder)
                                }.getOrDefault(emptyList())
                            }
                            liveDeferred.await() to arrivalDeferred.await()
                        }
                    }

                    val routeStops = table.stopsOf(station.lineCode, station.direction)
                    val approachingBuses = if (liveVehicles.isNotEmpty() && routeStops.isNotEmpty()) {
                        mapLiveVehicles(
                            vehicles = liveVehicles,
                            stops = routeStops,
                            arrivals = arrivals,
                            targetOrder = station.order
                        )
                            .filter { it.order <= station.order }
                            .sortedByDescending { it.order + it.segmentProgress }
                    } else {
                        arrivals.map { toArrivalOnlyLiveBus(it, station.order, stopName) }
                    }

                    val nearest = approachingBuses.firstOrNull()
                    NearbyStopLineStatus(
                        line = directionAt(table, cityCode, station),
                        targetOrder = station.order,
                        targetStopId = stopId,
                        targetStopName = stopName,
                        statusText = statusTextOf(station.order, nearest),
                        preArrivalTime = nearest?.expectedArrivalTimeText,
                        approachingBuses = approachingBuses
                    )
                }
            }.awaitAll()
        }

        val anchor = table.linesAtStop(stopName).firstOrNull { it.wgsLat != 0.0 && it.wgsLng != 0.0 }
        return NearbyStop(
            stopId = stopId,
            name = stopName,
            wgsLat = anchor?.wgsLat ?: 0.0,
            wgsLng = anchor?.wgsLng ?: 0.0,
            physicalStId = stopId,
            namesakeStId = stopId,
            lines = lineStatuses,
            source = DataSourceType.SMARTBUS
        )
    }

    // -------------------------------------------------------------- 线路详情

    override suspend fun getLineDetail(
        city: TransitCity,
        request: LineDetailRequest
    ): BusLineDetail = coroutineScope {
        val ref = parseLineId(request.lineId)
            ?: throw IllegalArgumentException("Invalid SmartBus lineId: ${request.lineId}")
        val cityCode = ref.cityCode.ifBlank { resolveCityCode(city) }
        val table = client.getCityTable(cityCode)
            ?: throw IllegalStateException("SmartBus city not found: $cityCode")

        // 优先用整城站表缓存；若整城站表挂了或缺失该线，自动走 Struts `!getLineStation.shtml` 按单线补全
        var stops = table.stopsOf(ref.lineCode, ref.direction)
        var reverseStops = table.stopsOf(ref.lineCode, 1 - ref.direction)
        var lineMeta = table.lines.firstOrNull {
            it.lineCode == ref.lineCode && it.direction == ref.direction
        }
        var reverseMeta = table.lines.firstOrNull {
            it.lineCode == ref.lineCode && it.direction == 1 - ref.direction
        }

        if (stops.isEmpty()) {
            val perLine = suspendRunCatching {
                client.getLineStations(cityCode, ref.lineCode)
            }.getOrNull()
            if (perLine != null) {
                stops = perLine.stationsByDirection[ref.direction].orEmpty()
                if (stops.isNotEmpty()) {
                    lineMeta = perLine.lines.firstOrNull { it.direction == ref.direction } ?: lineMeta
                }
                if (reverseStops.isEmpty()) {
                    reverseStops = perLine.stationsByDirection[1 - ref.direction].orEmpty()
                    if (reverseStops.isNotEmpty()) {
                        reverseMeta = perLine.lines.firstOrNull { it.direction == 1 - ref.direction } ?: reverseMeta
                    }
                }
            }
        }

        if (stops.isEmpty()) {
            throw IllegalStateException("SmartBus line has no stops: ${request.lineId}")
        }

        val targetOrder = request.targetOrder
            ?.takeIf { it in 1..stops.size }
            ?: stops.size
        val targetStation = stops.firstOrNull { it.order == targetOrder } ?: stops.last()

        // 并发请求：实时全线车辆、目标站预计到达、首末班与票价、下一班发车时刻
        val liveDeferred = async {
            suspendRunCatching {
                client.getLiveBuses(cityCode, ref.lineCode, ref.direction)
            }.getOrDefault(emptyList())
        }
        val arrivalsDeferred = async {
            suspendRunCatching {
                client.getArrivals(cityCode, ref.lineCode, ref.direction, targetStation.rawOrder)
            }.getOrDefault(emptyList())
        }
        val runInfoDeferred = async {
            suspendRunCatching {
                client.getRunInfo(cityCode, ref.lineCode, ref.direction)
            }.getOrNull()
        }
        val nextDepartureDeferred = async {
            suspendRunCatching {
                client.getNextBusTime(cityCode, ref.lineCode, ref.direction)
            }.getOrNull()
        }

        val liveVehicles = liveDeferred.await()
        val arrivals = arrivalsDeferred.await()
        val runInfo = runInfoDeferred.await()
        val nextDeparture = nextDepartureDeferred.await()

        val current = toDirection(cityCode, lineMeta, ref, stops, runInfo)
        val reverse = if (reverseStops.isEmpty()) {
            null
        } else {
            toDirection(
                cityCode = cityCode,
                meta = reverseMeta,
                ref = SmartBusLineRef(cityCode, ref.lineCode, 1 - ref.direction, ref.lineName),
                stops = reverseStops,
                runInfo = null
            )
        }

        val buses = if (liveVehicles.isNotEmpty()) {
            mapLiveVehicles(
                vehicles = liveVehicles,
                stops = stops,
                arrivals = arrivals,
                targetOrder = targetOrder
            )
        } else {
            arrivals.map { toArrivalOnlyLiveBus(it, targetOrder, targetStation.name) }
        }

        val nowMillis = wallClock.now().toEpochMilliseconds()
        val nowLocal = ArrivalText.localTimeOf(nowMillis, zone)
        val operatingState = if (
            buses.isEmpty() &&
            nextDeparture.isNullOrBlank() &&
            ArrivalText.isPastLastBus(nowLocal, current.firstTime, current.lastTime)
        ) {
            LineOperatingState.ENDED
        } else {
            LineOperatingState.RUNNING
        }

        val statusDescription = when {
            operatingState == LineOperatingState.ENDED -> "末班已过"
            buses.isEmpty() && !nextDeparture.isNullOrBlank() -> "下一班预计 $nextDeparture 发车"
            buses.isEmpty() -> "暂无实时车辆信息"
            else -> ""
        }

        BusLineDetail(
            line = current,
            reverseDirection = reverse,
            stops = stops.map { toBusStop(it) },
            buses = buses,
            operatingState = operatingState,
            statusDescription = statusDescription,
            nextDepartureFromStart = nextDeparture,
            targetOrder = targetOrder,
            updatedAtMillis = nowMillis
        )
    }

    // -------------------------------------------------------------- 时刻表

    override suspend fun getTimetable(
        city: TransitCity,
        line: BusLineDirection,
        atTimeHHMM: String?
    ): LineTimetable = coroutineScope {
        val ref = parseLineId(line.lineId)
        val cityCode = ref?.cityCode?.takeIf { it.isNotBlank() } ?: resolveCityCode(city)
        val runInfoDeferred = async {
            if (ref != null && cityCode.isNotBlank()) {
                suspendRunCatching {
                    client.getRunInfo(cityCode, ref.lineCode, ref.direction)
                }.getOrNull()
            } else null
        }
        val nextBusDeferred = async {
            if (ref != null && cityCode.isNotBlank()) {
                suspendRunCatching {
                    client.getNextBusTime(cityCode, ref.lineCode, ref.direction)
                }.getOrNull()
            } else null
        }

        val runInfo = runInfoDeferred.await()
        val nextBus = nextBusDeferred.await()
        val firstTime = runInfo?.firstTime?.ifBlank { line.firstTime }.orEmpty()
        val lastTime = runInfo?.lastTime?.ifBlank { line.lastTime }.orEmpty()
        val price = runInfo?.price?.ifBlank { line.price }.orEmpty()

        val hoursPart = if (firstTime.isNotBlank() && lastTime.isNotBlank()) {
            "运营首末班：$firstTime - $lastTime"
        } else ""
        val pricePart = if (price.isNotBlank()) "票价：$price" else ""
        val extra = listOf(hoursPart, pricePart).filter { it.isNotBlank() }.joinToString(" · ")
        val depDesc = if (extra.isNotBlank()) {
            "公交e出行暂不提供完整时刻表，请参考$extra"
        } else {
            "公交e出行暂不提供首末站时刻表"
        }

        LineTimetable(
            lineId = line.lineId,
            lineName = line.name,
            nextDeparture = nextBus,
            nextDepartureSource = if (!nextBus.isNullOrBlank()) "始发站下一班" else null,
            depDesc = depDesc
        )
    }

    // -------------------------------------------------------------- 轨迹与公告

    override suspend fun getLineTrack(
        city: TransitCity,
        line: BusLineDirection
    ): List<TrackPoint> {
        val ref = parseLineId(line.lineId) ?: return emptyList()
        val cityCode = ref.cityCode.ifBlank { resolveCityCode(city) }
        if (cityCode.isBlank()) return emptyList()
        return suspendRunCatching {
            client.getLineTrack(cityCode, ref.lineCode, ref.direction)
        }.getOrDefault(emptyList()).map { TrackPoint(wgsLat = it.wgsLat, wgsLng = it.wgsLng) }
    }

    override suspend fun getCityNotices(city: TransitCity): List<TransitNotice> {
        val cityCode = resolveCityCode(city)
        if (cityCode.isBlank()) return emptyList()
        return suspendRunCatching {
            client.getNotices(cityCode, beginIndex = 1, length = 20)
        }.getOrDefault(emptyList()).map {
            TransitNotice(id = it.id, title = it.title, content = it.content, date = it.date)
        }
    }

    // ---------------------------------------------------------------- 实时车辆映射

    /**
     * 将 `POST /` 返回的多辆实时车辆映射为 [LiveBus]，并按 `busCode` 融合 `/SumComeTime` 预计到站钟点。
     */
    private fun mapLiveVehicles(
        vehicles: List<SmartBusLiveVehicle>,
        stops: List<SmartBusStation>,
        arrivals: List<SmartBusArrival>,
        targetOrder: Int
    ): List<LiveBus> {
        if (vehicles.isEmpty() || stops.isEmpty()) return emptyList()
        val busStops = stops.map { toBusStop(it) }
        val stopByRawOrder = stops.associateBy { it.rawOrder }
        val arrivalByBusCode = arrivals.associateBy { it.busNo }

        return vehicles.mapNotNull { vehicle ->
            val passedStop = resolvePassedStop(vehicle, stops, stopByRawOrder) ?: return@mapNotNull null
            val passedOrder = passedStop.order
            val isAtTerminal = passedOrder >= stops.size
            val distToPassed = RouteProjectionMath.calculateDistanceMeters(
                vehicle.wgsLat,
                vehicle.wgsLng,
                passedStop.wgsLat,
                passedStop.wgsLng
            )
            val isArrived = vehicle.statusType == 0 ||
                isAtTerminal ||
                (vehicle.speedKmh < PARKED_SPEED_KMH && distToPassed != null && distToPassed <= PARKED_AT_STOP_METERS)

            val busOrder: Int
            val segmentProgress: Float
            if (isArrived) {
                busOrder = passedOrder
                segmentProgress = 1.0f
            } else {
                busOrder = (passedOrder + 1).coerceAtMost(stops.size)
                val prevStop = busStops.getOrNull(passedOrder - 1)
                val nextStop = busStops.getOrNull(busOrder - 1)
                segmentProgress = RouteProjectionMath.computeSegmentProgress(
                    busLat = vehicle.wgsLat,
                    busLng = vehicle.wgsLng,
                    isArrived = false,
                    prevStop = prevStop,
                    targetStop = nextStop
                )
            }

            val distanceToTarget = computeDistanceToTargetMeters(
                vehicle = vehicle,
                stops = stops,
                busOrder = busOrder,
                isArrived = isArrived,
                segmentProgress = segmentProgress,
                targetOrder = targetOrder
            )

            // 只给尚未开过目标站的车辆挂目标站 ETA，避免已过站车辆错挂到站时间
            val arrival = if (busOrder <= targetOrder) arrivalByBusCode[vehicle.busCode] else null
            val etaSeconds = arrival?.etaSeconds ?: -1
            val expectedClock = arrival?.let { ArrivalText.clockText(it.arrivalClock) }
            val nextStopName = stops.getOrNull(busOrder - 1)?.name

            LiveBus(
                busId = vehicle.busCode,
                plateOrFleetNo = vehicle.plateNo.ifBlank { vehicle.busCode },
                order = busOrder,
                segmentProgress = segmentProgress,
                isArrived = isArrived,
                wgsLat = vehicle.wgsLat,
                wgsLng = vehicle.wgsLng,
                speedKmh = vehicle.speedKmh,
                capacityLevel = -1,
                distanceToTargetMeters = distanceToTarget,
                etaSeconds = etaSeconds,
                expectedArrivalTimeText = expectedClock,
                nextStopName = nextStopName,
                bearing = vehicle.bearing,
                isAirConditioned = vehicle.isAirConditioned,
                statusType = vehicle.statusType,
                timestampSeconds = vehicle.timestampSeconds
            )
        }.sortedWith(compareBy<LiveBus> { it.order }.thenBy { it.segmentProgress })
    }

    /**
     * 把车辆的 `passStationRaw` 映射到本方向站表里的具体站点：
     * 1. 优先精确匹配 `rawOrder`（兼容下行倒序编号）；
     * 2. 次选匹配规范 `order`；
     * 3. 兜底按车辆 GPS 坐标找最近站点。
     */
    private fun resolvePassedStop(
        vehicle: SmartBusLiveVehicle,
        stops: List<SmartBusStation>,
        stopByRawOrder: Map<Int, SmartBusStation>
    ): SmartBusStation? {
        if (vehicle.passStationRaw > 0) {
            stopByRawOrder[vehicle.passStationRaw]?.let { return it }
            stops.firstOrNull { it.order == vehicle.passStationRaw }?.let { return it }
        }
        if (vehicle.wgsLat != 0.0 && vehicle.wgsLng != 0.0) {
            return stops.minByOrNull { stop ->
                RouteProjectionMath.calculateDistanceMeters(
                    vehicle.wgsLat,
                    vehicle.wgsLng,
                    stop.wgsLat,
                    stop.wgsLng
                ) ?: Int.MAX_VALUE
            }
        }
        return null
    }

    /**
     * 计算车辆到目标站的沿线剩余距离（米）：优先累加站间距 `segmentDistanceMeters`，缺省用相邻站直线距离。
     */
    private fun computeDistanceToTargetMeters(
        vehicle: SmartBusLiveVehicle,
        stops: List<SmartBusStation>,
        busOrder: Int,
        isArrived: Boolean,
        segmentProgress: Float,
        targetOrder: Int
    ): Int? {
        if (busOrder > targetOrder || targetOrder !in 1..stops.size) return null
        if (busOrder == targetOrder && isArrived) return 0

        var totalMeters = 0.0
        var hasSegment = false

        // 当前所在区间 (busOrder - 1 -> busOrder) 的剩余部分
        if (!isArrived && busOrder >= 2) {
            val segLen = segmentLengthMeters(stops[busOrder - 2], stops[busOrder - 1])
            if (segLen != null) {
                totalMeters += segLen * (1.0 - segmentProgress.coerceIn(0f, 1f))
                hasSegment = true
            }
        }

        // 后续完整区间 (busOrder -> targetOrder)
        for (idx in (busOrder - 1) until (targetOrder - 1)) {
            val segLen = segmentLengthMeters(stops[idx], stops[idx + 1])
            if (segLen != null) {
                totalMeters += segLen
                hasSegment = true
            }
        }

        if (hasSegment) return totalMeters.roundToInt().coerceAtLeast(0)

        // 兜底：车辆坐标到目标站直线距离
        val targetStop = stops[targetOrder - 1]
        return RouteProjectionMath.calculateDistanceMeters(
            vehicle.wgsLat,
            vehicle.wgsLng,
            targetStop.wgsLat,
            targetStop.wgsLng
        )
    }

    private fun segmentLengthMeters(from: SmartBusStation, to: SmartBusStation): Double? {
        if (from.segmentDistanceMeters > 0.0) return from.segmentDistanceMeters
        return RouteProjectionMath.calculateDistanceMeters(
            from.wgsLat,
            from.wgsLng,
            to.wgsLat,
            to.wgsLng
        )?.toDouble()
    }

    // ---------------------------------------------------------------- 基础映射

    private fun toDirection(cityCode: String, line: SmartBusLine): BusLineDirection =
        BusLineDirection(
            lineId = buildLineId(cityCode, line.lineCode, line.direction, line.lineName),
            name = line.lineName,
            lineNo = line.lineName,
            direction = line.direction,
            startStop = line.startStop,
            endStop = line.endStop,
            firstTime = line.firstTime,
            lastTime = line.lastTime,
            source = DataSourceType.SMARTBUS
        )

    /** 站点页 / 附近站里的一行：首末站优先取线路表，缺了用该方向站表首尾补 */
    private fun directionAt(
        table: SmartBusCityTable,
        cityCode: String,
        station: SmartBusStation
    ): BusLineDirection {
        val stops = table.stopsOf(station.lineCode, station.direction)
        if (stops.isEmpty()) {
            return BusLineDirection(
                lineId = buildLineId(cityCode, station.lineCode, station.direction, station.lineName),
                name = station.lineName,
                lineNo = station.lineName,
                direction = station.direction,
                startStop = "",
                endStop = "",
                source = DataSourceType.SMARTBUS
            )
        }
        val meta = table.lines.firstOrNull {
            it.lineCode == station.lineCode && it.direction == station.direction
        }
        return toDirection(
            cityCode = cityCode,
            meta = meta,
            ref = SmartBusLineRef(cityCode, station.lineCode, station.direction, station.lineName),
            stops = stops,
            runInfo = null
        )
    }

    /** 站表才是首末站的可信来源，线路表缺字段时用它补；同时合并 RunInfo 的首末班与票价 */
    private fun toDirection(
        cityCode: String,
        meta: SmartBusLine?,
        ref: SmartBusLineRef,
        stops: List<SmartBusStation>,
        runInfo: SmartBusRunInfo?
    ): BusLineDirection {
        val lineName = meta?.lineName?.takeIf { it.isNotBlank() } ?: ref.lineName
        val firstTime = runInfo?.firstTime?.ifBlank { meta?.firstTime.orEmpty() }
            ?: meta?.firstTime.orEmpty()
        val lastTime = runInfo?.lastTime?.ifBlank { meta?.lastTime.orEmpty() }
            ?: meta?.lastTime.orEmpty()
        val price = runInfo?.price.orEmpty()
        return BusLineDirection(
            lineId = buildLineId(cityCode, ref.lineCode, ref.direction, lineName),
            name = lineName,
            lineNo = lineName,
            direction = ref.direction,
            startStop = meta?.startStop?.takeIf { it.isNotBlank() } ?: stops.first().name,
            endStop = meta?.endStop?.takeIf { it.isNotBlank() } ?: stops.last().name,
            firstTime = firstTime,
            lastTime = lastTime,
            price = price,
            source = DataSourceType.SMARTBUS,
            airConditionedPrice = runInfo?.airConditionedPrice.orEmpty(),
            airConfigValue = runInfo?.airConfigValue.orEmpty()
        )
    }

    private fun toBusStop(station: SmartBusStation): BusStop = BusStop(
        stopId = station.order.toString(),
        name = station.name,
        order = station.order,
        wgsLat = station.wgsLat,
        wgsLng = station.wgsLng,
        segmentDistanceMeters = station.segmentDistanceMeters
    )

    /**
     * 仅来自 `/SumComeTime` 的兜底映射（当 `POST /` 未返回车辆位置时使用）：
     * 协议只给「车号 + 到站钟点」，[order] 填目标站序、[segmentProgress] 填 0、无坐标，让上游按 ETA 处理。
     */
    private fun toArrivalOnlyLiveBus(arrival: SmartBusArrival, targetOrder: Int, targetName: String): LiveBus = LiveBus(
        busId = arrival.busNo,
        plateOrFleetNo = arrival.busNo,
        order = targetOrder,
        segmentProgress = 0f,
        isArrived = false,
        wgsLat = 0.0,
        wgsLng = 0.0,
        speedKmh = 0.0,
        capacityLevel = -1,
        etaSeconds = arrival.etaSeconds,
        expectedArrivalTimeText = ArrivalText.clockText(arrival.arrivalClock),
        nextStopName = targetName.takeIf { it.isNotBlank() }
    )

    private fun statusTextOf(targetOrder: Int, bus: LiveBus?): String {
        if (bus == null) return "暂无实时数据"
        if (ArrivalRules.isBusArrivedAtOrder(targetOrder, bus)) return "已到站"
        ArrivalText.minutesText(bus.etaSeconds)?.let { return it }
        if (bus.hasValidProgress) {
            val stopsAway = (targetOrder - bus.order).coerceAtLeast(0)
            return if (stopsAway == 0) "即将到站" else "还有 $stopsAway 站"
        }
        val clock = bus.expectedArrivalTimeText?.takeIf { it.isNotBlank() }
        return if (clock != null) "预计 $clock 到达" else "暂无实时数据"
    }

    private fun resolveDistance(
        userLat: Double?,
        userLng: Double?,
        stopLat: Double,
        stopLng: Double
    ): Int? {
        if (userLat == null || userLng == null || userLat <= 0.0 || userLng <= 0.0) return null
        if (stopLat == 0.0 || stopLng == 0.0) return null
        return RouteProjectionMath.calculateDistanceMeters(userLat, userLng, stopLat, stopLng)
    }
}

/** 拆出来的线路 id 四段 */
data class SmartBusLineRef(
    val cityCode: String,
    val lineCode: String,
    val direction: Int,
    val lineName: String
)
