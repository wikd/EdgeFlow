package com.edgeflow.gestures.ui

import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.edgeflow.gestures.model.ActionType
import com.edgeflow.gestures.model.AppConfig
import com.edgeflow.gestures.model.EdgeSide
import com.edgeflow.gestures.model.EdgeZoneConfig
import com.edgeflow.gestures.model.GestureAction
import com.edgeflow.gestures.model.GestureType
import com.edgeflow.gestures.model.PieSliceItem
import com.edgeflow.gestures.model.SliderMode
import com.edgeflow.gestures.ui.theme.ActiveGreen
import com.edgeflow.gestures.ui.theme.AmoledBlack
import com.edgeflow.gestures.ui.theme.BorderSlate
import com.edgeflow.gestures.ui.theme.CardSlate
import com.edgeflow.gestures.ui.theme.ElectricBlue
import com.edgeflow.gestures.ui.theme.ElectricBlueContainer
import com.edgeflow.gestures.ui.theme.MutedText
import com.edgeflow.gestures.ui.theme.PillSlate
import java.util.UUID
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private data class InstalledApp(val label: String, val packageName: String)

private val orderedGestures = listOf(
    GestureType.SWIPE_IN,
    GestureType.SWIPE_UP,
    GestureType.SWIPE_DOWN,
    GestureType.TAP,
    GestureType.DOUBLE_TAP,
    GestureType.LONG_PRESS,
    GestureType.SWIPE_HOLD
)

private fun gestureLabelFor(side: EdgeSide, gesture: GestureType): String {
    if (gesture == GestureType.SWIPE_IN) {
        return when (side) {
            EdgeSide.RIGHT -> "Swipe Left"
            EdgeSide.LEFT -> "Swipe Right"
            EdgeSide.BOTTOM -> "Swipe Up (Inward)"
        }
    }
    return gesture.displayName
}

