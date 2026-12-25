package com.trackr.feature.bus.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.ic_arrow_drop_down
import com.trackr.core.designsystem.resources.ic_my_location
import com.trackr.core.designsystem.resources.ic_search
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.EngineMode
import com.trackr.core.model.FavoriteItem
import com.trackr.core.model.TransitNotice
import com.trackr.feature.bus.citypicker.CityPickerBottomSheet
import com.trackr.ui.components.common.DataSourcePickerSheet
import com.trackr.ui.components.transitcode.TransitCodeChooserSheet
import com.trackr.ui.components.transitcode.TransitCodeFab
import com.trackr.ui.components.transitcode.rememberTransitCodeFabState
import com.trackr.ui.icons.TrackrIcons
import com.trackr.ui.navigation.LocalBottomBarHeight
import org.jetbrains.compose.resources.vectorResource

/** 测试用的 tag */
internal object BusHomeTags {
    const val LIST = "bus_home_list"
    const val CITY_TITLE = "bus_home_city"
    const val SOURCE_SWITCHER = "bus_home_source"
    const val SEARCH = "bus_home_search"
    const val NOTICE_BANNER = "bus_home_notice"
    const val TRACKING_CARD = "bus_home_tracking"
    const val STOP_TRACKING = "bus_home_stop_tracking"
    const val WATCH_MORE = "bus_home_watch_more"
    const val EDIT_FAVORITES = "bus_home_edit_favorites"
    const val NEARBY_HEADER = "bus_home_nearby_header"
    fun favoriteRow(key: String) = "bus_home_fav_$key"
    fun groupChip(id: String?) = "bus_home_group_${id ?: "all"}"
    fun nearbyStop(key: String) = "bus_home_nearby_$key"
}

