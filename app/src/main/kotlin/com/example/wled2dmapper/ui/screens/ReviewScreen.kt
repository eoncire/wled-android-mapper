package com.example.wled2dmapper.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.wled2dmapper.model.BuiltLedMap
import com.example.wled2dmapper.model.GridConfig
import com.example.wled2dmapper.model.ScanRecord
import com.example.wled2dmapper.ui.FoundSortMode
import com.example.wled2dmapper.ui.MapperUiState
import com.example.wled2dmapper.ui.ReviewPreviewMode
import com.example.wled2dmapper.ui.theme.AmberContainer
import com.example.wled2dmapper.ui.theme.AmberWarn
import com.example.wled2dmapper.ui.theme.EmeraldContainer
import com.example.wled2dmapper.ui.theme.EmeraldOk
import com.example.wled2dmapper.ui.theme.RoseContainer
import com.example.wled2dmapper.ui.theme.RoseDanger
import com.example.wled2dmapper.ui.theme.SkyAccent
import com.example.wled2dmapper.ui.theme.SlateBg
import com.example.wled2dmapper.ui.theme.SlateBorder
import com.example.wled2dmapper.ui.theme.SlateSurfaceElevated
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    state: MapperUiState,
    onJumpToScan: () -> Unit,
    onSaveSession: () -> Unit,
    onOpenBackups: () -> Unit,
    onRestoreWled: () -> Unit,
    onIlluminateSingle: (ScanRecord, List<Int>, Boolean) -> Unit,
    onStepUnfound: (Int) -> Unit,
    onToggleBlink: (Boolean) -> Unit,
    onLightAllUnfound: () -> Unit,
    onCompareFoundVsUnfound: () -> Unit,
    onAllOff: () -> Unit,
    onRescanUnfound: () -> Unit,
    onSortFoundChange: (FoundSortMode) -> Unit,
    onExcludeFound: (Int) -> Unit,
    onPreviewModeChange: (ReviewPreviewMode) -> Unit,
    onMatrixCellTapped: (Int, Int, Int) -> Unit,
    onUpdateGridConfig: ((GridConfig) -> GridConfig) -> Unit,
    onAutoFitGrid: () -> Unit,
    onToggleWaveTest: () -> Unit,
    onUploadFilenameChange: (String) -> Unit,
    onConfigure2dChange: (Boolean) -> Unit,
    onRebootChange: (Boolean) -> Unit,
    onActivateChange: (Boolean) -> Unit,
    onAutoBackupChange: (Boolean) -> Unit,
    onDeployToWled: () -> Unit,
    onInspectJson: () -> Unit,
    onBuildShareIntent: () -> Intent?,
    onToast: (String) -> Unit,
) {
    val context = LocalContext.current

    if (state.scanResults.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(48.dp), tint = SkyAccent)
                Text("No Scan Results Yet", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    text = "Run a camera scan first (or load a saved scan on the Devices tab) to verify unfound LEDs, build a 2D matrix, and deploy to WLED.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onJumpToScan) {
                    Text("Go to Camera Scanner")
                }
            }
        }
        return
    }

    val foundLeds = state.foundLeds
    val unfoundLeds = state.unfoundLeds
    val total = state.scanResults.size
    val coveragePct = if (total > 0) ((foundLeds.size.toFloat() / total) * 100f).roundToInt() else 0
    val built = state.builtMap

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. Scan Summary KPIs & Top Actions
        item {
            SectionCard(
                title = "Scan Summary",
                subtitle = state.scanMeta?.let { "${it.deviceName} (${it.host}) · ${it.scopeLabel}" },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    SummaryStat("Scanned", total.toString(), MaterialTheme.colorScheme.onSurface)
                    SummaryStat("Found", foundLeds.size.toString(), EmeraldOk)
                    SummaryStat("Unfound", unfoundLeds.size.toString(), RoseDanger)
                    SummaryStat("Coverage", "$coveragePct%", SkyAccent)
                }
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onSaveSession, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save Scan")
                    }
                    OutlinedButton(onClick = onOpenBackups, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                        Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Backups")
                    }
                    OutlinedButton(onClick = onRestoreWled, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Restore WLED")
                    }
                }
            }
        }

        // 2. Unfound / Hidden LED Verification
        item {
            SectionCard(
                title = "Unfound / Hidden LEDs (${unfoundLeds.size})",
                subtitle = "Omitted from ledmap.json (empty cells = -1). Tap to blink physically & verify they are hidden.",
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = onLightAllUnfound,
                        enabled = unfoundLeds.isNotEmpty(),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = RoseContainer, contentColor = RoseDanger),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.FlashOn, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Light All Unfound")
                    }
                    FilledTonalButton(
                        onClick = onCompareFoundVsUnfound,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.Compare, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Green vs Red")
                    }
                    OutlinedButton(
                        onClick = onAllOff,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.FlashOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("All Off")
                    }
                    Button(
                        onClick = onRescanUnfound,
                        enabled = unfoundLeds.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Re-scan Unfound Only")
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = state.activeVerificationLabel,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = SkyAccent,
                )

                if (unfoundLeds.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Every scanned LED was detected!", color = EmeraldOk, style = MaterialTheme.typography.bodyMedium)
                } else {
                    Spacer(Modifier.height(10.dp))
                    // Prev / Next Stepper + Blink Switch
                    Surface(
                        color = SlateSurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SlateBorder),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FilledTonalButton(
                                    onClick = { onStepUnfound(-1) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.NavigateBefore, contentDescription = "Prev unfound")
                                    Text("Prev")
                                }
                                Spacer(Modifier.width(6.dp))
                                FilledTonalButton(
                                    onClick = { onStepUnfound(1) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Text("Next")
                                    Icon(Icons.AutoMirrored.Filled.NavigateNext, contentDescription = "Next unfound")
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Blink", style = MaterialTheme.typography.labelMedium)
                                Spacer(Modifier.width(6.dp))
                                Switch(checked = state.blinkSelected, onCheckedChange = onToggleBlink)
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Tappable chips for all unfound LEDs
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (led in unfoundLeds) {
                            val isLit = state.litPhysicalIndex == led.physicalIndex
                            Surface(
                                color = if (isLit) RoseDanger else SlateSurfaceElevated,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (isLit) Color.White else RoseDanger.copy(alpha = 0.5f)),
                                modifier = Modifier.clickable {
                                    onIlluminateSingle(led, listOf(255, 45, 45), true)
                                },
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = "#${led.physicalIndex}",
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isLit) Color.White else MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Δ${led.peakDelta.roundToInt()}",
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isLit) Color.White.copy(alpha = 0.9f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Interactive 2D Matrix Preview & Builder
        item {
            SectionCard(
                title = "2D Matrix Builder & Preview",
                subtitle = "Aspect-preserving quantization with nearest-free-cell collision resolution",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.reviewPreviewMode == ReviewPreviewMode.MATRIX,
                        onClick = { onPreviewModeChange(ReviewPreviewMode.MATRIX) },
                        label = { Text("2D Matrix") },
                    )
                    FilterChip(
                        selected = state.reviewPreviewMode == ReviewPreviewMode.SNAPSHOT,
                        onClick = { onPreviewModeChange(ReviewPreviewMode.SNAPSHOT) },
                        label = { Text("Scene Snapshot") },
                    )
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    text = state.selectedMatrixCellInfo,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = SkyAccent,
                )
                Spacer(Modifier.height(8.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SlateBg),
                ) {
                    if (state.reviewPreviewMode == ReviewPreviewMode.MATRIX && built != null) {
                        MatrixPreviewCanvas(
                            modifier = Modifier.fillMaxSize(),
                            builtMap = built,
                            totalLeds = state.scanMeta?.totalLeds ?: total,
                            highlightPhysicalIndex = state.litPhysicalIndex,
                            liveColors = state.waveLiveColors,
                            onCellTapped = onMatrixCellTapped,
                        )
                    } else {
                        SnapshotOverlayCanvas(
                            modifier = Modifier.fillMaxSize(),
                            snapshotBitmap = state.snapshotBitmap,
                            foundLeds = foundLeds,
                            totalLeds = state.scanMeta?.totalLeds ?: total,
                            highlightPhysicalIndex = state.litPhysicalIndex,
                        )
                    }
                }

                if (built != null) {
                    val s = built.stats
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${built.ledmap.width}×${built.ledmap.height} = ${s.totalCells} cells · ${s.mappedCount} mapped · ${s.emptyCells} empty (-1)",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(6.dp))
                        StatusPill(
                            text = if (s.collisionCount == 0) "0 collisions" else "${s.collisionCount} shifted",
                            color = if (s.collisionCount == 0) EmeraldOk else AmberWarn,
                            bg = if (s.collisionCount == 0) EmeraldContainer else AmberContainer,
                        )
                    }

                    if (s.overflowCount > 0) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Grid too small! ${s.overflowCount} LED(s) couldn't fit. Increase Width or Height.",
                            color = RoseDanger,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else if (s.totalCells > 2048) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Large grid (${s.totalCells} cells): great on ESP32, may exceed memory on ESP8266.",
                            color = AmberWarn,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Map Name
                OutlinedTextField(
                    value = state.gridConfig.name,
                    onValueChange = { v -> onUpdateGridConfig { it.copy(name = v) } },
                    label = { Text("Map Name (n)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(10.dp))

                // Width / Height Steppers + Auto-Fit
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DimensionStepper(
                        label = "Width",
                        value = state.gridConfig.width,
                        onChange = { w -> onUpdateGridConfig { it.copy(width = w.coerceIn(1, 256)) } },
                        modifier = Modifier.weight(1f),
                    )
                    DimensionStepper(
                        label = "Height",
                        value = state.gridConfig.height,
                        onChange = { h -> onUpdateGridConfig { it.copy(height = h.coerceIn(1, 256)) } },
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(8.dp))
                FilledTonalButton(
                    onClick = onAutoFitGrid,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Auto-Fit Aspect-Preserving Dimensions")
                }

                Spacer(Modifier.height(10.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ToggleChipRow("Preserve Aspect", state.gridConfig.preserveAspect) { v ->
                        onUpdateGridConfig { it.copy(preserveAspect = v) }
                    }
                    ToggleChipRow("Flip X", state.gridConfig.flipX) { v ->
                        onUpdateGridConfig { it.copy(flipX = v) }
                    }
                    ToggleChipRow("Flip Y", state.gridConfig.flipY) { v ->
                        onUpdateGridConfig { it.copy(flipY = v) }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onToggleWaveTest,
                    modifier = Modifier.fillMaxWidth(),
                    colors = if (state.waveRunning) {
                        ButtonDefaults.buttonColors(containerColor = RoseDanger)
                    } else {
                        ButtonDefaults.buttonColors(containerColor = SkyAccent, contentColor = SlateBg)
                    },
                ) {
                    Icon(Icons.Default.Waves, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.waveRunning) "Stop 2D Wave Test" else "Run Live 2D Wave Test on WLED")
                }
            }
        }

        // 4. One-Click Deploy to WLED & Share / Export JSON
        item {
            SectionCard(
                title = "Deploy to WLED & Export",
                subtitle = "Uploads via explicit Content-Length POST /upload + verifies flash + configures 2D Matrix (SOMP=1)",
            ) {
                val existingMaps = state.wledStatus?.existingLedMaps.orEmpty()
                val filenames = listOf("ledmap.json") + (1..9).map { "ledmap$it.json" }
                var fileExpanded by remember { mutableStateOf(false) }

                ExposedDropdownMenuBox(
                    expanded = fileExpanded,
                    onExpandedChange = { fileExpanded = !fileExpanded },
                ) {
                    val slotTag = if (state.uploadFilename == "ledmap.json") "Default / Slot 0" else "Slot ${state.uploadFilename.filter { it.isDigit() }}"
                    val existsTag = if (state.uploadFilename in existingMaps) " — overwrite" else ""
                    OutlinedTextField(
                        value = "${state.uploadFilename} ($slotTag)$existsTag",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Target WLED Filename") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fileExpanded) },
                        modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded = fileExpanded,
                        onDismissRequest = { fileExpanded = false },
                    ) {
                        for (fn in filenames) {
                            val tag = if (fn == "ledmap.json") "Default / Slot 0" else "Slot ${fn.filter { it.isDigit() }}"
                            val ow = if (fn in existingMaps) " — overwrite" else ""
                            DropdownMenuItem(
                                text = { Text("$fn ($tag)$ow") },
                                onClick = {
                                    onUploadFilenameChange(fn)
                                    fileExpanded = false
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                CheckboxOptionRow("Configure 2D Matrix (${built?.ledmap?.width ?: 0}×${built?.ledmap?.height ?: 0}, SOMP=1)", state.configure2dOnUpload, onConfigure2dChange)
                CheckboxOptionRow("Reboot WLED & unfreeze Segment 0", state.rebootOnUpload, onRebootChange)
                CheckboxOptionRow("Activate ledmap slot immediately", state.activateOnUpload, onActivateChange)
                CheckboxOptionRow("Auto-save Original Pre-Map backup first", state.autoBackupOnUpload, onAutoBackupChange)

                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onDeployToWled,
                    enabled = !state.isDeploying && built != null && (state.selectedDevice != null || state.scanMeta?.host != null),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldOk, contentColor = MaterialTheme.colorScheme.onSecondary),
                    contentPadding = PaddingValues(vertical = 14.dp),
                ) {
                    if (state.isDeploying) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSecondary)
                        Spacer(Modifier.width(8.dp))
                        Text(if (state.rebootOnUpload) "Deploying & Rebooting…" else "Uploading…")
                    } else {
                        Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("One-Click Upload & Configure WLED", fontWeight = FontWeight.Bold)
                    }
                }

                if (state.deployStatusText.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        color = SlateSurfaceElevated,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, SkyAccent.copy(alpha = 0.5f)),
                    ) {
                        Text(
                            text = state.deployStatusText,
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = {
                            val shareIntent = onBuildShareIntent()
                            if (shareIntent != null) {
                                context.startActivity(Intent.createChooser(shareIntent, "Share ${state.uploadFilename}"))
                            } else {
                                onToast("No ledmap ready to share.")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share JSON")
                    }
                    OutlinedButton(
                        onClick = onInspectJson,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Inspect JSON")
                    }
                }
            }
        }

        // 5. Found LEDs & Exclude False Positives
        item {
            SectionCard(
                title = "Mapped / Found LEDs (${foundLeds.size})",
                subtitle = "Tap any LED to light it in green. Use Exclude to remove false wall reflections.",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FoundSortMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.foundSortMode == mode,
                            onClick = { onSortFoundChange(mode) },
                            label = { Text(mode.label) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))

                val sorted = remember(foundLeds, state.foundSortMode) {
                    when (state.foundSortMode) {
                        FoundSortMode.INDEX -> foundLeds.sortedBy { it.physicalIndex }
                        FoundSortMode.DELTA_ASC -> foundLeds.sortedBy { it.peakDelta }
                        FoundSortMode.DELTA_DESC -> foundLeds.sortedByDescending { it.peakDelta }
                    }
                }

                var showAllFound by remember { mutableStateOf(false) }
                val displayed = if (showAllFound) sorted else sorted.take(25)
                val totalLeds = state.scanMeta?.totalLeds ?: total

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (led in displayed) {
                        val isLit = state.litPhysicalIndex == led.physicalIndex
                        val swatch = indexToComposeColor(led.relIdx, totalLeds)
                        Surface(
                            color = SlateSurfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (isLit) EmeraldOk else SlateBorder),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onIlluminateSingle(led, listOf(0, 255, 136), false) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(swatch))
                                    Text("#${led.physicalIndex}", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = "(${((led.x ?: 0f) * 100).roundToInt()}%, ${((led.y ?: 0f) * 100).roundToInt()}%) · Δ${led.peakDelta}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onExcludeFound(led.physicalIndex) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text("Exclude", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    if (sorted.size > 25) {
                        OutlinedButton(
                            onClick = { showAllFound = !showAllFound },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (showAllFound) "Show Top 25" else "Show All ${sorted.size} Found LEDs")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MatrixPreviewCanvas(
    modifier: Modifier,
    builtMap: BuiltLedMap,
    totalLeds: Int,
    highlightPhysicalIndex: Int?,
    liveColors: Map<Int, List<Int>>?,
    onCellTapped: (Int, Int, Int) -> Unit,
) {
    val cols = builtMap.ledmap.width.coerceAtLeast(1)
    val rows = builtMap.ledmap.height.coerceAtLeast(1)
    val map = builtMap.ledmap.map
    val displacedSet = remember(builtMap) {
        builtMap.placements.filter { it.displaced }.map { it.physicalIndex }.toSet()
    }

    Canvas(
        modifier = modifier.pointerInput(builtMap) {
            detectTapGestures { offset ->
                val pad = 16f
                val availW = max(10f, size.width - pad * 2f)
                val availH = max(10f, size.height - pad * 2f)
                val cellSize = max(3f, floor(min(availW / cols, availH / rows)))
                val gridW = cellSize * cols
                val gridH = cellSize * rows
                val originX = floor((size.width - gridW) / 2f)
                val originY = floor((size.height - gridH) / 2f)

                val col = floor((offset.x - originX) / cellSize).toInt()
                val row = floor((offset.y - originY) / cellSize).toInt()
                if (col in 0 until cols && row in 0 until rows) {
                    val phys = map[row * cols + col]
                    onCellTapped(col, row, phys)
                }
            }
        },
    ) {
        val pad = 16f
        val availW = max(10f, size.width - pad * 2f)
        val availH = max(10f, size.height - pad * 2f)
        val cellSize = max(3f, floor(min(availW / cols, availH / rows)))
        val gridW = cellSize * cols
        val gridH = cellSize * rows
        val originX = floor((size.width - gridW) / 2f)
        val originY = floor((size.height - gridH) / 2f)

        val gap = when {
            cellSize >= 14f -> 2.5f
            cellSize >= 8f -> 1.5f
            else -> 0.6f
        }
        val radius = if (cellSize >= 12f) 4f else 1.5f
        val safeTotal = totalLeds.coerceAtLeast(1)

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val phys = map[r * cols + c]
                val x = originX + c * cellSize + gap / 2f
                val y = originY + r * cellSize + gap / 2f
                val sz = max(1f, cellSize - gap)

                if (phys == -1) {
                    drawRect(
                        color = Color(0xFF94A3B8).copy(alpha = 0.09f),
                        topLeft = Offset(x, y),
                        size = Size(sz, sz),
                    )
                    continue
                }

                val isHi = highlightPhysicalIndex == phys
                val isDisp = phys in displacedSet
                val liveRgb = liveColors?.get(phys)

                val fillColor = when {
                    liveRgb != null -> Color(liveRgb[0], liveRgb[1], liveRgb[2])
                    isHi -> Color.White
                    else -> indexToComposeColor(phys, safeTotal)
                }

                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset(x, y),
                    size = Size(sz, sz),
                    cornerRadius = CornerRadius(radius, radius),
                )

                if (isHi) {
                    drawRect(
                        color = SkyAccent,
                        topLeft = Offset(x - 1.5f, y - 1.5f),
                        size = Size(sz + 3f, sz + 3f),
                        style = Stroke(width = 3f),
                    )
                } else if (isDisp) {
                    drawRect(
                        color = AmberWarn,
                        topLeft = Offset(x + 0.5f, y + 0.5f),
                        size = Size(sz - 1f, sz - 1f),
                        style = Stroke(width = 1.5f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SnapshotOverlayCanvas(
    modifier: Modifier,
    snapshotBitmap: android.graphics.Bitmap?,
    foundLeds: List<ScanRecord>,
    totalLeds: Int,
    highlightPhysicalIndex: Int?,
) {
    val imgBmp = remember(snapshotBitmap) { snapshotBitmap?.asImageBitmap() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        var drawX = 0f
        var drawY = 0f
        var drawW = w
        var drawH = h

        if (imgBmp != null && imgBmp.width > 0 && imgBmp.height > 0) {
            val imgAspect = imgBmp.width.toFloat() / imgBmp.height.toFloat()
            val boxAspect = w / h
            if (imgAspect > boxAspect) {
                drawW = w
                drawH = w / imgAspect
                drawY = (h - drawH) / 2f
            } else {
                drawH = h
                drawW = h * imgAspect
                drawX = (w - drawW) / 2f
            }
            drawImage(
                image = imgBmp,
                dstOffset = IntOffset(drawX.roundToInt(), drawY.roundToInt()),
                dstSize = IntSize(drawW.roundToInt().coerceAtLeast(1), drawH.roundToInt().coerceAtLeast(1)),
                alpha = 0.72f,
            )
        }

        val safeTotal = totalLeds.coerceAtLeast(1)
        for (led in foundLeds) {
            val px = drawX + (led.x ?: continue) * drawW
            val py = drawY + (led.y ?: continue) * drawH
            val isHi = highlightPhysicalIndex == led.physicalIndex
            drawCircle(
                color = if (isHi) Color.White else indexToComposeColor(led.relIdx, safeTotal),
                radius = if (isHi) 9f else 5f,
                center = Offset(px, py),
            )
            drawCircle(
                color = if (isHi) SkyAccent else Color.Black.copy(alpha = 0.8f),
                radius = if (isHi) 9f else 5f,
                center = Offset(px, py),
                style = Stroke(width = if (isHi) 3f else 1.2f),
            )
        }
    }
}

@Composable
private fun SummaryStat(label: String, value: String, color: Color) {
    Surface(
        color = SlateSurfaceElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, SlateBorder),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = color)
        }
    }
}

@Composable
private fun DimensionStepper(
    label: String,
    value: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = SlateSurfaceElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, SlateBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = { onChange(value - 1) }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Remove, contentDescription = "Decrease $label")
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = value.toString(),
                    onValueChange = { t -> t.toIntOrNull()?.let(onChange) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(64.dp),
                )
            }
            IconButton(onClick = { onChange(value + 1) }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Add, contentDescription = "Increase $label")
            }
        }
    }
}

@Composable
private fun ToggleChipRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CheckboxOptionRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}
