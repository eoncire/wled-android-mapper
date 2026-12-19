package com.example.wled2dmapper.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.wled2dmapper.camera.CameraScannerController
import com.example.wled2dmapper.model.ActiveMarker
import com.example.wled2dmapper.model.HeatmapOverlay
import com.example.wled2dmapper.model.RoiRect
import com.example.wled2dmapper.model.ScanLedColor
import com.example.wled2dmapper.model.ScanMode
import com.example.wled2dmapper.model.ScanProtocol
import com.example.wled2dmapper.model.ScanRecord
import com.example.wled2dmapper.model.ScanScope
import com.example.wled2dmapper.ui.MapperUiState
import com.example.wled2dmapper.vision.ParallelCodedScanner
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
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScannerScreen(
    state: MapperUiState,
    scope: ScanScope?,
    cameraController: CameraScannerController,
    onToast: (String) -> Unit,
    onToggleLock: () -> Unit,
    onToggleRoiMode: () -> Unit,
    onUpdateRoi: (RoiRect?, Boolean) -> Unit,
    onClearRoi: () -> Unit,
    onReloadStatus: () -> Unit,
    onSelectScope: (String) -> Unit,
    onResetTo1D: () -> Unit,
    onOpenBackups: () -> Unit,
    onAimAll: (Boolean) -> Unit,
    onRestoreWled: () -> Unit,
    onTestLedIndexChange: (Int) -> Unit,
    onRunTestDetect: () -> Unit,
    onThresholdChange: (Float) -> Unit,
    onSettleChange: (Int) -> Unit,
    onBrightnessChange: (Int) -> Unit,
    onScanModeChange: (ScanMode) -> Unit,
    onProtocolChange: (ScanProtocol) -> Unit,
    onScanColorChange: (ScanLedColor) -> Unit,
    onPeriodicDarkChange: (Boolean) -> Unit,
    onStartScan: () -> Unit,
    onTogglePause: () -> Unit,
    onStopScan: () -> Unit,
    onCancelRescan: () -> Unit,
    onGoToReview: () -> Unit,
    onGoToDevices: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lensFacing by cameraController.lensFacing.collectAsState()

    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var pendingStartLens by remember { mutableStateOf<Int?>(null) }

    val startCameraWithLens: (Int) -> Unit = { targetLens ->
        val pv = previewViewRef
        if (pv != null) {
            cameraController.bindCamera(
                lifecycleOwner = lifecycleOwner,
                previewView = pv,
                lensFacing = targetLens,
                onError = { err -> onToast("Camera error: $err") },
            )
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startCameraWithLens(pendingStartLens ?: lensFacing)
        } else {
            onToast("Camera permission is required to scan LEDs.")
        }
        pendingStartLens = null
    }

    fun requestOrStartCamera(targetLens: Int) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            startCameraWithLens(targetLens)
        } else {
            pendingStartLens = targetLens
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // Keep camera stopped only if leaving composable completely; ViewModel stops on clear
        }
    }

    val scrollState = rememberScrollState()

    // Use a regular scrollable Column (not LazyColumn) so PreviewView is never disposed
    // when scrolling down to scan settings and back up.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Live Camera Viewport + Controls
        SectionCard(
                title = "Live Camera Scanner",
                subtitle = if (state.cameraRunning) {
                    "Active (${state.cameraResolution}) · ${if (state.cameraLockStatus.locked) "AE/AF/AWB Locked" else "Auto Exposure"}"
                } else {
                    "Mount phone steady facing LEDs, then start camera"
                },
            ) {
                // Camera action bar
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            if (state.cameraRunning) {
                                cameraController.stopCamera()
                            } else {
                                requestOrStartCamera(lensFacing)
                            }
                        },
                        colors = if (state.cameraRunning) {
                            ButtonDefaults.buttonColors(containerColor = RoseDanger)
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            if (state.cameraRunning) Icons.Default.VideocamOff else Icons.Default.Videocam,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.cameraRunning) "Stop" else "Start Camera")
                    }

                    FilledTonalButton(
                        onClick = {
                            val nextLens = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                CameraSelector.LENS_FACING_FRONT
                            } else {
                                CameraSelector.LENS_FACING_BACK
                            }
                            if (state.cameraRunning) {
                                requestOrStartCamera(nextLens)
                            } else {
                                pendingStartLens = nextLens
                                requestOrStartCamera(nextLens)
                            }
                        },
                        enabled = !state.isScanning,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.Cameraswitch, contentDescription = "Switch lens", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (lensFacing == CameraSelector.LENS_FACING_BACK) "Back" else "Front")
                    }

                    FilledTonalButton(
                        onClick = onToggleLock,
                        enabled = state.cameraRunning,
                        colors = if (state.cameraLockStatus.locked) {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = EmeraldContainer,
                                contentColor = EmeraldOk,
                            )
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            if (state.cameraLockStatus.locked) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (state.cameraLockStatus.locked) "Unlock Exp" else "Lock Exp")
                    }

                    FilledTonalButton(
                        onClick = onToggleRoiMode,
                        enabled = state.cameraRunning && !state.isScanning,
                        colors = if (state.roiDrawingMode) {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = SkyAccent,
                                contentColor = SlateBg,
                            )
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.Crop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (state.roiDrawingMode) "Drag ROI…" else "Draw ROI")
                    }

                    if (state.roi != null) {
                        OutlinedButton(
                            onClick = onClearRoi,
                            enabled = !state.isScanning,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Default.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Clear ROI")
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Camera preview container with exact aspect ratio match
                val clampedAspect = state.frameAspect.coerceIn(0.48f, 1.85f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(clampedAspect)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SlateBg),
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PreviewView(ctx).apply {
                                scaleType = PreviewView.ScaleType.FIT_CENTER
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                previewViewRef = this
                                cameraController.attachPreviewView(this)
                            }
                        },
                        update = { pv ->
                            previewViewRef = pv
                        },
                    )

                    if (!state.cameraRunning) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(20.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                Icons.Default.Videocam,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(44.dp),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Camera preview is stopped",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Tap Start Camera, frame all visible LEDs, lock exposure, and test detection.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // Interactive Overlay Canvas (Heatmap, ROI crop, Found LEDs, Active Crosshair)
                    CameraOverlayCanvas(
                        modifier = Modifier.fillMaxSize(),
                        roiDrawingMode = state.roiDrawingMode,
                        roi = state.roi,
                        heatmap = state.heatmap,
                        foundLeds = state.foundLeds,
                        totalLeds = state.scanMeta?.segLen ?: scope?.segLen ?: 1,
                        activeMarker = state.activeMarker,
                        onUpdateRoi = onUpdateRoi,
                    )

                    // Top HUD badges
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp)
                            .align(Alignment.TopStart),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val badgeColor = when {
                            state.isPaused -> AmberWarn
                            state.isScanning || state.scanStateBadge == "COMPLETE" -> EmeraldOk
                            state.scanStateBadge == "ERROR" -> RoseDanger
                            else -> SkyAccent
                        }
                        StatusPill(
                            text = state.scanStateBadge,
                            color = badgeColor,
                            bg = SlateBg.copy(alpha = 0.82f),
                        )

                        if (state.lastPeakDelta != null) {
                            StatusPill(
                                text = "Peak Δ ${state.lastPeakDelta}",
                                color = SkyAccent,
                                bg = SlateBg.copy(alpha = 0.82f),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Re-scan unfound banner
                if (!state.rescanQueue.isNullOrEmpty()) {
                    Surface(
                        color = AmberContainer,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Re-scan mode: ${state.rescanQueue.size} unfound LED(s) queued",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = AmberWarn,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = onCancelRescan, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Clear, contentDescription = "Cancel re-scan", tint = AmberWarn)
                            }
                        }
                    }
                }

                // Progress bar + Telemetry
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = state.progressLabel,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${state.progressPercent}%",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = SkyAccent,
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (state.progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp)),
                )
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    MetricChip("Current", state.currentScanPhysicalIdx?.let { "#$it" } ?: "—", SkyAccent)
                    MetricChip("Found", state.foundLeds.size.toString(), EmeraldOk)
                    MetricChip("Unfound", state.unfoundLeds.size.toString(), RoseDanger)
                    MetricChip("ETA", state.etaText, MaterialTheme.colorScheme.onSurface)
                }

                Spacer(Modifier.height(12.dp))

                // Scan Start / Pause / Stop / Review Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!state.isScanning) {
                        Button(
                            onClick = onStartScan,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = EmeraldOk,
                                contentColor = MaterialTheme.colorScheme.onSecondary,
                            ),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = when {
                                    !state.rescanQueue.isNullOrEmpty() -> "Re-scan ${state.rescanQueue.size} Unfound (1-by-1)"
                                    state.scanMode == ScanMode.FAST_PARALLEL -> "Start Fast Parallel Scan"
                                    else -> "Start Scan"
                                },
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onTogglePause,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                if (state.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.isPaused) "Resume" else "Pause")
                        }
                        Button(
                            onClick = onStopScan,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Stop")
                        }
                    }
                }

                if (state.scanResults.isNotEmpty() && !state.isScanning) {
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(
                        onClick = onGoToReview,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.GridView, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Review Results & Build 2D Matrix (${state.foundLeds.size} found)")
                    }
                }
        }

        // 2. Target Device & Segment Scope
        SectionCard(
                title = "Target WLED Controller",
                subtitle = state.wledStatus?.let { "${it.name} (${it.ip}) · WLED ${it.ver} (${it.arch})" }
                    ?: "No device selected",
                headerAction = if (state.selectedDevice != null) {
                    {
                        IconButton(onClick = onReloadStatus, enabled = !state.isScanning) {
                            Icon(Icons.Default.Refresh, contentDescription = "Reload WLED status")
                        }
                    }
                } else null,
            ) {
                val st = state.wledStatus
                if (state.selectedDevice == null || st == null) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Select a WLED controller on the Devices tab before scanning.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberWarn,
                        )
                        FilledTonalButton(onClick = onGoToDevices) {
                            Text("Go to Devices")
                        }
                    }
                } else {
                    val modeLabel = if (st.is2d && st.matrix != null) {
                        "2D Matrix (${st.matrix.w}×${st.matrix.h})"
                    } else {
                        "1D Strip"
                    }
                    Text(
                        text = "Hardware: ${st.ledCount} LEDs · $modeLabel",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = SkyAccent,
                    )

                    // Stuck ledmap / 2D warning banner
                    if (st.existingLedMaps.isNotEmpty() || st.is2d) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = AmberContainer,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.6f)),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = AmberWarn, modifier = Modifier.size(18.dp))
                                    Text("Active Ledmap / 2D Mode Detected", fontWeight = FontWeight.Bold, color = AmberWarn)
                                }
                                Text(
                                    text = "While a ledmap (${st.existingLedMaps.joinToString(", ").ifEmpty { "2D mode" }}) is active, omitted LEDs won't light during a re-scan. Reset to 1D first to scan all ${st.ledCount} LEDs.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = onResetTo1D,
                                        enabled = !state.isScanning && !state.isBackupBusy,
                                        colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text("Reset to 1D")
                                    }
                                    OutlinedButton(
                                        onClick = onOpenBackups,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Backups")
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Segment Scope Dropdown
                    var expanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = expanded,
                        onExpandedChange = { if (!state.isScanning) expanded = !expanded },
                    ) {
                        OutlinedTextField(
                            value = scope?.label ?: "Select scan scope",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Scan Scope") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth(),
                        )
                        ExposedDropdownMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false },
                        ) {
                            for (seg in st.segments) {
                                val tag = if (seg.id == st.activeSegmentId) " [Current]" else ""
                                val label = "${seg.name}$tag · ${seg.len} LEDs (${seg.start}–${seg.start + seg.len - 1})"
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        onSelectScope(seg.id.toString())
                                        expanded = false
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Full Physical Output · ${st.ledCount} LEDs (0–${(st.ledCount - 1).coerceAtLeast(0)})") },
                                onClick = {
                                    onSelectScope("all")
                                    expanded = false
                                },
                            )
                        }
                    }
                }
        }

        // 3. Pre-Scan Aim & Test Detect Calibration
        SectionCard(
                title = "Pre-Scan Calibration & Test Detect",
                subtitle = "Frame your LEDs and verify single-LED differential heatmap detection",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = { onAimAll(true) },
                        enabled = !state.isScanning && state.selectedDevice != null,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.FlashOn, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("All On", maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = { onAimAll(false) },
                        enabled = !state.isScanning && state.selectedDevice != null,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.FlashOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("All Off", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onRestoreWled,
                        enabled = !state.isScanning && state.selectedDevice != null,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Restore", maxLines = 1)
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = state.testLedIndex.toString(),
                        onValueChange = { txt ->
                            txt.toIntOrNull()?.let(onTestLedIndexChange)
                        },
                        label = { Text("Test LED #") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(120.dp),
                    )
                    Button(
                        onClick = onRunTestDetect,
                        enabled = !state.isScanning && !state.isTestingDetect && state.cameraRunning && state.selectedDevice != null,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 14.dp),
                    ) {
                        if (state.isTestingDetect) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Testing…")
                        } else {
                            Icon(Icons.Default.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Test Detect + Heatmap")
                        }
                    }
                }

                if (state.testDetectSummary.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    val color = when (state.testDetectFound) {
                        true -> EmeraldOk
                        false -> RoseDanger
                        null -> SkyAccent
                    }
                    Surface(
                        color = SlateSurfaceElevated,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, color.copy(alpha = 0.5f)),
                    ) {
                        Text(
                            text = state.testDetectSummary,
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = color,
                        )
                    }
                }
        }

        // 4. Scan Parameters
        SectionCard(
                title = "Scan Parameters",
                subtitle = "Choose Sequential (1-by-1) or Fast Parallel (Coded) scan mode",
            ) {
                // Scan Mode selector
                Text("Scan Mode", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScanMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.scanMode == mode,
                            onClick = { if (!state.isScanning) onScanModeChange(mode) },
                            label = { Text(mode.displayName) },
                            enabled = !state.isScanning,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                val scopeCount = scope?.segLen ?: 0
                val modeDetailText = if (state.scanMode == ScanMode.FAST_PARALLEL) {
                    val estFrames = ParallelCodedScanner.estimateFrameCount(scopeCount)
                    val batches = ParallelCodedScanner.chooseBatchCount(scopeCount)
                    val speedup = if (scopeCount > 0 && estFrames > 0) {
                        val ratio = scopeCount.toFloat() / estFrames.toFloat()
                        " (~%.1fx fewer frames)".format(ratio)
                    } else ""
                    val countPart = if (scopeCount > 0) "$estFrames frames across $batches batches for $scopeCount LEDs$speedup. " else ""
                    "${countPart}Adaptive coded differential bit-planes + parity (inspired by ChaosDisplay). Best over DDP; Re-scan Unfound automatically uses 1-by-1."
                } else {
                    val countPart = if (scopeCount > 0) "$scopeCount frames for $scopeCount LEDs. " else ""
                    "${countPart}Flashes 1 LED at a time for maximum isolation and zero optical crosstalk."
                }
                Surface(
                    color = SlateSurfaceElevated,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (state.scanMode == ScanMode.FAST_PARALLEL) SkyAccent.copy(alpha = 0.45f) else SlateBorder),
                ) {
                    Text(
                        text = modeDetailText,
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Protocol selector
                Text("Protocol", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScanProtocol.entries.forEach { proto ->
                        FilterChip(
                            selected = state.protocol == proto,
                            onClick = { if (!state.isScanning) onProtocolChange(proto) },
                            label = { Text(proto.displayName) },
                            enabled = !state.isScanning,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Scan LED Color
                Text("Scan LED Color", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScanLedColor.entries.forEach { c ->
                        FilterChip(
                            selected = state.scanColor == c,
                            onClick = { onScanColorChange(c) },
                            label = { Text(c.label) },
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Sliders
                SliderRow(
                    label = "Detection Threshold (Δ)",
                    valueText = state.threshold.roundToInt().toString(),
                    value = state.threshold,
                    range = 10f..150f,
                    onValueChange = onThresholdChange,
                )
                SliderRow(
                    label = "Settle Delay",
                    valueText = "${state.settleMs} ms",
                    value = state.settleMs.toFloat(),
                    range = 60f..600f,
                    onValueChange = { onSettleChange(it.roundToInt()) },
                )
                SliderRow(
                    label = "Scan Brightness",
                    valueText = state.brightness.toString(),
                    value = state.brightness.toFloat(),
                    range = 20f..255f,
                    onValueChange = { onBrightnessChange(it.roundToInt()) },
                )

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Periodic Dark-Frame Refresh", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            text = "Re-captures dark baseline every 30 LEDs to counter ambient/exposure drift",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.periodicDarkRefresh,
                        onCheckedChange = onPeriodicDarkChange,
                    )
                }
        }
    }
}

@Composable
private fun CameraOverlayCanvas(
    modifier: Modifier,
    roiDrawingMode: Boolean,
    roi: RoiRect?,
    heatmap: HeatmapOverlay?,
    foundLeds: List<ScanRecord>,
    totalLeds: Int,
    activeMarker: ActiveMarker?,
    onUpdateRoi: (RoiRect?, Boolean) -> Unit,
) {
    val heatmapBitmap = remember(heatmap) {
        heatmap?.let { hm ->
            val w = hm.width
            val h = hm.height
            val pixels = IntArray(w * h)
            val thr = hm.threshold
            for (i in hm.delta.indices) {
                val v = hm.delta[i]
                pixels[i] = when {
                    v < 8f -> AndroidColor.TRANSPARENT
                    v >= thr -> {
                        val a = min(220, (80f + v * 0.7f).roundToInt())
                        AndroidColor.argb(a, 34, 255, 136)
                    }
                    else -> {
                        val a = min(150, (v * 3f).roundToInt())
                        AndroidColor.argb(a, 250, 160, 40)
                    }
                }
            }
            Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        }
    }

    var dragStart by remember { mutableStateOf<Offset?>(null) }

    Canvas(
        modifier = modifier.pointerInput(roiDrawingMode) {
            if (!roiDrawingMode) return@pointerInput
            detectDragGestures(
                onDragStart = { pos ->
                    val nx = (pos.x / size.width.toFloat()).coerceIn(0f, 1f)
                    val ny = (pos.y / size.height.toFloat()).coerceIn(0f, 1f)
                    dragStart = Offset(nx, ny)
                },
                onDrag = { change, _ ->
                    val start = dragStart ?: return@detectDragGestures
                    val nx = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                    val ny = (change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                    val rx = min(start.x, nx)
                    val ry = min(start.y, ny)
                    val rw = abs(nx - start.x)
                    val rh = abs(ny - start.y)
                    if (rw > 0.03f && rh > 0.03f) {
                        onUpdateRoi(RoiRect(rx, ry, rw, rh), false)
                    }
                },
                onDragEnd = {
                    dragStart = null
                    onUpdateRoi(roi, true)
                },
                onDragCancel = {
                    dragStart = null
                },
            )
        },
    ) {
        val w = size.width
        val h = size.height

        // 1. Test Detect differential heatmap
        if (heatmapBitmap != null) {
            drawImage(
                image = heatmapBitmap.asImageBitmap(),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)),
            )
        }

        // 2. ROI Crop Box & outer shading
        if (roi != null) {
            val rx = roi.x * w
            val ry = roi.y * h
            val rw = roi.w * w
            val rh = roi.h * h
            val mask = Color(0x88040810)
            drawRect(mask, Offset(0f, 0f), Size(w, ry))
            drawRect(mask, Offset(0f, ry + rh), Size(w, h - (ry + rh)))
            drawRect(mask, Offset(0f, ry), Size(rx, rh))
            drawRect(mask, Offset(rx + rw, ry), Size(w - (rx + rw), rh))

            drawRect(
                color = SkyAccent,
                topLeft = Offset(rx, ry),
                size = Size(rw, rh),
                style = Stroke(
                    width = 3f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f),
                ),
            )
        }

        // 3. Faint connecting path along consecutive found LEDs
        if (foundLeds.size > 1) {
            val path = Path()
            var prevIdx = -999
            for (led in foundLeds) {
                val px = (led.x ?: continue) * w
                val py = (led.y ?: continue) * h
                if (led.physicalIndex == prevIdx + 1) {
                    path.lineTo(px, py)
                } else {
                    path.moveTo(px, py)
                }
                prevIdx = led.physicalIndex
            }
            drawPath(path, color = Color.White.copy(alpha = 0.22f), style = Stroke(width = 1.5f))
        }

        // 4. Found LED dots colored in rainbow HSL order
        val safeTotal = totalLeds.coerceAtLeast(1)
        for (led in foundLeds) {
            val px = (led.x ?: continue) * w
            val py = (led.y ?: continue) * h
            val dotColor = indexToComposeColor(led.relIdx, safeTotal)
            drawCircle(color = dotColor, radius = 6f, center = Offset(px, py))
            drawCircle(color = Color.Black.copy(alpha = 0.75f), radius = 6f, center = Offset(px, py), style = Stroke(width = 1.5f))
        }

        // 5. Active target crosshair
        if (activeMarker != null) {
            val mx = activeMarker.x * w
            val my = activeMarker.y * h
            val crossColor = if (activeMarker.found) EmeraldOk else RoseDanger
            drawCircle(color = crossColor, radius = 22f, center = Offset(mx, my), style = Stroke(width = 3f))
            drawLine(crossColor, Offset(mx - 32f, my), Offset(mx - 12f, my), strokeWidth = 3f)
            drawLine(crossColor, Offset(mx + 12f, my), Offset(mx + 32f, my), strokeWidth = 3f)
            drawLine(crossColor, Offset(mx, my - 32f), Offset(mx, my - 12f), strokeWidth = 3f)
            drawLine(crossColor, Offset(mx, my + 12f), Offset(mx, my + 32f), strokeWidth = 3f)
        }
    }
}

@Composable
private fun MetricChip(label: String, value: String, color: Color) {
    Surface(
        color = SlateSurfaceElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, SlateBorder),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = color)
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueText, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = SkyAccent)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}

fun indexToComposeColor(index: Int, total: Int): Color {
    val safeTotal = total.coerceAtLeast(1)
    val hue = ((index % safeTotal).toFloat() / safeTotal.toFloat()) * 300f
    return Color.hsl(hue.coerceIn(0f, 360f), 0.92f, 0.60f)
}
