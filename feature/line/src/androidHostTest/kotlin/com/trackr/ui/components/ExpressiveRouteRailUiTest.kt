package com.trackr.ui.components

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.BusStop
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.LiveBus
import com.trackr.ui.screens.linedetail.LineDetailScreen
import com.trackr.ui.screens.linedetail.LineDetailUiState
import com.trackr.ui.screens.linedetail.LineLive
import com.trackr.ui.screens.linedetail.LineStatic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h920dp")
class ExpressiveRouteRailUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testRouteRail_rendersStopsAndHandlesClick() {
        val stops = listOf(
            BusStop(stopId = "1", name = "汉口路", order = 1),
            BusStop(stopId = "2", name = "人民广场", order = 2),
            BusStop(stopId = "3", name = "上海体育馆", order = 3)
        )
        val buses = listOf(
            LiveBus(busId = "bus_101", plateOrFleetNo = "沪A1234", order = 2, etaSeconds = 60)
        )

        var selectedStop: BusStop? = null
        var selectedBus: LiveBus? = null

        composeTestRule.setContent {
            TrackrTheme {
                ExpressiveRouteRail(
                    stops = stops,
                    buses = buses,
                    selectedStop = stops[1],
                    onSelectStop = { selectedStop = it },
                    onSelectBus = { selectedBus = it }
                )
            }
        }

        // 纵向时间轴：站名完整横排显示
        composeTestRule.onNodeWithText("汉口路").assertIsDisplayed()
        composeTestRule.onNodeWithText("人民广场").assertIsDisplayed()
        composeTestRule.onNodeWithText("上海体育馆").assertIsDisplayed()
        // 选中站（人民广场）带「候车中」标签
        composeTestRule.onNodeWithText("候车中").assertIsDisplayed()

        // 点击第三站（上海体育馆）触发站台选择
        composeTestRule.onNodeWithText("上海体育馆").performClick()

