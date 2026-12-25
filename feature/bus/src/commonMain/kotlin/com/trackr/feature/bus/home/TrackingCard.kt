package com.trackr.feature.bus.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.designsystem.theme.eta
import com.trackr.ui.components.arrival.ArrivalTrailing
import com.trackr.ui.components.arrival.LineBadge

/**
 * 通勤中枢追踪卡（v4「站牌仪表台」）：
 * - 候车中：晴空钴蓝（#1664D8）
 * - 乘车中（已锁车 / 下车提醒）：搪瓷钴蓝（#1C4D8C）
 * - 即将进站 / 已到站：信号朱红（#D84315）
 */
@Composable
internal fun TrackingCard(
    card: TrackingCardUi,
    onOpen: () -> Unit,
    onConfirmBoarded: () -> Unit,
    onStop: () -> Unit
) {
    val dimens = TrackrTheme.dimens
    val colors = TrackrTheme.colors
    var showFolded by rememberSaveable { mutableStateOf(false) }

    val containerColor = when {
        card.isArrived -> colors.alert
        card.isOnBoard -> colors.rail
        else -> colors.go
    }
    val onContainerColor = Color.White

    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        contentColor = onContainerColor,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dimens.screenPadding)
            .testTag(BusHomeTags.TRACKING_CARD)
    ) {
        Column(
            modifier = Modifier.padding(
                start = dimens.cardPadding,
                end = dimens.spaceS,
                top = dimens.spaceM,
                bottom = dimens.spaceM
            )
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = onContainerColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onStop,
                    modifier = Modifier.testTag(BusHomeTags.STOP_TRACKING)
                ) {
                    Text(
                        text = if (card.isOnBoard) "已下车" else "结束",
                        color = onContainerColor.copy(alpha = 0.92f),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Column(modifier = Modifier.padding(end = dimens.spaceS)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = card.arrival.big,
                        style = MaterialTheme.typography.eta,
                        color = onContainerColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (card.alertRuleLabel.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = onContainerColor.copy(alpha = 0.18f),
                            modifier = Modifier.padding(bottom = 6.dp)
                        ) {
                            Text(
                                text = card.alertRuleLabel,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = onContainerColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                if (card.detail.isNotBlank()) {
                    Text(
                        text = card.detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = onContainerColor.copy(alpha = 0.90f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (card.plateOrFleetNo.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = onContainerColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = if (card.isOnBoard) "已锁 ${card.plateOrFleetNo}" else card.plateOrFleetNo,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = onContainerColor,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }

                if (card.canConfirmBoarded && card.otherLines.isEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    FilledTonalButton(
                        onClick = onConfirmBoarded,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = onContainerColor,
                            contentColor = containerColor
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = "我上车了 · 开启下车提醒", fontWeight = FontWeight.Bold)
                    }
                } else if (card.canConfirmBoarded) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        onClick = onConfirmBoarded,
                        shape = RoundedCornerShape(8.dp),
                        color = onContainerColor,
                        contentColor = containerColor
                    ) {
                        Text(
                            text = "我上车了",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                card.otherLines.forEach { line -> WatchLineRow(line, onContainerColor) }
                if (card.foldedLines.isNotEmpty()) {
                    if (showFolded) {
                        card.foldedLines.forEach { line -> WatchLineRow(line, onContainerColor) }
                    } else {
                        TextButton(
                            onClick = { showFolded = true },
                            modifier = Modifier.testTag(BusHomeTags.WATCH_MORE)
                        ) {
                            Text(
                                text = "还有 ${card.foldedLines.size} 条",
                                color = onContainerColor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchLineRow(line: WatchLineUi, tint: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = tint.copy(alpha = 0.14f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LineBadge(name = line.lineName)
            Spacer(modifier = Modifier.width(8.dp).weight(1f))
            Text(
                text = line.arrival.big,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = tint
            )
            if (line.arrival.small.isNotBlank()) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = line.arrival.small,
                    style = MaterialTheme.typography.bodySmall,
                    color = tint.copy(alpha = 0.85f)
                )
            }
        }
    }
}
