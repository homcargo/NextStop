package com.trackr.core.network.provider.smartbus

import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.TransitCity
import com.trackr.core.network.provider.model.LineDetailRequest
import com.trackr.core.network.provider.model.StopDetailRequest
import com.trackr.core.network.remote.smartbus.SmartBusApiClient
import com.trackr.core.network.testing.MockHandler
import com.trackr.core.network.testing.MockReply
import com.trackr.core.network.testing.mockHttpClient
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * 公交e出行（SmartBus）客户端与 Provider 测试。
 *
 * 响应是 2026-11-02 对安庆市（223.247.144.152）实抓后裁剪的，结构原样保留；单元测试不发真实请求。
 */
class SmartBusTest {

    // ------------------------------------------------------------ 录制的响应

    private val bootstrapBody = """
        [{"CityName":"安庆市","CityCode":"340800","IP":"223.247.144.152","BS_Port":"4004",
          "Socket_Port":"4003","Center_X":"117.22","Center_Y":"32.71","APP_VERSION_NAME":"2.9.7"},
         {"CityName":"沧州市","CityCode":"130900","IP":"222.223.47.18","BS_Port":"4002",
          "Socket_Port":"7006","Center_X":"116.86","Center_Y":"38.31"},
         {"CityName":"没端口","CityCode":"000000","IP":"1.2.3.4","BS_Port":"80","Socket_Port":""}]
    """.trimIndent()

    private val allLineBody = """
        {"Lines":[
          {"LineOrd":"1","LineNo":"1","LineName":"1路","Sxx":"1","StationBegin":"迎江寺",
           "StationEnd":"黑寺岭","StationBeginNo":"1","StationEndNo":"3"},
          {"LineOrd":"1","LineNo":"1","LineName":"1路","Sxx":"0","StationBegin":"黑寺岭",
           "StationEnd":"迎江寺","StationBeginNo":"1","StationEndNo":"3"},
          {"LineOrd":"2","LineNo":"2","LineName":"2路","Sxx":"0","StationBegin":"秦潭湖枢纽",
           "StationEnd":"新缘小区","StationBeginNo":"1","StationEndNo":"2"}]}
    """.trimIndent()

    /** 故意打乱顺序，验证按站序排序；第 3 条坐标是脏值（0），应被当成「无坐标」 */
    private val stationListBody = """
        [{"code":"3","dis":"100","jd":"0","lineCode":"1","lineName":"1路","name":"迎江寺","sxx":"0","wd":"0"},
         {"code":"1","dis":"833.42","jd":"70173047","lineCode":"1","lineName":"1路","name":"黑寺岭","sxx":"0","wd":"18368629"},
         {"code":"2","dis":"659.5","jd":"70178196","lineCode":"1","lineName":"1路","name":"莲花铺","sxx":"0","wd":"18367893"},
         {"code":"1","dis":"0","jd":"70173047","lineCode":"1","lineName":"1路","name":"迎江寺","sxx":"1","wd":"18368629"},
         {"code":"2","dis":"0","jd":"70178196","lineCode":"1","lineName":"1路","name":"莲花铺","sxx":"1","wd":"18367893"},
         {"code":"3","dis":"0","jd":"70180000","lineCode":"1","lineName":"1路","name":"黑寺岭","sxx":"1","wd":"18368000"},
         {"code":"1","dis":"0","jd":"70190000","lineCode":"2","lineName":"2路","name":"秦潭湖枢纽","sxx":"0","wd":"18370000"}]
    """.trimIndent()

    private val arrivalBody = "1273预计到达时间:10:33:40"
    private val noArrivalBody = "未获取到时间"

    /** 2026-11-02 10:30:00 +08:00 */
    private val fixedNowMillis = 1_793_586_600_000L

