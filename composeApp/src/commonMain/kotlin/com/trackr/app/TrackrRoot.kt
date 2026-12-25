package com.trackr.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.navigation.Navigator
import com.trackr.core.navigation.ScreenKey
import com.trackr.core.navigation.TopLevel
import com.trackr.core.navigation.TrackrTransitions
import com.trackr.core.navigation.deeplink.DeepLink
import com.trackr.core.navigation.scene.BottomSheetSceneStrategy
import com.trackr.core.navigation.rememberNavigationState
import com.trackr.feature.bus.busEntries
import com.trackr.feature.favorites.favoritesEntries
import com.trackr.feature.line.lineEntries
import com.trackr.feature.me.meEntries
import com.trackr.feature.search.searchEntries
import com.trackr.feature.stop.stopEntries
import com.trackr.ui.navigation.LocalAppViewModelStoreOwner
import com.trackr.ui.navigation.LocalBottomBarHeight
import com.trackr.feature.bus.home.BusHomeViewModel
import org.koin.compose.viewmodel.koinViewModel

/**
 * 应用的根 Composable（重构计划 §2.2、§3.3）：主题、底栏、各页签的返回栈和 NavDisplay。
 * 第 17 步从 `MainActivity` 原样搬来；`MainActivity` 只剩 Intent 处理和 `setContent { TrackrRoot(…) }`。
 *
 * @param deepLink 待落栈的链接（`DeepLinkParser` 解析小组件 / 快捷方式 / 通知的 `trackr://` 得到，§3.6）。
 *   落完调 [onDeepLinkConsumed]，调用方把它清掉（一次性消费）。乘车码链接不入栈，由平台层直接处理，不传进来。
 */
@Composable
fun TrackrRoot(
    deepLink: DeepLink? = null,
    onDeepLinkConsumed: () -> Unit = {}
) {
    TrackrTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            // 原来在 NavDisplay 外取、跨页共享的 ViewModel（首页、搜索、收藏）仍挂在这一层
            val appViewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current) {
                "TrackrRoot 要放在有 ViewModelStoreOwner 的地方（Activity / ComposeUIViewController）"
            }
            CompositionLocalProvider(LocalAppViewModelStoreOwner provides appViewModelStoreOwner) {
                TrackrNavApp(
                    deepLink = deepLink,
                    onDeepLinkConsumed = onDeepLinkConsumed
                )
            }
        }
    }
}

