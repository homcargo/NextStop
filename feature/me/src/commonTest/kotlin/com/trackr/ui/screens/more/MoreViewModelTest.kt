package com.trackr.ui.screens.more

import com.trackr.core.model.EngineMode
import com.trackr.core.model.TransitCodeProvider
import com.trackr.core.testing.FakeSettingsRepository
import com.trackr.core.testing.MainDispatcherHolder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MoreViewModelTest {

    private val main = MainDispatcherHolder()

    private lateinit var fakeSettingsRepository: FakeSettingsRepository
    private lateinit var viewModel: MoreViewModel

    @BeforeTest
    fun setup() {
        main.install()
        fakeSettingsRepository = FakeSettingsRepository()
        viewModel = MoreViewModel(repository = fakeSettingsRepository)
    }

    @AfterTest
    fun tearDown() {
        main.reset()
    }

    @Test
    fun testInitialState_reflectsRepositoryValues() = runTest(main.dispatcher) {
        assertEquals(EngineMode.CHELAILE, viewModel.engineMode.value)
        assertEquals(4, viewModel.nearbyStopsCount.value)
        assertEquals(TransitCodeProvider.ASK_ALWAYS, viewModel.preferredTransitCode.value)

        // 验证统一 MoreUiState
        assertEquals(EngineMode.CHELAILE, viewModel.uiState.value.engineMode)
        assertEquals(4, viewModel.uiState.value.nearbyStopsCount)
        assertEquals(TransitCodeProvider.ASK_ALWAYS, viewModel.uiState.value.preferredTransitCode)
    }

    @Test
    fun testSetEngineMode_updatesRepositoryAndState() = runTest(main.dispatcher) {
        viewModel.setEngineMode(EngineMode.MYGOLBS)
        assertEquals(EngineMode.MYGOLBS, viewModel.engineMode.value)
        assertEquals(EngineMode.MYGOLBS, fakeSettingsRepository.engineMode.value)

        viewModel.setEngineMode(EngineMode.CHELAILE)
        assertEquals(EngineMode.CHELAILE, viewModel.engineMode.value)
        assertEquals(EngineMode.CHELAILE, fakeSettingsRepository.engineMode.value)
    }

    @Test
    fun testDataSource_isSingleChoiceOfThree_andUiStateFollows() = runTest(main.dispatcher) {
        // D1：数据源三选一，没有聚合
        assertEquals(
            listOf(EngineMode.CHELAILE, EngineMode.MYGOLBS, EngineMode.SMARTBUS),
            EngineMode.entries.toList()
        )

        viewModel.setEngineMode(EngineMode.MYGOLBS)
        testScheduler.advanceUntilIdle()
        assertEquals(EngineMode.MYGOLBS, viewModel.uiState.value.engineMode)

        viewModel.setEngineMode(EngineMode.SMARTBUS)
        testScheduler.advanceUntilIdle()
        assertEquals(EngineMode.SMARTBUS, viewModel.uiState.value.engineMode)

        viewModel.setEngineMode(EngineMode.CHELAILE)
        testScheduler.advanceUntilIdle()
        assertEquals(EngineMode.CHELAILE, viewModel.uiState.value.engineMode)
    }

    @Test
    fun testSetNearbyStopsCount_clampsAndUpdatesRepository() = runTest(main.dispatcher) {
        // 正常设置 8
        viewModel.setNearbyStopsCount(8)
        assertEquals(8, viewModel.nearbyStopsCount.value)
        assertEquals(8, fakeSettingsRepository.nearbyStopsCount.value)

        // 超过最大 16，应被限制为 16
        viewModel.setNearbyStopsCount(25)
        assertEquals(16, viewModel.nearbyStopsCount.value)
        assertEquals(16, fakeSettingsRepository.nearbyStopsCount.value)

        // 小于 1，应被限制为 1
        viewModel.setNearbyStopsCount(-5)
        assertEquals(1, viewModel.nearbyStopsCount.value)
        assertEquals(1, fakeSettingsRepository.nearbyStopsCount.value)
    }

    @Test
    fun testSetPreferredTransitCode_updatesRepository() = runTest(main.dispatcher) {
        viewModel.setPreferredTransitCode(TransitCodeProvider.ALIPAY)
        testScheduler.runCurrent()
        assertEquals(TransitCodeProvider.ALIPAY, viewModel.preferredTransitCode.value)
        assertEquals(TransitCodeProvider.ALIPAY, fakeSettingsRepository.preferredTransitCodeProvider.value)

        viewModel.setPreferredTransitCode(TransitCodeProvider.UNIONPAY)
        testScheduler.runCurrent()
        assertEquals(TransitCodeProvider.UNIONPAY, viewModel.preferredTransitCode.value)
        assertEquals(TransitCodeProvider.UNIONPAY, fakeSettingsRepository.preferredTransitCodeProvider.value)
    }

    @Test
    fun testLiveNotificationEnabled_toggle() = runTest(main.dispatcher) {
        assertTrue(viewModel.isLiveNotificationEnabled.value)
        assertTrue(viewModel.uiState.value.isLiveNotificationEnabled)

        viewModel.setLiveNotificationEnabled(false)
        testScheduler.runCurrent()

        assertFalse(viewModel.isLiveNotificationEnabled.value)
        assertFalse(viewModel.uiState.value.isLiveNotificationEnabled)

        viewModel.setLiveNotificationEnabled(true)
        testScheduler.runCurrent()

        assertTrue(viewModel.isLiveNotificationEnabled.value)
        assertTrue(viewModel.uiState.value.isLiveNotificationEnabled)
    }

    @Test
    fun testShowOnLockScreen_defaultOnAndToggle() = runTest(main.dispatcher) {
        assertTrue(viewModel.showOnLockScreen.value)

        viewModel.setShowOnLockScreen(false)
        testScheduler.runCurrent()
        assertFalse(viewModel.showOnLockScreen.value)

        viewModel.setShowOnLockScreen(true)
        testScheduler.runCurrent()
        assertTrue(viewModel.showOnLockScreen.value)
    }

    @Test
    fun testAlertSettings_clampAndUpdateUiState() = runTest(main.dispatcher) {
        assertEquals(1, viewModel.uiState.value.alightAlertMinutes)
        assertEquals(2, viewModel.uiState.value.waitAlertMinutes)
        assertEquals(2, viewModel.uiState.value.alertThresholdStops)

        viewModel.setAlightAlertMinutes(3)
        viewModel.setWaitAlertMinutes(5)
        viewModel.setAlertThresholdStops(1)
        testScheduler.runCurrent()

        assertEquals(3, viewModel.uiState.value.alightAlertMinutes)
        assertEquals(5, viewModel.uiState.value.waitAlertMinutes)
        assertEquals(1, viewModel.uiState.value.alertThresholdStops)

        // 超出上下限应被裁剪
        viewModel.setAlightAlertMinutes(99)
        viewModel.setWaitAlertMinutes(-1)
        viewModel.setAlertThresholdStops(10)
        testScheduler.runCurrent()

        assertEquals(15, fakeSettingsRepository.alightAlertMinutes.value)
        assertEquals(0, fakeSettingsRepository.waitAlertMinutes.value)
        assertEquals(5, fakeSettingsRepository.alertThresholdStops.value)
    }
}
