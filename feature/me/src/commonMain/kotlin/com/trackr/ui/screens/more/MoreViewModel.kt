package com.trackr.ui.screens.more

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.data.repository.SettingsRepository
import com.trackr.core.model.EngineMode
import com.trackr.core.model.ScheduledReminder
import com.trackr.core.model.TransitCodeProvider
import com.trackr.data.repository.IScheduledReminderRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 设置页 UI 状态
 */
data class MoreUiState(
    val engineMode: EngineMode = EngineMode.CHELAILE,
    val nearbyStopsCount: Int = 4,
    val preferredTransitCode: TransitCodeProvider = TransitCodeProvider.ASK_ALWAYS,
    val isLiveNotificationEnabled: Boolean = true,
    val showOnLockScreen: Boolean = true,
    val alightAlertMinutes: Int = 1,
    val waitAlertMinutes: Int = 2,
    val alertThresholdStops: Int = 1,
    val reminders: List<ScheduledReminder> = emptyList()
)

class MoreViewModel(
    private val repository: SettingsRepository,
    private val reminderRepository: IScheduledReminderRepository
) : ViewModel() {

    val engineMode: StateFlow<EngineMode> = repository.engineMode
    val nearbyStopsCount: StateFlow<Int> = repository.nearbyStopsCount
    val preferredTransitCode: StateFlow<TransitCodeProvider> = repository.preferredTransitCodeProvider
    val isLiveNotificationEnabled: StateFlow<Boolean> = repository.isLiveNotificationEnabled
    val showOnLockScreen: StateFlow<Boolean> = repository.showOnLockScreen
    val alightAlertMinutes: StateFlow<Int> = repository.alightAlertMinutes
    val waitAlertMinutes: StateFlow<Int> = repository.waitAlertMinutes
    val alertThresholdStops: StateFlow<Int> = repository.alertThresholdStops
    val reminders: StateFlow<List<ScheduledReminder>> = reminderRepository.reminders

    private val alertPreferences = combine(
        isLiveNotificationEnabled, showOnLockScreen, alightAlertMinutes, waitAlertMinutes, alertThresholdStops
    ) { live, lockScreen, alight, wait, stops ->
        MoreUiState(
            isLiveNotificationEnabled = live,
            showOnLockScreen = lockScreen,
            alightAlertMinutes = alight,
            waitAlertMinutes = wait,
            alertThresholdStops = stops
        )
    }

    val uiState: StateFlow<MoreUiState> = combine(
        alertPreferences, engineMode, nearbyStopsCount, preferredTransitCode, reminders
    ) { alerts, source, count, code, scheduled ->
        alerts.copy(
            engineMode = source,
            nearbyStopsCount = count,
            preferredTransitCode = code,
            reminders = scheduled
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = MoreUiState(
            engineMode = engineMode.value,
            nearbyStopsCount = nearbyStopsCount.value,
            preferredTransitCode = preferredTransitCode.value,
            isLiveNotificationEnabled = isLiveNotificationEnabled.value,
            showOnLockScreen = showOnLockScreen.value,
            alightAlertMinutes = alightAlertMinutes.value,
            waitAlertMinutes = waitAlertMinutes.value,
            alertThresholdStops = alertThresholdStops.value,
            reminders = reminders.value
        )
    )

    fun setLiveNotificationEnabled(enabled: Boolean) {
        repository.setLiveNotificationEnabled(enabled)
    }

    fun setShowOnLockScreen(enabled: Boolean) {
        repository.setShowOnLockScreen(enabled)
    }

    fun setEngineMode(mode: EngineMode) {
        repository.setEngineMode(mode)
    }

    fun setNearbyStopsCount(count: Int) {
        val clamped = count.coerceIn(1, 16)
        repository.setNearbyStopsCount(clamped)
    }

    fun setAlightAlertMinutes(minutes: Int) {
        repository.setAlightAlertMinutes(minutes.coerceIn(0, 15))
    }

    fun setWaitAlertMinutes(minutes: Int) {
        repository.setWaitAlertMinutes(minutes.coerceIn(0, 15))
    }

    fun setAlertThresholdStops(stops: Int) {
        repository.setAlertThresholdStops(stops.coerceIn(1, 5))
    }

    fun setPreferredTransitCode(provider: TransitCodeProvider) {
        viewModelScope.launch {
            repository.setPreferredTransitCodeProvider(provider)
        }
    }

    fun toggleReminder(id: String, enabled: Boolean) {
        viewModelScope.launch {
            reminderRepository.toggleReminder(id, enabled)
        }
    }

    fun deleteReminder(id: String) {
        viewModelScope.launch {
            reminderRepository.deleteReminder(id)
        }
    }
}
