package com.example.wled2dmapper.ui

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.wled2dmapper.camera.CameraScannerController
import com.example.wled2dmapper.data.LocalStorage
import com.example.wled2dmapper.model.ActiveMarker
import com.example.wled2dmapper.model.BackupMeta
import com.example.wled2dmapper.model.BuiltLedMap
import com.example.wled2dmapper.model.CameraLockStatus
import com.example.wled2dmapper.model.GridConfig
import com.example.wled2dmapper.model.HeatmapOverlay
import com.example.wled2dmapper.model.LedCommandEntry
import com.example.wled2dmapper.model.LedScanTarget
import com.example.wled2dmapper.model.RoiRect
import com.example.wled2dmapper.model.ScanLedColor
import com.example.wled2dmapper.model.ScanMeta
import com.example.wled2dmapper.model.ScanMode
import com.example.wled2dmapper.model.ScanProtocol
import com.example.wled2dmapper.model.ScanRecord
import com.example.wled2dmapper.model.ScanScope
import com.example.wled2dmapper.model.ScanSession
import com.example.wled2dmapper.model.WledDevice
import com.example.wled2dmapper.model.WledStatus
import com.example.wled2dmapper.network.WledClient
import com.example.wled2dmapper.network.WledDiscoveryManager
import com.example.wled2dmapper.vision.LedDetector
import com.example.wled2dmapper.vision.LedMapper
import com.example.wled2dmapper.vision.ParallelCodedScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.time.Instant
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class AppTab(val title: String) {
    DEVICES("Devices"),
    SCAN("Scanner"),
    REVIEW("Review & 2D"),
}

enum class FoundSortMode(val label: String) {
    INDEX("LED #"),
    DELTA_ASC("Lowest Δ"),
    DELTA_DESC("Highest Δ"),
}

enum class ReviewPreviewMode {
    MATRIX,
    SNAPSHOT,
}

