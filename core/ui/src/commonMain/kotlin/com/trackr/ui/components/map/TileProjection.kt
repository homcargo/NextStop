package com.trackr.ui.components.map

import com.trackr.core.domain.math.CoordTransform
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** 归一化 Web Mercator 坐标（范围 [0.0, 1.0]），与缩放层级无关，便于丝滑双指缩放与精确瓦片拼接 */
data class MercatorPoint(val nx: Double, val ny: Double)

/** 栅格瓦片坐标 */
data class TileCoord(val z: Int, val x: Int, val y: Int)

/** 地图视角相机（以归一化中心点 + 连续缩放层级描述） */
data class TileCamera(
    val center: MercatorPoint,
    val zoom: Double
)

/**
 * 轻量栅格地图 Web Mercator 投影工具（纯数学，跨平台可单测）。
 *
 * 所有输入坐标默认为 WGS-84（线路轨迹 / 站点 / 实时车辆均已统一为 WGS-84），
 * 投影前经 [CoordTransform.wgs84ToGcj02] 对齐至中国大陆 GCJ-02 路网瓦片。
 */
object TileProjection {

    const val MIN_ZOOM = 10.0
    const val MAX_ZOOM = 17.5
    const val TILE_SIZE_PX = 256.0
    private const val MAX_LAT = 85.05112878

    /** 判断经纬度是否有效 */
    fun isValidCoord(lat: Double, lng: Double): Boolean =
        lat in -85.0..85.0 && lng in -180.0..180.0 && (lat != 0.0 || lng != 0.0)

    /** WGS-84 经纬度 → 对齐 GCJ-02 瓦片后的归一化 Mercator 坐标 */
    fun wgs84ToMercator(wgsLat: Double, wgsLng: Double): MercatorPoint {
        val (gcjLat, gcjLng) = CoordTransform.wgs84ToGcj02(wgsLat, wgsLng)
        return gcj02ToMercator(gcjLat, gcjLng)
    }

    /** GCJ-02 经纬度 → 归一化 Mercator 坐标 [0, 1] */
    fun gcj02ToMercator(lat: Double, lng: Double): MercatorPoint {
        val clampedLat = lat.coerceIn(-MAX_LAT, MAX_LAT)
        val nx = ((lng + 180.0) / 360.0).coerceIn(0.0, 1.0)
        val sinLat = sin(clampedLat * PI / 180.0)
        val ny = (0.5 - ln((1.0 + sinLat) / (1.0 - sinLat)) / (4.0 * PI)).coerceIn(0.0, 1.0)
        return MercatorPoint(nx, ny)
    }

    /** 归一化 Mercator 点 → 屏幕像素坐标 (sx, sy) */
    fun mercatorToScreen(
        point: MercatorPoint,
        camera: TileCamera,
        viewportWidth: Double,
        viewportHeight: Double,
        tileSizePx: Double = TILE_SIZE_PX
    ): Pair<Double, Double> {
        val worldSize = tileSizePx * 2.0.pow(camera.zoom)
        val sx = viewportWidth * 0.5 + (point.nx - camera.center.nx) * worldSize
        val sy = viewportHeight * 0.5 + (point.ny - camera.center.ny) * worldSize
        return sx to sy
    }

    /** 根据一组 WGS-84 点计算正好容纳整条线路的初始视角 */
    fun fitBounds(
        points: List<MercatorPoint>,
        viewportWidth: Double,
        viewportHeight: Double,
        paddingPx: Double = 44.0,
        tileSizePx: Double = TILE_SIZE_PX
    ): TileCamera {
        if (points.isEmpty()) {
            return TileCamera(center = gcj02ToMercator(31.2304, 121.4737), zoom = 13.0)
        }
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (p in points) {
            if (p.nx < minX) minX = p.nx
            if (p.nx > maxX) maxX = p.nx
            if (p.ny < minY) minY = p.ny
            if (p.ny > maxY) maxY = p.ny
        }
        val center = MercatorPoint((minX + maxX) * 0.5, (minY + maxY) * 0.5)
        val spanX = (maxX - minX).coerceAtLeast(1e-6)
        val spanY = (maxY - minY).coerceAtLeast(1e-6)
        val availW = (viewportWidth - paddingPx * 2.0).coerceAtLeast(64.0)
        val availH = (viewportHeight - paddingPx * 2.0).coerceAtLeast(64.0)

        val zoomX = log2(availW / (spanX * tileSizePx))
        val zoomY = log2(availH / (spanY * tileSizePx))
        val zoom = minOf(zoomX, zoomY).coerceIn(MIN_ZOOM, 16.0)
        return TileCamera(center = center, zoom = zoom)
    }

    /** 当前视口内可见的整数层级瓦片集合 */
    fun visibleTiles(
        camera: TileCamera,
        viewportWidth: Double,
        viewportHeight: Double,
        tileSizePx: Double = TILE_SIZE_PX
    ): List<TileCoord> {
        if (viewportWidth <= 0.0 || viewportHeight <= 0.0) return emptyList()
        val z = camera.zoom.roundToInt().coerceIn(MIN_ZOOM.toInt(), 18)
        val worldSize = tileSizePx * 2.0.pow(camera.zoom)
        val halfNormW = (viewportWidth * 0.5) / worldSize
        val halfNormH = (viewportHeight * 0.5) / worldSize

        val n = 1 shl z
        val minTx = floor((camera.center.nx - halfNormW) * n).toInt().coerceIn(0, n - 1)
        val maxTx = floor((camera.center.nx + halfNormW) * n).toInt().coerceIn(0, n - 1)
        val minTy = floor((camera.center.ny - halfNormH) * n).toInt().coerceIn(0, n - 1)
        val maxTy = floor((camera.center.ny + halfNormH) * n).toInt().coerceIn(0, n - 1)

        val out = ArrayList<TileCoord>((maxTx - minTx + 1) * (maxTy - minTy + 1))
        for (ty in minTy..maxTy) {
            for (tx in minTx..maxTx) {
                out.add(TileCoord(z = z, x = tx, y = ty))
            }
        }
        return out
    }
}
