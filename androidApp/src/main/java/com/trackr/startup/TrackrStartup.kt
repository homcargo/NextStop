package com.trackr.startup

import android.os.Build
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * 进程启动预热：打开 Room / DataStore、导入旧数据、构建仓库都在 IO 线程做。
 *
 * [TrackrApp.onCreate] 只登记 Koin 定义并在这里排队，不阻塞主线程。页面、小组件和接收器在访问
 * Koin 里的数据层对象前先 [await]，避免把首次构建（含读盘）落回主线程。
 */
object TrackrStartup {
    private const val TAG = "TrackrStartup"

    private var ready = CompletableDeferred<Unit>()
    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private var job: Job? = null

    @Synchronized
    fun start(scope: CoroutineScope, warmUp: suspend () -> Unit) {
        if (job != null) return
        if (Build.FINGERPRINT == "robolectric") {
            // Robolectric 每个用例都新建 Application：异步预热会和下一个用例的 Koin 关闭/存储关闭
            // 抢生命周期，恢复和改造前一样在 onCreate 里同步完成
            runBlocking { runWarmUp(warmUp) }
            return
        }
        job = scope.launch(Dispatchers.IO) { runWarmUp(warmUp) }
    }

    /** 仅供 Robolectric 在重新 startKoin 前调用，清掉上一个用例的启动状态 */
    @Synchronized
    fun reset() {
        job?.cancel()
        job = null
        ready = CompletableDeferred()
        _isReady.value = false
    }

    private suspend fun runWarmUp(warmUp: suspend () -> Unit) {
        try {
            warmUp()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Koin 的 single 创建失败不会留下实例，首次访问时会重新构建
            Log.e(TAG, "启动预热失败，数据层会在首次访问时重试", e)
        } finally {
            _isReady.value = true
            ready.complete(Unit)
        }
    }

    suspend fun await() = ready.await()
}
