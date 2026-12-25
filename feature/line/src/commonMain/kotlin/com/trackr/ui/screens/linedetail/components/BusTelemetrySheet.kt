package com.trackr.ui.screens.linedetail.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.domain.math.RouteProjectionMath
import com.trackr.core.model.BusStop
import com.trackr.core.model.LiveBus
import com.trackr.ui.components.common.CrowdingGauge
import com.trackr.ui.components.common.PlateBadge
import com.trackr.ui.components.common.formatCompassBearing

/**
 * 全字段车辆实时遥测详情弹层（展示车牌/自编号、进出站状态、车速、航向角、站间进度、剩余距离、ETA、拥挤度、空调状态）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BusTelemetryBottomSheet(
    bus: LiveBus,
    stops: List<BusStop>,
    selectedStop: BusStop?,
    isLockedBus: Boolean,
    onBoardThisBus: () -> Unit,
    onFollowThisBus: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = TrackrTheme.colors
    val targetOrder = selectedStop?.order ?: stops.size
    val stopsRemaining = (targetOrder - bus.order).takeIf { bus.order > 0 }
    val currentStopName = stops.firstOrNull { it.order == bus.order }?.name
        ?: bus.nextStopName.orEmpty()
    val statusText = when {
        bus.isArrived || bus.statusType == 0 -> "已到站停靠 · $currentStopName"
        bus.statusType == 1 -> "刚刚出站 · 开往 $currentStopName"
        else -> "在途行驶 · 进度 ${(bus.segmentProgress.coerceIn(0f, 1f) * 100).toInt()}%"
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PlateBadge(plateOrFleetNo = bus.friendlyPlate, isLocked = isLockedBus)
                if (isLockedBus) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = colors.railContainer
                    ) {
                        Text(
                            text = "我乘坐的车",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onRailContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (bus.isAirConditioned) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = colors.goContainer
                    ) {
                        Text(
                            text = "空调车",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.go,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                CrowdingGauge(capacityLevel = bus.capacityLevel, showLabel = true)
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = statusText,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(14.dp))

            // 遥测指标矩阵（2×2 卡片）
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        TelemetryCell(
                            label = "距目标站",
                            value = when {
                                stopsRemaining == null -> "—"
                                stopsRemaining < 0 -> "已过站"
                                stopsRemaining == 0 && bus.isArrived -> "已到站"
                                else -> "还有 $stopsRemaining 站"
                            },
                            sub = if (stopsRemaining != null && stopsRemaining >= 0) {
                                RouteProjectionMath.formatDistanceText(bus.distanceToTargetMeters)
                            } else {
                                ""
                            },
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryCell(
                            label = "预计到达",
                            value = if (bus.etaSeconds > 0) RouteProjectionMath.formatEtaText(bus.etaSeconds) else "无分钟预测",
                            sub = bus.expectedArrivalTimeText?.takeIf { it.isNotBlank() }?.let { "$it 到站" }.orEmpty(),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        TelemetryCell(
                            label = "实时车速",
                            value = if (bus.speedKmh > 0) "${bus.speedKmh.toInt()} km/h" else "停靠 / 缓行",
                            sub = "站间 ${(bus.segmentProgress.coerceIn(0f, 1f) * 100).toInt()}%",
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryCell(
                            label = "行驶方向",
                            value = formatCompassBearing(bus.bearing).ifBlank { "按线路前行" },
                            sub = if (currentStopName.isNotBlank()) "第 ${bus.order} 站 · $currentStopName" else "",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onFollowThisBus,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Text("单车行程轴", fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = onBoardThisBus,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.rail,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.weight(1.2f).height(46.dp)
                ) {
                    Text(if (isLockedBus) "已锁定此车" else "设为我乘坐的车", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun TelemetryCell(
    label: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )
        if (sub.isNotBlank()) {
            Text(
                text = sub,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
