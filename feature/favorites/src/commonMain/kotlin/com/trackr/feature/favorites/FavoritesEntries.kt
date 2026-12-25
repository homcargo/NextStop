package com.trackr.feature.favorites

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.trackr.core.navigation.Navigator
import com.trackr.core.navigation.ScreenKey
import com.trackr.ui.navigation.PendingScreen
import com.trackr.ui.screens.favoritesedit.FavoritesEditViewModel
import com.trackr.ui.screens.routedetail.RouteDetailViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/**
 * 编辑收藏页的导航入口（第 22 步做页面，第 17 步只占位、还没有入口）。
 * 旧收藏页（`ScreenKey.FavoritesGroup`）在 `:composeApp`：用的 ViewModel 都在本模块。
 */
fun EntryProviderScope<NavKey>.favoritesEntries(navigator: Navigator) {
    entry<ScreenKey.FavoritesEdit> { PendingScreen("编辑收藏") }
}

/**
 * 编辑收藏 + 路线追踪的 Koin 定义（原 `FavoritesGroupViewModel` 拆出来的三部分；路线规划模块删除后
 * [RouteDetailViewModel] 也归到这里。仍取 Activity 级的一个实例，旧收藏页和首页追踪卡共用）。
 */
val favoritesModule = module {
    viewModel {
        FavoritesEditViewModel(
            groupRepository = get(),
            settings = get(),
            alignment = get(),
            groupSaver = get(),
            selection = get(),
            dataFix = get()
        )
    }
    viewModel {
        RouteDetailViewModel(
            groupRepository = get(),
            settings = get(),
            realtime = get(),
            alignment = get(),
            trackingRepository = get(),
            trackingController = get()
        )
    }
}
