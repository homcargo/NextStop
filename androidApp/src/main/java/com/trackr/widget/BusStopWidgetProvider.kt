package com.trackr.widget

import android.app.PendingIntent
import android.util.Log
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.trackr.MainActivity
import com.trackr.R
import com.trackr.core.domain.arrival.ArrivalState
import com.trackr.core.domain.arrival.ArrivalText
import com.trackr.core.model.BusLineDetail
import com.trackr.core.model.FavoriteStationLine
import com.trackr.core.model.TransitCity
import com.trackr.core.navigation.deeplink.DeepLinkUris
import com.trackr.data.repository.ITransitRepository
import com.trackr.deeplink.DeepLinkIntents
import com.trackr.di.AppScopeQualifier
import com.trackr.startup.TrackrStartup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BusStopWidgetProvider : AppWidgetProvider(), KoinComponent {

    private val transitRepository: ITransitRepository by inject()

    /** 应用级作用域：BroadcastReceiver 实例每次广播都会重建，不能把作用域放在实例字段里 */
    private val appScope: CoroutineScope by inject(AppScopeQualifier)

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        updateAppWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_WIDGET_REFRESH) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val componentName = ComponentName(context, BusStopWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
            updateAppWidgets(context, appWidgetManager, appWidgetIds)
        }
    }

    /**
     * 刷新全部小组件实例：所有实例展示同一条收藏，只请求一次实时数据再分发给各实例。
     * 使用 goAsync() 让广播在后台请求完成前保持存活，并以 [FETCH_TIMEOUT_MS] 兜底，确保在系统 10 秒限制内结束。
     */
    private fun updateAppWidgets(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray?
    ) {
        if (appWidgetIds == null || appWidgetIds.isEmpty()) return
        // 冷进程收到广播时先把 Koin 预热交给 goAsync 之后的 IO 线程，别在主线程打开 Room/DataStore
        val pendingResult = goAsync()
        appScope.launch(Dispatchers.IO) {
            try {
                TrackrStartup.await()
                val repository = transitRepository
                val favorite = repository.favorites.value.firstOrNull()

                // 1. 先推送初始视图，确保启动器在添加微件瞬间获得有效布局，避免出现超时或空白
                for (appWidgetId in appWidgetIds) {
                    appWidgetManager.updateAppWidget(
                        appWidgetId,
                        buildBaseRemoteViews(context, appWidgetId, favorite)
                    )
                }

                // 2. 如果存在收藏，再拉取一次实时到站并更新所有实例
                if (favorite == null) return@launch

                val (etaText, progressPercent) = try {
                    val city = TransitCity(
                        cityId = favorite.cityId,
                        cityName = favorite.cityName,
                        mygolbsCityCode = favorite.mygolbsCityCode.takeIf { it.isNotBlank() }
                    )
                    val detail = withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                        repository.getLineDetail(
                            city = city,
                            lineId = favorite.lineId,
                            targetOrder = favorite.targetOrder,
                            stationId = favorite.targetStopId,
                            source = favorite.source,
                            lineNameHint = favorite.lineName,
                            directionHint = favorite.direction
                        ).getOrNull()
                    }
                    buildEta(favorite, detail)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    "网络连接异常，点击刷新" to null
                }

                for (appWidgetId in appWidgetIds) {
                    val updatedViews = buildBaseRemoteViews(context, appWidgetId, favorite)
                    updatedViews.setTextViewText(R.id.widget_eta_large, etaText)
                    if (progressPercent != null) {
                        updatedViews.setProgressBar(R.id.widget_progress_bar, 100, progressPercent, false)
                    }
                    appWidgetManager.updateAppWidget(appWidgetId, updatedViews)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "刷新小组件失败", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    /**
     * 根据线路详情计算小组件主文案与进度（进度为 null 表示保持默认）。
     * 最近车按 order + segmentProgress 选取，与其他页面口径一致。
     */
    private fun buildEta(favorite: FavoriteStationLine, detail: BusLineDetail?): Pair<String, Int?> {
        if (detail == null) return "点击刷新同步数据" to 0

        // 到站文字走 ArrivalText（「到站了」按 ArrivalRules 判；车都过了只给下一班始发时间）
        val line = detail.line
        val state = ArrivalText.stateFor(
            targetOrder = favorite.targetOrder,
            buses = detail.buses,
            operatingState = detail.operatingState,
            startStop = line.startStop,
            firstTime = line.firstTime,
            lastTime = line.lastTime,
            nextDeparture = detail.nextDepartureFromStart,
            statusDescription = detail.statusDescription,
            now = ArrivalText.localTimeOf(detail.updatedAtMillis)
        )
        val text = ArrivalText.format(state).short
        val nearestBus = ArrivalText.nearestBus(favorite.targetOrder, detail.buses)
        val progress = when {
            state is ArrivalState.Arriving -> 100
            nearestBus == null -> 0
            favorite.targetOrder - nearestBus.order <= 0 -> 92
            else -> {
                val totalToTarget = favorite.targetOrder.coerceAtLeast(1)
                val currentSegment = (nearestBus.order - 1).coerceAtLeast(0) + nearestBus.segmentProgress
                ((currentSegment / totalToTarget) * 100).toInt().coerceIn(5, 95)
            }
        }
        return text to progress
    }

    private fun buildBaseRemoteViews(
        context: Context,
        appWidgetId: Int,
        favorite: FavoriteStationLine?
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_bus_stop)

        // 点击小组件主视图：有收藏就打开它的线路详情（trackr://line），没有就只打开应用
        val mainIntent = if (favorite != null) {
            DeepLinkIntents.activityIntent(context, favorite.lineDetailLink())
        } else {
            Intent(context, MainActivity::class.java)
        }.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val mainPendingIntent = PendingIntent.getActivity(
            context,
            appWidgetId,
            mainIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, mainPendingIntent)

        // 绑定右上角刷新按钮：显式指向本 receiver（这个 action 不在 Manifest 的导出 filter 里，S2）
        val refreshIntent = Intent(context, BusStopWidgetProvider::class.java).apply {
            action = ACTION_WIDGET_REFRESH
        }
        val refreshPendingIntent = PendingIntent.getBroadcast(
            context,
            appWidgetId,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_btn_refresh, refreshPendingIntent)

        val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
        views.setTextViewText(R.id.widget_updated_time, timeFormat.format(Date()))

        if (favorite == null) {
            views.setViewVisibility(R.id.widget_empty_view, View.VISIBLE)
            views.setViewVisibility(R.id.widget_content_view, View.GONE)
        } else {
            views.setViewVisibility(R.id.widget_empty_view, View.GONE)
            views.setViewVisibility(R.id.widget_content_view, View.VISIBLE)

            views.setTextViewText(R.id.widget_line_name, favorite.lineName)
            views.setTextViewText(R.id.widget_city_tag, "${favorite.cityName} · ${favorite.source.displayName}")
            views.setTextViewText(R.id.widget_direction, "开往 ${favorite.endStop}")
            views.setTextViewText(R.id.widget_stop_name, "候车站: ${favorite.targetStopName}")
            views.setTextViewText(R.id.widget_eta_large, "查询中…")
            views.setProgressBar(R.id.widget_progress_bar, 100, 0, false)
        }

        return views
    }

    companion object {
        private const val TAG = "BusStopWidget"
        /** 刷新按钮 / [triggerRefresh] 用的显式广播 action。不放进 Manifest 的导出 filter（S2），别的 App 不能隐式触发 */
        const val ACTION_WIDGET_REFRESH = "com.trackr.action.WIDGET_REFRESH"

        /** 实时请求超时：goAsync 的广播需在 10 秒内 finish，留出更新视图的余量 */
        private const val FETCH_TIMEOUT_MS = 7_000L

        /**
         * 触发所有桌面小组件刷新
         */
        fun triggerRefresh(context: Context) {
            try {
                val appWidgetManager = AppWidgetManager.getInstance(context)
                val componentName = ComponentName(context, BusStopWidgetProvider::class.java)
                val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
                if (appWidgetIds != null && appWidgetIds.isNotEmpty()) {
                    val intent = Intent(context, BusStopWidgetProvider::class.java).apply {
                        action = ACTION_WIDGET_REFRESH
                    }
                    context.sendBroadcast(intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "刷新小组件失败", e)
            }
        }

        /**
         * 使用 ShortcutManagerCompat 将前 3 个常用候车站注册为桌面长按图标快捷方式
         */
        fun updateDynamicShortcuts(context: Context, favorites: List<FavoriteStationLine>) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
            try {
                val shortcuts = favorites.take(3).mapIndexed { index, fav ->
                    val intent = DeepLinkIntents.activityIntent(context, fav.lineDetailLink()).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    ShortcutInfoCompat.Builder(context, "shortcut_${fav.id}")
                        .setShortLabel("${fav.lineName}·${fav.targetStopName}")
                        .setLongLabel("${fav.lineName} 开往 ${fav.endStop} (${fav.targetStopName})")
                        .setIcon(IconCompat.createWithResource(context, android.R.drawable.ic_dialog_map))
                        .setIntent(intent)
                        .setRank(index)
                        .build()
                }
                ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
            } catch (e: Exception) {
                Log.w(TAG, "刷新小组件失败", e)
            }
        }
    }
}

/** 收藏的线路详情链接（小组件主视图、动态快捷方式共用；§3.6） */
internal fun FavoriteStationLine.lineDetailLink(): String = DeepLinkUris.line(
    cityId = cityId,
    lineId = lineId,
    source = source,
    stopId = targetStopId,
    targetOrder = targetOrder,
    lineName = lineName
)
