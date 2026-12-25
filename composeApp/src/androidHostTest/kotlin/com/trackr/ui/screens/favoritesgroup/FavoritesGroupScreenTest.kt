package com.trackr.ui.screens.favoritesgroup

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trackr.core.data.repository.DefaultTrackingRepository
import com.trackr.core.data.repository.InMemoryTrackingSessionStore
import com.trackr.core.data.route.FavoriteGroupSelection
import com.trackr.core.data.route.FavoritesGroupDataFix
import com.trackr.core.data.route.RouteAlignmentService
import com.trackr.core.data.route.RouteGroupSaver
import com.trackr.core.domain.platform.AppSigningInfo
import com.trackr.core.domain.platform.TransitCodeLauncher
import com.trackr.core.model.BusLineDetail
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.CandidateLine
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.GroupCategory
import com.trackr.core.model.LiveBus
import com.trackr.core.model.TransitCity
import com.trackr.core.model.TransitGroup
import com.trackr.core.model.TransitLeg
import com.trackr.core.testing.FakeAppSigningInfo
import com.trackr.core.testing.FakeRealtimeRepository
import com.trackr.core.testing.FakeSettingsRepository
import com.trackr.core.testing.FakeTrackingController
import com.trackr.core.testing.FakeTransitCodeLauncher
import com.trackr.core.testing.InMemoryRouteGroupRepository
import com.trackr.ui.screens.favoritesedit.FavoritesEditViewModel
import com.trackr.ui.screens.routedetail.RouteDetailViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [37])
class FavoritesGroupScreenTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var groupRepository: InMemoryRouteGroupRepository
    private lateinit var settings: FakeSettingsRepository
    private lateinit var realtime: FakeRealtimeRepository
    private lateinit var alignment: RouteAlignmentService
    private lateinit var trackingRepository: DefaultTrackingRepository
    private lateinit var trackingController: FakeTrackingController

    @Before
    fun setup() {
        // 页面里 koinInject() 取的平台能力（乘车码、签名信息）
        stopKoin()
        startKoin {
            modules(
                module {
                    single<AppSigningInfo> { FakeAppSigningInfo() }
                    single<TransitCodeLauncher> { FakeTransitCodeLauncher() }
                }
            )
        }
        // 每个测试一份内存里的路线 / 收藏分组（和原来清空 SharedPreferences 一样从空开始）
        groupRepository = InMemoryRouteGroupRepository(Dispatchers.Unconfined)
        val shenzhen = TransitCity(cityId = "0755", cityName = "深圳")
        settings = FakeSettingsRepository(initialCity = shenzhen)
        realtime = FakeRealtimeRepository(currentCity = { shenzhen })
        alignment = RouteAlignmentService(settings, realtime, coordinator = null, ioDispatcher = Dispatchers.Unconfined)
        // 每个测试自己一份追踪会话，不会串状态
        trackingRepository = DefaultTrackingRepository(
            InMemoryTrackingSessionStore(),
            CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        trackingController = FakeTrackingController(trackingRepository)
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    /** 原 FavoritesGroupViewModel 拆成的两个：编辑收藏 + 路线实时 / 追踪（共用同一个仓库） */
    private class ViewModels(val edit: FavoritesEditViewModel, val routeDetail: RouteDetailViewModel)

    private fun createViewModels(): ViewModels {
        val selection = FavoriteGroupSelection()
        val edit = FavoritesEditViewModel(
            groupRepository = groupRepository,
            settings = settings,
            alignment = alignment,
            groupSaver = RouteGroupSaver(groupRepository, alignment, selection),
            selection = selection,
            // 原来没传迁移版本号：每次建 ViewModel 都跑一遍数据修复
            dataFix = FavoritesGroupDataFix(groupRepository, alignment, migrationFlags = null),
            ioDispatcher = Dispatchers.Unconfined
        )
        val routeDetail = RouteDetailViewModel(
            groupRepository = groupRepository,
            settings = settings,
            realtime = realtime,
            alignment = alignment,
            trackingRepository = trackingRepository,
            trackingController = trackingController,
            ioDispatcher = Dispatchers.Unconfined,
            enableAutoRefresh = false
        )
        return ViewModels(edit, routeDetail)
    }

    @Test
    fun multiLineDirectCard_rendersPureChipsWithoutVerboseText_andSwitchesSelectionOnClick() {
        val line1 = CandidateLine(
            cityId = "0755",
            lineId = "line_320",
            lineName = "320",
            source = DataSourceType.CHELAILE,
            fromStopOrder = 5,
            toStopOrder = 9,
            startStopName = "深大北门",
            endStopName = "恒丰工业城"
        )
        val line2 = CandidateLine(
            cityId = "0755",
            lineId = "line_m194",
            lineName = "M194",
            source = DataSourceType.CHELAILE,
            fromStopOrder = 5,
            toStopOrder = 10,
            startStopName = "深大北门",
            endStopName = "布吉慢城"
        )
        val directGroup = TransitGroup(
            id = "group_direct_1",
            name = "家 ➔ 科技园",
            category = GroupCategory.COMMUTE,
            legs = listOf(
                TransitLeg(
                    legIndex = 0,
                    fromStopName = "深大北门",
                    toStopName = "高新园总站",
                    candidateLines = listOf(line1, line2)
                )
            )
        )

        // 配置假数据实时到站
        realtime.lineDetailsMap["line_320"] = BusLineDetail(
            line = BusLineDirection(lineId = "line_320", name = "320", startStop = "恒丰", endStop = "深大"),
            stops = emptyList(),
            buses = listOf(
                LiveBus(busId = "b1", plateOrFleetNo = "粤B·58921", order = 4, segmentProgress = 0.5f, etaSeconds = 120)
            )
        )
        realtime.lineDetailsMap["line_m194"] = BusLineDetail(
            line = BusLineDirection(lineId = "line_m194", name = "M194", startStop = "布吉", endStop = "深大"),
            stops = emptyList(),
            buses = listOf(
                LiveBus(busId = "b2", plateOrFleetNo = "粤B·33210", order = 1, segmentProgress = 0.2f, etaSeconds = 480)
            )
        )

        val viewModels = createViewModels()
        val viewModel = viewModels.edit
        viewModel.saveGroup(directGroup)
        viewModels.routeDetail.refreshRealtimeEta(listOf(directGroup))

        composeTestRule.setContent {
            FavoritesGroupScreen(
                viewModel = viewModel,
                routeDetailViewModel = viewModels.routeDetail,
                onNavigateToLineDetail = { _, _, _, _, _, _ -> },
            )
        }
        composeTestRule.waitForIdle()

        // 1. 验证标题栏及副标题摘要
        composeTestRule.onNodeWithText("通勤路线").assertIsDisplayed()
        composeTestRule.onNodeWithText("已收纳 2 个直达方案与 0 个多段换乘路线").assertIsDisplayed()
        // 标题只写"起点 → 终点"，摘要里站序未对齐（合成 line_ 线路）写"站数待确认"
        composeTestRule.onNodeWithText("深大北门 → 高新园总站").assertIsDisplayed()
        composeTestRule.onNodeWithText("直达 · 站数待确认").assertIsDisplayed()
        // 不常用操作收进 ⋮ 菜单，默认不显示
        composeTestRule.onNodeWithTag("btn_more_group_direct_1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_reverse_group_direct_1").assertDoesNotExist()

        // 2. 验证纯线路号码小图标胶囊展示 (无冗余“备选”字样)
        composeTestRule.onNodeWithTag("candidate_chip_320").assertIsDisplayed()
        composeTestRule.onNodeWithTag("candidate_chip_M194").assertIsDisplayed()

        // 验证绝对没有任何含有“备选”或“备选线路”的节点
        val verboseNodes = composeTestRule.onAllNodesWithText("备选", substring = true).fetchSemanticsNodes()
        assertEquals("Spec v2.3 要求彻底消除'备选'字样", 0, verboseNodes.size)

        // 3. 初始主数字显示最快的 320 路：第 1 程上车站几分钟后到
        composeTestRule.onNodeWithTag("selected_candidate_name").assertTextEquals("320")
        composeTestRule.onNodeWithText("最快").assertExists()
        composeTestRule.onNodeWithText("2 分钟后到 深大北门").assertExists()
        composeTestRule.onNodeWithText("还有 1 站 · 粤B·58921").assertExists()
        // 按钮不再重复符号
        composeTestRule.onNodeWithText("开始追踪").assertExists()
        composeTestRule.onAllNodesWithText("▷", substring = true).assertCountEquals(0)

        // 4. 用户点击 M194 纯号码胶囊切换展示
        composeTestRule.onNodeWithTag("candidate_chip_M194").performClick()
        composeTestRule.waitForIdle()

        // 主数字无缝切换为 M194 路
        composeTestRule.onNodeWithTag("selected_candidate_name").assertTextEquals("M194")
        composeTestRule.onNodeWithText("8 分钟后到 深大北门").assertExists()

        // 5. ⋮ 菜单展开后可见返程 / 编辑 / 删除
        composeTestRule.onNodeWithTag("btn_more_group_direct_1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("btn_reverse_group_direct_1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_edit_group_direct_1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_delete_group_direct_1").assertIsDisplayed()
    }

    @Test
    fun multiLegTransferCard_rendersPureLegLineChips_andSwitchesLegActiveCandidateLine() {
        val leg0Line1 = CandidateLine(
            cityId = "0755",
            lineId = "line_320",
            lineName = "320",
            fromStopOrder = 1,
            toStopOrder = 5
        )
        val leg0Line2 = CandidateLine(
            cityId = "0755",
            lineId = "line_m375",
            lineName = "M375",
            fromStopOrder = 1,
            toStopOrder = 6
        )
        val leg1Line1 = CandidateLine(
            cityId = "0755",
            lineId = "line_19",
            lineName = "19",
            fromStopOrder = 1,
            toStopOrder = 4
        )

        val transferGroup = TransitGroup(
            id = "group_transfer_1",
            name = "晨间跨区换乘 (家 ➔ 科技园)",
            category = GroupCategory.COMMUTE,
            legs = listOf(
                TransitLeg(
                    legIndex = 0,
                    fromStopName = "碧海湾站",
                    toStopName = "高新园地铁站",
                    candidateLines = listOf(leg0Line1, leg0Line2),
                    walkingDistanceMeters = 120
                ),
                TransitLeg(
                    legIndex = 1,
                    fromStopName = "高新园地铁站",
                    toStopName = "腾讯大厦",
                    candidateLines = listOf(leg1Line1),
                    walkingDistanceMeters = 50
                )
            )
        )

        val viewModels = createViewModels()
        val viewModel = viewModels.edit
        viewModel.saveGroup(transferGroup)

        composeTestRule.setContent {
            FavoritesGroupScreen(
                viewModel = viewModel,
                routeDetailViewModel = viewModels.routeDetail,
                onNavigateToLineDetail = { _, _, _, _, _, _ -> },
            )
        }
        composeTestRule.waitForIdle()

        // 1. 验证标题（起点 → 终点）与换乘统计
        composeTestRule.onNodeWithText("碧海湾站 → 腾讯大厦").assertIsDisplayed()
        composeTestRule.onNodeWithText("换乘 1 次 · 步行 170 米").assertIsDisplayed()

        // 2. 验证时间轴每程上车站、线路胶囊、换乘步行段与终点
        composeTestRule.onNodeWithTag("timeline_stop_0").assertTextEquals("碧海湾站")
        composeTestRule.onNodeWithTag("leg_chip_320").assertExists()
        composeTestRule.onNodeWithTag("leg_chip_M375").assertExists()
        composeTestRule.onNodeWithText("步行 50 米").assertExists()
        composeTestRule.onNodeWithTag("timeline_stop_1").assertTextEquals("高新园地铁站")
        composeTestRule.onNodeWithTag("leg_chip_19").assertExists()
        composeTestRule.onNodeWithTag("timeline_end_stop").assertTextEquals("腾讯大厦")
        // 合成线路站序未对齐，不显示假站数
        composeTestRule.onNodeWithTag("leg_ride_note_0").assertTextEquals("站数待确认 · 在 高新园地铁站 下车")
        composeTestRule.onNodeWithTag("leg_ride_note_1").assertTextEquals("站数待确认")

        // 验证绝对没有“备选”字样
        val verboseNodes = composeTestRule.onAllNodesWithText("备选", substring = true).fetchSemanticsNodes()
        assertEquals(0, verboseNodes.size)

        // 3. 点击 M375 胶囊切换第 1 程所选线路
        composeTestRule.onNodeWithTag("leg_chip_M375").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val selected = viewModels.routeDetail.selectedLineKeys.value["group_transfer_1_0"]
        assertEquals("line_m375", selected)
    }

    @Test
    fun multiLegTransferCard_rendersSameStationTransfer_whenWalkingIsZero() {
        val sameStationTransferGroup = TransitGroup(
            id = "group_same_station",
            name = "万达金街 ➔ 西徐村",
            category = GroupCategory.CUSTOM,
            legs = listOf(
                TransitLeg(
                    legIndex = 0,
                    fromStopName = "万达金街",
                    toStopName = "西社小区",
                    candidateLines = listOf(
                        CandidateLine(cityId = "0532", lineId = "59", lineName = "59")
                    ),
                    walkingDistanceMeters = 0
                ),
                TransitLeg(
                    legIndex = 1,
                    fromStopName = "西社小区",
                    toStopName = "西徐村",
                    candidateLines = listOf(
                        CandidateLine(cityId = "0532", lineId = "351", lineName = "351")
                    ),
                    walkingDistanceMeters = 0
                )
            )
        )

        val viewModels = createViewModels()
        val viewModel = viewModels.edit
        viewModel.saveGroup(sameStationTransferGroup)

        composeTestRule.setContent {
            FavoritesGroupScreen(
                viewModel = viewModel,
                routeDetailViewModel = viewModels.routeDetail,
                onNavigateToLineDetail = { _, _, _, _, _, _ -> },
            )
        }
        composeTestRule.waitForIdle()

        // 1. 验证标题与同站换乘摘要
        composeTestRule.onNodeWithText("万达金街 → 西徐村").assertIsDisplayed()
        composeTestRule.onNodeWithText("换乘 1 次 · 同站换乘").assertIsDisplayed()

        // 2. 换乘站标"同站换乘"，不显示"步行 0 米"
        composeTestRule.onNodeWithTag("timeline_stop_1").assertTextEquals("西社小区")
        composeTestRule.onAllNodesWithText("同站换乘").assertCountEquals(1)
        composeTestRule.onAllNodesWithText("步行 0 米").assertCountEquals(0)

        // 3. 返程按钮收在 ⋮ 菜单里
        composeTestRule.onNodeWithTag("btn_more_group_same_station").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("btn_reverse_group_same_station").assertIsDisplayed()
    }

    @Test
    fun favoriteGroupManagement_createsAndDeletesGroup() {
        val viewModels = createViewModels()
        val viewModel = viewModels.edit

        composeTestRule.setContent {
            FavoritesGroupScreen(
                viewModel = viewModel,
                routeDetailViewModel = viewModels.routeDetail,
                onNavigateToLineDetail = { _, _, _, _, _, _ -> },
            )
        }
        composeTestRule.waitForIdle()

        // 1. 点击“⚙️ 管理”呼起管理抽屉
        composeTestRule.onNodeWithTag("btn_manage_groups").performClick()
        composeTestRule.waitForIdle()

        // 验证抽屉标题与提示
        composeTestRule.onNodeWithText("管理收藏分组").assertIsDisplayed()
        composeTestRule.onNodeWithText("仅删除分组标签，组内收藏将归入全部").assertIsDisplayed()

        // 2. 输入新建分组名称并点击新建
        composeTestRule.onNodeWithTag("input_new_favorite_group").performTextInput("商圈购物")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("btn_create_favorite_group").performClick()
        composeTestRule.waitForIdle()

        val created = viewModel.favoriteGroups.value.find { it.name == "商圈购物" }
        assertNotNull("新建的分组应持久化存在", created)
        val createdId = created!!.id

        composeTestRule.onNodeWithTag("item_favorite_group_$createdId").assertIsDisplayed()

        // 3. 点击删除该分组
        composeTestRule.onNodeWithTag("btn_delete_favorite_group_$createdId").performClick()
        composeTestRule.waitForIdle()

        // 验证分组已删除
        val deleted = viewModel.favoriteGroups.value.find { it.id == createdId }
        assertNull("被删除的分组不应再存在", deleted)

        // 点击完成关闭抽屉
        composeTestRule.onNodeWithTag("btn_dismiss_manage_groups").performClick()
        composeTestRule.waitForIdle()
    }

    @Test
    fun quickCreateGroupChip_createsNewFavoriteGroup() {
        val viewModels = createViewModels()
        val viewModel = viewModels.edit

        composeTestRule.setContent {
            FavoritesGroupScreen(
                viewModel = viewModel,
                routeDetailViewModel = viewModels.routeDetail,
                onNavigateToLineDetail = { _, _, _, _, _, _ -> },
            )
        }
        composeTestRule.waitForIdle()

        // 点击顶部滑动栏末尾的“+ 新建”胶囊
        composeTestRule.onNodeWithTag("chip_quick_create_group").performClick()
        composeTestRule.waitForIdle()

        // 验证弹出新建分组弹窗
        composeTestRule.onNodeWithText("新建收藏分组").assertIsDisplayed()

        // 输入分组名并确认
        composeTestRule.onNodeWithTag("input_quick_group_name").performTextInput("周末西湖")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("btn_confirm_quick_group").performClick()
        composeTestRule.waitForIdle()

        // 验证分组已成功创建并在筛选栏显示
        val created = viewModel.favoriteGroups.value.find { it.name == "周末西湖" }
        assertNotNull(created)
        composeTestRule.onNodeWithTag("chip_fav_group_${created!!.id}").assertIsDisplayed()
    }

    @Test
    fun temporaryTracking_showsTopCardWithOnlySaveInMenu() {
        val plannedGroup = TransitGroup(
            id = "planned_temp",
            name = "规划方案",
            legs = listOf(
                TransitLeg(
                    legIndex = 0,
                    fromStopName = "科技园",
                    toStopName = "深大北门",
                    candidateLines = listOf(
                        CandidateLine(cityId = "0755", lineId = "b612", lineName = "B612", fromStopOrder = 5, toStopOrder = 9)
                    )
                )
            )
        )
        val viewModels = createViewModels()
        val viewModel = viewModels.edit
        viewModels.routeDetail.startGroupTracking(plannedGroup)

        composeTestRule.setContent {
            FavoritesGroupScreen(viewModel = viewModel, routeDetailViewModel = viewModels.routeDetail)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("temporary_tracking_header").assertIsDisplayed()
        composeTestRule.onNodeWithTag("group_title_planned_temp").assertTextEquals("科技园 → 深大北门")
        composeTestRule.onNodeWithTag("btn_more_planned_temp").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("btn_save_temp_planned_temp").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_reverse_planned_temp").assertDoesNotExist()
        composeTestRule.onNodeWithTag("btn_delete_planned_temp").assertDoesNotExist()

        // 收藏后进入已保存列表，临时卡片消失
        composeTestRule.onNodeWithTag("btn_save_temp_planned_temp").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) { groupRepository.groups.value.any { it.id == "planned_temp" } }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("temporary_tracking_header").assertDoesNotExist()
    }

    /** 复现用户反馈：收藏的路线当前没有公交车在行驶时，首页点进收藏页闪退 */
    @Test
    fun routeWithNoOperatingBus_rendersWithoutCrash() {
        val directGroup = TransitGroup(
            id = "group_nobus_direct",
            name = "家 ➔ 科技园",
            category = GroupCategory.COMMUTE,
            legs = listOf(
                TransitLeg(
                    legIndex = 0,
                    fromStopName = "深大北门",
                    toStopName = "高新园总站",
                    candidateLines = listOf(
                        CandidateLine(
                            cityId = "0755",
                            lineId = "real_320",
                            lineName = "320",
                            source = DataSourceType.CHELAILE,
                            fromStopOrder = 5,
                            toStopOrder = 9,
                            startStopName = "深大北门",
                            endStopName = "恒丰工业城"
                        )
                    )
                )
            )
        )
        val transferGroup = TransitGroup(
            id = "group_nobus_transfer",
            name = "换乘方案",
            category = GroupCategory.COMMUTE,
            legs = listOf(
                TransitLeg(
                    legIndex = 0,
                    fromStopName = "碧海湾站",
                    toStopName = "高新园地铁站",
                    candidateLines = listOf(
                        CandidateLine(cityId = "0755", lineId = "real_320", lineName = "320", fromStopOrder = 1, toStopOrder = 5)
                    ),
                    walkingDistanceMeters = 120
                ),
                TransitLeg(
                    legIndex = 1,
                    fromStopName = "高新园地铁站",
                    toStopName = "腾讯大厦",
                    candidateLines = listOf(
                        CandidateLine(cityId = "0755", lineId = "real_19", lineName = "19", fromStopOrder = 1, toStopOrder = 4)
                    )
                )
            )
        )

        val viewModels = createViewModels()
        val viewModel = viewModels.edit
        viewModel.saveGroup(directGroup)
        viewModel.saveGroup(transferGroup)
        // FakeRealtimeRepository 默认返回 buses 为空的详情 = 路线当前没有公交车在行驶
        viewModels.routeDetail.refreshRealtimeEta(listOf(directGroup, transferGroup))

        composeTestRule.setContent {
            FavoritesGroupScreen(
                viewModel = viewModel,
                routeDetailViewModel = viewModels.routeDetail,
                onNavigateToLineDetail = { _, _, _, _, _, _ -> },
            )
        }
        composeTestRule.waitForIdle()

        // 无车在途：主数字区不显示分钟数，显示"暂无在途车辆"文案，页面不崩溃
        val noBusNodes = composeTestRule.onAllNodesWithText("暂无在途车辆", substring = true).fetchSemanticsNodes()
        assertTrue("无车在途时应正常展示暂无在途车辆文案且不崩溃", noBusNodes.isNotEmpty())
    }
}
