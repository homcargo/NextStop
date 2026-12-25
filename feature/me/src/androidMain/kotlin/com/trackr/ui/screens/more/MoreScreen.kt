package com.trackr.ui.screens.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trackr.core.domain.platform.TransitCodeLauncher
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.TransitCodeProvider
import com.trackr.ui.components.ScheduledRemindersBottomSheet
import com.trackr.ui.components.common.DataSourcePickerSheet
import com.trackr.ui.components.common.OptionRow
import com.trackr.ui.components.common.OptionsSheet
import com.trackr.ui.icons.TrackrIcons
import com.trackr.ui.navigation.LocalBottomBarHeight
import com.trackr.ui.platform.LiveUpdateSettings
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

private enum class SettingsSheet {
    ALIGHT_RULE,
    WAIT_RULE,
    SOURCE_PICKER,
    TRANSIT_CODE,
    REMINDERS
}

object MoreScreenTags {
    const val ALIGHT_RULE_ROW = "settings_alight_rule"
    const val WAIT_RULE_ROW = "settings_wait_rule"
    const val LOCKSCREEN_TOGGLE = "settings_lockscreen_toggle"
    const val NEARBY_MINUS = "settings_nearby_minus"
    const val NEARBY_PLUS = "settings_nearby_plus"
    const val NEARBY_VALUE = "settings_nearby_value"
    const val SOURCE_ROW = "settings_source_row"
    const val TRANSIT_CODE_ROW = "settings_transit_code_row"
    const val REMINDERS_ROW = "settings_reminders_row"
    const val LIVE_NOTIFY_TOGGLE = "settings_live_notify_toggle"
    const val SYSTEM_NOTIFICATIONS = "settings_system_notifications"
    const val ABOUT_ROW = "settings_about_row"
}

