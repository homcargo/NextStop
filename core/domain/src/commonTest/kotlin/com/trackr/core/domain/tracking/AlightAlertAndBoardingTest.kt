package com.trackr.core.domain.tracking

import com.trackr.core.model.BusLineDetail
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.LegPhase
import com.trackr.core.model.LiveBus
import com.trackr.core.model.TrackingTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 下车震动预约（分钟优先 + 站数兜底）与单线「候车 → 已上车 → 修改下车站 → 到站提醒」闭环测试。
 */
class AlightAlertAndBoardingTest {

    private val line = BusLineDirection(
        lineId = "line_1",
        name = "1路",
        startStop = "城南汽车站",
        endStop = "岳阳火车站",
        source = DataSourceType.SMARTBUS
    )

    @Test
    fun approachingAlert_usesMinutesFirst_andFallsBackToStopsWhenEtaUnavailable() {
        // 下车前 1 分钟震动：60 秒内触发，90 秒不触发（即便站数 <= 2）
        assertTrue(
            TrackingEngine.shouldTriggerApproachingAlert(
                stopsRemaining = 2,
                etaSeconds = 58,
                alertThresholdStops = 2,
                alertBeforeMinutes = 1
            )
        )
        assertFalse(
            TrackingEngine.shouldTriggerApproachingAlert(
                stopsRemaining = 1,
                etaSeconds = 90,
                alertThresholdStops = 2,
                alertBeforeMinutes = 1
            )
        )
        // 无分钟预测（etaSeconds <= 0）：自动兜底按剩余站数判定
        assertTrue(
            TrackingEngine.shouldTriggerApproachingAlert(
                stopsRemaining = 1,
                etaSeconds = -1,
                alertThresholdStops = 1,
                alertBeforeMinutes = 1
            )
        )
        assertFalse(
            TrackingEngine.shouldTriggerApproachingAlert(
                stopsRemaining = 2,
                etaSeconds = -1,
                alertThresholdStops = 1,
                alertBeforeMinutes = 1
            )
        )
        // 分钟规则关闭（alertBeforeMinutes == 0）：直接按站数判定
        assertTrue(
            TrackingEngine.shouldTriggerApproachingAlert(
                stopsRemaining = 2,
                etaSeconds = 300,
                alertThresholdStops = 2,
                alertBeforeMinutes = 0
            )
        )
    }

    @Test
    fun singleLine_waitToBoard_changeAlightStop_andTriggerOneMinuteAlightAlert() {
        val target = TrackingTarget.SingleLine(
            cityId = "430600",
            lineId = "line_1",
            lineName = "1路",
            endStopName = "岳阳火车站",
            targetStopId = "s3",
            targetStopName = "检察院",
            targetOrder = 3,
            totalStops = 10,
            alertThresholdStops = 2,
            alertBeforeMinutes = 2,
            source = DataSourceType.SMARTBUS
        )
        val waiting = requireNotNull(TrackingEngine.begin("s-1", 1, target, nowMillis = 1_000L))
        assertEquals(LegPhase.SINGLE, waiting.state.legPhase)
        assertEquals(2, waiting.state.alertBeforeMinutes)

        val bus = LiveBus(
            busId = "bus_3728",
            plateOrFleetNo = "湘F·03728D",
            order = 3,
            segmentProgress = 0.8f,
            etaSeconds = 180,
            speedKmh = 32.0
        )

        // 上车并设下车站为第 7 站（毛家湖），下车前 1 分钟震动
        val onBoard = TrackingEngine.boardSingleLine(
            session = waiting,
            lastBuses = listOf(bus),
            alightStopId = "s7",
            alightStopName = "毛家湖",
            alightOrder = 7,
            lockedBusId = "bus_3728",
            lockedBusPlate = "湘F·03728D",
            alertBeforeMinutes = 1,
            alertThresholdStops = 1,
            nowMillis = 2_000L
        )
        assertNotNull(onBoard)
        assertEquals(LegPhase.ON_BOARD, onBoard.state.legPhase)
        assertEquals(7, onBoard.state.targetOrder)
        assertEquals("毛家湖", onBoard.state.targetStopName)
        assertEquals("bus_3728", onBoard.state.lockedBusId)
        assertEquals("湘F·03728D", onBoard.state.currentBusPlate)
        assertEquals(1, onBoard.state.alertBeforeMinutes)
        assertEquals(2, onBoard.generation)

        // 车辆距毛家湖还有 90 秒 -> 尚未到 1 分钟阈值，不震动
        val pollFar = TrackingEngine.reducePoll(
            session = onBoard,
            detail = BusLineDetail(
                line = line,
                stops = emptyList(),
                buses = listOf(bus.copy(order = 6, etaSeconds = 90))
            ),
            locationEnabled = false,
            serviceFix = null,
            dropFix = null,
            nowMillis = 3_000L,
            nowElapsedMillis = 3_000L
        )
        assertTrue(pollFar.effects.isEmpty())
        assertFalse(pollFar.session.state.hasTriggeredApproachingAlert)

        // 车辆距毛家湖进入 55 秒 -> 触发下车前 1 分钟提醒！
        val pollNear = TrackingEngine.reducePoll(
            session = pollFar.session,
            detail = BusLineDetail(
                line = line,
                stops = emptyList(),
                buses = listOf(bus.copy(order = 6, etaSeconds = 55))
            ),
            locationEnabled = false,
            serviceFix = null,
            dropFix = null,
            nowMillis = 4_000L,
            nowElapsedMillis = 4_000L
        )
        val alert = pollNear.effects.single() as TrackingEngine.Effect.Alert
        assertEquals(TrackingEngine.AlertKind.APPROACHING, alert.kind)
        assertEquals(LegPhase.ON_BOARD, alert.state.legPhase)
        assertEquals("毛家湖", alert.state.targetStopName)
        assertTrue(pollNear.session.state.hasTriggeredApproachingAlert)

        // 途中改坐到第 9 站 -> 重置提醒标志，继续监控
        val changed = TrackingEngine.updateAlightStop(
            session = pollNear.session,
            stopId = "s9",
            stopName = "金鄂公园",
            stopOrder = 9,
            nowMillis = 5_000L
        )
        assertNotNull(changed)
        assertEquals(9, changed.state.targetOrder)
        assertEquals("金鄂公园", changed.state.targetStopName)
        assertFalse(changed.state.hasTriggeredApproachingAlert)
        assertEquals(3, changed.generation)

        // 实时切换震动规则为提前 2 分钟
        val updatedRule = TrackingEngine.updateAlertRule(
            session = changed,
            alertBeforeMinutes = 2,
            alertThresholdStops = 2,
            nowMillis = 6_000L
        )
        assertEquals(2, updatedRule.state.alertBeforeMinutes)
        assertEquals(2, updatedRule.state.alertThresholdStops)
    }
}
