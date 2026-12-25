package com.trackr.ui.screens.linedetail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trackr.core.domain.platform.MapTileFetcher
import com.trackr.core.domain.platform.TransitCodeLauncher
import com.trackr.core.model.TransitCodeProvider
import com.trackr.ui.components.FocusPermissionGuideDialog
import org.koin.compose.koinInject

/**
 * 线路详情的有状态入口：收集状态、轮询随页面 RESUMED 启停（§4.4），把页面事件分给 ViewModel 或平台能力
 * （乘车码、实时活动权限引导、方案 B 栅格地图瓦片加载器）。页面本身是无状态的 [LineDetailScreen]。
 */
@Composable
fun LineDetailRoute(
    viewModel: LineDetailViewModel,
    onBack: () -> Unit
) {
    LifecycleResumeEffect(viewModel) {
        viewModel.onScreenResumed()
        onPauseOrDispose { viewModel.onScreenPaused() }
    }

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val transitCodeLauncher: TransitCodeLauncher = koinInject()
    val tileFetcher: MapTileFetcher = koinInject()
    val liveUpdateGate = rememberLiveUpdateGate()
    var pendingGuide by rememberSaveable { mutableStateOf<LiveUpdateGuide?>(null) }
    var pendingStartAsBoarded by rememberSaveable { mutableStateOf(false) }

    PlatformLineDetailScreen(
        state = state,
        tileFetcher = tileFetcher,
        onEvent = { event ->
            when (event) {
                LineDetailEvent.Back -> onBack()
                is LineDetailEvent.Refresh -> viewModel.refreshNow(fromPull = event.fromPull)
                is LineDetailEvent.SelectStop -> viewModel.selectStop(event.stop)
                is LineDetailEvent.SelectTab -> viewModel.selectTab(event.tab)
                LineDetailEvent.ToggleRailOrientation -> viewModel.toggleRailOrientation()
                is LineDetailEvent.InspectBus -> viewModel.inspectBus(event.bus)
                LineDetailEvent.DismissBusInspector -> viewModel.dismissBusInspector()
                is LineDetailEvent.FollowBus -> {
                    viewModel.dismissBusInspector()
                    viewModel.selectBusToFollow(event.bus)
                }
                LineDetailEvent.OpenBusList -> viewModel.selectTab(LineContentTab.BUSES)
                LineDetailEvent.BackToStationCard -> viewModel.backToStationCard()
                LineDetailEvent.SwitchDirection -> viewModel.switchOppositeDirection()
                LineDetailEvent.ToggleFavorite -> viewModel.toggleFavoriteStop()
                is LineDetailEvent.SetAlertThreshold -> viewModel.setAlertThreshold(event.stops)
                is LineDetailEvent.SelectAlertRule -> viewModel.selectAlertRule(event.minutes, event.stops)
                LineDetailEvent.OpenGroupPicker -> viewModel.openGroupPicker()
                LineDetailEvent.DismissGroupPicker -> viewModel.dismissGroupPicker()
                is LineDetailEvent.MoveToGroup -> viewModel.moveFavoriteToGroup(event.groupId)
                LineDetailEvent.OpenTimetable -> viewModel.loadTimetable()
                LineDetailEvent.DismissTimetable -> viewModel.dismissTimetable()
                LineDetailEvent.OpenReminder -> viewModel.openReminderDialog()
                LineDetailEvent.DismissReminder -> viewModel.dismissReminderDialog()
                is LineDetailEvent.SaveReminder -> viewModel.saveReminder(
                    hour = event.hour,
                    minute = event.minute,
                    daysOfWeek = event.daysOfWeek,
                    autoStartTracking = event.autoStartTracking
                )
                LineDetailEvent.ToggleTracking -> {
                    if (state.isTrackingThisLine) {
                        viewModel.stopTracking()
                    } else if (state.selectedStop != null) {
                        val guide = liveUpdateGate.blockingGuide()
                        if (guide != null) {
                            pendingStartAsBoarded = false
                            pendingGuide = guide
                        } else {
                            viewModel.startTrackingSelectedStop()
                        }
                    }
                }
                is LineDetailEvent.ConfirmBoarded -> {
                    if (state.isWaitingThisLine) {
                        viewModel.confirmBoardedOnLine(event.preferredBus)
                    } else {
                        val guide = liveUpdateGate.blockingGuide()
                        if (guide != null && event.preferredBus == null) {
                            pendingStartAsBoarded = true
                            pendingGuide = guide
                        } else {
                            viewModel.confirmBoardedOnLine(event.preferredBus)
                        }
                    }
                }
                LineDetailEvent.StopTracking -> viewModel.stopTracking()
                LineDetailEvent.OpenTransitCode -> when (val provider = state.preferredTransitCodeProvider) {
                    TransitCodeProvider.ALIPAY, TransitCodeProvider.UNIONPAY -> transitCodeLauncher.open(provider)
                    TransitCodeProvider.ASK_ALWAYS -> viewModel.openTransitCodeSheet()
                }
                LineDetailEvent.DismissTransitCodeSheet -> viewModel.dismissTransitCodeSheet()
                is LineDetailEvent.PickTransitCode -> {
                    viewModel.dismissTransitCodeSheet()
                    if (event.saveAsDefault) viewModel.setPreferredTransitCodeProvider(event.provider)
                    transitCodeLauncher.open(event.provider)
                }
                is LineDetailEvent.MessageShown -> viewModel.onMessageShown(event.id)
            }
        }
    )

    val guide = pendingGuide
    if (guide != null) {
        val isXiaomi = guide == LiveUpdateGuide.XIAOMI_FOCUS
        FocusPermissionGuideDialog(
            onDismissRequest = { pendingGuide = null },
            onContinueWithoutSettings = {
                val asBoarded = pendingStartAsBoarded
                pendingGuide = null
                if (asBoarded) viewModel.confirmBoardedOnLine() else viewModel.startTrackingSelectedStop()
            },
            onGoToSettings = {
                val asBoarded = pendingStartAsBoarded
                pendingGuide = null
                liveUpdateGate.openSettings(guide)
                if (asBoarded) viewModel.confirmBoardedOnLine() else viewModel.startTrackingSelectedStop()
            },
            title = if (isXiaomi) "开启焦点通知（超级岛）" else "开启流体云 / 实时活动",
            deviceHint = liveUpdateGate.deviceHint(guide),
            permissionName = if (isXiaomi) "允许焦点通知" else "实时活动 / 置顶通知"
        )
    }
}
