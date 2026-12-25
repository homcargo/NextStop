package com.trackr.core.network.remote.smartbus

import com.trackr.core.domain.arrival.ArrivalText
import com.trackr.core.domain.platform.MonotonicClock
import com.trackr.core.domain.platform.ProcessMonotonicClock
import com.trackr.core.network.json.JSONArray
import com.trackr.core.network.json.JSONObject
import com.trackr.core.network.remote.common.BaseTransitApiClient
import com.trackr.core.network.remote.common.SingleFlightCache
import com.trackr.core.network.remote.common.suspendRunCatching
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.content.TextContent
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.formUrlEncode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.io.IOException
import kotlin.time.Clock

/**
 * 公交e出行（`main.smart.HY`，山东恒宇）全国实时公交直连 API 客户端。
 *
 * 通过对官方客户端（v3.1.1）实机抓包与多城市（岳阳、安丘、安庆、沧州、衡水、马鞍山、临湘、荆门）实测，
 * 协议分为两套服务（均支持无签名直连）：
 *
 * 1. **实时 / Go（或新版 Spring Boot）服务** `http://{ip}:{Socket_Port}`：
 *    - `POST /`（`lineCode`, `sxx`, `IMEI`）：全线在途车辆实时位置数组（车号、车牌、WGS-84 经纬度、速度、航向、`passStation`、`lx` 进出站状态、空调标志等）
 *    - `POST /GetXL/AllLine`：全城线路与方向表（含首末站名与站数）
 *    - `POST /getStationList`：全城「线路×站点」扁平表（不传 `xxpx=1`，以保持与 `passStation`、`SumComeTime` 原始站号一致）
 *    - `POST /SumComeTime`（`xl`, `zd`, `sxx`）：指定站点的车辆预计到达时刻（纯文本 `37预计到达时间:17:51:40`；部分新版城市返回 404）
 *    - `POST /GetXL/RunInfo`（`xl`, `sxx`）：首末班时间与票价（`{"RunTime":"06:00:00---20:30:00","PJ":"2.00","PJac":""}`）
 *    - `POST /GetRunBusTime`（`xl`, `sxx`）：发车时段兜底（如 `08:10---17:00`）
 *    - `POST /GetNextBusTime`（`xl`, `sxx`）：始发站下一班发车时刻（如 `17:53`）
 *    - `GET  /GetXL/LineJDWD?xl=...&sxx=...`：线路轨迹 WGS-84 经纬度点序列
 *    - `POST /GetInfo/Notice`（`B`, `Len`, `Date`）：公交公告列表
 *
 * 2. **静态 / Struts 服务** `http://{ip}:{BS_Port}/sdhyschedule/PhoneQueryAction!...shtml`（`BUS_SERVER_TAG == 0` 时可用）：
 *    - `POST !getLineInfo.shtml`：全城线路编号与名称表
 *    - `POST !getZDXX.shtml`：全城站点表（`{"list":[{"XL","XLMC","ZD","ZDNAME","SXX","JD","WD"}]}`，当 Go `/getStationList` 异常时的关键兜底）
 *    - `POST !getLineStation.shtml`（`lineCode`）：单条线路正反方向完整信息、WGS-84 站点经纬度与站间距 `staDis`
 *    - `POST !getVersion.shtml`（`version`）：站点库版本号
 *
 * 关键协议细节：
 * 1. `getStationList` / `getZDXX.shtml` 的坐标按 `jd / 600000`、`wd / 600000` 解码为 WGS-84；
 *    `getLineStation.shtml`、`POST /` 与 `LineJDWD` 直接返回十进制度 WGS-84。脏值或越界值统一归零。
 * 2. **下行（`sxx = 1`）站号倒序规则**：恒宇底层数据库对下行通常按 `maxOrder → 1` 编号（起站为最大号、终站为 1），
 *    `POST /` 的 `passStation` 与 `SumComeTime` 的 `zd` 均使用该原始编号（[SmartBusStation.rawOrder]），
 *    客户端内部结合首末站名自动归一为规范行驶站序 `1..N`（[SmartBusStation.order]），同时保留 `rawOrder` 供实时映射与请求使用。
 */
