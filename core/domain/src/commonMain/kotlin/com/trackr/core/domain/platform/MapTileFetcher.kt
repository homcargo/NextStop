package com.trackr.core.domain.platform

/**
 * 轻量在线栅格地图瓦片获取器（方案 B：零 .so，无原生地图 SDK）。
 *
 * 按 Web Mercator 瓦片坐标 `(z, x, y)` 拉取 PNG/JPG 原始字节；
 * 离线、超时或服务不可用时返回 null，由轨迹组件自动回退为矢量网格底图。
 */
fun interface MapTileFetcher {
    suspend fun fetchTile(z: Int, x: Int, y: Int): ByteArray?

    companion object {
        val None: MapTileFetcher = MapTileFetcher { _, _, _ -> null }
    }
}
