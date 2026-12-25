package com.trackr.core.network.remote.common

import com.trackr.core.domain.platform.MapTileFetcher
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * 基于既有 Ktor [HttpClient] 的轻量栅格地图瓦片抓取器（方案 B：零 .so、零额外依赖）。
 *
 * - 瓦片坐标体系为 GCJ-02（中国大陆路网标准高清瓦片），配合 [com.trackr.core.domain.math.CoordTransform.wgs84ToGcj02] 对齐；
 * - 内置有界内存 LRU 缓存（最多 96 张瓦片）与并发限流（最多 6 路并发），拖拽/缩放不重复发网；
 * - 任意网络错误均安全返回 null，调用方无缝回退到矢量网格底图。
 */
class KtorMapTileFetcher(
    private val httpClient: HttpClient,
    private val tileUrlBuilder: (z: Int, x: Int, y: Int) -> String = ::defaultTileUrl
) : MapTileFetcher {

    private val cacheLock = SynchronizedObject()
    private val memoryCache = LinkedHashMap<String, ByteArray>()
    private val semaphore = Semaphore(MAX_CONCURRENT_REQUESTS)

    override suspend fun fetchTile(z: Int, x: Int, y: Int): ByteArray? {
        if (z !in MIN_ZOOM..MAX_ZOOM) return null
        val maxIndex = 1 shl z
        if (x !in 0 until maxIndex || y !in 0 until maxIndex) return null

        val key = "$z/$x/$y"
        synchronized(cacheLock) {
            memoryCache.remove(key)?.let { cached ->
                memoryCache[key] = cached
                return cached
            }
        }

        return semaphore.withPermit {
            // 拿到并发许可后再查一次缓存，合并同一瓦片的并发请求
            synchronized(cacheLock) {
                memoryCache.remove(key)?.let { cached ->
                    memoryCache[key] = cached
                    return@withPermit cached
                }
            }

            try {
                withContext(Dispatchers.IO) {
                    val response = httpClient.get(tileUrlBuilder(z, x, y)) {
                        header("User-Agent", USER_AGENT)
                        timeout { requestTimeoutMillis = TILE_TIMEOUT_MS }
                    }
                    if (!response.status.isSuccess()) return@withContext null
                    val bytes = response.readRawBytes()
                    if (bytes.size < MIN_VALID_IMAGE_BYTES) return@withContext null
                    synchronized(cacheLock) {
                        memoryCache[key] = bytes
                        while (memoryCache.size > MAX_CACHED_TILES) {
                            val oldest = memoryCache.keys.firstOrNull() ?: break
                            memoryCache.remove(oldest)
                        }
                    }
                    bytes
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                null
            }
        }
    }

    companion object {
        private const val MIN_ZOOM = 3
        private const val MAX_ZOOM = 18
        private const val MAX_CACHED_TILES = 96
        private const val MAX_CONCURRENT_REQUESTS = 6
        private const val TILE_TIMEOUT_MS = 8_000L
        private const val MIN_VALID_IMAGE_BYTES = 128
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) Trackr/4.0"

        /** 高清浅色中文路网栅格瓦片（GCJ-02，免 Key） */
        fun defaultTileUrl(z: Int, x: Int, y: Int): String {
            val hostIdx = (abs(x + y) % 4) + 1
            return "https://webrd0$hostIdx.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=2&style=8&x=$x&y=$y&z=$z"
        }
    }
}
