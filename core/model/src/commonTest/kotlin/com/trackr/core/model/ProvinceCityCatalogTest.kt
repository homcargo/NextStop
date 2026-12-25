package com.trackr.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `ProvinceCityCatalog` 是唯一带逻辑的领域模型（省份推断、城市名清洗、坐标、大圆距离），
 * 之前只被 core:data 的匹配测试间接覆盖。这里按方法各钉一组代表用例。
 */
class ProvinceCityCatalogTest {

    // ---- cleanCityName：去行政区划后缀 ----

    @Test
    fun cleanCityName_stripsCommonSuffixes() {
        assertEquals("苏州", ProvinceCityCatalog.cleanCityName("苏州市"))
        assertEquals("新疆", ProvinceCityCatalog.cleanCityName("新疆维吾尔自治区"))
        // 实现只剥一层后缀（break）：剩余部分靠 inferProvince 的包含匹配兜住
        assertEquals("黔东南苗族侗族", ProvinceCityCatalog.cleanCityName("黔东南苗族侗族自治州"))
        assertEquals("东莞", ProvinceCityCatalog.cleanCityName("东莞市"))
    }

    @Test
    fun cleanCityName_keepsBareNames_andHandlesBlank() {
        assertEquals("苏州", ProvinceCityCatalog.cleanCityName("苏州"))
        assertEquals("", ProvinceCityCatalog.cleanCityName("   "))
        // 纯后缀不剥（剥了就空了）
        assertEquals("市", ProvinceCityCatalog.cleanCityName("市"))
    }

    // ---- inferProvince：直辖市 / 查表 / 包含 / 省份名 ----

    @Test
    fun inferProvince_directMunicipalities() {
        for (city in listOf("北京", "上海", "天津", "重庆")) {
            assertEquals("直辖市", ProvinceCityCatalog.inferProvince(city))
        }
        // 带后缀的直辖市名
        assertEquals("直辖市", ProvinceCityCatalog.inferProvince("上海市"))
    }

    @Test
    fun inferProvince_knownCityAndPrefixedVariants() {
        // 查表直接命中
        assertEquals("广东", ProvinceCityCatalog.inferProvince("深圳"))
        // 前缀包含（如 "苏州市"、"新疆乌鲁木齐" 一类的变体）
        assertEquals("江苏", ProvinceCityCatalog.inferProvince("苏州工业园区"))
        // 城市名里带省份名
        assertTrue(ProvinceCityCatalog.inferProvince("新疆乌鲁木齐") == "新疆" || ProvinceCityCatalog.inferProvince("乌鲁木齐") == "新疆")
    }

    @Test
    fun inferProvince_unknownReturnsOther() {
        assertEquals("其他", ProvinceCityCatalog.inferProvince(" Atlantis "))
        assertEquals("其他", ProvinceCityCatalog.inferProvince(""))
    }

    // ---- isKnownCity ----

    @Test
    fun isKnownCity_matchesTableAndRejectsUnknown() {
        assertTrue(ProvinceCityCatalog.isKnownCity("上海"))
        assertTrue(ProvinceCityCatalog.isKnownCity("苏州市"))
        assertFalse(ProvinceCityCatalog.isKnownCity("亚特兰蒂斯"))
        assertFalse(ProvinceCityCatalog.isKnownCity(""))
    }

    // ---- 坐标 ----

    @Test
    fun findCityCenterCoordinates_returnsNullForUnknown_andValueForKnown() {
        assertNull(ProvinceCityCatalog.findCityCenterCoordinates("亚特兰蒂斯"))
        val shanghai = ProvinceCityCatalog.findCityCenterCoordinates("上海")
        assertEquals(31.2304, shanghai!!.first, 0.001)
        assertEquals(121.4737, shanghai.second, 0.001)
    }

    @Test
    fun getCityCenterCoordinates_fallsBackToShanghaiForUnknown() {
        // 「总得给个值」的场景（距离排序兜底）；地图取景要用 findCityCenterCoordinates
        assertEquals(31.2304, ProvinceCityCatalog.getCityCenterCoordinates("亚特兰蒂斯").first, 0.001)
    }

    // ---- haversineMeters：大圆距离 ----

    @Test
    fun haversineMeters_zeroForSamePoint_andPlausibleForKnownRoute() {
        assertEquals(0.0, ProvinceCityCatalog.haversineMeters(31.0, 121.0, 31.0, 121.0), 0.001)
        // 北京(39.9,116.4) → 上海(31.2,121.5)：约 1070km，卡个宽范围防单位/公式错误
        val bjToSh = ProvinceCityCatalog.haversineMeters(39.9042, 116.4074, 31.2304, 121.4737)
        assertTrue(bjToSh in 900_000.0..1_250_000.0, "北京到上海实测 $bjToSh m")
        assertNotEquals(bjToSh, ProvinceCityCatalog.haversineMeters(22.5, 114.0, 31.2304, 121.4737), "深圳→上海不应与北京→上海相等")
    }
}