@Composable
fun MoreScreen(
    viewModel: MoreViewModel = koinViewModel(),
    onNavigateToAbout: () -> Unit,
    onNavigateToLineDetail: (cityId: String, lineId: String, targetOrder: Int, stopId: String, source: DataSourceType, lineName: String) -> Unit,
    liveUpdateSettings: LiveUpdateSettings = koinInject(),
    transitCodeLauncher: TransitCodeLauncher = koinInject()
) {
    val context = LocalContext.current

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var activeSheet by rememberSaveable { mutableStateOf<SettingsSheet?>(null) }

    val isPromotionSupported = liveUpdateSettings.isPromotionSupported() ||
        liveUpdateSettings.isXiaomiRom() ||
        liveUpdateSettings.isColorOs()

    val queryPromotionAllowed: () -> Boolean = {
        when {
            liveUpdateSettings.isXiaomiRom() -> liveUpdateSettings.canShowXiaomiFocus(context)
            liveUpdateSettings.isPromotionSupported() -> liveUpdateSettings.canPromote(context)
            else -> false
        }
    }

    var canPromoteLiveUpdate by remember { mutableStateOf(queryPromotionAllowed()) }
    LifecycleResumeEffect(Unit) {
        canPromoteLiveUpdate = queryPromotionAllowed()
        onPauseOrDispose { }
    }

    val openSystemNotificationSettings: () -> Unit = {
        when {
            !isPromotionSupported -> {
                liveUpdateSettings.openAppNotificationSettings(context)
            }
            !canPromoteLiveUpdate -> {
                liveUpdateSettings.openPromotionSettings(context)
            }
            liveUpdateSettings.isXiaomiRom() -> {
                liveUpdateSettings.openXiaomiNotificationSettings(context)
            }
            liveUpdateSettings.isColorOs() -> {
                liveUpdateSettings.openFluidCloudSettings(context)
            }
            else -> {
                liveUpdateSettings.openAppNotificationSettings(context)
            }
        }
    }

    SettingsContent(
        state = state,
        needsPermission = state.isLiveNotificationEnabled && isPromotionSupported && !canPromoteLiveUpdate,
        onOpen = { activeSheet = it },
        onNearbyCount = viewModel::setNearbyStopsCount,
        onLockScreen = viewModel::setShowOnLockScreen,
        onLiveNotifications = viewModel::setLiveNotificationEnabled,
        onSystemSettings = openSystemNotificationSettings,
        onAbout = onNavigateToAbout
    )

    val dismiss = { activeSheet = null }
    when (activeSheet) {
        SettingsSheet.ALIGHT_RULE, SettingsSheet.WAIT_RULE -> {
            val alight = activeSheet == SettingsSheet.ALIGHT_RULE
            AlertRuleSheet(
                alight = alight,
                minutes = if (alight) state.alightAlertMinutes else state.waitAlertMinutes,
                stops = state.alertThresholdStops,
                onSelect = { minutes, stops ->
                    if (alight) viewModel.setAlightAlertMinutes(minutes) else viewModel.setWaitAlertMinutes(minutes)
                    if (stops != null) viewModel.setAlertThresholdStops(stops)
                    dismiss()
                },
                onFallbackStops = viewModel::setAlertThresholdStops,
                onDismiss = dismiss
            )
        }
        SettingsSheet.SOURCE_PICKER -> DataSourcePickerSheet(
            currentMode = state.engineMode,
            onSelect = { mode ->
                viewModel.setEngineMode(mode)
                dismiss()
            },
            onDismiss = dismiss
        )
        SettingsSheet.TRANSIT_CODE -> OptionsSheet("默认乘车码", dismiss) {
            TransitCodeProvider.entries.forEach { provider ->
                OptionRow(
                    label = transitCodeLabel(provider),
                    selected = state.preferredTransitCode == provider,
                    onClick = {
                        viewModel.setPreferredTransitCode(provider)
                        dismiss()
                    }
                )
            }
            if (state.preferredTransitCode != TransitCodeProvider.ASK_ALWAYS) {
                FilledTonalButton(
                    onClick = {
                        dismiss()
                        transitCodeLauncher.open(state.preferredTransitCode)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("测试打开${transitCodeLabel(state.preferredTransitCode)}乘车码")
                }
            }
        }
        SettingsSheet.REMINDERS -> ScheduledRemindersBottomSheet(
            reminders = state.reminders,
            onDismissRequest = { activeSheet = null },
            onToggleReminder = { id, enabled -> viewModel.toggleReminder(id, enabled) },
            onDeleteReminder = { id -> viewModel.deleteReminder(id) },
            onNavigateToLine = { reminder ->
                activeSheet = null
                onNavigateToLineDetail(
                    reminder.cityId,
                    reminder.lineId,
                    reminder.targetOrder,
                    reminder.targetStopId,
                    reminder.dataSourceType,
                    reminder.lineName
                )
            }
        )

        null -> Unit
    }
}

private fun alertLabel(minutes: Int, stops: Int): String =
    if (minutes > 0) "提前 $minutes 分钟" else "提前 $stops 站"

private fun transitCodeLabel(provider: TransitCodeProvider): String = when (provider) {
    TransitCodeProvider.ASK_ALWAYS -> "每次询问"
    TransitCodeProvider.ALIPAY -> "支付宝"
    TransitCodeProvider.UNIONPAY -> "云闪付"
}

@Composable
private fun SettingsContent(
    state: MoreUiState,
    needsPermission: Boolean,
    onOpen: (SettingsSheet) -> Unit,
    onNearbyCount: (Int) -> Unit,
    onLockScreen: (Boolean) -> Unit,
    onLiveNotifications: (Boolean) -> Unit,
    onSystemSettings: () -> Unit,
    onAbout: () -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { insets ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .consumeWindowInsets(insets)
                .verticalScroll(rememberScrollState())
                .padding(bottom = LocalBottomBarHeight.current + 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()) {
                Text(
                    text = "设置",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp).semantics { heading() }
                )
                SectionTitle(TrackrIcons.Alarm, "乘车提醒")
                LinkRow(
                    title = "候车提醒",
                    value = alertLabel(state.waitAlertMinutes, state.alertThresholdStops),
                    tag = MoreScreenTags.WAIT_RULE_ROW
                ) { onOpen(SettingsSheet.WAIT_RULE) }
                LinkRow(
                    title = "下车提醒",
                    value = alertLabel(state.alightAlertMinutes, state.alertThresholdStops),
                    tag = MoreScreenTags.ALIGHT_RULE_ROW
                ) { onOpen(SettingsSheet.ALIGHT_RULE) }
                LinkRow(
                    title = "定时提醒",
                    value = if (state.reminders.isEmpty()) "未设置" else "${state.reminders.size} 个",
                    tag = MoreScreenTags.REMINDERS_ROW
                ) { onOpen(SettingsSheet.REMINDERS) }

                SectionDivider()
                SectionTitle(TrackrIcons.Bus, "首页与乘车码")
                SettingRow(title = "附近站点") {
                    StopCountStepper(state.nearbyStopsCount, onNearbyCount)
                }
                LinkRow("数据源", state.engineMode.displayName, MoreScreenTags.SOURCE_ROW) {
                    onOpen(SettingsSheet.SOURCE_PICKER)
                }
                LinkRow("默认乘车码", transitCodeLabel(state.preferredTransitCode), MoreScreenTags.TRANSIT_CODE_ROW) {
                    onOpen(SettingsSheet.TRANSIT_CODE)
                }

                SectionDivider()
                SectionTitle(TrackrIcons.NotificationsActive, "通知与应用")
                SwitchRow("锁屏显示行程详情", state.showOnLockScreen, MoreScreenTags.LOCKSCREEN_TOGGLE, onLockScreen)
                SwitchRow("实时通知", state.isLiveNotificationEnabled, MoreScreenTags.LIVE_NOTIFY_TOGGLE, onLiveNotifications)
                LinkRow(
                    title = "系统通知设置",
                    value = if (needsPermission) "待授权" else "",
                    tag = MoreScreenTags.SYSTEM_NOTIFICATIONS,
                    external = true,
                    onClick = onSystemSettings
                )
                LinkRow("关于候车点", "", MoreScreenTags.ABOUT_ROW, onClick = onAbout)
            }
        }
    }
}