private fun iconForAction(type: ActionType): ImageVector = when (type) {
    ActionType.BACK -> Icons.Default.ArrowBack
    ActionType.HOME -> Icons.Default.Home
    ActionType.RECENTS -> Icons.Default.List
    ActionType.PREVIOUS_APP -> Icons.Default.Refresh
    ActionType.NOTIFICATIONS -> Icons.Default.Notifications
    ActionType.QUICK_SETTINGS -> Icons.Default.Settings
    ActionType.LOCK_SCREEN -> Icons.Default.Lock
    ActionType.POWER_DIALOG -> Icons.Default.Warning
    ActionType.SPLIT_SCREEN -> Icons.Default.Menu
    ActionType.TOGGLE_FLASHLIGHT -> Icons.Default.PlayArrow
    ActionType.OPEN_PIE_MENU -> Icons.Default.Add
    else -> Icons.Default.Clear
}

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
    var navTab by remember { mutableIntStateOf(0) }
    var selectedEdge by remember { mutableStateOf(EdgeSide.RIGHT) }

    var editingGesture by remember { mutableStateOf<Pair<EdgeSide, GestureType>?>(null) }
    var editingPieSlice by remember { mutableStateOf<PieSliceItem?>(null) }
    var renamingPieSlice by remember { mutableStateOf<PieSliceItem?>(null) }
    var addingPieSlice by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = AmoledBlack,
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xFF0A0D12),
                tonalElevation = 0.dp
            ) {
                val navColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = ElectricBlue,
                    selectedTextColor = ElectricBlue,
                    indicatorColor = ElectricBlueContainer,
                    unselectedIconColor = MutedText,
                    unselectedTextColor = MutedText
                )
                NavigationBarItem(
                    selected = navTab == 0,
                    onClick = { navTab = 0 },
                    icon = { Icon(Icons.Default.Menu, contentDescription = null) },
                    label = { Text("Edges") },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = navTab == 1,
                    onClick = { navTab = 1 },
                    icon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                    label = { Text("Pie") },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = navTab == 2,
                    onClick = { navTab = 2 },
                    icon = { Icon(Icons.Default.List, contentDescription = null) },
                    label = { Text("Sliders") },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = navTab == 3,
                    onClick = { navTab = 3 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("Global") },
                    colors = navColors
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AmoledBlack)
                .padding(innerPadding)
        ) {
            HeaderBar(
                navTab = navTab,
                isServiceRunning = isServiceRunning,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings
            )

            when (navTab) {
                0 -> EdgesScreen(
                    config = config,
                    selectedEdge = selectedEdge,
                    onSelectEdge = { selectedEdge = it },
                    onUpdateZone = { updated -> onUpdateConfig { it.withZone(updated) } },
                    onPickAction = { gesture -> editingGesture = selectedEdge to gesture },
                    onOpenPieDesigner = { navTab = 1 }
                )
                1 -> PieDesignerScreen(
                    config = config,
                    onUpdateConfig = onUpdateConfig,
                    onEditSlice = { editingPieSlice = it },
                    onRenameSlice = { renamingPieSlice = it },
                    onMoveSlice = { fromIdx, toIdx ->
                        onUpdateConfig { cfg ->
                            val list = cfg.pieSlices.toMutableList()
                            if (fromIdx in list.indices && toIdx in list.indices) {
                                val item = list.removeAt(fromIdx)
                                list.add(toIdx, item)
                            }
                            cfg.copy(pieSlices = list)
                        }
                    },
                    onDeleteSlice = { slice ->
                        onUpdateConfig { cfg ->
                            cfg.copy(pieSlices = cfg.pieSlices.filterNot { it.id == slice.id })
                        }
                    },
                    onAddSlice = { addingPieSlice = true }
                )
                2 -> SlidersScreen(
                    config = config,
                    canWriteSettings = canWriteSettings,
                    onOpenWriteSettings = onOpenWriteSettings,
                    onUpdateConfig = onUpdateConfig
                )
                3 -> GlobalScreen(
                    config = config,
                    onUpdateConfig = onUpdateConfig,
                    onResetDefaults = onResetDefaults
                )
            }
        }
    }

    editingGesture?.let { (side, gesture) ->
        ActionPickerDialog(
            title = "${side.displayName} • ${gestureLabelFor(side, gesture)}",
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
            title = "Edit Pie Item",
            onDismiss = { editingPieSlice = null },
            onSelect = { action ->
                onUpdateConfig { cfg ->
                    cfg.copy(
                        pieSlices = cfg.pieSlices.map {
                            if (it.id == slice.id) it.copy(action = action, customLabel = null) else it
                        }
                    )
                }
                editingPieSlice = null
            }
        )
    }

    renamingPieSlice?.let { slice ->
        RenameSliceDialog(
            currentLabel = slice.customLabel ?: slice.displayLabel(),
            onDismiss = { renamingPieSlice = null },
            onSave = { newLabel ->
                onUpdateConfig { cfg ->
                    cfg.copy(
                        pieSlices = cfg.pieSlices.map {
                            if (it.id == slice.id) it.copy(customLabel = newLabel.ifBlank { null }) else it
                        }
                    )
                }
                renamingPieSlice = null
            }
        )
    }

    if (addingPieSlice) {
        ActionPickerDialog(
            title = "Add Pie Item",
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
private fun HeaderBar(
    navTab: Int,
    isServiceRunning: Boolean,
    onOpenAccessibilitySettings: () -> Unit
) {
    val firstWord = when (navTab) {
        1 -> "Pie Menu "
        2 -> "Edge "
        3 -> "Global "
        else -> "EdgeFlow "
    }
    val secondWord = when (navTab) {
        1 -> "Designer"
        2 -> "Sliders"
        3 -> "Settings"
        else -> "Pro"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = ElectricBlue, fontWeight = FontWeight.Bold)) {
                    append(firstWord)
                }
                withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) {
                    append(secondWord)
                }
            },
            fontSize = 23.sp,
            modifier = Modifier.weight(1f)
        )

        Surface(
            shape = CircleShape,
            color = if (isServiceRunning) Color(0xFF0E291A) else Color(0xFF3B1518),
            border = BorderStroke(
                1.dp,
                if (isServiceRunning) ActiveGreen.copy(alpha = 0.5f) else Color(0xFFEF4444).copy(alpha = 0.6f)
            ),
            modifier = Modifier.clickable { onOpenAccessibilitySettings() }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (isServiceRunning) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (isServiceRunning) ActiveGreen else Color(0xFFFCA5A5),
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (isServiceRunning) "Active" else "Enable Service",
                    color = if (isServiceRunning) ActiveGreen else Color(0xFFFCA5A5),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun EdgesScreen(
    config: AppConfig,
    selectedEdge: EdgeSide,
    onSelectEdge: (EdgeSide) -> Unit,
    onUpdateZone: (EdgeZoneConfig) -> Unit,
    onPickAction: (GestureType) -> Unit,
    onOpenPieDesigner: () -> Unit
) {
    val zone = config.zoneFor(selectedEdge)
    val hasPieAction = zone.gestures.values.any { it.type == ActionType.OPEN_PIE_MENU }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(50),
                color = CardSlate,
                border = BorderStroke(1.dp, BorderSlate),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(4.dp)) {
                    listOf(EdgeSide.RIGHT, EdgeSide.LEFT, EdgeSide.BOTTOM).forEach { side ->
                        val active = side == selectedEdge
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(if (active) ElectricBlueContainer else Color.Transparent)
                                .clickable { onSelectEdge(side) }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = side.displayName.removeSuffix(" Edge"),
                                color = if (active) ElectricBlue else MutedText,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CardSlate,
                border = BorderStroke(1.dp, BorderSlate),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${zone.side.displayName} Zone",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = if (zone.enabled) "${zone.thicknessDp}dp • ${zone.lengthPercent}% length" else "Disabled",
                                color = MutedText,
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = zone.enabled,
                            onCheckedChange = { onUpdateZone(zone.copy(enabled = it)) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = AmoledBlack,
                                checkedTrackColor = ElectricBlue
                            )
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    EdgeZonePreview(zone = zone)
                    Spacer(Modifier.height(12.dp))

                    AmoledSlider(
                        label = "Thickness",
                        valueText = "${zone.thicknessDp} dp",
                        value = zone.thicknessDp.toFloat(),
                        range = 10f..48f,
                        onValueChange = { onUpdateZone(zone.copy(thicknessDp = it.roundToInt())) }
                    )
                    AmoledSlider(
                        label = "Length",
                        valueText = "${zone.lengthPercent}%",
                        value = zone.lengthPercent.toFloat(),
                        range = 20f..100f,
                        onValueChange = { onUpdateZone(zone.copy(lengthPercent = it.roundToInt())) }
                    )
                    AmoledSlider(
                        label = "Position",
                        valueText = "${zone.offsetPercent}%",
                        value = zone.offsetPercent.toFloat(),
                        range = 0f..100f,
                        onValueChange = { onUpdateZone(zone.copy(offsetPercent = it.roundToInt())) }
                    )
                    AmoledSlider(
                        label = "Handle Opacity",
                        valueText = "${(zone.indicatorOpacity * 100).roundToInt()}%",
                        value = zone.indicatorOpacity,
                        range = 0f..0.75f,
                        onValueChange = { onUpdateZone(zone.copy(indicatorOpacity = it)) }
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Haptic Feedback", color = Color.White, modifier = Modifier.weight(1f))
                        Switch(
                            checked = zone.hapticEnabled,
                            onCheckedChange = { onUpdateZone(zone.copy(hapticEnabled = it)) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = AmoledBlack,
                                checkedTrackColor = ElectricBlue
                            )
                        )
                    }
                }
            }
        }

        if (hasPieAction) {
            item {
                OutlinedButton(
                    onClick = onOpenPieDesigner,
                    border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Manage Pie Menu Items", color = ElectricBlue)
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CardSlate,
                border = BorderStroke(1.dp, BorderSlate),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Swipe & Gesture Actions",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    )
                    orderedGestures.forEach { gesture ->
                        val action = zone.gestures[gesture] ?: GestureAction(ActionType.NONE)
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = PillSlate,
                            border = BorderStroke(1.dp, BorderSlate),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPickAction(gesture) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = gestureLabelFor(zone.side, gesture),
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = action.summary(),
                                    color = if (action.type == ActionType.NONE) MutedText else ElectricBlue,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun EdgeZonePreview(zone: EdgeZoneConfig) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF090C11))
            .border(1.dp, BorderSlate, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(width = 76.dp, height = 100.dp)) {
            drawRoundRect(
                color = Color(0xFF1E2634),
                cornerRadius = CornerRadius(12f, 12f),
                style = Stroke(width = 3f)
            )
            if (zone.enabled) {
                val color = ElectricBlue.copy(alpha = (zone.indicatorOpacity + 0.35f).coerceIn(0.35f, 1f))
                val thick = (zone.thicknessDp / 48f) * 14f + 4f
                when (zone.side) {
                    EdgeSide.RIGHT -> {
                        val h = size.height * (zone.lengthPercent / 100f)
                        val y = (size.height - h) * (zone.offsetPercent / 100f)
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(size.width - thick, y),
                            size = Size(thick, h),
                            cornerRadius = CornerRadius(6f, 6f)
                        )
                    }
                    EdgeSide.LEFT -> {
                        val h = size.height * (zone.lengthPercent / 100f)
                        val y = (size.height - h) * (zone.offsetPercent / 100f)
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(0f, y),
                            size = Size(thick, h),
                            cornerRadius = CornerRadius(6f, 6f)
                        )
                    }
                    EdgeSide.BOTTOM -> {
                        val w = size.width * (zone.lengthPercent / 100f)
                        val x = (size.width - w) * (zone.offsetPercent / 100f)
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(x, size.height - thick),
                            size = Size(w, thick),
                            cornerRadius = CornerRadius(6f, 6f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PieDesignerScreen(
    config: AppConfig,
    onUpdateConfig: ((AppConfig) -> AppConfig) -> Unit,
    onEditSlice: (PieSliceItem) -> Unit,
    onRenameSlice: (PieSliceItem) -> Unit,
    onMoveSlice: (Int, Int) -> Unit,
    onDeleteSlice: (PieSliceItem) -> Unit,
    onAddSlice: () -> Unit
) {
    val slices = config.pieSlices
    val innerSlices = slices.take(3)
    val outerSlices = slices.drop(3)
    var previewSelectedIndex by remember { mutableIntStateOf(if (slices.size > 4) 4 else 0) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CardSlate,
                border = BorderStroke(1.dp, BorderSlate),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Interactive Pie Preview",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Tap any slice to edit",
                            color = MutedText,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    InteractivePiePreview(
                        slices = slices,
                        pieScale = config.pieScale,
                        showLabels = config.pieShowLabels,
                        selectedIndex = previewSelectedIndex,
                        onSelectIndex = { idx ->
                            previewSelectedIndex = idx
                            if (idx in slices.indices) {
                                onEditSlice(slices[idx])
                            }
                        }
                    )
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CardSlate,
                border = BorderStroke(1.dp, BorderSlate),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Pie Size & Labels",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    AmoledSlider(
                        label = "Pie Scale",
                        valueText = "${(config.pieScale * 100).roundToInt()}%",
                        value = config.pieScale,
                        range = 0.75f..1.35f,
                        onValueChange = { scale -> onUpdateConfig { it.copy(pieScale = scale) } }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Show Slice Labels", color = Color.White, modifier = Modifier.weight(1f))
                        Switch(
                            checked = config.pieShowLabels,
                            onCheckedChange = { show -> onUpdateConfig { it.copy(pieShowLabels = show) } },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = AmoledBlack,
                                checkedTrackColor = ElectricBlue
                            )
                        )
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CardSlate,
                border = BorderStroke(1.dp, BorderSlate),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Inner Ring (Core ${innerSlices.size}/3)",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    innerSlices.forEachIndexed { idx, slice ->
                        PieSlicePillRow(
                            slice = slice,
                            canMoveUp = idx > 0,
                            canMoveDown = idx < slices.lastIndex,
                            onEdit = { onEditSlice(slice) },
                            onRename = { onRenameSlice(slice) },
                            onMoveUp = { onMoveSlice(idx, idx - 1) },
                            onMoveDown = { onMoveSlice(idx, idx + 1) },
                            onDelete = { onDeleteSlice(slice) }
                        )
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CardSlate,
                border = BorderStroke(1.dp, BorderSlate),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Outer Ring (${outerSlices.size}/5 Shortcuts)",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = onAddSlice,
                            enabled = slices.size < 8,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElectricBlue,
                                contentColor = AmoledBlack
                            ),
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (outerSlices.isEmpty()) {
                        Text(
                            text = "Tap Add to place shortcuts on the outer ring.",
                            color = MutedText,
                            fontSize = 13.sp
                        )
                    } else {
                        outerSlices.forEachIndexed { offsetIdx, slice ->
                            val realIdx = 3 + offsetIdx
                            PieSlicePillRow(
                                slice = slice,
                                canMoveUp = realIdx > 0,
                                canMoveDown = realIdx < slices.lastIndex,
                                onEdit = { onEditSlice(slice) },
                                onRename = { onRenameSlice(slice) },
                                onMoveUp = { onMoveSlice(realIdx, realIdx - 1) },
                                onMoveDown = { onMoveSlice(realIdx, realIdx + 1) },
                                onDelete = { onDeleteSlice(slice) }
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun InteractivePiePreview(
    slices: List<PieSliceItem>,
    pieScale: Float,
    showLabels: Boolean,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(280.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF090C11))
            .pointerInput(slices, pieScale) {
                detectTapGestures { offset ->
                    if (slices.isEmpty()) return@detectTapGestures
                    val cx = size.width - 14f
                    val cy = size.height / 2f
                    val maxR = size.height * 0.47f
                    val outerR = (size.height * 0.40f * (pieScale.coerceIn(0.75f, 1.35f) / 1.15f))
                        .coerceAtMost(maxR)
                    val innerR = outerR * 0.59f
                    val deadR = outerR * 0.19f

                    val dx = offset.x - cx
                    val dy = offset.y - cy
                    val dist = hypot(dx, dy)
                    if (dist < deadR || dist > outerR * 1.15f) return@detectTapGestures

                    val rawDeg = atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI
                    val rel = ((rawDeg - 90.0) + 720.0) % 360.0
                    if (rel > 180.0) return@detectTapGestures

                    val innerCount = if (slices.size <= 3) slices.size else 3
                    val outerCount = (slices.size - innerCount).coerceAtLeast(0)
                    val chosen = if (dist <= innerR || outerCount == 0) {
                        val sweep = 180.0 / innerCount
                        (rel / sweep).toInt().coerceIn(0, innerCount - 1)
                    } else {
                        val sweep = 180.0 / outerCount
                        innerCount + (rel / sweep).toInt().coerceIn(0, outerCount - 1)
                    }
                    onSelectIndex(chosen)
                }
            }
    ) {
        val cx = size.width - 14f
        val cy = size.height / 2f
        val maxR = size.height * 0.47f
        val outerR = (size.height * 0.40f * (pieScale.coerceIn(0.75f, 1.35f) / 1.15f))
            .coerceAtMost(maxR)
        val innerR = outerR * 0.59f
        val deadR = outerR * 0.19f

        val total = slices.size
        val innerCount = if (total <= 3) total else 3
        val outerCount = (total - innerCount).coerceAtLeast(0)

        if (outerCount > 0) {
            val sweep = 180f / outerCount
            for (j in 0 until outerCount) {
                val idx = innerCount + j
                val start = 90f + j * sweep
                val isSel = idx == selectedIndex
                drawArc(
                    color = if (isSel) ElectricBlue.copy(alpha = 0.9f) else Color(0xFF1A2230),
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = true,
                    topLeft = Offset(cx - outerR, cy - outerR),
                    size = Size(outerR * 2, outerR * 2)
                )
                drawArc(
                    color = Color(0xFF475569),
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = true,
                    topLeft = Offset(cx - outerR, cy - outerR),
                    size = Size(outerR * 2, outerR * 2),
                    style = Stroke(width = 2f)
                )
                if (showLabels) {
                    val midRad = Math.toRadians((start + sweep / 2f).toDouble())
                    val dist = (innerR + outerR) * 0.52f
                    val tx = cx + (cos(midRad) * dist).toFloat()
                    val ty = cy + (sin(midRad) * dist).toFloat() + 8f
                    val label = slices[idx].displayLabel().take(9)
                    drawContext.canvas.nativeCanvas.drawText(
                        label,
                        tx,
                        ty,
                        android.graphics.Paint().apply {
                            color = if (isSel) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                            textAlign = android.graphics.Paint.Align.CENTER
                            textSize = 26f
                            isAntiAlias = true
                        }
                    )
                }
            }
        }

        if (innerCount > 0) {
            val sweep = 180f / innerCount
            for (i in 0 until innerCount) {
                val start = 90f + i * sweep
                val isSel = i == selectedIndex
                drawArc(
                    color = if (isSel) ElectricBlue.copy(alpha = 0.9f) else Color(0xFF232C3D),
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = true,
                    topLeft = Offset(cx - innerR, cy - innerR),
                    size = Size(innerR * 2, innerR * 2)
                )
                drawArc(
                    color = Color(0xFF475569),
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = true,
                    topLeft = Offset(cx - innerR, cy - innerR),
                    size = Size(innerR * 2, innerR * 2),
                    style = Stroke(width = 2f)
                )
                if (showLabels) {
                    val midRad = Math.toRadians((start + sweep / 2f).toDouble())
                    val dist = (deadR + innerR) * 0.55f
                    val tx = cx + (cos(midRad) * dist).toFloat()
                    val ty = cy + (sin(midRad) * dist).toFloat() + 8f
                    val label = slices[i].displayLabel().take(8)
                    drawContext.canvas.nativeCanvas.drawText(
                        label,
                        tx,
                        ty,
                        android.graphics.Paint().apply {
                            color = if (isSel) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                            textAlign = android.graphics.Paint.Align.CENTER
                            textSize = 26f
                            isAntiAlias = true
                        }
                    )
                }
            }
        }

        drawCircle(color = AmoledBlack, radius = deadR, center = Offset(cx, cy))
        drawCircle(color = Color(0xFF475569), radius = deadR, center = Offset(cx, cy), style = Stroke(width = 2f))
    }
}

@Composable
private fun PieSlicePillRow(
    slice: PieSliceItem,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = PillSlate,
        border = BorderStroke(1.dp, BorderSlate),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onEdit() }
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = slice.displayLabel(),
                    color = ElectricBlue,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp
                )
                if (!slice.customLabel.isNullOrBlank()) {
                    Text(
                        text = slice.action.summary(),
                        color = MutedText,
                        fontSize = 11.sp
                    )
                }
            }
            IconButton(onClick = onRename) {
                Icon(Icons.Default.Edit, contentDescription = "Rename", tint = MutedText, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                Icon(
                    Icons.Default.KeyboardArrowUp,
                    contentDescription = "Move up",
                    tint = if (canMoveUp) Color.White else BorderSlate
                )
            }
            IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    contentDescription = "Move down",
                    tint = if (canMoveDown) Color.White else BorderSlate
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MutedText, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun RenameSliceDialog(
    currentLabel: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var text by remember { mutableStateOf(currentLabel) }
    AlertDialog(
        containerColor = CardSlate,
        onDismissRequest = onDismiss,
        title = { Text("Custom Slice Label", color = Color.White) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= 14) text = it },
                label = { Text("Short label (blank for default)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }) {
                Text("Save", color = ElectricBlue)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MutedText)
            }
        }
    )
}

@Composable
private fun SlidersScreen(
    config: AppConfig,
    canWriteSettings: Boolean,
    onOpenWriteSettings: () -> Unit,
    onUpdateConfig: ((AppConfig) -> AppConfig) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!canWriteSettings) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = CardSlate,
                    border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Grant Modify System Settings for Brightness slider",
                            color = Color.White,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = onOpenWriteSettings,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElectricBlue,
                                contentColor = AmoledBlack
                            ),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text("Grant")
                        }
                    }
                }
            }
        }

        items(listOf(EdgeSide.RIGHT, EdgeSide.LEFT, EdgeSide.BOTTOM)) { side ->
            val zone = config.zoneFor(side)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CardSlate,
                border = BorderStroke(1.dp, BorderSlate),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "${side.displayName} Slide Control",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SliderMode.entries.forEach { mode ->
                            FilterChip(
                                selected = zone.sliderMode == mode,
                                onClick = {
                                    onUpdateConfig { it.withZone(zone.copy(sliderMode = mode)) }
                                },
                                label = { Text(mode.displayName, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricBlueContainer,
                                    selectedLabelColor = ElectricBlue
                                )
                            )
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CardSlate,
                border = BorderStroke(1.dp, BorderSlate),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    AmoledSlider(
                        label = "Edge Slider Sensitivity",
                        valueText = "${(config.sliderSensitivity * 100).roundToInt()}%",
                        value = config.sliderSensitivity,
                        range = 0.5f..2.0f,
                        onValueChange = { v -> onUpdateConfig { it.copy(sliderSensitivity = v) } }
                    )
                }
            }
        }
    }
}