class SmartBusApiClient(
    httpClient: HttpClient,
    /** 单调时钟：各级缓存的有效期；测试可注入 */
    private val clock: MonotonicClock = ProcessMonotonicClock,
    /** 墙钟：把「预计到达时间」换算成剩余秒数；测试可注入 */
    private val wallClock: Clock = Clock.System,
    /** 时区：服务器给的是本地钟点；测试可注入 */
    private val zone: TimeZone = TimeZone.currentSystemDefault()
) : BaseTransitApiClient(httpClient) {

    companion object {
        /** 引导地址，两个都挂才走硬编码兜底 */
        val BOOTSTRAP_URLS = listOf(
            "http://123.232.38.10:9999/androidData?city=0",
            "http://113.128.251.52:9999/androidData?city=0"
        )

        /**
         * 引导全挂时的兜底城市（对应 `DBHelper.insertCityIPInfo`）。
         * 城市编码用 `fb_` 前缀，避免和真实行政区划码撞车。
         */
        val FALLBACK_CITIES = listOf(
            SmartBusCity("乐山", "fb_乐山", "220.166.160.231", 4001, 7006),
            SmartBusCity("兖州", "fb_兖州", "111.17.210.151", 7077, 7078)
        )

        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 12)"

        /** 部分城市服务器常年不响应，单请求超时必须比全局 20 秒短 */
        const val REQUEST_TIMEOUT_MS = 12_000L

        /** 坐标除数：`jd / 600000` = 经度，`wd / 600000` = 纬度 */
        const val COORD_DIVISOR = 600000.0

        /** 引导城市表缓存时长 */
        const val CITY_TTL_MS = 12 * 60 * 60 * 1000L

        /** 线路表、站表、首末班与票价、轨迹缓存时长 */
        const val STATIC_TTL_MS = 12 * 60 * 60 * 1000L

        /** 实时车辆位置短缓存（官方 App 轮询周期为 5 秒） */
        const val LIVE_BUS_TTL_MS = 5_000L

        /** 实时到站预测短缓存 */
        const val ARRIVAL_TTL_MS = 10_000L

        /** 下一班发车时刻短缓存 */
        const val NEXT_BUS_TTL_MS = 30_000L

        /** 站表与车辆脏坐标过滤范围（中国境内） */
        private const val MIN_LAT = 3.0
        private const val MAX_LAT = 54.0
        private const val MIN_LNG = 73.0
        private const val MAX_LNG = 136.0

        /** `1273预计到达时间:10:33:40`；也可能一行多条 */
        private val ARRIVAL_REGEX = Regex("""(\S{1,24}?)预计到达时间[:：]\s*(\d{1,2}:\d{2}(?::\d{2})?)""")

        /** 首末班时间段分隔符，兼容 `06:00:00---20:30:00`、`06:30--19:30`、`06:30-19:30`、`06:30~19:30` */
        private val RUN_TIME_RANGE_REGEX = Regex("""(\d{1,2}:\d{2}(?::\d{2})?)\s*(?:-+|~|～|至)\s*(\d{1,2}:\d{2}(?::\d{2})?)""")
    }

    private val cityCache = SingleFlightCache<String, List<SmartBusCity>>(
        ttlMillis = CITY_TTL_MS,
        maxEntries = 4,
        clock = clock
    )

    private val tableCache = SingleFlightCache<String, SmartBusCityTable>(
        ttlMillis = STATIC_TTL_MS,
        maxEntries = 16,
        clock = clock
    )

    private val lineStationsCache = SingleFlightCache<String, SmartBusLineStations>(
        ttlMillis = STATIC_TTL_MS,
        maxEntries = 128,
        clock = clock
    )

    private val liveBusCache = SingleFlightCache<String, List<SmartBusLiveVehicle>>(
        ttlMillis = LIVE_BUS_TTL_MS,
        maxEntries = 128,
        clock = clock
    )

    private val arrivalCache = SingleFlightCache<String, List<SmartBusArrival>>(
        ttlMillis = ARRIVAL_TTL_MS,
        maxEntries = 128,
        clock = clock
    )

    private val runInfoCache = SingleFlightCache<String, SmartBusRunInfo>(
        ttlMillis = STATIC_TTL_MS,
        maxEntries = 256,
        clock = clock
    )

    private val nextBusCache = SingleFlightCache<String, String>(
        ttlMillis = NEXT_BUS_TTL_MS,
        maxEntries = 128,
        clock = clock
    )

    private val trackCache = SingleFlightCache<String, List<SmartBusGeoPoint>>(
        ttlMillis = STATIC_TTL_MS,
        maxEntries = 64,
        clock = clock
    )

    // ---------------------------------------------------------------- 引导

    /**
     * 全国城市表（含每城的服务器地址），引导失败时退回 [FALLBACK_CITIES]
     */
    suspend fun getCities(): List<SmartBusCity> = cityCache.get("all") { fetchCities() }

    /** 按城市编码反查服务器地址 */
    suspend fun findCity(cityCode: String): SmartBusCity? =
        getCities().firstOrNull { it.cityCode == cityCode }

    private suspend fun fetchCities(): List<SmartBusCity> {
        for (url in BOOTSTRAP_URLS) {
            val parsed = try {
                fetchBootstrap(url)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                emptyList()
            }
            if (parsed.isNotEmpty()) return parsed
        }
        return FALLBACK_CITIES
    }

    private suspend fun fetchBootstrap(urlString: String): List<SmartBusCity> = withContext(Dispatchers.IO) {
        val response = executeHttpCall {
            method = HttpMethod.Post
            url(urlString)
            header("User-Agent", USER_AGENT)
            timeout { requestTimeoutMillis = REQUEST_TIMEOUT_MS }
            setBody(TextContent("", ContentType.Application.FormUrlEncoded))
        }
        if (!response.isSuccessful) {
            throw IOException("HTTP ${response.code} error for ${response.safeUrl}")
        }
        val array = JSONArray(response.body)
        val cities = ArrayList<SmartBusCity>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val name = item.optString("CityName").trim()
            val ip = item.optString("IP").trim()
            val goPort = item.optString("Socket_Port").toIntOrNull() ?: 0
            if (name.isBlank() || ip.isBlank() || goPort <= 0) continue
            val code = item.optString("CityCode").trim().ifBlank { "sb_$name" }
            cities.add(
                SmartBusCity(
                    cityName = name,
                    cityCode = code,
                    ip = ip,
                    strutsPort = item.optString("BS_Port").toIntOrNull() ?: 80,
                    goPort = goPort,
                    centerLng = item.optString("Center_X").toDoubleOrNull() ?: 0.0,
                    centerLat = item.optString("Center_Y").toDoubleOrNull() ?: 0.0,
                    busServerTag = item.optString("BUS_SERVER_TAG").toIntOrNull() ?: 0
                )
            )
        }
        cities
    }

    // ------------------------------------------------------------ 城市线路表与站表

    /**
     * 一个城市的线路表 + 站表索引。站表是整城扁平表，一次拉下来建索引后 12 小时复用。
     * 城市不在引导表里返回 null。
     */
    suspend fun getCityTable(cityCode: String): SmartBusCityTable? {
        val city = findCity(cityCode) ?: return null
        val table = tableCache.get(cityCode) { fetchCityTable(city) }
        // 站表是搜索站点和附近站的根基：这次没拿到就别把空表缓存 12 小时，下次请求重试
        if (table.stationsByLine.isEmpty()) tableCache.invalidate(cityCode)
        return table
    }

    private suspend fun fetchCityTable(city: SmartBusCity): SmartBusCityTable {
        val allLines = try {
            fetchLinesFromGo(city)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            emptyList()
        }

        // 优先 Go `/getStationList`（不传 xxpx=1 保持原始站号），失败时回退官方 App 用的 Struts `!getZDXX.shtml`
        val rawStations = try {
            fetchStationsFromGo(city)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            emptyList()
        }.ifEmpty {
            if (city.hasStruts) {
                try {
                    fetchStationsFromStruts(city)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    emptyList()
                }
            } else {
                emptyList()
            }
        }

        val lineMetaByKey = allLines.associateBy { "${it.lineCode}|${it.direction}" }
        val lineNameByCode = allLines.associate { it.lineCode to it.lineName }

        // 先按「线路|方向」分组，再用首末站名将每条方向归一化为规范行驶顺序（1..N），同时保留 rawOrder
        val rawByLine = LinkedHashMap<String, MutableList<SmartBusStation>>()
        for (station in rawStations) {
            val resolvedLineName = lineNameByCode[station.lineCode]?.takeIf { it.isNotBlank() }
                ?: station.lineName
            val enriched = if (resolvedLineName != station.lineName) {
                station.copy(lineName = resolvedLineName)
            } else {
                station
            }
            rawByLine.getOrPut(enriched.lineKey) { ArrayList() }.add(enriched)
        }

        val byLine = LinkedHashMap<String, List<SmartBusStation>>(rawByLine.size)
        val byName = LinkedHashMap<String, MutableList<SmartBusStation>>()
        for ((key, group) in rawByLine) {
            val direction = group.firstOrNull()?.direction ?: 0
            val normalized = normalizeDirectionStops(
                direction = direction,
                rawStops = group,
                lineMeta = lineMetaByKey[key]
            )
            byLine[key] = normalized
            for (station in normalized) {
                byName.getOrPut(station.name) { ArrayList() }.add(station)
            }
        }

        // AllLine 挂掉的城市用站表反推线路表
        val lines = allLines.ifEmpty { deriveLinesFromStations(byLine) }

        return SmartBusCityTable(
            city = city,
            lines = lines,
            stationsByLine = byLine,
            stationsByName = byName
        )
    }

    /**
     * 将原始站点序列归一化为按行驶方向递增的 `1..N`（[SmartBusStation.order]），
     * 同时保留服务器原始站号 [SmartBusStation.rawOrder] 以匹配 `passStation` 与 `SumComeTime.zd`。
     */
    internal fun normalizeDirectionStops(
        direction: Int,
        rawStops: List<SmartBusStation>,
        lineMeta: SmartBusLine?
    ): List<SmartBusStation> {
        if (rawStops.isEmpty()) return emptyList()
        val asc = rawStops.sortedBy { it.rawOrder }
        val ordered = if (direction == 0 || asc.size <= 1) {
            asc
        } else {
            val descending = shouldReverseDownlink(asc, rawStops, lineMeta)
            if (descending) asc.reversed() else asc
        }
        return ordered.mapIndexed { idx, station ->
            station.copy(order = idx + 1)
        }
    }

    /**
     * 判断下行（`sxx = 1`）是否按 `rawOrder` 倒序行驶（恒宇默认：起点 = maxOrder，终点 = 1）。
     */
    private fun shouldReverseDownlink(
        asc: List<SmartBusStation>,
        originalOrder: List<SmartBusStation>,
        lineMeta: SmartBusLine?
    ): Boolean {
        val start = lineMeta?.startStop?.trim().orEmpty()
        val end = lineMeta?.endStop?.trim().orEmpty()
        if (start.isNotEmpty() || end.isNotEmpty()) {
            val firstName = asc.first().name
            val lastName = asc.last().name
            val ascScore = (if (start.isNotEmpty() && firstName == start) 1 else 0) +
                (if (end.isNotEmpty() && lastName == end) 1 else 0)
            val descScore = (if (start.isNotEmpty() && lastName == start) 1 else 0) +
                (if (end.isNotEmpty() && firstName == end) 1 else 0)
            if (descScore != ascScore) return descScore > ascScore
        }
        // 缺少首末站元数据时：若服务端返回数组本身就是从大站号排到小站号（如安庆 getStationList），则倒序
        return originalOrder.first().rawOrder > originalOrder.last().rawOrder
    }

    /**
     * Go `/GetXL/AllLine`：一次给全城所有方向，字段是 PascalCase
     */
    private suspend fun fetchLinesFromGo(city: SmartBusCity): List<SmartBusLine> {
        val body = postForm("${city.goBase}/GetXL/AllLine", emptyMap())
        val json = JSONObject(body)
        val array = json.optJSONArray("Lines") ?: json.optJSONArray("lines") ?: return emptyList()
        val lines = ArrayList<SmartBusLine>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val code = item.optString("LineNo").trim()
            val name = item.optString("LineName").trim()
            if (code.isBlank() || name.isBlank()) continue
            val beginNo = item.optString("StationBeginNo").toIntOrNull() ?: 1
            val endNo = item.optString("StationEndNo").toIntOrNull() ?: beginNo
            lines.add(
                SmartBusLine(
                    lineCode = code,
                    lineName = name,
                    direction = item.optString("Sxx").toIntOrNull() ?: 0,
                    startStop = item.optString("StationBegin").trim(),
                    endStop = item.optString("StationEnd").trim(),
                    stationCount = (endNo - beginNo + 1).coerceAtLeast(0)
                )
            )
        }
        return lines
    }

    /**
     * Struts `PhoneQueryAction!getLineInfo.shtml`：全城线路编号与名称表（AllLine 与站表都挂时兜底）
     */
    suspend fun fetchLinesFromStruts(cityCode: String): List<SmartBusLine> {
        val city = findCity(cityCode) ?: return emptyList()
        if (!city.hasStruts) return emptyList()
        val body = postForm("${city.strutsBase}!getLineInfo.shtml", emptyMap())
        val json = JSONObject(body)
        val array = json.optJSONArray("lineList")
            ?: json.optJSONArray("Lines")
            ?: json.optJSONArray("data")
            ?: return emptyList()
        val result = ArrayList<SmartBusLine>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val code = item.optString("lineCode").trim()
            val name = item.optString("lineName").trim()
            if (code.isBlank() || name.isBlank()) continue
            val rawDir = item.optString("sxx").trim().toIntOrNull()
            val dirs = if (rawDir != null) listOf(rawDir) else listOf(0, 1)
            for (direction in dirs) {
                result.add(
                    SmartBusLine(
                        lineCode = code,
                        lineName = name,
                        direction = direction,
                        startStop = item.optString("beginStation").trim(),
                        endStop = item.optString("endStation").trim(),
                        stationCount = 0,
                        firstTime = normalizeClock(item.optString("beginTime")),
                        lastTime = normalizeClock(item.optString("endTime"))
                    )
                )
            }
        }
        return result
    }

    private fun deriveLinesFromStations(
        byLine: Map<String, List<SmartBusStation>>
    ): List<SmartBusLine> = byLine.entries.mapNotNull { (_, stops) ->
        if (stops.isEmpty()) return@mapNotNull null
        val first = stops.first()
        SmartBusLine(
            lineCode = first.lineCode,
            lineName = first.lineName,
            direction = first.direction,
            startStop = first.name,
            endStop = stops.last().name,
            stationCount = stops.size
        )
    }

    /**
     * Go `/getStationList`：整城「线路×站点」扁平表。
     * 不附带 `xxpx=1`，避免新版 Spring Boot 服务端将下行站号重排而与实时 `passStation` 错位。
     */
    private suspend fun fetchStationsFromGo(city: SmartBusCity): List<SmartBusStation> {
        val body = postForm("${city.goBase}/getStationList", emptyMap())
        val array = JSONArray(body)
        val stations = ArrayList<SmartBusStation>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val name = item.optString("name").trim()
            val lineCode = item.optString("lineCode").trim()
            if (name.isBlank() || lineCode.isBlank()) continue
            val rawOrder = item.optString("code").toIntOrNull() ?: continue
            val lat = decodeCoord(item.optString("wd"))
            val lng = decodeCoord(item.optString("jd"))
            val valid = isValidChinaCoord(lat, lng)
            val dis = item.optString("dis").trim().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
            stations.add(
                SmartBusStation(
                    lineCode = lineCode,
                    lineName = item.optString("lineName").trim(),
                    direction = item.optString("sxx").toIntOrNull() ?: 0,
                    order = rawOrder,
                    rawOrder = rawOrder,
                    name = name,
                    wgsLat = if (valid) lat else 0.0,
                    wgsLng = if (valid) lng else 0.0,
                    segmentDistanceMeters = dis
                )
            )
        }
        return stations
    }

    /**
     * Struts `PhoneQueryAction!getZDXX.shtml`：官方 App 主用的整城站点表。
     * 响应结构：`{"list":[{"XL":"1","XLMC":"1","ZD":1,"ZDNAME":"城南汽车站","SXX":"0","JD":"67861384","WD":"17483212"}]}`
     */
    private suspend fun fetchStationsFromStruts(city: SmartBusCity): List<SmartBusStation> {
        val body = postForm("${city.strutsBase}!getZDXX.shtml", emptyMap())
        val json = JSONObject(body)
        val array = json.optJSONArray("list") ?: return emptyList()
        val stations = ArrayList<SmartBusStation>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val name = item.optString("ZDNAME").trim()
            val lineCode = item.optString("XL").trim()
            if (name.isBlank() || lineCode.isBlank()) continue
            val rawOrder = item.optString("ZD").trim().toIntOrNull() ?: continue
            val lat = decodeCoord(item.optString("WD"))
            val lng = decodeCoord(item.optString("JD"))
            val valid = isValidChinaCoord(lat, lng)
            stations.add(
                SmartBusStation(
                    lineCode = lineCode,
                    lineName = item.optString("XLMC").trim().ifBlank { lineCode },
                    direction = item.optString("SXX").trim().toIntOrNull() ?: 0,
                    order = rawOrder,
                    rawOrder = rawOrder,
                    name = name,
                    wgsLat = if (valid) lat else 0.0,
                    wgsLng = if (valid) lng else 0.0
                )
            )
        }
        return stations
    }

    /**
     * Struts `PhoneQueryAction!getLineStation.shtml`：按单条线路拉取正反两方向元信息与完整站表。
     * 坐标直接是 WGS-84 十进制度，且带 `staDis` 站间距（米）；整城站表挂掉或不全时按需兜底。
     */
    suspend fun getLineStations(cityCode: String, lineCode: String): SmartBusLineStations? {
        val city = findCity(cityCode) ?: return null
        if (!city.hasStruts) return null
        val key = "$cityCode|$lineCode"
        val result = lineStationsCache.get(key) {
            fetchLineStationsFromStruts(city, lineCode)
        }
        if (result.stationsByDirection.isEmpty()) {
            lineStationsCache.invalidate(key)
            return null
        }
        return result
    }

    private suspend fun fetchLineStationsFromStruts(
        city: SmartBusCity,
        lineCode: String
    ): SmartBusLineStations {
        val body = postForm(
            "${city.strutsBase}!getLineStation.shtml",
            mapOf("lineCode" to lineCode)
        )
        val json = JSONObject(body)
        val lineArray = json.optJSONArray("lineList") ?: JSONArray()
        val lines = ArrayList<SmartBusLine>(lineArray.length())
        for (i in 0 until lineArray.length()) {
            val item = lineArray.optJSONObject(i) ?: continue
            val code = item.optString("lineCode").trim().ifBlank { lineCode }
            val name = item.optString("lineName").trim()
            if (name.isBlank()) continue
            val minOrder = item.optInt("minOrder", 1)
            val maxOrder = item.optInt("maxOrder", minOrder)
            lines.add(
                SmartBusLine(
                    lineCode = code,
                    lineName = name,
                    direction = item.optString("sxx").trim().toIntOrNull() ?: 0,
                    startStop = item.optString("beginStation").trim(),
                    endStop = item.optString("endStation").trim(),
                    stationCount = (maxOrder - minOrder + 1).coerceAtLeast(0),
                    firstTime = normalizeClock(item.optString("beginTime")),
                    lastTime = normalizeClock(item.optString("endTime"))
                )
            )
        }

        val stationArray = json.optJSONArray("stationList") ?: JSONArray()
        val rawByDir = LinkedHashMap<Int, MutableList<SmartBusStation>>()
        for (i in 0 until stationArray.length()) {
            val item = stationArray.optJSONObject(i) ?: continue
            val name = item.optString("stationName").trim()
            if (name.isBlank()) continue
            val rawOrder = item.optInt("stationOrder", 0)
            if (rawOrder <= 0) continue
            val dir = item.optString("sxx").trim().toIntOrNull() ?: 0
            val lat = item.optString("lat").trim().toDoubleOrNull() ?: 0.0
            val lng = item.optString("lon").trim().toDoubleOrNull() ?: 0.0
            val valid = isValidChinaCoord(lat, lng)
            val dis = item.optString("staDis").trim().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
            rawByDir.getOrPut(dir) { ArrayList() }.add(
                SmartBusStation(
                    lineCode = item.optString("lineCode").trim().ifBlank { lineCode },
                    lineName = item.optString("lineName").trim(),
                    direction = dir,
                    order = rawOrder,
                    rawOrder = rawOrder,
                    name = name,
                    wgsLat = if (valid) lat else 0.0,
                    wgsLng = if (valid) lng else 0.0,
                    segmentDistanceMeters = dis
                )
            )
        }

        val metaByDir = lines.associateBy { it.direction }
        val normalizedByDir = LinkedHashMap<Int, List<SmartBusStation>>(rawByDir.size)
        for ((dir, stops) in rawByDir) {
            normalizedByDir[dir] = normalizeDirectionStops(dir, stops, metaByDir[dir])
        }
        return SmartBusLineStations(lines = lines, stationsByDirection = normalizedByDir)
    }

    /** `jd` / `wd` 转 WGS-84；解析不了或为 0 返回 0 */
    fun decodeCoord(raw: String): Double {
        val value = raw.trim().toLongOrNull() ?: return 0.0
        if (value == 0L) return 0.0
        return value / COORD_DIVISOR
    }

    private fun isValidChinaCoord(lat: Double, lng: Double): Boolean =
        lat in MIN_LAT..MAX_LAT && lng in MIN_LNG..MAX_LNG

    // ------------------------------------------------------------ 实时车辆与到站

    /**
     * Go `POST /`（`lineCode`, `sxx`, `IMEI`）：查询该线路某方向的全部实时在途车辆位置。
     */
    suspend fun getLiveBuses(
        cityCode: String,
        lineCode: String,
        direction: Int
    ): List<SmartBusLiveVehicle> {
        val city = findCity(cityCode) ?: return emptyList()
        val key = "$cityCode|$lineCode|$direction"
        return liveBusCache.get(key) {
            fetchLiveBuses(city, lineCode, direction)
        }
    }

    private suspend fun fetchLiveBuses(
        city: SmartBusCity,
        lineCode: String,
        direction: Int
    ): List<SmartBusLiveVehicle> {
        val body = postForm(
            "${city.goBase}/",
            mapOf(
                "lineCode" to lineCode,
                "sxx" to direction.toString(),
                "IMEI" to ""
            )
        )
        return parseLiveBuses(body, fallbackLineCode = lineCode, fallbackDirection = direction)
    }

    /**
     * 解析 `POST /` 返回的实时车辆 JSON 数组。空串 / `"null"` / 非数组返回空列表。
     */
    fun parseLiveBuses(
        body: String,
        fallbackLineCode: String = "",
        fallbackDirection: Int = 0
    ): List<SmartBusLiveVehicle> {
        val trimmed = body.trim()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true) || !trimmed.startsWith("[")) {
            return emptyList()
        }
        val array = JSONArray(trimmed)
        val result = ArrayList<SmartBusLiveVehicle>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val busCode = item.optString("busCode").trim()
                .ifBlank { item.optString("busbm").trim() }
            if (busCode.isBlank()) continue
            val plateNo = item.optString("cph").trim()
            val showCph = item.optString("showCPH").trim()
            val lat = item.optString("lat").trim().toDoubleOrNull() ?: 0.0
            val lng = item.optString("lon").trim().toDoubleOrNull() ?: 0.0
            val validCoord = isValidChinaCoord(lat, lng)
            val speed = (item.optString("Speed").trim().toDoubleOrNull()
                ?: item.optString("speed").trim().toDoubleOrNull()
                ?: 0.0).coerceAtLeast(0.0)
            val bearing = item.optString("cos").trim().toDoubleOrNull() ?: 0.0
            val passStation = item.optInt("passStation", 0)
            val statusType = item.optInt("lx", 2)
            val dir = item.optString("sxx").trim().toIntOrNull() ?: fallbackDirection
            val line = item.optString("lineCode").trim().ifBlank { fallbackLineCode }
            val aircond = item.optString("aircond").trim() == "1" || item.optBoolean("air", false)
            val timestamp = item.optString("sj").trim().toLongOrNull() ?: 0L

            result.add(
                SmartBusLiveVehicle(
                    busCode = busCode,
                    plateNo = plateNo,
                    showPlate = showCph == "1" || (plateNo.isNotBlank() && showCph != "-1"),
                    lineCode = line,
                    direction = dir,
                    passStationRaw = passStation,
                    statusType = statusType,
                    wgsLat = if (validCoord) lat else 0.0,
                    wgsLng = if (validCoord) lng else 0.0,
                    speedKmh = speed,
                    bearing = bearing,
                    isAirConditioned = aircond,
                    timestampSeconds = timestamp
                )
            )
        }
        return result
    }

    /**
     * Go `/SumComeTime`：某条线某个方向的某一站，下一辆车还要多久。
     *
     * @param order 原始站序（`zd`，对应 [SmartBusStation.rawOrder]）
     * @param direction 0/1 方向（`sxx`）
     */
    suspend fun getArrivals(
        cityCode: String,
        lineCode: String,
        direction: Int,
        order: Int
    ): List<SmartBusArrival> {
        if (order <= 0) return emptyList()
        val city = findCity(cityCode) ?: return emptyList()
        val key = "$cityCode|$lineCode|$direction|$order"
        return arrivalCache.get(key) {
            fetchArrivals(city, lineCode, direction, order)
        }
    }

    private suspend fun fetchArrivals(
        city: SmartBusCity,
        lineCode: String,
        direction: Int,
        order: Int
    ): List<SmartBusArrival> {
        val body = postForm(
            "${city.goBase}/SumComeTime",
            mapOf(
                "xl" to lineCode,
                "zd" to order.toString(),
                "sxx" to direction.toString()
            )
        )
        return parseArrivals(body)
    }

    /**
     * 解析纯文本响应：`1273预计到达时间:10:33:40`，一行可能有多辆；没车是 `未获取到时间`
     */
    fun parseArrivals(body: String): List<SmartBusArrival> {
        val nowSeconds = localSecondsOfDay(wallClock.now().toEpochMilliseconds())
        return ARRIVAL_REGEX.findAll(body).mapNotNull { match ->
            val busNo = match.groupValues[1].trim()
            val clockText = match.groupValues[2]
            if (busNo.isBlank()) return@mapNotNull null
            SmartBusArrival(
                busNo = busNo,
                arrivalClock = clockText,
                etaSeconds = etaSecondsOf(clockText, nowSeconds)
            )
        }.toList()
    }

    // ------------------------------------------------------------ 首末班、票价与下一班发车

    /**
     * Go `/GetXL/RunInfo`（必要时回退 `/GetRunBusTime`）：线路首末班时间与票价。
     */
    suspend fun getRunInfo(
        cityCode: String,
        lineCode: String,
        direction: Int
    ): SmartBusRunInfo? {
        val city = findCity(cityCode) ?: return null
        val key = "$cityCode|$lineCode|$direction"
        val info = runInfoCache.get(key) {
            fetchRunInfo(city, lineCode, direction)
        }
        return info.takeIf { it.hasAnyInfo }
    }

    private suspend fun fetchRunInfo(
        city: SmartBusCity,
        lineCode: String,
        direction: Int
    ): SmartBusRunInfo {
        val params = mapOf("xl" to lineCode, "sxx" to direction.toString())
        val parsed = try {
            parseRunInfo(postForm("${city.goBase}/GetXL/RunInfo", params))
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            SmartBusRunInfo()
        }
        if (parsed.firstTime.isNotBlank() && parsed.lastTime.isNotBlank()) return parsed

        // RunInfo 未提供 RunTime 时，回退 /GetRunBusTime（如部分老版城市只在这个接口返回）
        val fallbackRange = try {
            parseRunTimeRange(postForm("${city.goBase}/GetRunBusTime", params))
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
        return if (fallbackRange != null) {
            parsed.copy(
                firstTime = fallbackRange.first,
                lastTime = fallbackRange.second,
                rawRunTime = parsed.rawRunTime.ifBlank { "${fallbackRange.first}---${fallbackRange.second}" }
            )
        } else {
            parsed
        }
    }

    /**
     * 解析 `/GetXL/RunInfo` JSON：`{"RunTime":"06:00:00---20:30:00","PJ":"2.00","PJac":"","airConfigValue":"..."}`
     */
    fun parseRunInfo(body: String): SmartBusRunInfo {
        val trimmed = body.trim()
        if (!trimmed.startsWith("{")) return SmartBusRunInfo()
        val json = JSONObject(trimmed)
        val rawRunTime = json.optString("RunTime").trim()
        val range = parseRunTimeRange(rawRunTime)
        val baseFare = formatFare(json.optString("PJ"))
        val acFare = formatFare(json.optString("PJac"))
        val displayPrice = when {
            baseFare.isNotBlank() && acFare.isNotBlank() && acFare != baseFare -> "$baseFare/空调$acFare"
            baseFare.isNotBlank() -> baseFare
            acFare.isNotBlank() -> acFare
            else -> ""
        }
        return SmartBusRunInfo(
            firstTime = range?.first.orEmpty(),
            lastTime = range?.second.orEmpty(),
            rawRunTime = rawRunTime,
            price = displayPrice,
            airConditionedPrice = acFare,
            airConfigValue = json.optString("airConfigValue").trim()
        )
    }

    /** 解析首末班区间文本，如 `06:00:00---20:30:00` → `("06:00", "20:30")` */
    fun parseRunTimeRange(raw: String): Pair<String, String>? {
        val match = RUN_TIME_RANGE_REGEX.find(raw.trim()) ?: return null
        val first = normalizeClock(match.groupValues[1])
        val second = normalizeClock(match.groupValues[2])
        if (first.isBlank() || second.isBlank()) return null
        return first to second
    }

    /** 格式化票价：`2.00` → `2元`，`1.50` → `1.5元`，`0` / 空串 → `""` */
    fun formatFare(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val numericText = trimmed.removeSuffix("元").trim()
        val number = numericText.toDoubleOrNull() ?: return trimmed
        if (number <= 0.0) return ""
        val clean = if (number == number.toLong().toDouble()) {
            number.toLong().toString()
        } else {
            numericText.trimEnd('0').trimEnd('.')
        }
        return "${clean}元"
    }

    /**
     * Go `/GetNextBusTime`（`xl`, `sxx`）：始发站下一班发车时刻（如 `17:53`），无数据时返回 null。
     */
    suspend fun getNextBusTime(
        cityCode: String,
        lineCode: String,
        direction: Int
    ): String? {
        val city = findCity(cityCode) ?: return null
        val key = "$cityCode|$lineCode|$direction"
        val result = nextBusCache.get(key) {
            val body = postForm(
                "${city.goBase}/GetNextBusTime",
                mapOf("xl" to lineCode, "sxx" to direction.toString())
            )
            normalizeClock(body)
        }
        return result.takeIf { it.isNotBlank() }
    }

    // ------------------------------------------------------------ 轨迹与公告

    /**
     * Go `GET /GetXL/LineJDWD?xl=...&sxx=...`：线路轨迹 WGS-84 经纬度序列。
     */
    suspend fun getLineTrack(
        cityCode: String,
        lineCode: String,
        direction: Int
    ): List<SmartBusGeoPoint> {
        val city = findCity(cityCode) ?: return emptyList()
        val key = "$cityCode|$lineCode|$direction"
        val points = trackCache.get(key) {
            fetchLineTrack(city, lineCode, direction)
        }
        if (points.isEmpty()) trackCache.invalidate(key)
        return points
    }

    private suspend fun fetchLineTrack(
        city: SmartBusCity,
        lineCode: String,
        direction: Int
    ): List<SmartBusGeoPoint> = withContext(Dispatchers.IO) {
        val query = listOf("xl" to lineCode, "sxx" to direction.toString()).formUrlEncode()
        val response = executeHttpCall {
            method = HttpMethod.Get
            url("${city.goBase}/GetXL/LineJDWD?$query")
            header("User-Agent", USER_AGENT)
            timeout { requestTimeoutMillis = REQUEST_TIMEOUT_MS }
        }
        if (!response.isSuccessful) {
            throw IOException("HTTP ${response.code} error for ${response.safeUrl}")
        }
        parseLineTrack(response.body)
    }

    fun parseLineTrack(body: String): List<SmartBusGeoPoint> {
        val trimmed = body.trim()
        if (!trimmed.startsWith("{")) return emptyList()
        val json = JSONObject(trimmed)
        val array = json.optJSONArray("Data") ?: json.optJSONArray("data") ?: return emptyList()
        val points = ArrayList<SmartBusGeoPoint>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val lat = (item.optString("WD").trim().toDoubleOrNull()
                ?: item.optString("wd").trim().toDoubleOrNull()
                ?: 0.0)
            val lng = (item.optString("JD").trim().toDoubleOrNull()
                ?: item.optString("jd").trim().toDoubleOrNull()
                ?: 0.0)
            if (isValidChinaCoord(lat, lng)) {
                points.add(SmartBusGeoPoint(wgsLat = lat, wgsLng = lng))
            }
        }
        return points
    }

    /**
     * Go `POST /GetInfo/Notice`：城市公交公告列表。
     */
    suspend fun getNotices(
        cityCode: String,
        beginIndex: Int = 1,
        length: Int = 50
    ): List<SmartBusNotice> {
        val city = findCity(cityCode) ?: return emptyList()
        val now = wallClock.now().toLocalDateTime(zone)
        val dateText = buildString {
            append(now.year.toString().padStart(4, '0'))
            append('-')
            append((now.month.ordinal + 1).toString().padStart(2, '0'))
            append('-')
            append(now.day.toString().padStart(2, '0'))
            append(' ')
            append(now.hour.toString().padStart(2, '0'))
            append(':')
            append(now.minute.toString().padStart(2, '0'))
            append(':')
            append(now.second.toString().padStart(2, '0'))
        }
        val body = postForm(
            "${city.goBase}/GetInfo/Notice",
            mapOf(
                "B" to beginIndex.toString(),
                "Len" to length.toString(),
                "Date" to dateText
            )
        )
        return parseNotices(body)
    }

    fun parseNotices(body: String): List<SmartBusNotice> {
        val trimmed = body.trim()
        if (!trimmed.startsWith("{")) return emptyList()
        val json = JSONObject(trimmed)
        val array = json.optJSONArray("Data") ?: json.optJSONArray("data") ?: return emptyList()
        val notices = ArrayList<SmartBusNotice>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val title = item.optString("Title").ifBlank { item.optString("title") }.trim()
            val content = item.optString("Content").ifBlank { item.optString("content") }.trim()
            if (title.isBlank() && content.isBlank()) continue
            notices.add(
                SmartBusNotice(
                    id = item.optString("ID").ifBlank { item.optString("id") }.trim(),
                    title = title,
                    content = content,
                    date = item.optString("Date").ifBlank { item.optString("date") }.trim()
                )
            )
        }
        return notices
    }

    // ------------------------------------------------------------ 时间工具

    private fun normalizeClock(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return ""
        return ArrivalText.parseClock(trimmed)?.let { ArrivalText.clockText(trimmed) }.orEmpty()
    }

    /** `HH:mm` / `HH:mm:ss` 与「今天第几秒」的差；跨午夜按加一天算，已过返回 -1 */
    private fun etaSecondsOf(clockText: String, nowSeconds: Int): Int {
        val parts = clockText.split(':')
        if (parts.size !in 2..3) return -1
        val hour = parts[0].toIntOrNull() ?: return -1
        val minute = parts[1].toIntOrNull() ?: return -1
        val second = if (parts.size == 3) parts[2].toIntOrNull() ?: 0 else 0
        var diff = hour * 3600 + minute * 60 + second - nowSeconds
        if (diff < -12 * 3600) diff += 24 * 3600
        return if (diff > 0) diff else -1
    }

    private fun localSecondsOfDay(epochMillis: Long): Int {
        val time = ArrivalText.localTimeOf(epochMillis, zone)
        return time.hour * 3600 + time.minute * 60 + time.second
    }

    // ------------------------------------------------------------ 便捷查询

    /** 按关键字搜线路（线路名包含关键字） */
    suspend fun searchLines(cityCode: String, keyword: String): List<SmartBusLine> {
        val q = keyword.trim()
        if (q.isBlank()) return emptyList()
        val lines = getCityTable(cityCode)?.lines.orEmpty().ifEmpty {
            // AllLine 与站表都拿不到时，Struts 还能给出线路编号和名字
            suspendRunCatching { fetchLinesFromStruts(cityCode) }.getOrDefault(emptyList())
        }
        return lines.filter { it.lineName.contains(q, ignoreCase = true) }
    }

    /** 按关键字搜站点（站名包含关键字），同一站名只留一条；优先带有效坐标的那条 */
    suspend fun searchStations(cityCode: String, keyword: String): List<SmartBusStation> {
        val table = getCityTable(cityCode) ?: return emptyList()
        val q = keyword.trim()
        if (q.isBlank()) return emptyList()
        return table.stationsByName.keys
            .filter { it.contains(q, ignoreCase = true) }
            .mapNotNull { name ->
                val stops = table.stationsByName[name].orEmpty()
                stops.firstOrNull { it.wgsLat != 0.0 && it.wgsLng != 0.0 } ?: stops.firstOrNull()
            }
    }

    // ------------------------------------------------------------ 请求封装

    private suspend fun postForm(url: String, params: Map<String, String>): String =
        withContext(Dispatchers.IO) {
            val response = executeHttpCall {
                method = HttpMethod.Post
                url(url)
                header("User-Agent", USER_AGENT)
                timeout { requestTimeoutMillis = REQUEST_TIMEOUT_MS }
                setBody(
                    TextContent(
                        params.toList().formUrlEncode(),
                        ContentType.Application.FormUrlEncoded
                    )
                )
            }
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} error for ${response.safeUrl}")
            }
            response.body
        }
}

