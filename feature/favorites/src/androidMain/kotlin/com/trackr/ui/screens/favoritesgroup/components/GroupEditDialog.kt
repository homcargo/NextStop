package com.trackr.ui.screens.favoritesgroup.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.trackr.core.model.CandidateLine
import com.trackr.core.model.FavoriteGroup
import com.trackr.core.model.GroupCategory
import com.trackr.core.model.TransitCity
import com.trackr.core.model.TransitGroup
import com.trackr.core.model.TransitLeg
import com.trackr.ui.icons.TrackrIcons
import java.util.UUID

private data class LegDraft(
    val from: String = "",
    val to: String = "",
    val lines: String = ""
)

/**
 * 新建 / 编辑多段通勤路线弹窗（支持 1 程直达或 2 / 3+ 程动态换乘，自动衔接换乘站）
 */
@Composable
fun GroupEditDialog(
    initialGroup: TransitGroup?,
    favoriteGroups: List<FavoriteGroup> = emptyList(),
    currentCity: TransitCity = TransitCity(cityId = "0532", cityName = "青岛"),
    defaultCustomGroupId: String? = "commute",
    onDismiss: () -> Unit,
    onSave: (TransitGroup) -> Unit
) {
    val initialName = remember(initialGroup) { initialGroup?.name.orEmpty() }
    val initialCategory = remember(initialGroup) { initialGroup?.category ?: GroupCategory.COMMUTE }
    val initialCustomGroupId = remember(initialGroup) {
        initialGroup?.customGroupId ?: if (initialCategory == GroupCategory.COMMUTE) defaultCustomGroupId ?: "commute" else null
    }
    val initialDrafts = remember(initialGroup) {
        val existingLegs = initialGroup?.legs.orEmpty()
        if (existingLegs.isNotEmpty()) {
            existingLegs.map { leg ->
                val names = leg.candidateLines.map { it.lineName }.filter { it.isNotBlank() }
                LegDraft(
                    from = leg.fromStopName,
                    to = leg.toStopName,
                    lines = if (names.isNotEmpty()) names.joinToString(", ") else leg.primaryLine?.lineName.orEmpty()
                )
            }
        } else {
            listOf(LegDraft(), LegDraft())
        }
    }

    var groupName by remember { mutableStateOf(initialName) }
    var selectedCustomGroupId by remember { mutableStateOf(initialCustomGroupId) }
    var legDrafts by remember { mutableStateOf(initialDrafts) }

    val derivedCategory = if (selectedCustomGroupId == "commute") {
        GroupCategory.COMMUTE
    } else {
        initialGroup?.category?.takeIf { it != GroupCategory.COMMUTE } ?: GroupCategory.CUSTOM
    }

    var showDiscardConfirmDialog by remember { mutableStateOf(false) }
    var showValidationError by remember { mutableStateOf(false) }

    val isDirty = groupName != initialName ||
        selectedCustomGroupId != initialCustomGroupId ||
        legDrafts != initialDrafts

    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = isDirty,
        onBackCompleted = { showDiscardConfirmDialog = true }
    )

    val handleDismissRequest = {
        if (isDirty) showDiscardConfirmDialog = true else onDismiss()
    }

    fun parseLineNames(raw: String): List<String> =
        raw.split(Regex("[,，、\\s]+")).map { it.trim() }.filter { it.isNotBlank() }

    val isLineMissing = legDrafts.any { draft ->
        draft.from.isNotBlank() && draft.to.isNotBlank() && parseLineNames(draft.lines).isEmpty()
    }
    val firstLegFilled = legDrafts.firstOrNull()?.let { it.from.isNotBlank() && it.to.isNotBlank() } == true

    AlertDialog(
        onDismissRequest = handleDismissRequest,
        title = {
            Text(
                text = if (initialGroup == null) "新建多段通勤路线" else "编辑通勤路线",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = { Text("路线名称") },
                    placeholder = { Text("例如：早高峰去公司、晚归回家") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                if (favoriteGroups.isNotEmpty()) {
                    Text("所属标签分组", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedCustomGroupId == null,
                            onClick = { selectedCustomGroupId = null },
                            label = { Text("全部（未归组）") }
                        )
                        favoriteGroups.forEach { fg ->
                            FilterChip(
                                selected = selectedCustomGroupId == fg.id,
                                onClick = { selectedCustomGroupId = fg.id },
                                label = { Text(fg.name) }
                            )
                        }
                    }
                }

                legDrafts.forEachIndexed { index, draft ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (index == 0) "第 1 程" else "第 ${index + 1} 程（换乘，可选）",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        if (index >= 1 && legDrafts.size > 1) {
                            IconButton(
                                onClick = { legDrafts = legDrafts.filterIndexed { i, _ -> i != index } },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = TrackrIcons.DeleteOutline,
                                    contentDescription = "删除第 ${index + 1} 程",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = draft.from,
                            onValueChange = { newFrom ->
                                legDrafts = legDrafts.mapIndexed { i, item ->
                                    if (i == index) item.copy(from = newFrom) else item
                                }
                            },
                            label = { Text(if (index == 0) "起点站" else "换乘站") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = draft.to,
                            onValueChange = { newTo ->
                                legDrafts = legDrafts.mapIndexed { i, item ->
                                    when (i) {
                                        index -> item.copy(to = newTo)
                                        index + 1 -> if (item.from.isBlank() || item.from == draft.to) item.copy(from = newTo) else item
                                        else -> item
                                    }
                                }
                            },
                            label = { Text(if (index == legDrafts.lastIndex) "下车/终点站" else "换乘站") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }

                    OutlinedTextField(
                        value = draft.lines,
                        onValueChange = { newLines ->
                            legDrafts = legDrafts.mapIndexed { i, item ->
                                if (i == index) item.copy(lines = newLines) else item
                            }
                        },
                        label = { Text("乘坐线路（如 1路）") },
                        placeholder = { Text("多条同达线路用逗号隔开，如 1路, 5路") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }

                if (legDrafts.size < 4) {
                    OutlinedButton(
                        onClick = {
                            val prevTo = legDrafts.lastOrNull()?.to.orEmpty()
                            legDrafts = legDrafts + LegDraft(from = prevTo)
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(TrackrIcons.Plus, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("添加换乘段（第 ${legDrafts.size + 1} 程）")
                    }
                }

                if (showValidationError && isLineMissing) {
                    Text(
                        text = "请填写每段行程的乘坐线路（多条线路用逗号分隔）",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isLineMissing) {
                        showValidationError = true
                        return@Button
                    }

                    val existingLegs = initialGroup?.legs.orEmpty()
                    val builtLegs = mutableListOf<TransitLeg>()
                    legDrafts.forEachIndexed { idx, draft ->
                        if (draft.from.isNotBlank() && draft.to.isNotBlank()) {
                            val parsedLines = parseLineNames(draft.lines)
                            val existingLeg = existingLegs.getOrNull(idx)
                            val existingByName = existingLeg?.candidateLines.orEmpty().associateBy { it.lineName }
                            val candidates = parsedLines.mapIndexed { lineIdx, name ->
                                val existing = existingByName[name]
                                CandidateLine(
                                    cityId = existing?.cityId ?: existingLeg?.primaryLine?.cityId ?: currentCity.cityId,
                                    cityName = existing?.cityName ?: existingLeg?.primaryLine?.cityName ?: currentCity.cityName,
                                    lineId = existing?.lineId ?: "line_${idx + 1}_${lineIdx}_${UUID.randomUUID().toString().take(6)}",
                                    lineName = name,
                                    fromStopOrder = existing?.fromStopOrder ?: 0,
                                    toStopOrder = existing?.toStopOrder ?: 0
                                )
                            }
                            if (candidates.isNotEmpty()) {
                                builtLegs.add(
                                    TransitLeg(
                                        legIndex = builtLegs.size,
                                        fromStopName = draft.from.trim(),
                                        toStopName = draft.to.trim(),
                                        candidateLines = candidates,
                                        walkingDistanceMeters = if (builtLegs.isEmpty()) 0 else 60
                                    )
                                )
                            }
                        }
                    }

                    val firstOrigin = builtLegs.firstOrNull()?.fromStopName ?: legDrafts.firstOrNull()?.from.orEmpty()
                    val lastDest = builtLegs.lastOrNull()?.toStopName ?: legDrafts.firstOrNull()?.to.orEmpty()
                    val finalName = groupName.trim().ifEmpty { "$firstOrigin ➔ $lastDest" }

                    val updated = initialGroup?.copy(
                        name = finalName,
                        category = derivedCategory,
                        customGroupId = selectedCustomGroupId,
                        legs = if (builtLegs.isNotEmpty()) builtLegs else initialGroup.legs,
                        updatedAt = System.currentTimeMillis()
                    ) ?: TransitGroup(
                        id = UUID.randomUUID().toString(),
                        name = finalName,
                        category = derivedCategory,
                        customGroupId = selectedCustomGroupId,
                        legs = builtLegs
                    )
                    onSave(updated)
                },
                enabled = firstLegFilled
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = handleDismissRequest) {
                Text("取消")
            }
        }
    )

    if (showDiscardConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirmDialog = false },
            title = { Text("放弃未保存的修改？") },
            text = { Text("当前表单已有编辑内容，退出后所作修改将不会保存。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirmDialog = false
                        onDismiss()
                    }
                ) {
                    Text("放弃修改", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirmDialog = false }) {
                    Text("继续编辑")
                }
            }
        )
    }
}