@Composable
private fun SectionTitle(icon: ImageVector, title: String) {
    Row(
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun SectionDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

@Composable
private fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit
) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        trailing()
    }
}

@Composable
private fun LinkRow(title: String, value: String, tag: String, external: Boolean = false, onClick: () -> Unit) {
    SettingRow(title, Modifier.testTag(tag).clickable(onClick = onClick)) {
        if (value.isNotEmpty()) {
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            if (external) TrackrIcons.OpenInNew else TrackrIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    SettingRow(
        title,
        Modifier.testTag(tag).toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
    ) {
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun StopCountStepper(value: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = { onChange(value - 1) },
            enabled = value > 1,
            modifier = Modifier.testTag(MoreScreenTags.NEARBY_MINUS)
        ) {
            Icon(TrackrIcons.Minus, "减少附近站点", modifier = Modifier.size(20.dp))
        }
        Text(
            text = "$value 站",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 44.dp).testTag(MoreScreenTags.NEARBY_VALUE)
        )
        IconButton(
            onClick = { onChange(value + 1) },
            enabled = value < 16,
            modifier = Modifier.testTag(MoreScreenTags.NEARBY_PLUS)
        ) {
            Icon(TrackrIcons.Plus, "增加附近站点", modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun AlertRuleSheet(
    alight: Boolean,
    minutes: Int,
    stops: Int,
    onSelect: (minutes: Int, stops: Int?) -> Unit,
    onFallbackStops: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    OptionsSheet(if (alight) "下车前振动" else "公交到站前振动", onDismiss) {
        Text(
            "候车和下车提醒共用提前站数。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        listOf(1, 2, 3, 5).forEach { value ->
            OptionRow("提前 $value 分钟", minutes == value) { onSelect(value, null) }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        listOf(1, 2).forEach { value ->
            OptionRow("提前 $value 站", minutes == 0 && stops == value) { onSelect(0, value) }
        }
        if (minutes > 0) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(12.dp))
            Text(
                "没有预计到站时间时，按站数提醒",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                listOf(1, 2, 3).forEach { count ->
                    Row(
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            .selectable(count == stops, role = Role.RadioButton, onClick = { onFallbackStops(count) }),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = count == stops, onClick = null)
                        Text("$count 站", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