/** 一个城市的服务器地址（引导接口给出） */
data class SmartBusCity(
    val cityName: String,
    val cityCode: String,
    val ip: String,
    /** Struts 服务端口（`BS_Port`） */
    val strutsPort: Int,
    /** Go / Spring Boot 实时服务端口（`Socket_Port`） */
    val goPort: Int,
    val centerLng: Double = 0.0,
    val centerLat: Double = 0.0,
    /** `BUS_SERVER_TAG`：0=含 Struts 服务，1=纯 Go/SpringBoot 单端口服务 */
    val busServerTag: Int = 0
) {
    val goBase: String get() = "http://$ip:$goPort"
    val strutsBase: String get() = "http://$ip:$strutsPort/sdhyschedule/PhoneQueryAction"
    val hasStruts: Boolean get() = busServerTag == 0 && strutsPort > 0
}

/** 线路的一个方向 */
data class SmartBusLine(
    val lineCode: String,
    val lineName: String,
    val direction: Int,
    val startStop: String = "",
    val endStop: String = "",
    val stationCount: Int = 0,
    val firstTime: String = "",
    val lastTime: String = ""
)

/** 站表里的一行：某条线某个方向上的第 [order] 站（规范行驶顺序） */
data class SmartBusStation(
    val lineCode: String,
    val lineName: String,
    val direction: Int,
    /** 规范 1-based 行驶站序（1=始发站，N=终点站） */
    val order: Int,
    val name: String,
    val wgsLat: Double = 0.0,
    val wgsLng: Double = 0.0,
    /** 服务器原始站号（`code`/`ZD`/`stationOrder`），下行可能倒序；用于匹配 `passStation` 和 `SumComeTime.zd` */
    val rawOrder: Int = order,
    /** 到下一站的距离（米，来自 `dis`/`staDis`）；无数据时为 0 */
    val segmentDistanceMeters: Double = 0.0
) {
    val lineKey: String get() = "$lineCode|$direction"
}