@Composable
private fun TrackrNavApp(
    deepLink: DeepLink?,
    onDeepLinkConsumed: () -> Unit
) {
    // 2 个页签各一条返回栈 + 当前页签，跨进程重建恢复（:core:navigation，重构计划 §3.3）
    val navigationState = rememberNavigationState()
    val navigator = remember(navigationState) { Navigator(navigationState) }

    // 跨页共享的首页 ViewModel 挂在 Activity 级 StoreOwner，确保权限回调与首页拿到同一实例
    val appViewModelStoreOwner = LocalAppViewModelStoreOwner.current
    val homeViewModel = koinViewModel<BusHomeViewModel>(viewModelStoreOwner = appViewModelStoreOwner)
    // 首页 ViewModel 建好就开着轮询；恢复到别的页签、或首页栈顶是子页时首页 Route 不组合，没人关它。
    // 和原来 shouldPollHome 第一帧一样：首页根页没显示就先关掉，之后由首页 Route 的 LifecycleStartEffect 开关
    LaunchedEffect(homeViewModel) {
        if (!navigationState.isShowingRootOf(ScreenKey.Home)) homeViewModel.setPollingActive(false)
    }

    val visibleTabs = remember { TopLevel.tabs }
    LaunchedEffect(visibleTabs) {
        navigator.onTabsChanged(visibleTabs.toSet())
    }

    // 收藏变化后同步桌面快捷方式与小组件：第 4 步起在应用级作用域里做（见 FavoritesShortcutWidgetSync）
    // 首页轮询开关：第 17 步起由首页 Route 的 LifecycleStartEffect 控制（重构计划 §4.4）

    // 申请定位与通知权限（Android：首次打开时弹说明再申请；iOS 阶段 G 再做）
    PermissionOnboarding()

    // 来自桌面小组件、快捷方式或通知栏的跳转（§3.6）：合成返回栈，按返回回到页签根页。一次性消费，重放结果也不变
    // 首帧就带着的链接（冷启动）：只有它需要补关首页轮询，见下面
    val coldStartLink = remember { deepLink }
    LaunchedEffect(deepLink) {
        val link = deepLink ?: return@LaunchedEffect
        when (link) {
            is DeepLink.Stack -> {
                navigator.applyDeepLink(link)
                // 冷启动时首帧先组合了首页，它的 entry 还没到 STARTED 就被线路页换掉，LifecycleStartEffect 不会跑 onStop，
                // 首页 ViewModel 就一直开着默认的轮询。和上面首帧的判断一样：首页根页没显示就关掉。
                // 只管冷启动：热启动时首页 entry 已经 STARTED，离开时自己会关；这里再关的话，推入动画没完就按返回，
                // 首页 entry 没离开过组合、不会再走 onStart，轮询就一直关着
                if (link === coldStartLink && !navigationState.isShowingRootOf(ScreenKey.Home)) {
                    homeViewModel.setPollingActive(false)
                }
            }
            // 「上了哪辆？」：弹层叠在当前栈顶，页签和下面的页都不动；栈顶已是它就不重复叠
            is DeepLink.ChooseBoardedBus -> navigator.open(ScreenKey.ChooseBoardedBus(link.sessionId))
            // 乘车码由平台层直接拉起，不会传到这里
            is DeepLink.TransitCode -> Unit
        }
        onDeepLinkConsumed()
    }

    val isTopLevel = navigationState.isAtTabRoot

    // 控制滑动时底部导航栏平滑收起与展开
    var isNavigationBarVisible by rememberSaveable { mutableStateOf(true) }

    // 切换 Tab 或从子页面返回根页面时，确保导航栏重置为显示状态
    LaunchedEffect(isTopLevel, navigationState.topLevel) {
        if (isTopLevel) {
            isNavigationBarVisible = true
        }
    }

    val nestedScrollConnection = remember(isTopLevel) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (isTopLevel) {
                    // 手指向上推，浏览下方更多内容 -> 向下滑出隐藏导航栏
                    if (consumed.y < -8f) {
                        isNavigationBarVisible = false
                    }
                    // 手指向下拉，回看上方内容或在顶部下拉 -> 向上滑入显示导航栏
                    else if (consumed.y > 8f || available.y > 8f) {
                        isNavigationBarVisible = true
                    }
                }
                return Offset.Zero
            }
        }
    }

    val navBarTranslationY by animateFloatAsState(
        targetValue = if (isNavigationBarVisible) 0f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "navBarTranslationY"
    )

    // 底栏实测高度（像素）；0 = 首帧还没量到
    var bottomBarHeightPx by remember { mutableStateOf(0) }

    Scaffold(
        modifier = Modifier.nestedScroll(nestedScrollConnection),
        contentWindowInsets = WindowInsets(0.dp),
        bottomBar = {
            AnimatedVisibility(
                visible = isTopLevel,
                enter = slideInVertically(
                    initialOffsetY = { it },
                    animationSpec = tween(280)
                ) + fadeIn(animationSpec = tween(200)),
                exit = slideOutVertically(
                    targetOffsetY = { it },
                    animationSpec = tween(280)
                ) + fadeOut(animationSpec = tween(200))
            ) {
                NavigationBar(
                    modifier = Modifier
                        .graphicsLayer {
                            translationY = navBarTranslationY * size.height
                        }
                        .onSizeChanged { bottomBarHeightPx = it.height }
                ) {
                    visibleTabs.forEach { key ->
                        val label = bottomTabLabel(key)
                        NavigationBarItem(
                            selected = navigationState.topLevel == key,
                            // 点当前页签回到它的根页；点别的页签切过去，各自的返回栈保留
                            onClick = dropUnlessResumed {
                                navigator.selectTab(key)
                            },
                            icon = {
                                Icon(
                                    imageVector = bottomTabIcon(key),
                                    contentDescription = label
                                )
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }
    ) { _ ->
        // 底栏的实测高度（首帧回退 80.dp）：字体放大 / 长辈模式下 NavigationBar 比 80.dp 高，
        // 页面（列表末尾、FAB、Snackbar 的让位）读它而不是各写各的 80.dp
        val bottomBarHeight = maxOf(with(LocalDensity.current) { bottomBarHeightPx.toDp() }, 80.dp)
        CompositionLocalProvider(LocalBottomBarHeight provides bottomBarHeight) {
            NavDisplay(
                // 只显示当前页签的栈（和第 16 步之前一样）：非首页页签根页按返回交给系统，切页签走横向滑动
                entries = navigationState.toDecoratedEntries(startUnderneath = true, entryProvider = entryProvider {
                    busEntries(navigator)
                    searchEntries(navigator)
                    lineEntries(navigator)
                    stopEntries(navigator)
                    meEntries(navigator)
                    favoritesEntries(navigator)
                }),
                onBack = { navigator.back() },
                modifier = Modifier.fillMaxSize(),
            // 弹层型目的地（§3.7）：entry 带 BottomSheetSceneStrategy.bottomSheet() 就叠在上一页上；其余照常单页
            sceneStrategies = remember { listOf(BottomSheetSceneStrategy<NavKey>()) },
            transitionSpec = TrackrTransitions.push,
            popTransitionSpec = TrackrTransitions.pop,
            predictivePopTransitionSpec = TrackrTransitions.predictivePop
            )
        }
    }
}

/** 底栏文字（2 个顶层页签：公交 / 设置） */
internal fun bottomTabLabel(key: ScreenKey): String = when (key) {
    ScreenKey.Home -> "公交"
    ScreenKey.More -> "设置"
    else -> error("$key 不是顶层页签")
}
