package com.trackr.ui.components.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.component.TrackrBottomSheet
import com.trackr.core.model.EngineMode
import com.trackr.core.model.TransitCity
import com.trackr.ui.icons.TrackrIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OptionsSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    TrackrBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) { Icon(TrackrIcons.Close, "关闭") }
            }
            Column(modifier = Modifier.selectableGroup(), content = content)
        }
    }
}

@Composable
fun OptionRow(label: String, selected: Boolean, description: String? = null, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        RadioButton(selected = selected, onClick = null)
    }
}

/** 首页与设置共用数据源列表，首页额外说明当前城市的可用性。 */
@Composable
fun DataSourcePickerSheet(
    currentMode: EngineMode,
    onSelect: (EngineMode) -> Unit,
    onDismiss: () -> Unit,
    currentCity: TransitCity? = null
) {
    OptionsSheet("选择数据源", onDismiss) {
        EngineMode.entries.forEach { mode ->
            val summary = when (mode) {
                EngineMode.CHELAILE -> "实时到站、拥挤度和发车时刻"
                EngineMode.MYGOLBS -> "发车时刻和多站台查询"
                EngineMode.SMARTBUS -> "车辆位置、线路轨迹和城市公告"
            }
            val availability = currentCity?.let { city ->
                val supported = when (mode) {
                    EngineMode.CHELAILE -> city.cityId.isNotBlank()
                    EngineMode.MYGOLBS -> !city.mygolbsCityCode.isNullOrBlank()
                    EngineMode.SMARTBUS -> !city.smartbusCityCode.isNullOrBlank()
                }
                if (supported) "支持" + city.cityName else "切换后可选城市"
            }
            OptionRow(
                label = mode.displayName,
                selected = mode == currentMode,
                description = if (availability == null) summary else availability + "，" + summary,
                onClick = { onSelect(mode) }
            )
        }
    }
}
