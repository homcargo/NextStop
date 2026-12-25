package com.trackr.ui.screens.more

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.EngineMode
import com.trackr.core.testing.FakeSettingsRepository
import com.trackr.core.testing.FakeTransitCodeLauncher
import com.trackr.data.repository.FakeScheduledReminderRepository
import com.trackr.ui.platform.LiveUpdateSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(qualifiers = "w411dp-h891dp")
@RunWith(RobolectricTestRunner::class)
class MoreScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val fakeLiveUpdateSettings = object : LiveUpdateSettings {
        override fun isPromotionSupported(): Boolean = false
        override fun canPromote(context: Context): Boolean = false
        override fun openPromotionSettings(context: Context): Boolean = false
        override fun openAppNotificationSettings(context: Context): Boolean = false
        override fun isXiaomiRom(): Boolean = false
        override fun canShowXiaomiFocus(context: Context): Boolean = false
        override fun openXiaomiNotificationSettings(context: Context) = Unit
        override fun isColorOs(): Boolean = false
        override fun openFluidCloudSettings(context: Context): Boolean = false
    }

    @Test
    fun settingsScreen_groupsPreferences_andUpdatesStepperAndToggles() {
        val settingsRepo = FakeSettingsRepository()
        val reminderRepo = FakeScheduledReminderRepository()
        val viewModel = MoreViewModel(settingsRepo, reminderRepo)
        var aboutClicked = false

        composeTestRule.setContent {
            TrackrTheme {
                MoreScreen(
                    viewModel = viewModel,
                    onNavigateToAbout = { aboutClicked = true },
                    onNavigateToLineDetail = { _, _, _, _, _, _ -> },
                    liveUpdateSettings = fakeLiveUpdateSettings,
                    transitCodeLauncher = FakeTransitCodeLauncher()
                )
            }
        }

        composeTestRule.onNodeWithText("设置").assertIsDisplayed()
        composeTestRule.onNodeWithText("乘车提醒").assertIsDisplayed()
        composeTestRule.onNodeWithText("首页与乘车码").assertIsDisplayed()
        composeTestRule.onNodeWithText("通知与应用").assertIsDisplayed()

        // 附近站点显示上限步进器：4 站 -> 5 站 -> 4 站
        composeTestRule.onNodeWithText("4 站").assertIsDisplayed()
        composeTestRule.onNodeWithTag(MoreScreenTags.NEARBY_PLUS).performClick()
        assertEquals(5, settingsRepo.nearbyStopsCount.value)
        composeTestRule.onNodeWithText("5 站").assertIsDisplayed()
        composeTestRule.onNodeWithTag(MoreScreenTags.NEARBY_MINUS).performClick()
        assertEquals(4, settingsRepo.nearbyStopsCount.value)

        settingsRepo.setNearbyStopsCount(1)
        composeTestRule.onNodeWithTag(MoreScreenTags.NEARBY_MINUS).assertIsNotEnabled()
        settingsRepo.setNearbyStopsCount(16)
        composeTestRule.onNodeWithTag(MoreScreenTags.NEARBY_PLUS).assertIsNotEnabled()

        composeTestRule.onNodeWithTag(MoreScreenTags.LOCKSCREEN_TOGGLE).assertIsOn().performClick()
        assertFalse(settingsRepo.showOnLockScreen.value)
        composeTestRule.onNodeWithTag(MoreScreenTags.LOCKSCREEN_TOGGLE).assertIsOff()
        composeTestRule.onNodeWithTag(MoreScreenTags.LIVE_NOTIFY_TOGGLE).assertIsOn().performClick()
        assertFalse(settingsRepo.isLiveNotificationEnabled.value)
        composeTestRule.onNodeWithTag(MoreScreenTags.LIVE_NOTIFY_TOGGLE).assertIsOff()

        // 打开下车提醒底部弹层并切换为前 3 分钟
        composeTestRule.onNodeWithTag(MoreScreenTags.ALIGHT_RULE_ROW).performClick()
        composeTestRule.onNodeWithText("下车前振动").assertIsDisplayed()
        composeTestRule.onNodeWithText("提前 3 分钟").performClick()
        assertEquals(3, settingsRepo.alightAlertMinutes.value)
        composeTestRule.onNodeWithText("提前 3 分钟").assertIsDisplayed()

        composeTestRule.onNodeWithTag(MoreScreenTags.WAIT_RULE_ROW).performClick()
        composeTestRule.onNodeWithText("提前 1 站").performClick()
        assertEquals(0, settingsRepo.waitAlertMinutes.value)
        assertEquals(1, settingsRepo.alertThresholdStops.value)
        assertEquals(3, settingsRepo.alightAlertMinutes.value)

        // 打开数据源弹层并切换到公交e出行
        composeTestRule.onNodeWithTag(MoreScreenTags.SOURCE_ROW).performClick()
        composeTestRule.onNodeWithText("选择数据源").assertIsDisplayed()
        composeTestRule.onNodeWithText("公交e出行").performClick()
        assertEquals(EngineMode.SMARTBUS, settingsRepo.engineMode.value)

        // 关于入口点击正常
        composeTestRule.onNodeWithTag(MoreScreenTags.ABOUT_ROW).performScrollTo().performClick()
        assertTrue(aboutClicked)
    }
}
