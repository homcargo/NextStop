package com.trackr.core.network.remote.common

import com.trackr.core.network.testing.MockReply
import com.trackr.core.network.testing.mockHttpClient
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 方案 B 轻量地图瓦片抓取器测试（使用 Ktor MockEngine，不发真实 HTTP 请求）。
 */
class KtorMapTileFetcherTest {

    @Test
    fun fetchTile_cachesSuccessfulTileAndAvoidsDuplicateRequests() = runBlocking {
        var calls = 0
        val fakePayload = "A".repeat(256)
        val client = mockHttpClient { request ->
            calls++
            assertTrue(request.url.startsWith("https://webrd01.is.autonavi.com/"))
            MockReply(body = fakePayload, code = 200)
        }
        val fetcher = KtorMapTileFetcher(
            httpClient = client,
            tileUrlBuilder = { z, x, y -> "https://webrd01.is.autonavi.com/tile/$z/$x/$y.png" }
        )

        val first = fetcher.fetchTile(z = 14, x = 13500, y = 6680)
        val second = fetcher.fetchTile(z = 14, x = 13500, y = 6680)

        assertNotNull(first)
        assertNotNull(second)
        assertContentEquals(first, second)
        assertEquals(1, calls, "同一瓦片应命中 LRU 内存缓存，不重复发网")
    }

    @Test
    fun fetchTile_returnsNullOnHttpErrorOrInvalidCoordinates() = runBlocking {
        var calls = 0
        val client = mockHttpClient {
            calls++
            MockReply(body = "not found", code = 404)
        }
        val fetcher = KtorMapTileFetcher(client)

        assertNull(fetcher.fetchTile(z = 1, x = 0, y = 0), "zoom 超出下限直接返回 null")
        assertNull(fetcher.fetchTile(z = 14, x = -1, y = 0), "负坐标直接返回 null")
        assertEquals(0, calls, "非法坐标不应发网")

        assertNull(fetcher.fetchTile(z = 14, x = 100, y = 100), "404 应安全降级返回 null")
        assertEquals(1, calls)
    }
}