/** 一辆实时在途公交车（来自 `POST {goBase}/`） */
data class SmartBusLiveVehicle(
    val busCode: String,
    val plateNo: String = "",
    val showPlate: Boolean = false,
    val lineCode: String = "",
    val direction: Int = 0,
    /** 服务器上报的最近经过/停靠站原始编号（`passStation`） */
    val passStationRaw: Int = 0,
    /** `lx`：0=进站/已到站，1=出站，2=在途定位 */
    val statusType: Int = 2,
    val wgsLat: Double = 0.0,
    val wgsLng: Double = 0.0,
    val speedKmh: Double = 0.0,
    val bearing: Double = 0.0,
    val isAirConditioned: Boolean = false,
    val timestampSeconds: Long = 0L
)

/** 一辆车的预计到站（来自 `/SumComeTime`） */
data class SmartBusArrival(
    val busNo: String,
    /** 服务器给的本地钟点，如 `10:33:40` */
    val arrivalClock: String,
    /** 换算出的剩余秒数；已过或无钟点为 -1 */
    val etaSeconds: Int = -1
)

/** 线路运营信息：首末班与票价（来自 `/GetXL/RunInfo` / `/GetRunBusTime`） */
data class SmartBusRunInfo(
    val firstTime: String = "",
    val lastTime: String = "",
    val rawRunTime: String = "",
    val price: String = "",
    val airConditionedPrice: String = "",
    val airConfigValue: String = ""
) {
    val hasAnyInfo: Boolean
        get() = firstTime.isNotBlank() || lastTime.isNotBlank() || price.isNotBlank()
}

