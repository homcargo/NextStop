package com.trackr.feature.me

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.trackr.core.navigation.Navigator
import com.trackr.core.navigation.ScreenKey
import com.trackr.ui.navigation.PendingScreen

/** iOS 阶段 G 已冻结：更多 / 关于页面仍在 androidMain，这里保留编译用空壳，不作为发布入口 */
actual fun EntryProviderScope<NavKey>.meEntries(navigator: Navigator) {
    entry<ScreenKey.More> { PendingScreen("更多") }
    entry<ScreenKey.About> { PendingScreen("关于") }
}
