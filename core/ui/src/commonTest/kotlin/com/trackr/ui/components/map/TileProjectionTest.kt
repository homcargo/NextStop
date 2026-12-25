package com.trackr.ui.components.map

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TileProjectionTest {

    @Test
    fun wgs84ToMercator_projectsChinaPointInsideNormalizedUnitSquare() {
        val pt = TileProjection.wgs84ToMercator(29.1462, 113.1185) // 岳阳县
        assertTrue(pt.nx in 0.75..0.85, "东经 113° 归一化 X 应落在 0.75..0.85，实际=${pt.nx}")
        assertTrue(pt.ny in 0.35..0.48, "北纬 29° 归一化 Y 应落在 0.35..0.48，实际=${pt.ny}")
    }

    @Test
    fun fitBounds_keepsAllPointsInsideViewportAndGeneratesVisibleTiles() {
        val points = listOf(
            TileProjection.wgs84ToMercator(29.132, 113.105),
            TileProjection.wgs84ToMercator(29.165, 113.135)
        )
        val camera = TileProjection.fitBounds(points, viewportWidth = 800.0, viewportHeight = 600.0, paddingPx = 40.0)
        assertTrue(camera.zoom in TileProjection.MIN_ZOOM..TileProjection.MAX_ZOOM)

        for (p in points) {
            val (sx, sy) = TileProjection.mercatorToScreen(p, camera, 800.0, 600.0)
            assertTrue(sx in 35.0..765.0, "sx=$sx 超出可视区")
            assertTrue(sy in 35.0..565.0, "sy=$sy 超出可视区")
        }

        val tiles = TileProjection.visibleTiles(camera, 800.0, 600.0)
        assertTrue(tiles.isNotEmpty(), "应计算出可见栅格瓦片")
        assertTrue(tiles.all { it.z == tiles.first().z })
    }

    @Test
    fun isValidCoord_rejectsZeroAndOutOfRange() {
        assertFalse(TileProjection.isValidCoord(0.0, 0.0))
        assertFalse(TileProjection.isValidCoord(95.0, 120.0))
        assertTrue(TileProjection.isValidCoord(31.23, 121.47))
        assertEquals(0, TileProjection.visibleTiles(TileProjection.fitBounds(emptyList(), 0.0, 0.0), 0.0, 0.0).size)
    }
}