        assertNotNull(selectedStop)
        assertEquals("上海体育馆", selectedStop?.name)
        assertEquals(3, selectedStop?.order)
    }

    @Test
    fun testRouteRailItems_insideLazyColumn_rendersAndHandlesClick() {
        val stops = listOf(
            BusStop(stopId = "1", name = "汉口路", order = 1),
            BusStop(stopId = "2", name = "人民广场", order = 2),
            BusStop(stopId = "3", name = "上海体育馆", order = 3)
        )
        val buses = listOf(
            LiveBus(busId = "bus_101", plateOrFleetNo = "沪A1234", order = 2, etaSeconds = 60)
        )

        var selectedStop: BusStop? = null

        composeTestRule.setContent {
            TrackrTheme {
                LazyColumn {
                    routeRailItems(
                        stops = stops,
                        busesByOrder = buses.groupBy { it.order },
                        selectedOrder = 1,
                        selectedBusId = null,
                        onSelectStop = { selectedStop = it },
                        onSelectBus = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("汉口路").assertIsDisplayed()
        composeTestRule.onNodeWithText("沪A1234").assertIsDisplayed()

        composeTestRule.onNodeWithText("上海体育馆").performClick()
        assertEquals(3, selectedStop?.order)
        assertEquals(2, routeRailItemIndex(stops, 3))
    }

    @Test
    fun testVerticalRouteRail_rendersStopsInVerticalMode() {
        val stops = listOf(
            BusStop(stopId = "1", name = "汉口路", order = 1),
            BusStop(stopId = "2", name = "人民广场", order = 2)
        )

        var clickedStop: BusStop? = null

        composeTestRule.setContent {
            TrackrTheme {
                ExpressiveRouteRail(
                    stops = stops,
                    buses = emptyList(),
                    selectedStop = stops[0],
                    onSelectStop = { clickedStop = it },
                    onSelectBus = {}
                )
            }
        }

        // 纵向模式下站名横排完整显示
        composeTestRule.onNodeWithText("汉口路").assertIsDisplayed()
        composeTestRule.onNodeWithText("人民广场").assertIsDisplayed()

        composeTestRule.onNodeWithText("人民广场").performClick()
        assertEquals("人民广场", clickedStop?.name)
    }

    @Test
    fun testVerticalRouteRail_rendersBusChipWithoutEnteringText() {
        val stops = listOf(
            BusStop(stopId = "1", name = "汉口路", order = 1),
            BusStop(stopId = "2", name = "人民广场", order = 2)
        )
        val buses = listOf(
            LiveBus(busId = "bus_101", plateOrFleetNo = "沪A1234", order = 2, isArrived = false),
            LiveBus(busId = "bus_102", plateOrFleetNo = "沪A5678", order = 1, isArrived = true)
        )

        composeTestRule.setContent {
            TrackrTheme {
                ExpressiveRouteRail(
                    stops = stops,
                    buses = buses,
                    selectedStop = stops[0],
                    onSelectStop = {},
                    onSelectBus = {}
                )
            }
        }

        // 未到站的车辆在两站之间以车牌徽标横幅展示，不再包含“进站中”后缀
        composeTestRule.onNodeWithText("沪A1234").assertIsDisplayed()
        // 已到站的车辆保持展示“已到站”
        composeTestRule.onNodeWithText("已到站").assertIsDisplayed()
    }

    @Test
    fun testGetRouteSegmentColor_consistentLogic() {
        val lightColors = com.trackr.core.designsystem.theme.LightBusSemanticColors

        // 1. 首站或全景模式 (currentSelectedOrder <= 1)：所有路段均为活跃绿
        assertEquals(
            lightColors.routeTrackActive,
            getRouteSegmentColor(fromOrder = 1, toOrder = 2, currentSelectedOrder = 1, busColors = lightColors)
        )
        assertEquals(
            lightColors.routeTrackActive,
            getRouteSegmentColor(fromOrder = 2, toOrder = 3, currentSelectedOrder = 1, busColors = lightColors)
        )

        // 2. 候车中模式 (currentSelectedOrder = 3)：候车站之前的各路段为已过站灰，候车站及之后路段为活跃绿
        // 路段 1->2 (已过站)
        assertEquals(
            lightColors.busPassedGray,
            getRouteSegmentColor(fromOrder = 1, toOrder = 2, currentSelectedOrder = 3, busColors = lightColors)
        )
        // 路段 2->3 (到达候车站之前的进站路段，亦属于用户无法乘坐的历史区间 -> 灰)
        assertEquals(
            lightColors.busPassedGray,
            getRouteSegmentColor(fromOrder = 2, toOrder = 3, currentSelectedOrder = 3, busColors = lightColors)
        )
        // 路段 3->4 (候车站出发路段，属于乘车可达区间 -> 绿)
        assertEquals(
            lightColors.routeTrackActive,
            getRouteSegmentColor(fromOrder = 3, toOrder = 4, currentSelectedOrder = 3, busColors = lightColors)
        )
        // 路段 4->5 (后续乘车区间 -> 绿)
        assertEquals(
            lightColors.routeTrackActive,
            getRouteSegmentColor(fromOrder = 4, toOrder = 5, currentSelectedOrder = 3, busColors = lightColors)
        )
    }

    @Test
    fun testFormatVerticalStopName_formatsChineseAlnumAndBrackets() {
        assertEquals("羊\n楼\n司\n天\n桥", formatVerticalStopName("羊楼司天桥"))
        assertEquals("16\n路\n车\n站", formatVerticalStopName("16路车站"))
        assertEquals("金\n城\n︵\n北\n︶", formatVerticalStopName("金城（北）"))
    }

    @Test
    fun testHorizontalRouteRail_rendersStopsBusesAndHandlesClicks() {
        val stops = listOf(
            BusStop(stopId = "1", name = "临湘", order = 1),
            BusStop(stopId = "2", name = "农业局", order = 2),
            BusStop(stopId = "3", name = "羊楼司天桥", order = 3)
        )
        val buses = listOf(
            LiveBus(busId = "bus_6508", plateOrFleetNo = "6508", order = 2, segmentProgress = 0.62f, etaSeconds = 120)
        )

        var clickedStop: BusStop? = null
        var clickedBus: LiveBus? = null

        composeTestRule.setContent {
            TrackrTheme {
                HorizontalRouteRail(
                    stops = stops,
                    buses = buses,
                    selectedStop = stops[2],
                    isOnBoard = false,
                    lockedBusId = null,
                    controller = rememberHorizontalRailScrollController(),
                    onSelectStop = { clickedStop = it },
                    onSelectBus = { clickedBus = it }
                )
            }
        }

        composeTestRule.onNodeWithTag("horizontal_route_rail").assertIsDisplayed()
        composeTestRule.onNodeWithText("第 3 站 · 羊楼司天桥").assertIsDisplayed()
        composeTestRule.onNodeWithText("候车").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("车辆 6508 62%").performClick()
        assertEquals("bus_6508", clickedBus?.busId)

        composeTestRule.onNodeWithContentDescription("第 2 站 农业局").performClick()
        assertEquals(2, clickedStop?.order)
    }

    @Test
    fun testLineDetailScreen_locateBusButton_scrollsHorizontalRailToBusAndBack() {
        val stops = (1..25).map { i ->
            BusStop(stopId = "s$i", name = "第${i}站", order = i)
        }
        val busAt18 = LiveBus(
            busId = "bus_18",
            plateOrFleetNo = "6508",
            order = 18,
            segmentProgress = 0.6f,
            etaSeconds = 300
        )
        val line = BusLineDirection(
            lineId = "line_16",
            name = "16路",
            direction = 0,
            startStop = "第1站",
            endStop = "第25站",
            source = DataSourceType.SMARTBUS
        )
        val state = LineDetailUiState(
            isLoading = false,
            isHorizontalRail = true,
            static = LineStatic(line = line, reverseDirection = null, stops = stops),
            live = LineLive(buses = listOf(busAt18)),
            selectedStop = stops.first()
        )

        composeTestRule.setContent {
            TrackrTheme {
                LineDetailScreen(state = state, onEvent = {})
            }
        }
        composeTestRule.waitForIdle()

        // 初始在第 1 站：点击「定位最近车辆」后应真正滚动横向站牌使第 18 站的 6508 车进入可见区
        composeTestRule.onNodeWithContentDescription("定位最近车辆").assertIsDisplayed()
        composeTestRule.onNodeWithTag("overview_locate_bus_btn").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription("回到当前站").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("车辆 6508 60%").assertIsDisplayed()

        // 再次点击应滚回第 1 站并恢复「定位最近车辆」图标
        composeTestRule.onNodeWithTag("overview_locate_bus_btn").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription("定位最近车辆").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("第 1 站 第1站，已选中").assertIsDisplayed()
    }

    @Test
    fun testLineDetailScreen_locateBusButton_scrollsVerticalRailToClosestBus() {
        val stops = (1..25).map { i ->
            BusStop(stopId = "s$i", name = "测试站$i", order = i)
        }
        val farBus = LiveBus(
            busId = "bus_22",
            plateOrFleetNo = "9900",
            order = 22,
            segmentProgress = 0.2f,
            etaSeconds = 600
        )
        val closerBus = LiveBus(
            busId = "bus_14",
            plateOrFleetNo = "6508",
            order = 14,
            segmentProgress = 0.5f,
            etaSeconds = 300
        )
        val line = BusLineDirection(
            lineId = "line_16_v",
            name = "16路",
            direction = 0,
            startStop = "测试站1",
            endStop = "测试站25",
            source = DataSourceType.SMARTBUS
        )
        val state = LineDetailUiState(
            isLoading = false,
            isHorizontalRail = false,
            static = LineStatic(line = line, reverseDirection = null, stops = stops),
            live = LineLive(buses = listOf(farBus, closerBus)),
            selectedStop = stops.first()
        )

        composeTestRule.setContent {
            TrackrTheme {
                LineDetailScreen(state = state, onEvent = {})
            }
        }
        composeTestRule.waitForIdle()

        // 竖向模式下点击「定位最近车辆」，应优先滚到离第 1 站更近的 14 站车辆（6508），而不是列表首项 22 站
        composeTestRule.onNodeWithTag("overview_locate_bus_btn").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("测试站14").assertIsDisplayed()
        composeTestRule.onNodeWithText("6508").assertIsDisplayed()
    }
}