    private val fixedClock: Clock = object : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(fixedNowMillis)
    }

    private val shanghai = TimeZone.of("Asia/Shanghai")

    private val testCity = TransitCity(
        cityId = "",
        cityName = "安庆",
        smartbusCityCode = "340800",
        province = "安徽"
    )

    // ------------------------------------------------------------ 工具

    private fun recordingHandler(
        onArrival: () -> String = { arrivalBody }
    ): MockHandler = MockHandler { request ->
        val url = request.url
        when {
            url.contains("androidData") -> MockReply(bootstrapBody)
            url.contains("/GetXL/AllLine") -> MockReply(allLineBody)
            url.contains("/getStationList") -> MockReply(stationListBody)
            url.contains("/SumComeTime") -> MockReply(onArrival())
            url.contains("PhoneQueryAction") -> MockReply("""{"lineList":[{"lineCode":"1","lineName":"1路"}]}""")
            else -> MockReply("{}", code = 404)
        }
    }

    private fun newClient(
        handler: MockHandler = recordingHandler()
    ): SmartBusApiClient = SmartBusApiClient(
        httpClient = mockHttpClient(handler = handler),
        wallClock = fixedClock,
        zone = shanghai
    )

    // ------------------------------------------------------------ 坐标解码

    @Test
    fun decodeCoord_dividesBy600000() {
        val client = newClient()
        // 安庆黑寺岭：70173047 / 600000 = 116.9551, 18368629 / 600000 = 30.6144
        assertEquals(116.9551, client.decodeCoord("70173047"), 0.0001)
        assertEquals(30.6144, client.decodeCoord("18368629"), 0.0001)
        // 脏值：0、非数字、空串
        assertEquals(0.0, client.decodeCoord("0"))
        assertEquals(0.0, client.decodeCoord(""))
        assertEquals(0.0, client.decodeCoord("abc"))
    }

    // ------------------------------------------------------------ 到站文本

    @Test
    fun parseArrivals_readsBusAndClock() {
        val client = newClient()
        val arrivals = client.parseArrivals(arrivalBody)
        assertEquals(1, arrivals.size)
        assertEquals("1273", arrivals[0].busNo)
        assertEquals("10:33:40", arrivals[0].arrivalClock)
        // 10:30:00 → 10:33:40 是 220 秒
        assertEquals(220, arrivals[0].etaSeconds)
    }

    @Test
    fun parseArrivals_emptyWhenNoTime() {
        val client = newClient()
        assertTrue(client.parseArrivals(noArrivalBody).isEmpty())
        assertTrue(client.parseArrivals("").isEmpty())
    }

    @Test
    fun parseArrivals_supportsMultipleBuses() {
        val client = newClient()
        val arrivals = client.parseArrivals("1273预计到达时间:10:33:40\n1290预计到达时间:10:41:00")
        assertEquals(2, arrivals.size)
        assertEquals("1290", arrivals[1].busNo)
        assertEquals(660, arrivals[1].etaSeconds)
    }

    // ------------------------------------------------------------ 引导

    @Test
    fun bootstrap_parsesCitiesAndSkipsBadPorts() = runBlocking {
        val cities = newClient().getCities()
        // 第三条 Socket_Port 为空，被丢掉
        assertEquals(2, cities.size)
        assertEquals("安庆市", cities[0].cityName)
        assertEquals("340800", cities[0].cityCode)
        assertEquals("http://223.247.144.152:4003", cities[0].goBase)
        assertEquals(
            "http://223.247.144.152:4004/sdhyschedule/PhoneQueryAction",
            cities[0].strutsBase
        )
    }

    @Test
    fun bootstrap_fallsBackWhenAllUrlsFail() = runBlocking {
        val client = newClient { MockReply("", code = 500) }
        val cities = client.getCities()
        assertEquals(SmartBusApiClient.FALLBACK_CITIES.map { it.cityName }, cities.map { it.cityName })
    }

    // ------------------------------------------------------------ 站表

    @Test
    fun cityTable_buildsLineAndNameIndexes() = runBlocking {
        val table = assertNotNull(newClient().getCityTable("340800"))

        // 线路表按 AllLine 的顺序，方向和首末站都在
        assertEquals(3, table.lines.size)
        val dir0 = table.lines.first { it.direction == 0 && it.lineCode == "1" }
        assertEquals("黑寺岭", dir0.startStop)
        assertEquals("迎江寺", dir0.endStop)
        assertEquals(3, dir0.stationCount)

        // 站表按站序升序，脏坐标被归零
        val stops = table.stopsOf("1", 0)
        assertEquals(listOf(1, 2, 3), stops.map { it.order })
        assertEquals(listOf("黑寺岭", "莲花铺", "迎江寺"), stops.map { it.name })
        assertEquals(116.9551, stops[0].wgsLng, 0.0001)
        assertEquals(30.6144, stops[0].wgsLat, 0.0001)
        assertEquals(0.0, stops[2].wgsLat)
        assertEquals(0.0, stops[2].wgsLng)

        // 反方向只有 3 站，站名顺序不同
        assertEquals(listOf("迎江寺", "莲花铺", "黑寺岭"), table.stopsOf("1", 1).map { it.name })

        // 按站名索引：黑寺岭 两个方向都有
        assertEquals(2, table.linesAtStop("黑寺岭").size)
        assertEquals(3, table.stopCountOf("1", 0))
    }

    @Test
    fun cityTable_unknownCityReturnsNull() = runBlocking {
        assertNull(newClient().getCityTable("999999"))
    }

    @Test
    fun cityTable_derivesLinesWhenAllLineFails() = runBlocking {
        val client = newClient { request ->
            when {
                request.url.contains("androidData") -> MockReply(bootstrapBody)
                request.url.contains("/GetXL/AllLine") -> MockReply("<html>502</html>")
                request.url.contains("/getStationList") -> MockReply(stationListBody)
                else -> MockReply("{}", code = 404)
            }
        }
        val table = assertNotNull(client.getCityTable("340800"))
        // AllLine 挂了，用站表反推：1路 两个方向 + 2路 一个方向
        assertEquals(3, table.lines.size)
        val line1dir0 = table.lines.first { it.lineCode == "1" && it.direction == 0 }
        assertEquals("黑寺岭", line1dir0.startStop)
        assertEquals("迎江寺", line1dir0.endStop)
        assertEquals(3, line1dir0.stationCount)
    }

    @Test
    fun cityTable_stationFailureKeepsAllLine_andRetriesNextTime() = runBlocking {
        var stationCalls = 0
        val client = newClient { request ->
            when {
                request.url.contains("androidData") -> MockReply(bootstrapBody)
                request.url.contains("/GetXL/AllLine") -> MockReply(allLineBody)
                request.url.contains("/getStationList") -> {
                    stationCalls++
                    if (stationCalls == 1) MockReply("", code = 502) else MockReply(stationListBody)
                }
                else -> MockReply("{}", code = 404)
            }
        }

        // 站表 502：AllLine 仍然可用，线路搜索不受影响
        val first = assertNotNull(client.getCityTable("340800"))
        assertEquals(3, first.lines.size)
        assertTrue(first.stationsByLine.isEmpty())

        // 空站表不该被缓存 12 小时，第二次请求会重新拉
        val second = assertNotNull(client.getCityTable("340800"))
        assertEquals(3, second.stopsOf("1", 0).size)
        assertEquals(2, stationCalls)
    }

    @Test
    fun searchLines_fallsBackToStrutsWhenAllLineAndStationFail() = runBlocking {
        val client = newClient { request ->
            when {
                request.url.contains("androidData") -> MockReply(bootstrapBody)
                request.url.contains("/GetXL/AllLine") -> MockReply("", code = 502)
                request.url.contains("/getStationList") -> MockReply("", code = 502)
                request.url.contains("PhoneQueryAction") ->
                    MockReply("""{"lineList":[{"lineCode":"7","lineName":"7路"}]}""")
                else -> MockReply("{}", code = 404)
            }
        }

        val lines = client.searchLines("340800", "7")

        assertTrue(lines.isNotEmpty())
        assertEquals("7", lines.first().lineCode)
        assertEquals("7路", lines.first().lineName)
    }

    // ------------------------------------------------------------ Provider

    @Test
    fun provider_contracts() {
        val provider = SmartBusTransitProvider(newClient())
        assertEquals(DataSourceType.SMARTBUS, provider.sourceType)
        // 没有逆地理接口，不参与定位反查
        assertFalse(provider.supportsLocationRadar())

        assertTrue(provider.supportsLine("sb:340800:1:0:1路"))
        assertFalse(provider.supportsLine("mg:340800:1路"))
        assertFalse(provider.supportsLine("cl_line_1"))

        assertTrue(provider.supportsStop(StopDetailRequest(stopId = "sb:340800:黑寺岭")))
        assertFalse(provider.supportsStop(StopDetailRequest(stopId = "mg:安庆:黑寺岭")))
    }

    @Test
    fun provider_lineIdRoundTrip() {
        val id = SmartBusTransitProvider.buildLineId("340800", "1", 0, "1路")
        assertEquals("sb:340800:1:0:1路", id)
        val ref = assertNotNull(SmartBusTransitProvider.parseLineId(id))
        assertEquals("340800", ref.cityCode)
        assertEquals("1", ref.lineCode)
        assertEquals(0, ref.direction)
        assertEquals("1路", ref.lineName)

        assertNull(SmartBusTransitProvider.parseLineId("mg:340800:1路:1"))
        // 线名里带冒号也要能还原
        val weird = SmartBusTransitProvider.buildLineId("340800", "9", 1, "快线:区间")
        assertEquals("快线:区间", SmartBusTransitProvider.parseLineId(weird)?.lineName)
    }

    @Test
    fun provider_supportedCitiesCarrySmartbusCode() = runBlocking {
        val cities = SmartBusTransitProvider(newClient()).getSupportedCities()
        assertEquals(2, cities.size)
        assertEquals("340800", cities[0].smartbusCityCode)
        assertEquals("", cities[0].cityId)
        // 只有这个源的城市，uniqueKey 不能是车来了前缀
        assertTrue(cities[0].uniqueKey.startsWith("sb_"))
    }

    @Test
    fun provider_searchFindsLinesAndStops() = runBlocking {
        val provider = SmartBusTransitProvider(newClient())
        val result = provider.search(testCity, "1路", null, null)

        assertEquals(1, result.lines.size)
        assertEquals("1路", result.lines[0].name)
        assertEquals(2, result.lines[0].directions.size)
        assertEquals(DataSourceType.SMARTBUS, result.lines[0].source)

        // "1路" 也命中站名里没有的，站点结果应为空
        assertTrue(result.stops.isEmpty())

        val stopResult = provider.search(testCity, "黑寺岭", null, null)
        assertEquals(1, stopResult.stops.size)
        assertEquals("黑寺岭", stopResult.stops[0].name)
        assertEquals("sb:340800:黑寺岭", stopResult.stops[0].stopId)
    }

    @Test
    fun provider_searchResolvesCityCodeWhenCityObjectHasNone() = runBlocking {
        // 旧版本保存的城市、或定位兜底构造的城市没有 smartbusCityCode，仍要能按城市名找到服务器
        val cityWithoutCode = TransitCity(cityId = "", cityName = "安庆", province = "安徽")
        val provider = SmartBusTransitProvider(newClient())

        val stopResult = provider.search(cityWithoutCode, "黑寺岭", null, null)
        assertEquals(1, stopResult.stops.size)
        assertEquals("黑寺岭", stopResult.stops[0].name)

        val lineResult = provider.search(cityWithoutCode, "1路", null, null)
        assertEquals(1, lineResult.lines.size)
        assertEquals(2, lineResult.lines[0].directions.size)
    }

    @Test
    fun provider_lineDetailMapsStopsAndArrival() = runBlocking {
        val provider = SmartBusTransitProvider(newClient(), wallClock = fixedClock)
        val detail = provider.getLineDetail(
            testCity,
            LineDetailRequest(lineId = "sb:340800:1:0:1路", targetOrder = 2)
        )

        assertEquals("1路", detail.line.name)
        assertEquals("黑寺岭", detail.line.startStop)
        assertEquals("迎江寺", detail.line.endStop)
        assertEquals(DataSourceType.SMARTBUS, detail.line.source)

        assertEquals(3, detail.stops.size)
        assertEquals(2, detail.targetOrder)

        // 反方向有站表就带上
        val reverse = assertNotNull(detail.reverseDirection)
        assertEquals(1, reverse.direction)

        // 只有一辆车：站序固定填目标站，位置未知
        assertEquals(1, detail.buses.size)
        val bus = detail.buses[0]
        assertEquals("1273", bus.busId)
        assertEquals(2, bus.order)
        assertEquals(0f, bus.segmentProgress)
        assertEquals(220, bus.etaSeconds)
        assertEquals("10:33", bus.expectedArrivalTimeText)
        // 没有坐标，不能作为站间进度依据
        assertFalse(bus.hasValidProgress)
    }

    @Test
    fun provider_lineDetailWithoutRealtime() = runBlocking {
        val provider = SmartBusTransitProvider(
            newClient(recordingHandler { noArrivalBody }),
            wallClock = fixedClock
        )
        val detail = provider.getLineDetail(
            testCity,
            LineDetailRequest(lineId = "sb:340800:1:0:1路")
        )
        assertTrue(detail.buses.isEmpty())
        assertEquals("暂无实时车辆信息", detail.statusDescription)
        // 没给目标站时默认取终点
        assertEquals(3, detail.targetOrder)
    }

    @Test
    fun provider_stopDetailListsLinesAtStop() = runBlocking {
        val provider = SmartBusTransitProvider(newClient(), wallClock = fixedClock)
        val stops = provider.getStopDetail(
            testCity,
            StopDetailRequest(stopId = "sb:340800:黑寺岭")
        )

        assertEquals(1, stops.size)
        val stop = stops[0]
        assertEquals("黑寺岭", stop.name)
        assertEquals(DataSourceType.SMARTBUS, stop.source)
        // 黑寺岭 在 1路 两个方向都停
        assertEquals(2, stop.lines.size)
        assertTrue(stop.lines.all { it.statusText == "4 分钟" })
        assertTrue(stop.lines.all { it.preArrivalTime == "10:33" })
    }

    @Test
    fun provider_timetableIsUnsupported() = runBlocking {
        val provider = SmartBusTransitProvider(newClient())
        val line = BusLineDirection(
            lineId = "sb:340800:1:0:1路",
            name = "1路",
            startStop = "黑寺岭",
            endStop = "迎江寺",
            source = DataSourceType.SMARTBUS
        )
        val timetable = provider.getTimetable(testCity, line)
        assertEquals("1路", timetable.lineName)
        assertTrue(timetable.depDesc.contains("暂不提供"))
        assertTrue(timetable.todayDepartures.isEmpty())
    }

    // ------------------------------------------------------------ 实机抓包新增接口测试

    @Test
    fun parseLiveBuses_parsesRealCapturedPayload() {
        val client = newClient()
        // 实机抓包：安丘市 1路（含车牌）与岳阳县 1路（无车牌、含 lx=0 进站）
        val body = """
            [
              {"Speed":"7.77","aircond":"1","busCode":1002,"buscllb":"0","cos":"6.00","cph":"鲁G00789D",
               "flag":0,"isTravel":2,"lat":"36.418100","lineCode":1,"lon":"119.192835","lx":2,
               "passStation":14,"showCPH":"1","sxx":0,"sj":"1797501126"},
              {"Speed":"38.33","aircond":"0","busCode":37,"buscllb":"0","cos":"4.00","cph":"",
               "flag":0,"isTravel":2,"lat":"29.171728","lineCode":1,"lon":"113.099725","lx":0,
               "passStation":14,"showCPH":"-1","sxx":0}
            ]
        """.trimIndent()

        val buses = client.parseLiveBuses(body)
        assertEquals(2, buses.size)
        assertEquals("1002", buses[0].busCode)
        assertEquals("鲁G00789D", buses[0].plateNo)
        assertTrue(buses[0].showPlate)
        assertTrue(buses[0].isAirConditioned)
        assertEquals(14, buses[0].passStationRaw)
        assertEquals(2, buses[0].statusType)
        assertEquals(36.418100, buses[0].wgsLat, 0.0001)
        assertEquals(119.192835, buses[0].wgsLng, 0.0001)
        assertEquals(7.77, buses[0].speedKmh, 0.01)
        assertEquals(1797501126L, buses[0].timestampSeconds)

        assertEquals("37", buses[1].busCode)
        assertEquals("", buses[1].plateNo)
        assertEquals(0, buses[1].statusType)

        // 空串 / null / 空数组安全返回空列表
        assertTrue(client.parseLiveBuses("").isEmpty())
        assertTrue(client.parseLiveBuses("null").isEmpty())
        assertTrue(client.parseLiveBuses("[]").isEmpty())
    }

    @Test
    fun parseRunInfo_parsesOperatingHoursAndFare() {
        val client = newClient()

        val anqing = client.parseRunInfo(
            """{"RunTime":"06:00:00---20:30:00","PJ":"2.00","PJac":"","airConfigValue":"01-02~01-01"}"""
        )
        assertEquals("06:00", anqing.firstTime)
        assertEquals("20:30", anqing.lastTime)
        assertEquals("2元", anqing.price)
        assertEquals("01-02~01-01", anqing.airConfigValue)

        val maanshan = client.parseRunInfo(
            """{"RunTime":"06:00:00---20:00:00","PJ":"1.00","PJac":"2.00"}"""
        )
        assertEquals("06:00", maanshan.firstTime)
        assertEquals("20:00", maanshan.lastTime)
        assertEquals("1元/空调2元", maanshan.price)

        // 票价为 0 时过滤为空串（如岳阳、临湘）
        val linxiang = client.parseRunInfo("""{"RunTime":"08:10---17:00","PJ":"0"}""")
        assertEquals("08:10", linxiang.firstTime)
        assertEquals("17:00", linxiang.lastTime)
        assertEquals("", linxiang.price)
    }

    @Test
    fun runInfo_fallsBackToGetRunBusTimeWhenRunTimeBlank() = runBlocking {
        val client = newClient { request ->
            when {
                request.url.contains("androidData") -> MockReply(bootstrapBody)
                request.url.contains("/GetXL/RunInfo") -> MockReply("""{"RunTime":"","PJ":"2"}""")
                request.url.contains("/GetRunBusTime") -> MockReply("06:45---18:30")
                else -> MockReply("", code = 404)
            }
        }
        val info = assertNotNull(client.getRunInfo("340800", "1", 0))
        assertEquals("06:45", info.firstTime)
        assertEquals("18:30", info.lastTime)
        assertEquals("2元", info.price)
    }

    @Test
    fun cityTable_fallsBackToStrutsZdxxWhenGoStationListFails() = runBlocking {
        // 模拟 Go /getStationList 返回 502，回退官方 App 使用的 Struts !getZDXX.shtml（含下行倒序）
        val zdxxBody = """
            {"list":[
              {"XL":"1","XLMC":"1","ZD":1,"ZDNAME":"黑寺岭","SXX":"0","JD":"70173047","WD":"18368629"},
              {"XL":"1","XLMC":"1","ZD":2,"ZDNAME":"莲花铺","SXX":"0","JD":"70178196","WD":"18367893"},
              {"XL":"1","XLMC":"1","ZD":3,"ZDNAME":"迎江寺","SXX":"0","JD":"70180000","WD":"18367000"},
              {"XL":"1","XLMC":"1","ZD":1,"ZDNAME":"黑寺岭","SXX":"1","JD":"70173047","WD":"18368629"},
              {"XL":"1","XLMC":"1","ZD":2,"ZDNAME":"莲花铺","SXX":"1","JD":"70178196","WD":"18367893"},
              {"XL":"1","XLMC":"1","ZD":3,"ZDNAME":"迎江寺","SXX":"1","JD":"70180000","WD":"18367000"}
            ]}
        """.trimIndent()
        val client = newClient { request ->
            when {
                request.url.contains("androidData") -> MockReply(bootstrapBody)
                request.url.contains("/GetXL/AllLine") -> MockReply(allLineBody)
                request.url.contains("/getStationList") -> MockReply("", code = 502)
                request.url.contains("!getZDXX.shtml") -> MockReply(zdxxBody)
                else -> MockReply("{}", code = 404)
            }
        }

        val table = assertNotNull(client.getCityTable("340800"))
        // 上行 0：rawOrder 1..3 = 黑寺岭 → 莲花铺 → 迎江寺，且 XLMC="1" 被 AllLine 补全为 "1路"
        val dir0 = table.stopsOf("1", 0)
        assertEquals(listOf("黑寺岭", "莲花铺", "迎江寺"), dir0.map { it.name })
        assertEquals(listOf(1, 2, 3), dir0.map { it.order })
        assertEquals(listOf(1, 2, 3), dir0.map { it.rawOrder })
        assertEquals("1路", dir0[0].lineName)

        // 下行 1：AllLine 首末站是 迎江寺 → 黑寺岭，自动反转行驶顺序，同时保留 rawOrder = 3, 2, 1
        val dir1 = table.stopsOf("1", 1)
        assertEquals(listOf("迎江寺", "莲花铺", "黑寺岭"), dir1.map { it.name })
        assertEquals(listOf(1, 2, 3), dir1.map { it.order })
        assertEquals(listOf(3, 2, 1), dir1.map { it.rawOrder })
    }

    @Test
    fun provider_lineDetailMergesLiveVehiclesRunInfoNextBusAndDownlinkRawOrder() = runBlocking {
        // 实机抓包模型：下行 sxx=1 原始站号倒序（3=迎江寺 → 2=莲花铺 → 1=黑寺岭）
        val downlinkStations = """
            [{"code":"1","dis":"0","jd":"70173047","lineCode":"1","lineName":"1路","name":"黑寺岭","sxx":"1","wd":"18368629"},
             {"code":"2","dis":"650","jd":"70178196","lineCode":"1","lineName":"1路","name":"莲花铺","sxx":"1","wd":"18367893"},
             {"code":"3","dis":"500","jd":"70182000","lineCode":"1","lineName":"1路","name":"迎江寺","sxx":"1","wd":"18367200"}]
        """.trimIndent()
        // 两辆车：1250 刚过迎江寺(raw=3, lx=2, 行驶中)；1271 刚进莲花铺(raw=2, lx=0, 已到站)
        val liveBody = """
            [
              {"Speed":"36.0","aircond":"1","busCode":1250,"cph":"皖H00077F","lat":"30.6126","lon":"116.9668",
               "lx":2,"passStation":3,"showCPH":"0","sxx":1},
              {"Speed":"12.0","aircond":"1","busCode":1271,"cph":"皖H01209D","lat":"30.6132","lon":"116.9637",
               "lx":0,"passStation":2,"showCPH":"0","sxx":1}
            ]
        """.trimIndent()
        var sumComeTimeBody = ""
        val client = newClient { request ->
            when {
                request.url.contains("androidData") -> MockReply(bootstrapBody)
                request.url.contains("/GetXL/AllLine") -> MockReply(allLineBody)
                request.url.contains("/getStationList") -> MockReply(downlinkStations)
                request.url.contains("/GetXL/RunInfo") ->
                    MockReply("""{"RunTime":"06:00:00---20:30:00","PJ":"2.00","PJac":""}""")
                request.url.contains("/GetNextBusTime") -> MockReply("10:45")
                request.url.contains("/SumComeTime") -> {
                    sumComeTimeBody = request.body
                    MockReply("1271预计到达时间:10:33:40")
                }
                request.url.endsWith(":4003/") -> MockReply(liveBody)
                else -> MockReply("{}", code = 404)
            }
        }

        val provider = SmartBusTransitProvider(client, wallClock = fixedClock, zone = shanghai)
        // 目标站 order=3（黑寺岭），其原始站号 rawOrder=1
        val detail = provider.getLineDetail(
            testCity,
            LineDetailRequest(lineId = "sb:340800:1:1:1路", targetOrder = 3)
        )

        // 验证 SumComeTime 传的是原始站号 zd=1 而非规范站序 3
        assertTrue(sumComeTimeBody.contains("zd=1"))
        assertEquals("06:00", detail.line.firstTime)
        assertEquals("20:30", detail.line.lastTime)
        assertEquals("2元", detail.line.price)
        assertEquals("10:45", detail.nextDepartureFromStart)
        assertEquals(listOf("迎江寺", "莲花铺", "黑寺岭"), detail.stops.map { it.name })

        assertEquals(2, detail.buses.size)
        // 1250 过了 order=1(迎江寺)，正在前往 order=2(莲花铺)
        val bus1 = detail.buses[0]
        assertEquals("1250", bus1.busId)
        assertEquals("皖H00077F", bus1.plateOrFleetNo)
        assertEquals(2, bus1.order)
        assertFalse(bus1.isArrived)
        assertTrue(bus1.hasValidProgress)
        assertTrue(bus1.segmentProgress in 0.01f..0.99f)
        assertEquals(36.0, bus1.speedKmh, 0.01)
        assertEquals("莲花铺", bus1.nextStopName)
        assertTrue((bus1.distanceToTargetMeters ?: 0) > 650)

        // 1271 lx=0 到站 order=2(莲花铺)，并且按 busCode="1271" 融合了 SumComeTime ETA
        val bus2 = detail.buses[1]
        assertEquals("1271", bus2.busId)
        assertEquals("皖H01209D", bus2.plateOrFleetNo)
        assertEquals(2, bus2.order)
        assertTrue(bus2.isArrived)
        assertEquals(1.0f, bus2.segmentProgress)
        assertEquals(220, bus2.etaSeconds)
        assertEquals("10:33", bus2.expectedArrivalTimeText)
        assertEquals(650, bus2.distanceToTargetMeters)
    }

    @Test
    fun provider_lineDetailFallsBackToStrutsGetLineStationWhenCityTableEmpty() = runBlocking {
        // Go /getStationList 与 Struts !getZDXX.shtml 都 502 时，单线走 !getLineStation.shtml 仍能打开线路详情
        val lineStationBody = """
            {"lineList":[
              {"lineCode":"1","lineName":"1路","sxx":"0","beginStation":"汽车站","endStation":"小杨戈村","minOrder":1,"maxOrder":2},
              {"lineCode":"1","lineName":"1路","sxx":"1","beginStation":"小杨戈村","endStation":"汽车站","minOrder":1,"maxOrder":2}
            ],
            "stationList":[
              {"lineCode":"1","lineName":"1路","sxx":"0","stationOrder":1,"stationName":"汽车站","lat":"36.41754","lon":"119.21984","staDis":"305.56"},
              {"lineCode":"1","lineName":"1路","sxx":"0","stationOrder":2,"stationName":"小杨戈村","lat":"36.41123","lon":"119.22252","staDis":"0"},
              {"lineCode":"1","lineName":"1路","sxx":"1","stationOrder":1,"stationName":"汽车站","lat":"36.41758","lon":"119.22162","staDis":"0"},
              {"lineCode":"1","lineName":"1路","sxx":"1","stationOrder":2,"stationName":"小杨戈村","lat":"36.41120","lon":"119.22275","staDis":"251.73"}
            ]}
        """.trimIndent()
        val client = newClient { request ->
            when {
                request.url.contains("androidData") -> MockReply(bootstrapBody)
                request.url.contains("/GetXL/AllLine") -> MockReply(allLineBody)
                request.url.contains("/getStationList") -> MockReply("", code = 502)
                request.url.contains("!getZDXX.shtml") -> MockReply("", code = 502)
                request.url.contains("!getLineStation.shtml") -> MockReply(lineStationBody)
                else -> MockReply("{}", code = 404)
            }
        }

        val provider = SmartBusTransitProvider(client, wallClock = fixedClock, zone = shanghai)
        val detail = provider.getLineDetail(testCity, LineDetailRequest(lineId = "sb:340800:1:0:1路"))
        assertEquals(listOf("汽车站", "小杨戈村"), detail.stops.map { it.name })
        assertEquals(36.41754, detail.stops[0].wgsLat, 0.0001)
        assertNotNull(detail.reverseDirection)
        assertEquals("小杨戈村", detail.reverseDirection?.startStop)
        assertEquals("汽车站", detail.reverseDirection?.endStop)
    }

    @Test
    fun provider_stopDetailWorksWithLiveBusesWhenSumComeTimeReturns404() = runBlocking {
        // 模拟安庆新版服务端：SumComeTime 返回 404，但 POST / 返回实时车辆
        val liveBody = """
            [{"Speed":"28.0","aircond":"1","busCode":1250,"cph":"皖H00077F","lat":"30.6140","lon":"116.9590",
              "lx":2,"passStation":1,"showCPH":"0","sxx":0}]
        """.trimIndent()
        val client = newClient { request ->
            when {
                request.url.contains("androidData") -> MockReply(bootstrapBody)
                request.url.contains("/GetXL/AllLine") -> MockReply(allLineBody)
                request.url.contains("/getStationList") -> MockReply(stationListBody)
                request.url.contains("/SumComeTime") -> MockReply("{}", code = 404)
                request.url.endsWith(":4003/") -> MockReply(liveBody)
                else -> MockReply("{}", code = 404)
            }
        }

        val provider = SmartBusTransitProvider(client, wallClock = fixedClock, zone = shanghai)
        val stops = provider.getStopDetail(testCity, StopDetailRequest(stopId = "sb:340800:迎江寺"))
        val dir0 = stops.single().lines.first { it.line.direction == 0 }
        assertEquals(1, dir0.approachingBuses.size)
        // 车过了第 1 站黑寺岭、正向第 2 站莲花铺驶去，距第 3 站迎江寺还有 1 站
        assertEquals("还有 1 站", dir0.statusText)
    }

    @Test
    fun provider_timetableReturnsNextBusAndRunInfo() = runBlocking {
        val client = newClient { request ->
            when {
                request.url.contains("androidData") -> MockReply(bootstrapBody)
                request.url.contains("/GetXL/RunInfo") ->
                    MockReply("""{"RunTime":"06:00:00---20:30:00","PJ":"2.00"}""")
                request.url.contains("/GetNextBusTime") -> MockReply("17:53")
                else -> MockReply("{}", code = 404)
            }
        }
        val provider = SmartBusTransitProvider(client, wallClock = fixedClock, zone = shanghai)
        val line = BusLineDirection(
            lineId = "sb:340800:1:0:1路",
            name = "1路",
            startStop = "黑寺岭",
            endStop = "迎江寺",
            source = DataSourceType.SMARTBUS
        )
        val timetable = provider.getTimetable(testCity, line)
        assertEquals("17:53", timetable.nextDeparture)
        assertEquals("始发站下一班", timetable.nextDepartureSource)
        assertTrue(timetable.depDesc.contains("06:00 - 20:30"))
        assertTrue(timetable.depDesc.contains("2元"))
    }

    @Test
    fun parseLineTrackAndNotices_parsesCapturedFormat() = runBlocking {
        val trackBody = """{"Type":"2","Status":"1","Data":[{"JD":"113.101903","WD":"29.139517"},{"JD":"0","WD":"0"},{"JD":"113.102285","WD":"29.139662"}]}"""
        val noticeBody = """{"IsEnd":"1","Data":[{"ID":"1","Title":"绕行通知","Content":"1路临时调整","Date":"2026-12-17"}]}"""
        val client = newClient { request ->
            when {
                request.url.contains("androidData") -> MockReply(bootstrapBody)
                request.url.contains("/GetXL/LineJDWD") -> MockReply(trackBody)
                request.url.contains("/GetInfo/Notice") -> MockReply(noticeBody)
                else -> MockReply("{}", code = 404)
            }
        }

        val track = client.getLineTrack("340800", "1", 0)
        assertEquals(2, track.size)
        assertEquals(29.139517, track[0].wgsLat, 0.0001)
        assertEquals(113.101903, track[0].wgsLng, 0.0001)

        val notices = client.getNotices("340800")
        assertEquals(1, notices.size)
        assertEquals("绕行通知", notices[0].title)
        assertEquals("1路临时调整", notices[0].content)
    }
}