/** 单条线路的双向站表与元信息（来自 Struts `!getLineStation.shtml`） */
data class SmartBusLineStations(
    val lines: List<SmartBusLine>,
    val stationsByDirection: Map<Int, List<SmartBusStation>>
)

/** 线路轨迹点（WGS-84，来自 `/GetXL/LineJDWD`） */
data class SmartBusGeoPoint(
    val wgsLat: Double,
    val wgsLng: Double
)

/** 公交公告（来自 `/GetInfo/Notice`） */
data class SmartBusNotice(
    val id: String,
    val title: String,
    val content: String,
    val date: String
)

/** 一个城市的线路表与站表索引 */
data class SmartBusCityTable(
    val city: SmartBusCity,
    val lines: List<SmartBusLine>,
    /** key = `lineCode|direction`，value 已按行驶顺序 1..N 排好 */
    val stationsByLine: Map<String, List<SmartBusStation>>,
    /** key = 站名 */
    val stationsByName: Map<String, List<SmartBusStation>>
) {
    /** 取某条线某个方向的站表 */
    fun stopsOf(lineCode: String, direction: Int): List<SmartBusStation> =
        stationsByLine["$lineCode|$direction"].orEmpty()

    /** 某个方向上的总站数 */
    fun stopCountOf(lineCode: String, direction: Int): Int =
        stopsOf(lineCode, direction).size

    /** 某站名停靠的所有（线路, 方向）组合 */
    fun linesAtStop(stopName: String): List<SmartBusStation> =
        stationsByName[stopName.trim()].orEmpty()
}