@Composable
private fun GlobalScreen(
    config: AppConfig,
    onUpdateConfig: ((AppConfig) -> AppConfig) -> Unit,
    onResetDefaults: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CardSlate,
            border = BorderStroke(1.dp, BorderSlate),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                AmoledSlider(
                    label = "Swipe Distance Threshold",
                    valueText = "${config.swipeThresholdDp} dp",
                    value = config.swipeThresholdDp.toFloat(),
                    range = 16f..64f,
                    onValueChange = { v -> onUpdateConfig { it.copy(swipeThresholdDp = v.roundToInt()) } }
                )
                AmoledSlider(
                    label = "Long Press Delay",
                    valueText = "${config.longPressMs} ms",
                    value = config.longPressMs.toFloat(),
                    range = 200f..700f,
                    onValueChange = { v -> onUpdateConfig { it.copy(longPressMs = v.roundToInt()) } }
                )
            }
        }

        OutlinedButton(
            onClick = onResetDefaults,
            border = BorderStroke(1.dp, BorderSlate),
            shape = RoundedCornerShape(50),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Reset All Settings to Defaults", color = Color(0xFFFCA5A5))
        }
    }
}

@Composable
private fun AmoledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(label, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(valueText, color = ElectricBlue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = ElectricBlue,
                activeTrackColor = ElectricBlue,
                inactiveTrackColor = PillSlate
            )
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
    var searchQuery by remember { mutableStateOf("") }

    val quickActions = remember {
        ActionType.entries.filter { it != ActionType.LAUNCH_APP && it != ActionType.NONE }
    }

    val installedApps = remember {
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

    val filteredActions = remember(searchQuery) {
        if (searchQuery.isBlank()) quickActions
        else quickActions.filter { it.displayName.contains(searchQuery, ignoreCase = true) }
    }
    val actionPairs = remember(filteredActions) { filteredActions.chunked(2) }

    val filteredApps = remember(searchQuery, installedApps) {
        if (searchQuery.isBlank()) installedApps
        else installedApps.filter {
            it.label.contains(searchQuery, ignoreCase = true) ||
                it.packageName.contains(searchQuery, ignoreCase = true)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = CardSlate,
            border = BorderStroke(1.dp, BorderSlate),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 620.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { onSelect(GestureAction(ActionType.NONE)) }) {
                        Text("Clear", color = Color(0xFFFCA5A5), fontSize = 13.sp)
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Close", color = MutedText, fontSize = 13.sp)
                    }
                }

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search actions or apps...", color = MutedText, fontSize = 14.sp) },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, tint = ElectricBlue)
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(50),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricBlue,
                        unfocusedBorderColor = BorderSlate,
                        focusedContainerColor = PillSlate,
                        unfocusedContainerColor = PillSlate,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(12.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (actionPairs.isNotEmpty()) {
                        item {
                            Text(
                                text = "Quick Actions",
                                color = ElectricBlue,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        items(actionPairs) { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { actionType ->
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = PillSlate,
                                        border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.55f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { onSelect(GestureAction(type = actionType)) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = iconForAction(actionType),
                                                contentDescription = null,
                                                tint = ElectricBlue,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = actionType.displayName,
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                if (rowItems.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    if (filteredApps.isNotEmpty()) {
                        item {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 6.dp),
                                color = BorderSlate
                            )
                            Text(
                                text = "Installed Apps",
                                color = ElectricBlue,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        items(filteredApps, key = { it.packageName }) { app ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSelect(
                                            GestureAction(
                                                type = ActionType.LAUNCH_APP,
                                                packageName = app.packageName,
                                                appLabel = app.label
                                            )
                                        )
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(ElectricBlueContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = app.label.take(1).uppercase(),
                                            color = ElectricBlue,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = app.label,
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = app.packageName,
                                            color = MutedText,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
