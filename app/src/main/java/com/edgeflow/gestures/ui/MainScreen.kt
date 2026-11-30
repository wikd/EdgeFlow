package com.edgeflow.gestures.ui

import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.edgeflow.gestures.model.ActionType
import com.edgeflow.gestures.model.AppConfig
import com.edgeflow.gestures.model.EdgeSide
import com.edgeflow.gestures.model.EdgeZoneConfig
import com.edgeflow.gestures.model.GestureAction
import com.edgeflow.gestures.model.GestureType
import com.edgeflow.gestures.model.PieSliceItem
import com.edgeflow.gestures.model.SliderMode
import java.util.UUID
import kotlin.math.roundToInt

private data class InstalledApp(val label: String, val packageName: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    config: AppConfig,
    isServiceRunning: Boolean,
    canWriteSettings: Boolean,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenWriteSettings: () -> Unit,
    onUpdateConfig: ((AppConfig) -> AppConfig) -> Unit,
    onResetDefaults: () -> Unit
) {
    val tabs = listOf("Left Edge", "Right Edge", "Bottom Edge", "Pie Menu", "Global")
    var selectedTab by remember { mutableIntStateOf(0) }

    var editingGesture by remember { mutableStateOf<Pair<EdgeSide, GestureType>?>(null) }
    var editingPieSlice by remember { mutableStateOf<PieSliceItem?>(null) }
    var addingPieSlice by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("EdgeFlow Gestures") }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            PermissionStatusCard(
                isServiceRunning = isServiceRunning,
                canWriteSettings = canWriteSettings,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onOpenWriteSettings = onOpenWriteSettings
            )

            PrimaryScrollableTabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { idx, title ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(title) }
                    )
                }
            }

            when (selectedTab) {
                0 -> EdgeZoneTab(
                    zone = config.leftZone,
                    onUpdateZone = { updated -> onUpdateConfig { it.withZone(updated) } },
                    onPickAction = { gesture -> editingGesture = EdgeSide.LEFT to gesture }
                )
                1 -> EdgeZoneTab(
                    zone = config.rightZone,
                    onUpdateZone = { updated -> onUpdateConfig { it.withZone(updated) } },
                    onPickAction = { gesture -> editingGesture = EdgeSide.RIGHT to gesture }
                )
                2 -> EdgeZoneTab(
                    zone = config.bottomZone,
                    onUpdateZone = { updated -> onUpdateConfig { it.withZone(updated) } },
                    onPickAction = { gesture -> editingGesture = EdgeSide.BOTTOM to gesture }
                )
                3 -> PieMenuTab(
                    slices = config.pieSlices,
                    onEditSlice = { slice -> editingPieSlice = slice },
                    onDeleteSlice = { slice ->
                        onUpdateConfig { cfg ->
                            cfg.copy(pieSlices = cfg.pieSlices.filterNot { it.id == slice.id })
                        }
                    },
                    onAddSlice = { addingPieSlice = true }
                )
                4 -> GlobalSettingsTab(
                    config = config,
                    onUpdateConfig = onUpdateConfig,
                    onResetDefaults = onResetDefaults
                )
            }
        }
    }

    editingGesture?.let { (side, gesture) ->
        ActionPickerDialog(
            title = "${side.displayName} • ${gesture.displayName}",
            onDismiss = { editingGesture = null },
            onSelect = { action ->
                onUpdateConfig { cfg ->
                    val zone = cfg.zoneFor(side)
                    val updatedMap = zone.gestures.toMutableMap().apply {
                        put(gesture, action)
                    }
                    cfg.withZone(zone.copy(gestures = updatedMap))
                }
                editingGesture = null
            }
        )
    }

    editingPieSlice?.let { slice ->
        ActionPickerDialog(
            title = "Edit Pie Slice",
            onDismiss = { editingPieSlice = null },
            onSelect = { action ->
                onUpdateConfig { cfg ->
                    cfg.copy(
                        pieSlices = cfg.pieSlices.map {
                            if (it.id == slice.id) it.copy(action = action) else it
                        }
                    )
                }
                editingPieSlice = null
            }
        )
    }

    if (addingPieSlice) {
        ActionPickerDialog(
            title = "Add Pie Slice",
            onDismiss = { addingPieSlice = false },
            onSelect = { action ->
                if (action.type != ActionType.NONE) {
                    onUpdateConfig { cfg ->
                        val next = PieSliceItem(
                            id = UUID.randomUUID().toString(),
                            action = action
                        )
                        cfg.copy(pieSlices = (cfg.pieSlices + next).take(8))
                    }
                }
                addingPieSlice = false
            }
        )
    }
}

@Composable
private fun PermissionStatusCard(
    isServiceRunning: Boolean,
    canWriteSettings: Boolean,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenWriteSettings: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isServiceRunning) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.errorContainer
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (isServiceRunning) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null
                )
                Text(
                    text = if (isServiceRunning) "EdgeFlow Service Active" else "Accessibility Service Required",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = onOpenAccessibilitySettings) {
                    Text(if (isServiceRunning) "Manage" else "Enable")
                }
            }
            if (!canWriteSettings) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Brightness slider needs Modify System Settings permission.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = onOpenWriteSettings) {
                        Text("Grant")
                    }
                }
            }
        }
    }
}

