package com.trackr.feature.bus.home

import com.trackr.core.model.EngineMode
import com.trackr.core.model.TransitCity
import com.trackr.core.model.TransitCodeProvider

/** 首页发出的事件。导航类由 [BusHomeRoute] 处理，其余交给 [BusHomeViewModel.onEvent] */
sealed interface BusHomeEvent {

    // ---- 导航（Route 处理）----
    data object OpenSearch : BusHomeEvent
    data class OpenLine(val target: LineTarget) : BusHomeEvent
    data class OpenStop(val target: StopTarget) : BusHomeEvent
    data class OpenRoute(val routeId: String) : BusHomeEvent
    data object EditFavorites : BusHomeEvent

    // ---- 交给 ViewModel ----
    data object Refresh : BusHomeEvent
    data object RetryLocation : BusHomeEvent
    data object StopTracking : BusHomeEvent
    data object ConfirmBoarded : BusHomeEvent
    data class SelectGroup(val groupId: String?) : BusHomeEvent
    data object TransitCodeClicked : BusHomeEvent
    data class TransitCodeProviderClicked(val provider: TransitCodeProvider) : BusHomeEvent
    data class TransitCodeChosen(val provider: TransitCodeProvider, val saveAsDefault: Boolean) : BusHomeEvent
    data object TransitCodeSheetDismissed : BusHomeEvent
    data class MessageShown(val id: Long) : BusHomeEvent

    // 城市选择（左上角）
    data object OpenCityPicker : BusHomeEvent
    data object CloseCityPicker : BusHomeEvent
    data class CitySearchChanged(val query: String) : BusHomeEvent
    data class ProvinceSelected(val province: String) : BusHomeEvent
    data class CitySelected(val city: TransitCity) : BusHomeEvent
    data object RelocateCity : BusHomeEvent

    // 数据源切换（右上角 3 数据源）
    data object OpenSourcePicker : BusHomeEvent
    data object CloseSourcePicker : BusHomeEvent
    data class EngineModeSelected(val mode: EngineMode) : BusHomeEvent

    // 常用通勤标签管理（原位弹层：新增 / 重命名 / 删除 / 归组）
    data object OpenTagManager : BusHomeEvent
    data object CloseTagManager : BusHomeEvent
    data class CreateTag(val name: String) : BusHomeEvent
    data class RenameTag(val groupId: String, val newName: String) : BusHomeEvent
    data class DeleteTag(val groupId: String) : BusHomeEvent
    data class AssignFavoriteTag(val favoriteKey: String, val groupId: String?) : BusHomeEvent

    // 公交公告
    data object OpenNoticesSheet : BusHomeEvent
    data object CloseNoticesSheet : BusHomeEvent
}