/**
 * v4「站牌仪表台」公交首页（无状态）：
 * - 左上角：纯城市切换；右上角：纯 3 数据源切换（车来了 / 掌上公交 / 公交e出行）
 * - 通栏搜索入口 + 城市公交公告条（有数据时） + 通勤中枢卡
 * - 常用通勤：支持原位编辑自定义标签（无重复多程路线入口）
 * - 附近站点：单列纵向站牌行，无首页预约按钮，点击线路直达线路详情，点「全站详情」进站点页
 * - 右下角固定「乘车码」悬浮按钮（下滑缩图标、上滑展开）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BusHomeScreen(
    state: BusHomeUiState,
    onEvent: (BusHomeEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val fabState = rememberTransitCodeFabState()
    val snackbarHostState = remember { SnackbarHostState() }
    val bottomBarHeight = LocalBottomBarHeight.current

    val message = state.userMessages.firstOrNull()
    LaunchedEffect(message?.id) {
        if (message != null) {
            snackbarHostState.showSnackbar(message.text)
            onEvent(BusHomeEvent.MessageShown(message.id))
        }
    }

    Scaffold(
        modifier = modifier.nestedScroll(fabState.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            BusHomeTopBar(
                cityName = state.currentCity.cityName,
                engineMode = state.engineMode,
                onCityClick = { onEvent(BusHomeEvent.OpenCityPicker) },
                onSourceClick = { onEvent(BusHomeEvent.OpenSourcePicker) }
            )
        },
        floatingActionButton = {
            TransitCodeFab(
                expanded = fabState.expanded,
                onClick = { onEvent(BusHomeEvent.TransitCodeClicked) },
                modifier = Modifier.padding(bottom = bottomBarHeight)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState, modifier = Modifier.padding(bottom = bottomBarHeight)) }
    ) { innerPadding ->
        val pullState = rememberPullToRefreshState()
        val layoutDirection = LocalLayoutDirection.current
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = { onEvent(BusHomeEvent.Refresh) },
            state = pullState,
            modifier = Modifier.fillMaxSize(),
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = state.isRefreshing,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = innerPadding.calculateTopPadding())
                )
            }
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag(BusHomeTags.LIST),
                contentPadding = PaddingValues(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding() + 4.dp,
                    bottom = innerPadding.calculateBottomPadding() + bottomBarHeight + FAB_CLEARANCE
                ),
                verticalArrangement = Arrangement.spacedBy(TrackrTheme.dimens.spaceS)
            ) {
                item(key = "search", contentType = "search") {
                    SearchEntry(onClick = { onEvent(BusHomeEvent.OpenSearch) })
                }

                if (state.cityNotices.isNotEmpty()) {
                    item(key = "city_notices", contentType = "city_notices") {
                        NoticeBanner(
                            latest = state.cityNotices.first(),
                            totalCount = state.cityNotices.size,
                            onClick = { onEvent(BusHomeEvent.OpenNoticesSheet) }
                        )
                    }
                }

                state.trackingCard?.let { card ->
                    item(key = "tracking", contentType = "tracking") {
                        TrackingCard(
                            card = card,
                            onOpen = { onEvent(BusHomeEvent.OpenLine(card.open)) },
                            onConfirmBoarded = { onEvent(BusHomeEvent.ConfirmBoarded) },
                            onStop = { onEvent(BusHomeEvent.StopTracking) }
                        )
                    }
                }

                state.locationError?.let { error ->
                    item(key = "location_hint", contentType = "location_hint") {
                        LocationHint(message = error, onRetry = { onEvent(BusHomeEvent.RetryLocation) })
                    }
                }

                favoritesSection(state = state, onEvent = onEvent)

                nearbySection(state = state, onEvent = onEvent)
            }
        }
    }

    if (state.isCityPickerOpen) {
        CityPickerBottomSheet(
            currentCity = state.currentCity,
            locatedCity = state.locatedCity,
            selectedProvince = state.selectedProvince,
            cities = state.cities,
            searchQuery = state.citySearchQuery,
            onSearchQueryChange = { onEvent(BusHomeEvent.CitySearchChanged(it)) },
            onSelectProvince = { onEvent(BusHomeEvent.ProvinceSelected(it)) },
            onSelectCity = { onEvent(BusHomeEvent.CitySelected(it)) },
            onRelocate = { onEvent(BusHomeEvent.RelocateCity) },
            onDismiss = { onEvent(BusHomeEvent.CloseCityPicker) }
        )
    }

    if (state.isSourcePickerOpen) {
        DataSourcePickerSheet(
            currentMode = state.engineMode,
            currentCity = state.currentCity,
            onSelect = { onEvent(BusHomeEvent.EngineModeSelected(it)) },
            onDismiss = { onEvent(BusHomeEvent.CloseSourcePicker) }
        )
    }

    if (state.isTagManagerOpen) {
        TagManagerBottomSheet(
            groups = state.favoriteGroups,
            favoriteStops = state.favoriteItems.filterIsInstance<FavoriteItem.Stop>(),
            onCreateTag = { onEvent(BusHomeEvent.CreateTag(it)) },
            onRenameTag = { id, name -> onEvent(BusHomeEvent.RenameTag(id, name)) },
            onDeleteTag = { onEvent(BusHomeEvent.DeleteTag(it)) },
            onAssignTag = { key, gid -> onEvent(BusHomeEvent.AssignFavoriteTag(key, gid)) },
            onDismiss = { onEvent(BusHomeEvent.CloseTagManager) }
        )
    }

    if (state.isNoticesSheetOpen && state.cityNotices.isNotEmpty()) {
        CityNoticesBottomSheet(
            cityName = state.currentCity.cityName,
            notices = state.cityNotices,
            onDismiss = { onEvent(BusHomeEvent.CloseNoticesSheet) }
        )
    }

    if (state.isTransitCodeSheetOpen) {
        TransitCodeChooserSheet(
            onDismiss = { onEvent(BusHomeEvent.TransitCodeSheetDismissed) },
            onSelect = { provider, save -> onEvent(BusHomeEvent.TransitCodeChosen(provider, save)) }
        )
    }
}

/** 顶栏：左上角纯城市选择，右上角纯 3 数据源切换 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BusHomeTopBar(
    cityName: String,
    engineMode: EngineMode,
    onCityClick: () -> Unit,
    onSourceClick: () -> Unit
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.background
        ),
        title = {
            Surface(
                onClick = onCityClick,
                color = Color.Transparent,
                modifier = Modifier.testTag(BusHomeTags.CITY_TITLE)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 4.dp, top = 6.dp, bottom = 6.dp)
                ) {
                    Text(
                        text = cityName,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = vectorResource(Res.drawable.ic_arrow_drop_down),
                        contentDescription = "换城市",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        },
        actions = {
            Surface(
                onClick = onSourceClick,
                color = Color.Transparent,
                modifier = Modifier
                    .padding(end = 12.dp)
                    .testTag(BusHomeTags.SOURCE_SWITCHER)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = engineMode.displayName,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    Icon(
                        imageVector = vectorResource(Res.drawable.ic_arrow_drop_down),
                        contentDescription = "切换数据源",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    )
}

@Composable
private fun SearchEntry(onClick: () -> Unit) {
    val dimens = TrackrTheme.dimens
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dimens.screenPadding)
            .testTag(BusHomeTags.SEARCH)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = dimens.spaceL, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = vectorResource(Res.drawable.ic_search),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(dimens.spaceS))
            Text(
                text = "搜线路、车站",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun NoticeBanner(
    latest: TransitNotice,
    totalCount: Int,
    onClick: () -> Unit
) {
    val colors = TrackrTheme.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = colors.warnContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = TrackrTheme.dimens.screenPadding)
            .testTag(BusHomeTags.NOTICE_BANNER)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = TrackrIcons.Campaign,
                contentDescription = "公交公告",
                tint = colors.warn,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = latest.title.ifBlank { latest.content },
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = colors.warn,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (totalCount > 1) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "$totalCount 条",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.warn
                )
            }
            Icon(TrackrIcons.ChevronRight, contentDescription = null, tint = colors.warn, modifier = Modifier.size(16.dp))
        }
    }
}

/** 定位不可用时的常驻提示（是状态，不是一次性消息） */
@Composable
private fun LocationHint(message: String, onRetry: () -> Unit) {
    val dimens = TrackrTheme.dimens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dimens.screenPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = vectorResource(Res.drawable.ic_my_location),
            contentDescription = null,
            tint = TrackrTheme.colors.warn,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(dimens.spaceS))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onRetry) { Text("重新定位") }
    }
}

/** 区块标题（「常用通勤」「附近站点」），右边可以放一个文字按钮或计数提示 */
@Composable
internal fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = TrackrTheme.dimens.screenPadding + 4.dp)
            .padding(top = TrackrTheme.dimens.spaceS),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

/** 悬浮按钮的高度 + 间距 */
private val FAB_CLEARANCE = 76.dp