@Composable
private fun EdgeZoneTab(
    zone: EdgeZoneConfig,
    onUpdateZone: (EdgeZoneConfig) -> Unit,
    onPickAction: (GestureType) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Enable ${zone.side.displayName}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = zone.enabled,
                    onCheckedChange = { onUpdateZone(zone.copy(enabled = it)) }
                )
            }
        }

        item {
            SliderControlRow(
                label = "Zone Thickness",
                valueText = "${zone.thicknessDp} dp",
                value = zone.thicknessDp.toFloat(),
                range = 10f..48f,
                onValueChange = { onUpdateZone(zone.copy(thicknessDp = it.roundToInt())) }
            )
            SliderControlRow(
                label = "Zone Length",
                valueText = "${zone.lengthPercent}%",
                value = zone.lengthPercent.toFloat(),
                range = 20f..100f,
                onValueChange = { onUpdateZone(zone.copy(lengthPercent = it.roundToInt())) }
            )
            SliderControlRow(
                label = "Position Offset",
                valueText = "${zone.offsetPercent}%",
                value = zone.offsetPercent.toFloat(),
                range = 0f..100f,
                onValueChange = { onUpdateZone(zone.copy(offsetPercent = it.roundToInt())) }
            )
            SliderControlRow(
                label = "Visual Indicator Opacity",
                valueText = "${(zone.indicatorOpacity * 100).roundToInt()}%",
                value = zone.indicatorOpacity,
                range = 0f..0.75f,
                onValueChange = { onUpdateZone(zone.copy(indicatorOpacity = it)) }
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Haptic Feedback", modifier = Modifier.weight(1f))
                Switch(
                    checked = zone.hapticEnabled,
                    onCheckedChange = { onUpdateZone(zone.copy(hapticEnabled = it)) }
                )
            }
        }

        item {
            Text(
                text = "Edge Slide Control",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SliderMode.entries.forEach { mode ->
                    FilterChip(
                        selected = zone.sliderMode == mode,
                        onClick = { onUpdateZone(zone.copy(sliderMode = mode)) },
                        label = { Text(mode.displayName) }
                    )
                }
            }
            HorizontalDivider(Modifier.padding(top = 12.dp))
        }

        item {
            Text(
                text = "Gesture Actions",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }

        items(GestureType.entries) { gesture ->
            val currentAction = zone.gestures[gesture] ?: GestureAction(ActionType.NONE)
            ListItem(
                headlineContent = { Text(gesture.displayName) },
                supportingContent = { Text(gesture.description) },
                trailingContent = {
                    Text(
                        text = currentAction.summary(),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                },
                modifier = Modifier.clickable { onPickAction(gesture) }
            )
            HorizontalDivider()
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun PieMenuTab(
    slices: List<PieSliceItem>,
    onEditSlice: (PieSliceItem) -> Unit,
    onDeleteSlice: (PieSliceItem) -> Unit,
    onAddSlice: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Radial Pie Menu", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Assign up to 8 quick actions or apps (${slices.size}/8).",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Button(
                    onClick = onAddSlice,
                    enabled = slices.size < 8
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text("Add")
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        items(slices, key = { it.id }) { slice ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onEditSlice(slice) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = slice.action.summary(),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onDeleteSlice(slice) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove slice")
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalSettingsTab(
    config: AppConfig,
    onUpdateConfig: ((AppConfig) -> AppConfig) -> Unit,
    onResetDefaults: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SliderControlRow(
            label = "Swipe Distance Threshold",
            valueText = "${config.swipeThresholdDp} dp",
            value = config.swipeThresholdDp.toFloat(),
            range = 20f..72f,
            onValueChange = { v -> onUpdateConfig { it.copy(swipeThresholdDp = v.roundToInt()) } }
        )

        SliderControlRow(
            label = "Long Press Delay",
            valueText = "${config.longPressMs} ms",
            value = config.longPressMs.toFloat(),
            range = 250f..750f,
            onValueChange = { v -> onUpdateConfig { it.copy(longPressMs = v.roundToInt()) } }
        )

        SliderControlRow(
            label = "Edge Slider Sensitivity",
            valueText = "${(config.sliderSensitivity * 100).roundToInt()}%",
            value = config.sliderSensitivity,
            range = 0.5f..2.0f,
            onValueChange = { v -> onUpdateConfig { it.copy(sliderSensitivity = v) } }
        )

        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onResetDefaults,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Reset All Settings to Defaults")
        }
    }
}

@Composable
private fun SliderControlRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(valueText, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}

@Composable
private fun ActionPickerDialog(
    title: String,
    onDismiss: () -> Unit,
    onSelect: (GestureAction) -> Unit
) {
    val context = LocalContext.current
    var showAppList by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val installedApps = remember(showAppList) {
        if (!showAppList) emptyList()
        else {
            val pm = context.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
                .map { info ->
                    InstalledApp(
                        label = info.loadLabel(pm).toString(),
                        packageName = info.activityInfo.packageName
                    )
                }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (showAppList) "Select App to Launch" else title) },
        text = {
            if (!showAppList) {
                LazyColumn(modifier = Modifier.height(360.dp)) {
                    items(ActionType.entries) { actionType ->
                        ListItem(
                            headlineContent = { Text(actionType.displayName) },
                            modifier = Modifier.clickable {
                                if (actionType == ActionType.LAUNCH_APP) {
                                    showAppList = true
                                } else {
                                    onSelect(GestureAction(type = actionType))
                                }
                            }
                        )
                    }
                }
            } else {
                Column(modifier = Modifier.height(380.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Search apps") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    val filtered = installedApps.filter {
                        it.label.contains(searchQuery, ignoreCase = true)
                    }
                    LazyColumn {
                        items(filtered, key = { it.packageName }) { app ->
                            ListItem(
                                headlineContent = { Text(app.label) },
                                supportingContent = { Text(app.packageName) },
                                modifier = Modifier.clickable {
                                    onSelect(
                                        GestureAction(
                                            type = ActionType.LAUNCH_APP,
                                            packageName = app.packageName,
                                            appLabel = app.label
                                        )
                                    )
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (showAppList) {
                TextButton(onClick = { showAppList = false }) {
                    Text("Back")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
