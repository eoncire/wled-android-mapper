package com.example.wled2dmapper.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.wled2dmapper.ui.screens.BackupsBottomSheet
import com.example.wled2dmapper.ui.screens.DevicesScreen
import com.example.wled2dmapper.ui.screens.RawJsonInspectorDialog
import com.example.wled2dmapper.ui.screens.ReviewScreen
import com.example.wled2dmapper.ui.screens.ScannerScreen
import com.example.wled2dmapper.ui.theme.RoseDanger
import com.example.wled2dmapper.ui.theme.SkyAccent
import com.example.wled2dmapper.ui.theme.SlateBg
import com.example.wled2dmapper.ui.theme.SlateSurface

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WledMapperApp(
    viewModel: MainViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.toastEvents.collect { msg ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Keep screen awake whenever camera preview or LED scan is active
    val view = LocalView.current
    val keepAwake = state.isScanning || state.cameraRunning || state.waveRunning
    DisposableEffect(keepAwake) {
        val window = (view.context as? Activity)?.window
        if (keepAwake) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val unfoundCount = state.unfoundLeds.size

    Scaffold(
        containerColor = SlateBg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = SlateSurface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                title = {
                    Column {
                        Text(
                            text = "WLED 2D Mapper",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        val subtitle = state.wledStatus?.let { st ->
                            "${st.name} · ${st.ip} · ${st.ledCount} LEDs · ${if (st.is2d) "2D" else "1D"}"
                        } ?: state.selectedDevice?.let { d ->
                            "${d.name} · ${d.ip}"
                        } ?: "No WLED controller selected"
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = if (state.wledStatus != null) SkyAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.openBackupsSheet() }) {
                        Icon(
                            Icons.Default.Shield,
                            contentDescription = "Backups, Revert & Reset to 1D",
                            tint = SkyAccent,
                        )
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = SlateSurface) {
                NavigationBarItem(
                    selected = state.activeTab == AppTab.DEVICES,
                    onClick = { viewModel.switchTab(AppTab.DEVICES) },
                    icon = { Icon(Icons.Default.Router, contentDescription = null) },
                    label = { Text(AppTab.DEVICES.title) },
                )
                NavigationBarItem(
                    selected = state.activeTab == AppTab.SCAN,
                    onClick = { viewModel.switchTab(AppTab.SCAN) },
                    icon = { Icon(Icons.Default.Videocam, contentDescription = null) },
                    label = { Text(AppTab.SCAN.title) },
                )
                NavigationBarItem(
                    selected = state.activeTab == AppTab.REVIEW,
                    onClick = { viewModel.switchTab(AppTab.REVIEW) },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (state.scanResults.isNotEmpty() && unfoundCount > 0) {
                                    Badge(containerColor = RoseDanger) {
                                        Text(unfoundCount.toString())
                                    }
                                }
                            },
                        ) {
                            Icon(Icons.Default.GridView, contentDescription = null)
                        }
                    },
                    label = { Text(AppTab.REVIEW.title) },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (state.activeTab) {
                AppTab.DEVICES -> DevicesScreen(
                    state = state,
                    onAddManualDevice = viewModel::addManualDevice,
                    onSelectDevice = viewModel::selectWorkingDevice,
                    onRemoveDevice = viewModel::removeWorkingDevice,
                    onDiscover = viewModel::runDiscovery,
                    onOpenBackups = viewModel::openBackupsSheet,
                    onLoadScan = viewModel::loadScanSession,
                    onDeleteScan = viewModel::deleteScanSession,
                )

                AppTab.SCAN -> ScannerScreen(
                    state = state,
                    scope = viewModel.getSelectedScanScope(),
                    cameraController = viewModel.cameraController,
                    onToast = viewModel::emitToast,
                    onToggleLock = viewModel::toggleCameraHardwareLock,
                    onToggleRoiMode = viewModel::toggleRoiDrawingMode,
                    onUpdateRoi = viewModel::updateRoi,
                    onClearRoi = viewModel::clearRoi,
                    onReloadStatus = viewModel::triggerRefreshSelectedStatus,
                    onSelectScope = viewModel::selectScopeKey,
                    onResetTo1D = viewModel::resetWledTo1D,
                    onOpenBackups = viewModel::openBackupsSheet,
                    onAimAll = viewModel::runAimAll,
                    onRestoreWled = viewModel::restoreWledNow,
                    onTestLedIndexChange = viewModel::setTestLedIndex,
                    onRunTestDetect = viewModel::runTestDetect,
                    onThresholdChange = viewModel::setThreshold,
                    onSettleChange = viewModel::setSettleMs,
                    onBrightnessChange = viewModel::setBrightness,
                    onScanModeChange = viewModel::setScanMode,
                    onProtocolChange = viewModel::setProtocol,
                    onScanColorChange = viewModel::setScanColor,
                    onPeriodicDarkChange = viewModel::setPeriodicDarkRefresh,
                    onStartScan = viewModel::startScan,
                    onTogglePause = viewModel::togglePauseScan,
                    onStopScan = viewModel::stopScan,
                    onCancelRescan = viewModel::cancelRescanQueue,
                    onGoToReview = { viewModel.switchTab(AppTab.REVIEW) },
                    onGoToDevices = { viewModel.switchTab(AppTab.DEVICES) },
                )

                AppTab.REVIEW -> ReviewScreen(
                    state = state,
                    onJumpToScan = { viewModel.switchTab(AppTab.SCAN) },
                    onSaveSession = viewModel::saveCurrentScanSession,
                    onOpenBackups = viewModel::openBackupsSheet,
                    onRestoreWled = viewModel::restoreWledNow,
                    onIlluminateSingle = viewModel::illuminateSingleLed,
                    onStepUnfound = viewModel::stepUnfound,
                    onToggleBlink = viewModel::setBlinkSelected,
                    onLightAllUnfound = viewModel::illuminateAllUnfound,
                    onCompareFoundVsUnfound = viewModel::illuminateCompareFoundVsUnfound,
                    onAllOff = viewModel::turnAllReviewLedsOff,
                    onRescanUnfound = viewModel::queueRescanUnfoundOnly,
                    onSortFoundChange = viewModel::setFoundSortMode,
                    onExcludeFound = viewModel::excludeFoundLed,
                    onPreviewModeChange = viewModel::setReviewPreviewMode,
                    onMatrixCellTapped = viewModel::onMatrixCellTapped,
                    onUpdateGridConfig = viewModel::updateGridConfig,
                    onAutoFitGrid = viewModel::autoFitGridDimensions,
                    onToggleWaveTest = viewModel::toggle2dWaveTest,
                    onUploadFilenameChange = viewModel::setUploadFilename,
                    onConfigure2dChange = viewModel::setConfigure2dOnUpload,
                    onRebootChange = viewModel::setRebootOnUpload,
                    onActivateChange = viewModel::setActivateOnUpload,
                    onAutoBackupChange = viewModel::setAutoBackupOnUpload,
                    onDeployToWled = viewModel::deployToWled,
                    onInspectJson = { viewModel.setShowJsonDialog(true) },
                    onBuildShareIntent = viewModel::buildShareJsonIntent,
                    onToast = viewModel::emitToast,
                )
            }
        }
    }

    if (state.showBackupsSheet) {
        BackupsBottomSheet(
            state = state,
            onDismiss = viewModel::closeBackupsSheet,
            onRefreshDevice = viewModel::triggerRefreshSelectedStatus,
            onResetTo1D = viewModel::resetWledTo1D,
            onCreateBackup = viewModel::createBackupNow,
            onRevertBackup = viewModel::revertToBackup,
            onDeleteBackup = viewModel::deleteBackup,
            onToggleRestorePresets = viewModel::setRestorePresetsOnRevert,
        )
    }

    if (state.showJsonDialog && state.builtMap != null) {
        val built = state.builtMap!!
        val minified = remember(built) { viewModel.getMinifiedLedMapJson() }
        val pretty = remember(built) { viewModel.getPrettyLedMapJson() }
        val summary = "${built.ledmap.width}×${built.ledmap.height} · ${built.stats.mappedCount} mapped LEDs · ${minified.length} bytes (minified)"
        RawJsonInspectorDialog(
            summary = summary,
            prettyJson = pretty,
            minifiedJson = minified,
            onDismiss = { viewModel.setShowJsonDialog(false) },
            onCopied = {
                viewModel.setShowJsonDialog(false)
                viewModel.emitToast("Copied minified ledmap JSON (${minified.length} bytes)!")
            },
        )
    }
}