data class MapperUiState(
    val activeTab: AppTab = AppTab.DEVICES,
    // Discovery & Working List
    val workingDevices: List<WledDevice> = emptyList(),
    val discoveredDevices: List<WledDevice> = emptyList(),
    val savedScans: List<ScanSession> = emptyList(),
    val isDiscovering: Boolean = false,
    val discoveryStatus: String = "",
    val isAddingDevice: Boolean = false,
    // Selected Device
    val selectedDevice: WledDevice? = null,
    val wledStatus: WledStatus? = null,
    val selectedScopeKey: String = "0", // segmentId or "all"
    // Camera & ROI
    val cameraRunning: Boolean = false,
    val cameraResolution: String = "",
    val frameAspect: Float = 9f / 16f,
    val cameraLockStatus: CameraLockStatus = CameraLockStatus(),
    val roiDrawingMode: Boolean = false,
    val roi: RoiRect? = null,
    val heatmap: HeatmapOverlay? = null,
    val activeMarker: ActiveMarker? = null,
    // Pre-scan Calibration & Settings
    val testLedIndex: Int = 0,
    val isTestingDetect: Boolean = false,
    val testDetectSummary: String = "",
    val testDetectFound: Boolean? = null,
    val threshold: Float = 35f,
    val settleMs: Int = 200,
    val brightness: Int = 220,
    val scanMode: ScanMode = ScanMode.SEQUENTIAL,
    val protocol: ScanProtocol = ScanProtocol.HTTP,
    val scanColor: ScanLedColor = ScanLedColor.WHITE,
    val periodicDarkRefresh: Boolean = true,
    // Scanning State
    val isScanning: Boolean = false,
    val isPaused: Boolean = false,
    val scanStateBadge: String = "IDLE",
    val progressLabel: String = "Ready to scan",
    val progressPercent: Int = 0,
    val currentScanPhysicalIdx: Int? = null,
    val etaText: String = "—",
    val lastPeakDelta: Float? = null,
    val rescanQueue: List<LedScanTarget>? = null,
    // Scan Results
    val scanMeta: ScanMeta? = null,
    val scanResults: List<ScanRecord> = emptyList(),
    val snapshotBitmap: Bitmap? = null,
    // Review & Unfound Verification
    val reviewPreviewMode: ReviewPreviewMode = ReviewPreviewMode.MATRIX,
    val litPhysicalIndex: Int? = null,
    val unfoundCursor: Int = -1,
    val blinkSelected: Boolean = true,
    val activeVerificationLabel: String = "Tap any unfound LED below to blink it on WLED.",
    val foundSortMode: FoundSortMode = FoundSortMode.INDEX,
    val selectedMatrixCellInfo: String = "Tap any mapped cell to light that physical LED.",
    // 2D Matrix Builder & Wave Test
    val gridConfig: GridConfig = GridConfig(),
    val builtMap: BuiltLedMap? = null,
    val waveRunning: Boolean = false,
    val waveLiveColors: Map<Int, List<Int>>? = null,
    // Deploy Options
    val uploadFilename: String = "ledmap.json",
    val configure2dOnUpload: Boolean = true,
    val rebootOnUpload: Boolean = true,
    val activateOnUpload: Boolean = true,
    val autoBackupOnUpload: Boolean = true,
    val isDeploying: Boolean = false,
    val deployStatusText: String = "",
    // Dialogs & Backups
    val showBackupsSheet: Boolean = false,
    val showJsonDialog: Boolean = false,
    val backups: List<BackupMeta> = emptyList(),
    val isBackupBusy: Boolean = false,
    val backupStatusText: String = "",
    val restorePresetsOnRevert: Boolean = false,
) {
    val foundLeds: List<ScanRecord>
        get() = scanResults.filter { it.found && it.x != null && it.y != null }
    val unfoundLeds: List<ScanRecord>
        get() = scanResults.filter { !it.found }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val wledClient = WledClient()
    val storage = LocalStorage(application.filesDir)
    val discoveryManager = WledDiscoveryManager(application, wledClient)
    val cameraController = CameraScannerController(application)

    private val _uiState = MutableStateFlow(MapperUiState())
    val uiState: StateFlow<MapperUiState> = _uiState.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private var savedWledState: JsonObject? = null
    private var latestSnapshotJpeg: ByteArray? = null
    private var scanJob: Job? = null
    private var blinkJob: Job? = null
    private var waveJob: Job? = null
    private var heatmapClearJob: Job? = null

    @Volatile
    private var abortScanRequested = false

    private val compactJson = Json { encodeDefaults = true }
    private val prettyJson = Json { encodeDefaults = true; prettyPrint = true }

    init {
        loadInitialData()
        observeCameraFlows()
    }

    private fun observeCameraFlows() {
        viewModelScope.launch {
            cameraController.isRunning.collect { running ->
                _uiState.update { it.copy(cameraRunning = running) }
            }
        }
        viewModelScope.launch {
            cameraController.frameAspect.collect { aspect ->
                _uiState.update { it.copy(frameAspect = aspect) }
            }
        }
        viewModelScope.launch {
            cameraController.resolutionText.collect { res ->
                _uiState.update { it.copy(cameraResolution = res) }
            }
        }
        viewModelScope.launch {
            cameraController.lockStatus.collect { lock ->
                _uiState.update { it.copy(cameraLockStatus = lock) }
            }
        }
    }

    private fun loadInitialData() {
        viewModelScope.launch(Dispatchers.IO) {
            val devices = storage.getWorkingDevices()
            val scans = storage.getSavedScans()
            _uiState.update {
                it.copy(
                    workingDevices = devices,
                    savedScans = scans,
                )
            }
        }
    }

    fun emitToast(message: String) {
        _toastEvents.tryEmit(message)
    }

    // ======================== Navigation ========================

    fun switchTab(tab: AppTab) {
        val current = _uiState.value
        if (current.isScanning && tab != AppTab.SCAN) {
            emitToast("Pause or stop the active scan before switching tabs.")
            return
        }
        stopBlink()
        stopWaveTest()
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == AppTab.REVIEW && _uiState.value.scanResults.isNotEmpty()) {
            rebuildMap()
        }
    }

    // ======================== Discovery & Working List ========================

    fun runDiscovery(subnetScan: Boolean) {
        if (_uiState.value.isDiscovering) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDiscovering = true,
                    discoveryStatus = if (subnetScan) {
                        "Scanning mDNS + sweeping /24 LAN subnet…"
                    } else {
                        "Listening for WLED mDNS broadcasts (_wled._tcp)…"
                    },
                )
            }
            try {
                val found = discoveryManager.discover(subnetScan = subnetScan) { progress ->
                    _uiState.update { it.copy(discoveryStatus = progress) }
                }
                _uiState.update {
                    it.copy(
                        discoveredDevices = found,
                        discoveryStatus = if (found.isNotEmpty()) {
                            "Found ${found.size} WLED controller(s) on your network."
                        } else {
                            "No WLED devices responded. Try Deep /24 LAN Sweep or add the IP manually."
                        },
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(discoveryStatus = "Discovery error: ${e.message}") }
                emitToast("Discovery failed: ${e.message}")
            } finally {
                _uiState.update { it.copy(isDiscovering = false) }
            }
        }
    }

    fun addManualDevice(rawHost: String) {
        val trimmed = rawHost.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAddingDevice = true) }
            try {
                val status = wledClient.getDeviceStatus(trimmed, timeoutMs = 4500L)
                val maps = wledClient.listLedMaps(trimmed)
                val fullStatus = status.copy(existingLedMaps = maps)
                val saved = withContext(Dispatchers.IO) {
                    storage.upsertWorkingDevice(
                        WledDevice(
                            id = status.mac ?: status.ip,
                            name = status.name,
                            host = if (trimmed.contains(":")) status.host else status.ip,
                            ip = status.ip,
                            mac = status.mac,
                            ver = status.ver,
                            arch = status.arch,
                            ledCount = status.ledCount,
                        ),
                    )
                }
                val working = withContext(Dispatchers.IO) { storage.getWorkingDevices() }
                _uiState.update {
                    it.copy(
                        workingDevices = working,
                        selectedDevice = saved,
                        wledStatus = fullStatus,
                        selectedScopeKey = defaultScopeKey(fullStatus),
                    )
                }
                refreshBackupsListForSelected()
                emitToast("Added \"${saved.name}\" (${status.ledCount} LEDs)")
            } catch (e: Exception) {
                emitToast("Could not reach $trimmed: ${e.message}")
            } finally {
                _uiState.update { it.copy(isAddingDevice = false) }
            }
        }
    }

    fun selectWorkingDevice(device: WledDevice, openScanner: Boolean = false) {
        _uiState.update { it.copy(selectedDevice = device) }
        viewModelScope.launch {
            val ok = refreshSelectedWledStatus(silent = false)
            if (ok && openScanner) {
                switchTab(AppTab.SCAN)
            }
        }
    }

    fun removeWorkingDevice(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = storage.removeWorkingDevice(id)
            _uiState.update { st ->
                val cleared = st.selectedDevice?.let { it.id == id || it.host == id } == true
                st.copy(
                    workingDevices = updated,
                    selectedDevice = if (cleared) null else st.selectedDevice,
                    wledStatus = if (cleared) null else st.wledStatus,
                )
            }
            emitToast("Removed device from working list.")
        }
    }

    suspend fun refreshSelectedWledStatus(silent: Boolean = false): Boolean {
        val dev = _uiState.value.selectedDevice ?: return false
        return try {
            val status = wledClient.getDeviceStatus(dev.host, timeoutMs = 4500L)
            val maps = wledClient.listLedMaps(dev.host)
            val fullStatus = status.copy(existingLedMaps = maps)

            val updatedDev = withContext(Dispatchers.IO) {
                storage.upsertWorkingDevice(
                    dev.copy(
                        id = status.mac ?: dev.id,
                        name = status.name,
                        ip = status.ip,
                        mac = status.mac,
                        ver = status.ver,
                        arch = status.arch,
                        ledCount = status.ledCount,
                    ),
                )
            }
            val working = withContext(Dispatchers.IO) { storage.getWorkingDevices() }

            _uiState.update { st ->
                val prevScopeValid = st.selectedScopeKey == "all" ||
                    fullStatus.segments.any { it.id.toString() == st.selectedScopeKey }
                st.copy(
                    workingDevices = working,
                    selectedDevice = updatedDev,
                    wledStatus = fullStatus,
                    selectedScopeKey = if (prevScopeValid) st.selectedScopeKey else defaultScopeKey(fullStatus),
                )
            }
            refreshBackupsListForSelected()
            if (!silent) {
                emitToast("Connected to ${fullStatus.name} (${fullStatus.ledCount} LEDs)")
            }
            true
        } catch (e: Exception) {
            if (!silent) {
                emitToast("Could not reach ${dev.name}: ${e.message}")
            }
            false
        }
    }

    fun triggerRefreshSelectedStatus() {
        viewModelScope.launch { refreshSelectedWledStatus(silent = false) }
    }

    private fun defaultScopeKey(status: WledStatus): String {
        return if (status.segments.isNotEmpty()) {
            status.activeSegmentId.toString()
        } else {
            "all"
        }
    }

    fun selectScopeKey(key: String) {
        _uiState.update { st ->
            val scope = computeScanScope(st.wledStatus, key)
            val maxIdx = max(0, (scope?.segLen ?: 1) - 1)
            st.copy(
                selectedScopeKey = key,
                testLedIndex = st.testLedIndex.coerceIn(0, maxIdx),
            )
        }
    }

    fun getSelectedScanScope(): ScanScope? =
        computeScanScope(_uiState.value.wledStatus, _uiState.value.selectedScopeKey)

    private fun computeScanScope(status: WledStatus?, scopeKey: String): ScanScope? {
        if (status == null) return null
        val total = status.ledCount
        if (scopeKey == "all") {
            return ScanScope(
                scanAll = true,
                segmentId = 0,
                segStart = 0,
                segLen = total,
                totalLeds = total,
                label = "Full Physical Output (0–${max(0, total - 1)} · $total LEDs)",
            )
        }
        val segId = scopeKey.toIntOrNull()
        val seg = status.segments.firstOrNull { it.id == segId } ?: status.segments.firstOrNull()
            ?: return ScanScope(
                scanAll = true,
                segmentId = 0,
                segStart = 0,
                segLen = total,
                totalLeds = total,
                label = "Full Output ($total LEDs)",
            )
        return ScanScope(
            scanAll = false,
            segmentId = seg.id,
            segStart = seg.start,
            segLen = seg.len,
            totalLeds = total,
            label = "${seg.name} (#${seg.id}: ${seg.start}–${seg.start + max(0, seg.len - 1)} · ${seg.len} LEDs)",
        )
    }

    // ======================== Camera, Lock, ROI & Calibration ========================

    fun toggleCameraHardwareLock() {
        if (!cameraController.isRunning.value) {
            emitToast("Start camera first to lock exposure & focus.")
            return
        }
        val nextLock = !cameraController.lockStatus.value.locked
        val res = cameraController.setHardwareLock(nextLock)
        emitToast(res.message)
    }

    fun toggleRoiDrawingMode() {
        if (!cameraController.isRunning.value) {
            emitToast("Start camera first to draw an ROI crop box.")
            return
        }
        val next = !_uiState.value.roiDrawingMode
        _uiState.update { it.copy(roiDrawingMode = next) }
        if (next) {
            emitToast("Drag a rectangle over your LEDs on the camera preview.")
        }
    }

    fun updateRoi(rect: RoiRect?, finished: Boolean = false) {
        _uiState.update {
            it.copy(
                roi = rect,
                roiDrawingMode = if (finished) false else it.roiDrawingMode,
            )
        }
        if (finished && rect != null) {
            emitToast("Scan ROI applied. Only LEDs inside the dashed box will be detected.")
        }
    }

    fun clearRoi() {
        _uiState.update { it.copy(roi = null, roiDrawingMode = false) }
        emitToast("Cleared scan ROI.")
    }

    fun setThreshold(value: Float) = _uiState.update { it.copy(threshold = value.coerceIn(10f, 150f)) }
    fun setSettleMs(value: Int) = _uiState.update { it.copy(settleMs = value.coerceIn(60, 600)) }
    fun setBrightness(value: Int) = _uiState.update { it.copy(brightness = value.coerceIn(20, 255)) }
    fun setScanColor(color: ScanLedColor) = _uiState.update { it.copy(scanColor = color) }
    fun setPeriodicDarkRefresh(enabled: Boolean) = _uiState.update { it.copy(periodicDarkRefresh = enabled) }
    fun setTestLedIndex(index: Int) {
        val maxIdx = max(0, (getSelectedScanScope()?.segLen ?: 1) - 1)
        _uiState.update { it.copy(testLedIndex = index.coerceIn(0, maxIdx)) }
    }

    fun setProtocol(protocol: ScanProtocol) {
        _uiState.update { st ->
            val adjustedSettle = when {
                protocol == ScanProtocol.DDP && st.settleMs > 150 -> 110
                protocol == ScanProtocol.HTTP && st.settleMs < 150 -> 200
                else -> st.settleMs
            }
            st.copy(protocol = protocol, settleMs = adjustedSettle)
        }
    }

    fun setScanMode(mode: ScanMode) {
        _uiState.update { st ->
            if (mode == ScanMode.FAST_PARALLEL && st.protocol != ScanProtocol.DDP) {
                st.copy(
                    scanMode = mode,
                    protocol = ScanProtocol.DDP,
                    settleMs = if (st.settleMs > 150) 110 else st.settleMs,
                )
            } else {
                st.copy(scanMode = mode)
            }
        }
        if (mode == ScanMode.FAST_PARALLEL) {
            emitToast("Fast Parallel enabled (switched to DDP UDP for fast multi-LED frames).")
        }
    }

    private suspend fun ensureOriginalBackup(host: String, deviceIdHint: String?): Boolean {
        return try {
            val status = wledClient.getDeviceStatus(host, timeoutMs = 4000L)
            val devId = deviceIdHint ?: status.mac ?: status.ip
            if (withContext(Dispatchers.IO) { storage.hasOriginalBackup(devId) }) {
                return false
            }
            val backup = wledClient.captureFullBackup(host, isOriginal = true)
            withContext(Dispatchers.IO) { storage.saveDeviceBackup(devId, backup) }
            refreshBackupsListForSelected()
            true
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun ensurePreparedForControl(): ScanScope {
        val st = _uiState.value
        val dev = st.selectedDevice ?: throw IllegalStateException("Select a WLED device first.")
        val scope = getSelectedScanScope() ?: throw IllegalStateException("Select a WLED device first.")

        val createdBackup = ensureOriginalBackup(dev.host, dev.id)
        if (createdBackup) {
            emitToast("Saved Original Pre-Map Backup locally for safe rollback.")
        }

        val prep = wledClient.prepareScan(
            host = dev.host,
            segmentId = scope.segmentId,
            scanAll = scope.scanAll,
            totalLeds = scope.totalLeds,
            brightness = st.brightness,
            protocol = st.protocol,
        )
        if (savedWledState == null) {
            savedWledState = prep.savedState
        }
        return scope
    }

    fun runAimAll(turnOn: Boolean) {
        viewModelScope.launch {
            try {
                val st = _uiState.value
                val dev = st.selectedDevice ?: run {
                    emitToast("Select a WLED device first.")
                    return@launch
                }
                val scope = ensurePreparedForControl()
                val leds = if (turnOn) {
                    (0 until scope.segLen).map { idx ->
                        LedCommandEntry(
                            relIdx = idx,
                            physicalIndex = scope.segStart + idx,
                            color = listOf(180, 180, 180),
                        )
                    }
                } else {
                    emptyList()
                }
                wledClient.illuminateLeds(
                    host = dev.host,
                    protocol = st.protocol,
                    segmentId = scope.segmentId,
                    scanAll = scope.scanAll,
                    segLen = scope.segLen,
                    totalLeds = scope.totalLeds,
                    brightness = st.brightness,
                    leds = leds,
                )
                emitToast(if (turnOn) "All segment LEDs illuminated for framing." else "All LEDs turned off.")
            } catch (e: Exception) {
                emitToast("Aim failed: ${e.message}")
            }
        }
    }

    fun restoreWledNow() {
        val host = _uiState.value.selectedDevice?.host ?: _uiState.value.scanMeta?.host ?: return
        stopBlink()
        stopWaveTest()
        viewModelScope.launch {
            try {
                wledClient.restoreState(host, savedWledState)
                savedWledState = null
                _uiState.update { it.copy(litPhysicalIndex = null) }
                emitToast("Restored original WLED state.")
            } catch (e: Exception) {
                emitToast("Restore failed: ${e.message}")
            }
        }
    }

    fun runTestDetect() {
        val st = _uiState.value
        if (st.isScanning || st.isTestingDetect) return
        if (!cameraController.isRunning.value) {
            emitToast("Start the camera first to run Test Detect.")
            return
        }
        val dev = st.selectedDevice
        val scope = getSelectedScanScope()
        if (dev == null || scope == null) {
            emitToast("Select a WLED device first.")
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isTestingDetect = true,
                    testDetectSummary = "Capturing dark baseline & testing LED…",
                    testDetectFound = null,
                )
            }
            try {
                val relIdx = st.testLedIndex.coerceIn(0, max(0, scope.segLen - 1))
                val physicalIndex = scope.segStart + relIdx
                ensurePreparedForControl()

                // Dark baseline
                wledClient.illuminateLeds(
                    host = dev.host,
                    protocol = st.protocol,
                    segmentId = scope.segmentId,
                    scanAll = scope.scanAll,
                    segLen = scope.segLen,
                    totalLeds = scope.totalLeds,
                    brightness = st.brightness,
                    leds = emptyList(),
                )
                delay(max(180L, st.settleMs.toLong()))
                val darkFrame = cameraController.captureAveragedYFrame(frameCount = 3, spacingMs = 35L)

                // Lit LED
                wledClient.illuminateLeds(
                    host = dev.host,
                    protocol = st.protocol,
                    segmentId = scope.segmentId,
                    scanAll = scope.scanAll,
                    segLen = scope.segLen,
                    totalLeds = scope.totalLeds,
                    brightness = st.brightness,
                    leds = listOf(LedCommandEntry(relIdx, physicalIndex, st.scanColor.rgb)),
                )
                delay(st.settleMs.toLong())
                val litFrame = cameraController.captureAveragedYFrame(frameCount = 2, spacingMs = 30L)

                val det = withContext(Dispatchers.Default) {
                    LedDetector.detectLedInFrame(
                        litMap = litFrame.map,
                        darkMap = darkFrame.map,
                        width = litFrame.width,
                        height = litFrame.height,
                        threshold = st.threshold,
                        roi = st.roi,
                        returnDelta = true,
                    )
                }

                val markerX = if (det.found) det.x else det.pixelX?.div(litFrame.width)
                val markerY = if (det.found) det.y else det.pixelY?.div(litFrame.height)
                val marker = if (markerX != null && markerY != null) {
                    ActiveMarker(
                        x = markerX,
                        y = markerY,
                        found = det.found,
                        label = "LED #$physicalIndex (Δ${det.peakDelta})",
                    )
                } else null

                val summary = if (det.found) {
                    "DETECTED! LED #$physicalIndex · Peak Δ ${det.peakDelta} (thr ${st.threshold.toInt()}) · Noise ${det.noiseFloor} · SNR ${det.snr}x"
                } else {
                    "NOT DETECTED LED #$physicalIndex · Peak Δ ${det.peakDelta} (need ≥ ${st.threshold.toInt()}) · Noise ${det.noiseFloor} · SNR ${det.snr}x"
                }

                _uiState.update {
                    it.copy(
                        heatmap = det.delta?.let { d -> HeatmapOverlay(d, litFrame.width, litFrame.height, st.threshold) },
                        activeMarker = marker,
                        testDetectSummary = summary,
                        testDetectFound = det.found,
                    )
                }

                heatmapClearJob?.cancel()
                heatmapClearJob = viewModelScope.launch {
                    delay(5500L)
                    if (!_uiState.value.isScanning) {
                        _uiState.update { it.copy(heatmap = null) }
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        testDetectSummary = "Test failed: ${e.message}",
                        testDetectFound = false,
                    )
                }
                emitToast("Test Detect failed: ${e.message}")
            } finally {
                _uiState.update { it.copy(isTestingDetect = false) }
            }
        }
    }

    // ======================== Sequential 1-LED-at-a-Time Scanner ========================

    fun startScan() {
        val st = _uiState.value
        if (st.isScanning) return

        val dev = st.selectedDevice
        val wledStatus = st.wledStatus
        val scope = getSelectedScanScope()
        if (dev == null || wledStatus == null || scope == null) {
            emitToast("Select a WLED device on the Devices tab first.")
            switchTab(AppTab.DEVICES)
            return
        }
        if (!cameraController.isRunning.value) {
            emitToast("Start the camera and hold steady before scanning.")
            return
        }
        if (scope.segLen <= 0) {
            emitToast("Selected WLED segment has 0 LEDs.")
            return
        }

        stopBlink()
        stopWaveTest()
        heatmapClearJob?.cancel()

        val rescanTargets = st.rescanQueue
        val isRescan = !rescanTargets.isNullOrEmpty()
        val targets = if (isRescan) {
            rescanTargets
        } else {
            (0 until scope.segLen).map { relIdx ->
                LedScanTarget(physicalIndex = scope.segStart + relIdx, relIdx = relIdx)
            }
        }

        val scanMeta = if (!isRescan || st.scanMeta == null) {
            ScanMeta(
                deviceName = wledStatus.name,
                host = dev.host,
                scopeLabel = scope.label,
                segmentId = scope.segmentId,
                scanAll = scope.scanAll,
                segStart = scope.segStart,
                segLen = scope.segLen,
                totalLeds = scope.totalLeds,
                frameAspect = cameraController.frameAspect.value,
                scannedAt = Instant.now().toString(),
            )
        } else {
            st.scanMeta
        }

        abortScanRequested = false
        _uiState.update {
            it.copy(
                isScanning = true,
                isPaused = false,
                heatmap = null,
                activeMarker = null,
                scanMeta = scanMeta,
                scanResults = if (isRescan) it.scanResults else emptyList(),
                scanStateBadge = "PREPARING WLED",
                progressLabel = "Preparing WLED & capturing dark baseline…",
                progressPercent = 0,
                currentScanPhysicalIdx = null,
                etaText = "…",
            )
        }

        scanJob = viewModelScope.launch {
            cameraController.acquireWakeLock()
            try {
                // 1. Auto-backup Original Pre-Map & prepare WLED
                val createdBackup = ensureOriginalBackup(dev.host, dev.id)
                if (createdBackup) {
                    emitToast("Saved Original Pre-Map Backup locally.")
                }

                val protocol = _uiState.value.protocol
                val initialBri = _uiState.value.brightness
                val prep = wledClient.prepareScan(
                    host = dev.host,
                    segmentId = scope.segmentId,
                    scanAll = scope.scanAll,
                    totalLeds = scope.totalLeds,
                    brightness = initialBri,
                    protocol = protocol,
                )
                if (savedWledState == null) {
                    savedWledState = prep.savedState
                }

                delay(450L)

                // Capture reference scene snapshot if full scan or missing
                if (!isRescan || _uiState.value.snapshotBitmap == null) {
                    val shot = cameraController.captureSnapshotJpeg(78)
                    if (shot != null) {
                        latestSnapshotJpeg = shot.second
                        _uiState.update { it.copy(snapshotBitmap = shot.first) }
                    }
                }

                val useFastParallel = !isRescan && _uiState.value.scanMode == ScanMode.FAST_PARALLEL
                val startTimeMs = System.currentTimeMillis()

                if (useFastParallel) {
                    // 2B. Fast Parallel (Coded 4-Batch Differential Bit-Planes + Parity)
                    val plan = ParallelCodedScanner.buildPlan(targets)
                    var framesDone = 0
                    val totalFrames = max(1, plan.totalFrames)

                    for (batch in plan.batches) {
                        if (abortScanRequested) break
                        val capturedPairs = mutableListOf<Pair<FloatArray, FloatArray>>()
                        var frameWidth = 0
                        var frameHeight = 0

                        for (pair in batch.pairs) {
                            while (_uiState.value.isPaused && !abortScanRequested) {
                                _uiState.update { it.copy(scanStateBadge = "PAUSED") }
                                delay(120L)
                            }
                            if (abortScanRequested) break

                            val live = _uiState.value
                            // Compensate for WS2811 shift-out time on long strips (~30us/LED + frame boundary)
                            val ws2811PadMs = (scope.totalLeds / 20).toLong().coerceIn(0L, 100L)
                            val settleMs = live.settleMs.toLong() + ws2811PadMs
                            val liveBri = live.brightness
                            val colorRgb = live.scanColor.rgb
                            val planeLabel = if (pair.isParity) "Parity" else "Bit ${pair.bitIndex + 1}/${batch.indexBits}"

                            // Positive half of bit-plane
                            val posNum = framesDone + 1
                            _uiState.update {
                                it.copy(
                                    scanStateBadge = "BATCH ${batch.batchIndex + 1}/${batch.totalBatches} · $posNum/$totalFrames",
                                    progressLabel = "Batch ${batch.batchIndex + 1}/${batch.totalBatches} · $planeLabel (+) · ${pair.positiveTargets.size} LEDs",
                                    currentScanPhysicalIdx = null,
                                )
                            }
                            wledClient.illuminateLeds(
                                host = dev.host,
                                protocol = protocol,
                                segmentId = scope.segmentId,
                                scanAll = scope.scanAll,
                                segLen = scope.segLen,
                                totalLeds = scope.totalLeds,
                                brightness = liveBri,
                                leds = pair.positiveTargets.map { t -> LedCommandEntry(t.relIdx, t.physicalIndex, colorRgb) },
                            )
                            delay(settleMs)
                            if (abortScanRequested) break
                            val posFrame = cameraController.captureAveragedYFrame(frameCount = 2, spacingMs = 25L)
                            framesDone += 1
                            frameWidth = posFrame.width
                            frameHeight = posFrame.height

                            val pctPos = min(99, ((framesDone.toFloat() / totalFrames) * 100f).roundToInt())
                            val etaPos = if (framesDone > 1) {
                                val elapsedSec = (System.currentTimeMillis() - startTimeMs) / 1000.0
                                formatDuration((totalFrames - framesDone) / (framesDone / max(0.1, elapsedSec)))
                            } else "…"
                            _uiState.update { it.copy(progressPercent = pctPos, etaText = etaPos) }

                            // Negative (complement) half of bit-plane
                            while (_uiState.value.isPaused && !abortScanRequested) {
                                _uiState.update { it.copy(scanStateBadge = "PAUSED") }
                                delay(120L)
                            }
                            if (abortScanRequested) break

                            val negNum = framesDone + 1
                            _uiState.update {
                                it.copy(
                                    scanStateBadge = "BATCH ${batch.batchIndex + 1}/${batch.totalBatches} · $negNum/$totalFrames",
                                    progressLabel = "Batch ${batch.batchIndex + 1}/${batch.totalBatches} · $planeLabel (−) · ${pair.negativeTargets.size} LEDs",
                                )
                            }
                            wledClient.illuminateLeds(
                                host = dev.host,
                                protocol = protocol,
                                segmentId = scope.segmentId,
                                scanAll = scope.scanAll,
                                segLen = scope.segLen,
                                totalLeds = scope.totalLeds,
                                brightness = liveBri,
                                leds = pair.negativeTargets.map { t -> LedCommandEntry(t.relIdx, t.physicalIndex, colorRgb) },
                            )
                            delay(settleMs)
                            if (abortScanRequested) break
                            val negFrame = cameraController.captureAveragedYFrame(frameCount = 2, spacingMs = 25L)
                            framesDone += 1

                            capturedPairs += (posFrame.map to negFrame.map)

                            val pctNeg = min(99, ((framesDone.toFloat() / totalFrames) * 100f).roundToInt())
                            val etaNeg = if (framesDone > 1) {
                                val elapsedSec = (System.currentTimeMillis() - startTimeMs) / 1000.0
                                formatDuration((totalFrames - framesDone) / (framesDone / max(0.1, elapsedSec)))
                            } else "…"
                            _uiState.update { it.copy(progressPercent = pctNeg, etaText = etaNeg) }
                        }

                        if (abortScanRequested || capturedPairs.size != batch.pairs.size) break

                        // Decode this batch immediately so found LEDs pop onto the live overlay!
                        _uiState.update {
                            it.copy(
                                scanStateBadge = "DECODING BATCH ${batch.batchIndex + 1}/${batch.totalBatches}",
                                progressLabel = "Decoding ${batch.targets.size} LEDs in batch ${batch.batchIndex + 1}…",
                            )
                        }
                        val batchRecords = withContext(Dispatchers.Default) {
                            ParallelCodedScanner.decodeBatch(
                                batch = batch,
                                pairFrames = capturedPairs,
                                width = frameWidth,
                                height = frameHeight,
                                threshold = _uiState.value.threshold,
                                roi = _uiState.value.roi,
                            )
                        }
                        val bestDelta = batchRecords.maxOfOrNull { it.peakDelta }
                        _uiState.update { cur ->
                            val mutable = cur.scanResults.toMutableList()
                            for (record in batchRecords) {
                                val idx = mutable.indexOfFirst { it.physicalIndex == record.physicalIndex }
                                if (idx >= 0) mutable[idx] = record else mutable.add(record)
                            }
                            cur.copy(
                                scanResults = mutable,
                                lastPeakDelta = bestDelta ?: cur.lastPeakDelta,
                            )
                        }
                    }
                } else {
                    // 2A. Sequential 1-LED-at-a-time scan (default & Re-scan Unfound Only)
                    _uiState.update {
                        it.copy(
                            scanStateBadge = "DARK BASELINE",
                            progressLabel = "Capturing 4-frame averaged dark baseline…",
                        )
                    }
                    var darkFrame = cameraController.captureAveragedYFrame(frameCount = 4, spacingMs = 35L)
                    var doneInPass = 0

                    for (i in targets.indices) {
                        while (_uiState.value.isPaused && !abortScanRequested) {
                            _uiState.update { it.copy(scanStateBadge = "PAUSED") }
                            delay(120L)
                        }
                        if (abortScanRequested) break

                        val live = _uiState.value
                        val threshold = live.threshold
                        val settleMs = live.settleMs.toLong()
                        val liveBri = live.brightness
                        val colorRgb = live.scanColor.rgb
                        val periodicDark = live.periodicDarkRefresh

                        // Periodic dark-frame refresh every 30 LEDs
                        if (periodicDark && i > 0 && i % 30 == 0) {
                            _uiState.update {
                                it.copy(
                                    scanStateBadge = "REFRESHING BASELINE",
                                    progressLabel = "Refreshing dark baseline (ambient drift compensation)…",
                                )
                            }
                            wledClient.illuminateLeds(
                                host = dev.host,
                                protocol = protocol,
                                segmentId = scope.segmentId,
                                scanAll = scope.scanAll,
                                segLen = scope.segLen,
                                totalLeds = scope.totalLeds,
                                brightness = liveBri,
                                leds = emptyList(),
                            )
                            delay(max(220L, settleMs))
                            darkFrame = cameraController.captureAveragedYFrame(frameCount = 3, spacingMs = 30L)
                        }

                        val target = targets[i]
                        val badge = "SCANNING ${i + 1} / ${targets.size}"
                        val prog = if (isRescan) {
                            "Re-scanning unfound LED #${target.physicalIndex} (${i + 1} of ${targets.size})"
                        } else {
                            "Scanning LED #${target.physicalIndex} (${i + 1} of ${targets.size})"
                        }
                        _uiState.update {
                            it.copy(
                                scanStateBadge = badge,
                                progressLabel = prog,
                                currentScanPhysicalIdx = target.physicalIndex,
                            )
                        }

                        wledClient.illuminateLeds(
                            host = dev.host,
                            protocol = protocol,
                            segmentId = scope.segmentId,
                            scanAll = scope.scanAll,
                            segLen = scope.segLen,
                            totalLeds = scope.totalLeds,
                            brightness = liveBri,
                            leds = listOf(LedCommandEntry(target.relIdx, target.physicalIndex, colorRgb)),
                        )

                        delay(settleMs)
                        if (abortScanRequested) break

                        val litFrame = cameraController.captureAveragedYFrame(frameCount = 2, spacingMs = 25L)
                        val det = withContext(Dispatchers.Default) {
                            LedDetector.detectLedInFrame(
                                litMap = litFrame.map,
                                darkMap = darkFrame.map,
                                width = litFrame.width,
                                height = litFrame.height,
                                threshold = threshold,
                                roi = _uiState.value.roi,
                            )
                        }

                        val record = ScanRecord(
                            physicalIndex = target.physicalIndex,
                            relIdx = target.relIdx,
                            found = det.found,
                            x = det.x,
                            y = det.y,
                            peakDelta = det.peakDelta,
                            snr = det.snr,
                            noiseFloor = det.noiseFloor,
                            blobPixels = det.blobPixels,
                        )

                        doneInPass += 1
                        val pct = min(100, ((doneInPass.toFloat() / targets.size) * 100f).roundToInt())
                        val eta = if (doneInPass > 1) {
                            val elapsedSec = (System.currentTimeMillis() - startTimeMs) / 1000.0
                            val rate = doneInPass / max(0.1, elapsedSec)
                            formatDuration((targets.size - doneInPass) / rate)
                        } else {
                            "…"
                        }

                        _uiState.update { cur ->
                            val mutable = cur.scanResults.toMutableList()
                            val idx = mutable.indexOfFirst { it.physicalIndex == record.physicalIndex }
                            if (idx >= 0) mutable[idx] = record else mutable.add(record)
                            cur.copy(
                                scanResults = mutable,
                                progressPercent = pct,
                                etaText = eta,
                                lastPeakDelta = det.peakDelta,
                                activeMarker = if (det.found && det.x != null && det.y != null) {
                                    ActiveMarker(det.x, det.y, true, "#${target.physicalIndex}")
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }

                // Blank all LEDs cleanly at end of scan
                runCatching {
                    wledClient.illuminateLeds(
                        host = dev.host,
                        protocol = protocol,
                        segmentId = scope.segmentId,
                        scanAll = scope.scanAll,
                        segLen = scope.segLen,
                        totalLeds = scope.totalLeds,
                        brightness = _uiState.value.brightness,
                        leds = emptyList(),
                    )
                }

                _uiState.update { cur ->
                    cur.copy(
                        scanResults = cur.scanResults.sortedBy { it.physicalIndex },
                        activeMarker = null,
                        rescanQueue = null,
                    )
                }

                if (abortScanRequested) {
                    val foundCnt = _uiState.value.foundLeds.size
                    _uiState.update {
                        it.copy(
                            scanStateBadge = "STOPPED",
                            progressLabel = "Scan stopped ($foundCnt found so far).",
                        )
                    }
                    runCatching { wledClient.restoreState(dev.host, savedWledState) }
                    savedWledState = null
                } else {
                    val foundCnt = _uiState.value.foundLeds.size
                    val unfoundCnt = _uiState.value.unfoundLeds.size
                    _uiState.update {
                        it.copy(
                            scanStateBadge = "COMPLETE",
                            progressLabel = "Scan complete! $foundCnt visible, $unfoundCnt unfound.",
                            progressPercent = 100,
                            etaText = "Done",
                        )
                    }
                    if (!isRescan) {
                        val defaultName = "${wledStatus.name} 2D".take(38)
                        _uiState.update { it.copy(gridConfig = it.gridConfig.copy(name = defaultName)) }
                        autoFitGridDimensions()
                    } else {
                        rebuildMap()
                    }
                    emitToast("Scan finished: $foundCnt mapped, $unfoundCnt unfound.")
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        scanStateBadge = "ERROR",
                        progressLabel = "Scan error: ${e.message}",
                    )
                }
                emitToast("Scan failed: ${e.message}")
            } finally {
                _uiState.update { it.copy(isScanning = false, isPaused = false) }
                cameraController.releaseWakeLock()
            }
        }
    }

    fun togglePauseScan() {
        if (!_uiState.value.isScanning) return
        _uiState.update { it.copy(isPaused = !it.isPaused) }
    }

    fun stopScan() {
        abortScanRequested = true
        _uiState.update { it.copy(isPaused = false) }
    }

    fun cancelRescanQueue() {
        _uiState.update { it.copy(rescanQueue = null) }
    }

    // ======================== Review & Unfound Verification ========================

    fun setReviewPreviewMode(mode: ReviewPreviewMode) {
        _uiState.update { it.copy(reviewPreviewMode = mode) }
    }

    fun setBlinkSelected(enabled: Boolean) {
        _uiState.update { it.copy(blinkSelected = enabled) }
        if (!enabled) stopBlink()
    }

    fun setFoundSortMode(mode: FoundSortMode) {
        _uiState.update { it.copy(foundSortMode = mode) }
    }

    private fun stopBlink() {
        blinkJob?.cancel()
        blinkJob = null
    }

    private suspend fun sendReviewIlluminate(leds: List<LedCommandEntry>) {
        val st = _uiState.value
        val host = st.selectedDevice?.host ?: st.scanMeta?.host
            ?: throw IllegalStateException("No WLED device connected.")
        wledClient.illuminateLeds(
            host = host,
            protocol = st.protocol,
            segmentId = st.scanMeta?.segmentId ?: 0,
            scanAll = st.scanMeta?.scanAll ?: false,
            segLen = st.scanMeta?.segLen ?: st.wledStatus?.ledCount ?: 1,
            totalLeds = st.scanMeta?.totalLeds ?: st.wledStatus?.ledCount ?: 1,
            brightness = st.brightness,
            leds = leds,
        )
    }

    fun illuminateSingleLed(record: ScanRecord, color: List<Int> = listOf(255, 50, 50), allowBlink: Boolean = true) {
        stopBlink()
        stopWaveTest()
        val unfoundList = _uiState.value.unfoundLeds
        val cursorIdx = unfoundList.indexOfFirst { it.physicalIndex == record.physicalIndex }

        _uiState.update {
            it.copy(
                litPhysicalIndex = record.physicalIndex,
                unfoundCursor = if (cursorIdx >= 0) cursorIdx else it.unfoundCursor,
                activeVerificationLabel = "Illuminating LED #${record.physicalIndex}" +
                    if (record.relIdx != record.physicalIndex) " (seg #${record.relIdx})" else "",
            )
        }

        val entry = listOf(LedCommandEntry(record.relIdx, record.physicalIndex, color))
        viewModelScope.launch {
            try {
                sendReviewIlluminate(entry)
                if (allowBlink && _uiState.value.blinkSelected) {
                    blinkJob = viewModelScope.launch {
                        var on = true
                        while (isActive) {
                            delay(480L)
                            on = !on
                            try {
                                sendReviewIlluminate(if (on) entry else emptyList())
                            } catch (_: Exception) {
                                break
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                emitToast("Could not illuminate LED #${record.physicalIndex}: ${e.message}")
            }
        }
    }

    fun stepUnfound(delta: Int) {
        val unfound = _uiState.value.unfoundLeds
        if (unfound.isEmpty()) return
        val cur = _uiState.value.unfoundCursor
        val next = if (cur < 0) {
            if (delta > 0) 0 else unfound.size - 1
        } else {
            (cur + delta + unfound.size) % unfound.size
        }
        _uiState.update { it.copy(unfoundCursor = next) }
        illuminateSingleLed(unfound[next], color = listOf(255, 45, 45), allowBlink = true)
    }

    fun illuminateAllUnfound() {
        stopBlink()
        stopWaveTest()
        val unfound = _uiState.value.unfoundLeds
        if (unfound.isEmpty()) {
            emitToast("All LEDs were found — no unfound LEDs to light!")
            return
        }
        viewModelScope.launch {
            try {
                sendReviewIlluminate(
                    unfound.map { LedCommandEntry(it.relIdx, it.physicalIndex, listOf(255, 35, 35)) },
                )
                _uiState.update {
                    it.copy(
                        litPhysicalIndex = null,
                        activeVerificationLabel = "Illuminating ALL ${unfound.size} unfound LEDs in RED",
                    )
                }
                emitToast("Lit ${unfound.size} unfound LEDs in RED.")
            } catch (e: Exception) {
                emitToast("Error: ${e.message}")
            }
        }
    }

    fun illuminateCompareFoundVsUnfound() {
        stopBlink()
        stopWaveTest()
        viewModelScope.launch {
            try {
                val st = _uiState.value
                val leds = st.foundLeds.map { LedCommandEntry(it.relIdx, it.physicalIndex, listOf(0, 210, 60)) } +
                    st.unfoundLeds.map { LedCommandEntry(it.relIdx, it.physicalIndex, listOf(255, 30, 30)) }
                sendReviewIlluminate(leds)
                _uiState.update {
                    it.copy(
                        litPhysicalIndex = null,
                        activeVerificationLabel = "GREEN = Mapped (Found) · RED = Omitted (Unfound)",
                    )
                }
                emitToast("Showing Found (GREEN) vs Unfound (RED).")
            } catch (e: Exception) {
                emitToast("Error: ${e.message}")
            }
        }
    }

    fun turnAllReviewLedsOff() {
        stopBlink()
        stopWaveTest()
        viewModelScope.launch {
            try {
                sendReviewIlluminate(emptyList())
                _uiState.update {
                    it.copy(
                        litPhysicalIndex = null,
                        activeVerificationLabel = "All LEDs turned off.",
                    )
                }
            } catch (e: Exception) {
                emitToast("Error: ${e.message}")
            }
        }
    }

    fun excludeFoundLed(physicalIndex: Int) {
        _uiState.update { st ->
            val updated = st.scanResults.map { rec ->
                if (rec.physicalIndex == physicalIndex) {
                    rec.copy(found = false, x = null, y = null)
                } else rec
            }
            st.copy(scanResults = updated)
        }
        rebuildMap()
        emitToast("Excluded LED #$physicalIndex (omitted from ledmap.json).")
    }

    fun queueRescanUnfoundOnly() {
        val unfound = _uiState.value.unfoundLeds
        if (unfound.isEmpty()) return
        stopBlink()
        stopWaveTest()
        _uiState.update {
            it.copy(
                rescanQueue = unfound.map { u -> LedScanTarget(u.physicalIndex, u.relIdx) },
                activeTab = AppTab.SCAN,
            )
        }
        emitToast("Queued ${unfound.size} unfound LEDs for re-scan.")
    }

    // ======================== 2D Matrix Builder & Wave Test ========================

    fun autoFitGridDimensions() {
        val st = _uiState.value
        val aspect = st.scanMeta?.frameAspect ?: st.frameAspect
        val suggested = LedMapper.suggestGridDimensions(st.foundLeds, frameAspect = aspect)
        _uiState.update {
            it.copy(gridConfig = it.gridConfig.copy(width = suggested.width, height = suggested.height))
        }
        rebuildMap()
    }

    fun updateGridConfig(transform: (GridConfig) -> GridConfig) {
        _uiState.update { it.copy(gridConfig = transform(it.gridConfig)) }
        rebuildMap()
    }

    fun rebuildMap() {
        val st = _uiState.value
        val aspect = st.scanMeta?.frameAspect ?: st.frameAspect
        val built = LedMapper.buildWledLedMap(st.foundLeds, st.gridConfig, frameAspect = aspect)
        _uiState.update { it.copy(builtMap = built) }
    }

    fun onMatrixCellTapped(col: Int, row: Int, physicalIndex: Int) {
        if (physicalIndex < 0) {
            _uiState.update { it.copy(selectedMatrixCellInfo = "Cell ($col, $row) → Empty (-1)") }
            return
        }
        _uiState.update { it.copy(selectedMatrixCellInfo = "Cell ($col, $row) → Physical LED #$physicalIndex") }
        val rec = _uiState.value.scanResults.firstOrNull { it.physicalIndex == physicalIndex }
        if (rec != null) {
            illuminateSingleLed(rec, color = listOf(56, 189, 248), allowBlink = false)
        }
    }

    fun stopWaveTest() {
        waveJob?.cancel()
        waveJob = null
        _uiState.update { it.copy(waveRunning = false, waveLiveColors = null) }
    }

    fun toggle2dWaveTest() {
        if (_uiState.value.waveRunning) {
            stopWaveTest()
            turnAllReviewLedsOff()
            return
        }
        val built = _uiState.value.builtMap
        if (built == null || built.placements.isEmpty()) {
            emitToast("No mapped LEDs to animate.")
            return
        }
        stopBlink()
        _uiState.update { it.copy(waveRunning = true) }

        val width = built.ledmap.width
        val height = built.ledmap.height
        val placements = built.placements
        val frameDelay = if (_uiState.value.protocol == ScanProtocol.DDP) 55L else 150L

        waveJob = viewModelScope.launch {
            try {
                // Pass 1: Left-to-Right rainbow band; Pass 2: Top-to-Bottom rainbow band
                for (f in 0 until 36) {
                    if (!isActive || !_uiState.value.waveRunning) break
                    val horizontal = f < 18
                    val phase = (f % 18) / 17f
                    val leds = mutableListOf<LedCommandEntry>()
                    val colorMap = hashMapOf<Int, List<Int>>()

                    for (p in placements) {
                        val coord = if (horizontal) {
                            p.col.toFloat() / max(1, width - 1)
                        } else {
                            p.row.toFloat() / max(1, height - 1)
                        }
                        val dist = abs(coord - phase)
                        val rgb = if (dist < 0.22f) {
                            val intensity = max(0.15f, 1f - dist / 0.22f)
                            hsvToRgb((coord * 0.75f + phase * 0.4f) % 1f, 1f, intensity)
                        } else {
                            listOf(0, 0, 0)
                        }
                        colorMap[p.physicalIndex] = rgb
                        if (rgb[0] + rgb[1] + rgb[2] > 0) {
                            leds += LedCommandEntry(p.relIdx, p.physicalIndex, rgb)
                        }
                    }

                    _uiState.update { it.copy(waveLiveColors = colorMap) }
                    sendReviewIlluminate(leds)
                    delay(frameDelay)
                }
            } catch (e: Exception) {
                emitToast("2D Wave Test error: ${e.message}")
            } finally {
                stopWaveTest()
            }
        }
    }

    // ======================== Export, Share & One-Click Deploy ========================

    fun setUploadFilename(name: String) = _uiState.update { it.copy(uploadFilename = name) }
    fun setConfigure2dOnUpload(v: Boolean) = _uiState.update { it.copy(configure2dOnUpload = v) }
    fun setRebootOnUpload(v: Boolean) = _uiState.update { it.copy(rebootOnUpload = v) }
    fun setActivateOnUpload(v: Boolean) = _uiState.update { it.copy(activateOnUpload = v) }
    fun setAutoBackupOnUpload(v: Boolean) = _uiState.update { it.copy(autoBackupOnUpload = v) }
    fun setShowJsonDialog(show: Boolean) = _uiState.update { it.copy(showJsonDialog = show) }

    fun getMinifiedLedMapJson(): String {
        val map = _uiState.value.builtMap?.ledmap ?: return ""
        return compactJson.encodeToString(map)
    }

    fun getPrettyLedMapJson(): String {
        val map = _uiState.value.builtMap?.ledmap ?: return ""
        return prettyJson.encodeToString(map)
    }

    fun buildShareJsonIntent(): Intent? {
        val map = _uiState.value.builtMap?.ledmap ?: return null
        val filename = _uiState.value.uploadFilename.ifBlank { "ledmap.json" }
        val app = getApplication<Application>()
        val exportDir = File(app.cacheDir, "exports").apply { mkdirs() }
        val outFile = File(exportDir, filename)
        outFile.writeText(prettyJson.encodeToString(map))
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", outFile)
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, filename)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun deployToWled() {
        val st = _uiState.value
        val built = st.builtMap ?: return
        val host = st.selectedDevice?.host ?: st.scanMeta?.host
        if (host == null) {
            emitToast("Select a WLED device on the Devices tab to deploy.")
            return
        }
        val deviceId = st.selectedDevice?.id ?: st.wledStatus?.mac ?: host

        stopBlink()
        stopWaveTest()

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDeploying = true,
                    deployStatusText = "Uploading /${st.uploadFilename}" +
                        (if (st.configure2dOnUpload) ", configuring 2D Matrix (${built.ledmap.width}×${built.ledmap.height})" else "") +
                        (if (st.rebootOnUpload) ", and rebooting WLED…" else "…"),
                )
            }
            try {
                var backupCreated = false
                if (st.autoBackupOnUpload) {
                    backupCreated = ensureOriginalBackup(host, deviceId)
                }

                val res = wledClient.deployLedMapAndConfigure(
                    host = host,
                    filename = st.uploadFilename,
                    ledmap = built.ledmap,
                    configure2d = st.configure2dOnUpload,
                    activate = st.activateOnUpload,
                    reboot = st.rebootOnUpload,
                )

                val parts = mutableListOf(
                    "Uploaded /${res.filename} (${res.bytes} bytes${if (res.verified) ", verified" else ""})",
                )
                if (res.matrixConfigured) parts += "2D Matrix set to ${res.width}×${res.height}"
                if (res.rebooted) parts += "WLED rebooted"
                if (res.activatedSlot != null) parts += "slot #${res.activatedSlot} active"
                if (backupCreated) parts += "Original backup saved"

                val msg = "${parts.joinToString(" · ")}!"
                _uiState.update { it.copy(deployStatusText = msg) }
                emitToast(msg)
                refreshSelectedWledStatus(silent = true)
            } catch (e: Exception) {
                val msg = "Deploy failed: ${e.message}"
                _uiState.update { it.copy(deployStatusText = msg) }
                emitToast(msg)
            } finally {
                _uiState.update { it.copy(isDeploying = false) }
            }
        }
    }

    // ======================== Saved Scan Sessions ========================

    fun saveCurrentScanSession() {
        val st = _uiState.value
        val meta = st.scanMeta ?: return
        if (st.scanResults.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val scanId = "scan_${System.currentTimeMillis()}"
            val snapPath = latestSnapshotJpeg?.let { bytes ->
                storage.saveSnapshotJpeg(scanId, bytes)
            }
            val session = ScanSession(
                id = scanId,
                mapName = st.gridConfig.name.ifBlank { meta.deviceName },
                savedAt = Instant.now().toString(),
                meta = meta,
                results = st.scanResults,
                gridConfig = st.gridConfig,
                snapshotPath = snapPath,
            )
            storage.saveScanSession(session)
            val all = storage.getSavedScans()
            _uiState.update { it.copy(savedScans = all) }
            emitToast("Scan session saved locally!")
        }
    }

    fun loadScanSession(session: ScanSession) {
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                session.snapshotPath?.let { path ->
                    val f = File(path)
                    if (f.exists()) BitmapFactory.decodeFile(path) else null
                }
            }
            _uiState.update {
                it.copy(
                    scanMeta = session.meta,
                    scanResults = session.results,
                    gridConfig = session.gridConfig,
                    snapshotBitmap = bmp,
                    activeTab = AppTab.REVIEW,
                )
            }
            rebuildMap()
            val match = _uiState.value.workingDevices.firstOrNull {
                it.host == session.meta.host || it.ip == session.meta.host
            }
            if (match != null) {
                selectWorkingDevice(match, openScanner = false)
            }
            emitToast("Loaded scan (${session.results.count { it.found }} visible / ${session.results.count { !it.found }} unfound).")
        }
    }

    fun deleteScanSession(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = storage.deleteScanSession(id)
            _uiState.update { it.copy(savedScans = updated) }
            emitToast("Deleted saved scan.")
        }
    }

    // ======================== Settings Backups & Reset to 1D ========================

    fun openBackupsSheet() {
        _uiState.update { it.copy(showBackupsSheet = true, backupStatusText = "") }
        viewModelScope.launch {
            refreshSelectedWledStatus(silent = true)
            refreshBackupsListForSelected()
        }
    }

    fun closeBackupsSheet() {
        _uiState.update { it.copy(showBackupsSheet = false) }
    }

    fun setRestorePresetsOnRevert(enabled: Boolean) {
        _uiState.update { it.copy(restorePresetsOnRevert = enabled) }
    }

    private fun getActiveDeviceIdForBackup(): String? {
        val st = _uiState.value
        return st.selectedDevice?.id ?: st.wledStatus?.mac ?: st.selectedDevice?.host
    }

    private fun refreshBackupsListForSelected() {
        val devId = getActiveDeviceIdForBackup()
        viewModelScope.launch(Dispatchers.IO) {
            val list = if (devId != null) storage.listDeviceBackups(devId) else emptyList()
            _uiState.update { it.copy(backups = list) }
        }
    }

    fun createBackupNow(customLabel: String) {
        val dev = _uiState.value.selectedDevice ?: return
        val devId = getActiveDeviceIdForBackup() ?: dev.host
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBackupBusy = true,
                    backupStatusText = "Downloading cfg, presets, state & ledmaps from WLED…",
                )
            }
            try {
                val backup = wledClient.captureFullBackup(dev.host, label = customLabel.trim().ifBlank { null })
                val meta = withContext(Dispatchers.IO) { storage.saveDeviceBackup(devId, backup) }
                refreshBackupsListForSelected()
                _uiState.update { it.copy(backupStatusText = "Saved backup \"${meta.label}\" locally.") }
                emitToast("Backup \"${meta.label}\" saved!")
            } catch (e: Exception) {
                _uiState.update { it.copy(backupStatusText = "Backup failed: ${e.message}") }
                emitToast("Backup failed: ${e.message}")
            } finally {
                _uiState.update { it.copy(isBackupBusy = false) }
            }
        }
    }

    fun revertToBackup(meta: BackupMeta) {
        val dev = _uiState.value.selectedDevice ?: return
        stopBlink()
        stopWaveTest()
        val restorePresets = _uiState.value.restorePresetsOnRevert
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBackupBusy = true,
                    backupStatusText = "Reverting WLED to \"${meta.label}\" (preserving Wi-Fi credentials) & rebooting…",
                )
            }
            try {
                val backup = withContext(Dispatchers.IO) { storage.getDeviceBackup(meta.deviceId, meta.id) }
                    ?: throw IllegalStateException("Backup file not found on device.")
                val res = wledClient.restoreFromBackup(
                    host = dev.host,
                    backup = backup,
                    restorePresets = restorePresets,
                    reboot = true,
                )
                val msg = "Reverted WLED to \"${res.label}\" (${res.restoredMode})" +
                    (if (res.deletedMaps.isNotEmpty()) " · removed ${res.deletedMaps.joinToString(", ")}" else "") +
                    (if (res.restoredMaps.isNotEmpty()) " · restored ${res.restoredMaps.joinToString(", ")}" else "") + "!"
                _uiState.update { it.copy(backupStatusText = msg) }
                emitToast(msg)
                refreshSelectedWledStatus(silent = true)
            } catch (e: Exception) {
                _uiState.update { it.copy(backupStatusText = "Revert failed: ${e.message}") }
                emitToast("Revert failed: ${e.message}")
            } finally {
                _uiState.update { it.copy(isBackupBusy = false) }
            }
        }
    }

    fun deleteBackup(meta: BackupMeta) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = storage.deleteDeviceBackup(meta.deviceId, meta.id)
            _uiState.update { it.copy(backups = updated) }
            emitToast("Deleted backup \"${meta.label}\".")
        }
    }

    fun resetWledTo1D() {
        val dev = _uiState.value.selectedDevice ?: run {
            emitToast("Select a WLED device first.")
            return
        }
        stopBlink()
        stopWaveTest()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBackupBusy = true,
                    backupStatusText = "Deleting ledmap*.json, setting 1D Strip (SOMP=0), and rebooting…",
                )
            }
            try {
                val res = wledClient.resetToNormal1D(dev.host, deleteAllLedMaps = true, reboot = true)
                val del = if (res.deletedMaps.isNotEmpty()) "Deleted ${res.deletedMaps.joinToString(", ")}. " else ""
                val msg = if (res.verified1D) {
                    "${del}WLED verified in 1D Strip mode & rebooted — all LEDs ready!"
                } else {
                    "${del}Sent 1D reset, but WLED still reports 2D mode. Check if Settings PIN lock is enabled in WLED."
                }
                _uiState.update { it.copy(backupStatusText = msg) }
                emitToast(msg)
                refreshSelectedWledStatus(silent = true)
            } catch (e: Exception) {
                _uiState.update { it.copy(backupStatusText = "Reset failed: ${e.message}") }
                emitToast("Reset failed: ${e.message}")
            } finally {
                _uiState.update { it.copy(isBackupBusy = false) }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        scanJob?.cancel()
        stopBlink()
        stopWaveTest()
        cameraController.shutdown()
    }

    companion object {
        fun formatDuration(seconds: Double): String {
            if (!seconds.isFinite() || seconds < 0) return "—"
            val s = seconds.roundToInt()
            val mins = s / 60
            val rem = s % 60
            return if (mins > 0) "${mins}m ${rem.toString().padStart(2, '0')}s" else "${rem}s"
        }

        fun hsvToRgb(h: Float, s: Float, v: Float): List<Int> {
            val i = floor(h * 6f).toInt()
            val f = h * 6f - i
            val p = v * (1f - s)
            val q = v * (1f - f * s)
            val t = v * (1f - (1f - f) * s)
            val (r, g, b) = when (i % 6) {
                0 -> Triple(v, t, p)
                1 -> Triple(q, v, p)
                2 -> Triple(p, v, t)
                3 -> Triple(p, q, v)
                4 -> Triple(t, p, v)
                else -> Triple(v, p, q)
            }
            return listOf((r * 255f).roundToInt(), (g * 255f).roundToInt(), (b * 255f).roundToInt())
        }
    }
}
