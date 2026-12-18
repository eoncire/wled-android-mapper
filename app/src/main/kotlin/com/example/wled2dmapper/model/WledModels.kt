package com.example.wled2dmapper.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class WledMatrixInfo(
    val w: Int,
    val h: Int,
)

@Serializable
data class WledPanelConfig(
    val b: Boolean = false,
    val r: Boolean = false,
    val v: Boolean = false,
    val s: Boolean = false,
    val w: Int = 16,
    val h: Int = 16,
    val x: Int = 0,
    val y: Int = 0,
)

@Serializable
data class WledSegment(
    val id: Int,
    val name: String,
    val start: Int,
    val stop: Int,
    val startY: Int = 0,
    val stopY: Int = 0,
    val is2d: Boolean = false,
    val len: Int,
    val on: Boolean = true,
    val sel: Boolean = false,
    val bri: Int = 255,
    val fx: Int = 0,
)

@Serializable
data class WledDevice(
    val id: String,
    val name: String,
    val host: String,
    val ip: String,
    val mac: String? = null,
    val ver: String? = null,
    val arch: String? = null,
    val ledCount: Int? = null,
    val source: String? = null,
    val addedAt: String? = null,
    val updatedAt: String? = null,
)

data class WledStatus(
    val name: String,
    val host: String,
    val ip: String,
    val mac: String?,
    val ver: String,
    val arch: String,
    val ledCount: Int,
    val matrix: WledMatrixInfo?,
    val is2d: Boolean,
    val on: Boolean,
    val bri: Int,
    val ledmap: Int,
    val mainseg: Int,
    val activeSegmentId: Int,
    val segments: List<WledSegment>,
    val rawState: JsonObject,
    val existingLedMaps: List<String> = emptyList(),
)

data class ScanScope(
    val scanAll: Boolean,
    val segmentId: Int,
    val segStart: Int,
    val segLen: Int,
    val totalLeds: Int,
    val label: String,
)

enum class ScanProtocol(val wireValue: String, val displayName: String) {
    HTTP("http", "HTTP JSON API"),
    DDP("ddp", "DDP Fast UDP (4048)"),
}

enum class ScanMode(val displayName: String, val shortHint: String) {
    SEQUENTIAL("Sequential (1-by-1)", "Highest isolation · 1 LED per frame"),
    FAST_PARALLEL("Fast Parallel (Coded)", "ChaosDisplay-inspired 4-batch coded scan · O(log N) frames"),
}

enum class ScanLedColor(val label: String, val rgb: List<Int>) {
    WHITE("Pure White", listOf(255, 255, 255)),
    GREEN("Bright Green", listOf(0, 255, 0)),
    RED("Bright Red", listOf(255, 0, 0)),
    BLUE("Bright Blue", listOf(0, 128, 255)),
}

@Serializable
data class RoiRect(
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
)

data class LedCommandEntry(
    val relIdx: Int,
    val physicalIndex: Int,
    val color: List<Int> = listOf(255, 255, 255),
)

@Serializable
data class LedScanTarget(
    val physicalIndex: Int,
    val relIdx: Int,
)

data class LedDetectionResult(
    val found: Boolean,
    val x: Float?,
    val y: Float?,
    val pixelX: Float?,
    val pixelY: Float?,
    val peakDelta: Float,
    val rawPeak: Float,
    val noiseFloor: Float,
    val snr: Float,
    val blobPixels: Int,
    val delta: FloatArray? = null,
)

@Serializable
data class ScanRecord(
    val physicalIndex: Int,
    val relIdx: Int,
    val found: Boolean,
    val x: Float?,
    val y: Float?,
    val peakDelta: Float = 0f,
    val snr: Float = 0f,
    val noiseFloor: Float = 0f,
    val blobPixels: Int = 0,
)

@Serializable
data class ScanMeta(
    val deviceName: String,
    val host: String,
    val scopeLabel: String,
    val segmentId: Int,
    val scanAll: Boolean,
    val segStart: Int,
    val segLen: Int,
    val totalLeds: Int,
    val frameAspect: Float,
    val scannedAt: String,
)

@Serializable
data class GridConfig(
    val name: String = "WLED 2D Map",
    val width: Int = 16,
    val height: Int = 24,
    val preserveAspect: Boolean = true,
    val flipX: Boolean = false,
    val flipY: Boolean = false,
)

@Serializable
data class ScanSession(
    val id: String,
    val mapName: String,
    val savedAt: String,
    val meta: ScanMeta,
    val results: List<ScanRecord>,
    val gridConfig: GridConfig,
    val snapshotPath: String? = null,
)

@Serializable
data class WledLedMap(
    val n: String,
    val width: Int,
    val height: Int,
    val map: List<Int>,
)

data class LedPlacement(
    val physicalIndex: Int,
    val relIdx: Int,
    val col: Int,
    val row: Int,
    val idealX: Float,
    val idealY: Float,
    val displaced: Boolean,
    val displacement: Float,
)

data class LedMapStats(
    val totalCells: Int,
    val mappedCount: Int,
    val emptyCells: Int,
    val collisionCount: Int,
    val overflowCount: Int,
    val maxDisplacement: Float,
)

data class BuiltLedMap(
    val ledmap: WledLedMap,
    val placements: List<LedPlacement>,
    val stats: LedMapStats,
)

@Serializable
data class BackupMeta(
    val id: String,
    val label: String,
    val isOriginal: Boolean = false,
    val deviceId: String,
    val deviceName: String,
    val host: String,
    val mac: String? = null,
    val ver: String? = null,
    val arch: String? = null,
    val ledCount: Int? = null,
    val is2d: Boolean = false,
    val matrix: WledMatrixInfo? = null,
    val createdAt: String,
    val ledmapFiles: List<String> = emptyList(),
    val hasPresets: Boolean = false,
)

@Serializable
data class WledBackup(
    val meta: BackupMeta,
    val cfg: JsonObject? = null,
    val presets: JsonObject? = null,
    val state: JsonObject? = null,
    val ledmaps: Map<String, String> = emptyMap(),
)

data class UploadFileResult(
    val ok: Boolean,
    val filename: String,
    val endpoint: String,
    val bytes: Int,
    val verified: Boolean,
)

data class DeployResult(
    val ok: Boolean,
    val filename: String,
    val bytes: Int,
    val endpoint: String,
    val verified: Boolean,
    val matrixConfigured: Boolean,
    val width: Int,
    val height: Int,
    val activatedSlot: Int?,
    val rebooted: Boolean,
    val status: WledStatus?,
    val originalBackupCreated: Boolean = false,
)

data class Reset1DResult(
    val ok: Boolean,
    val deletedMaps: List<String>,
    val deleteErrors: List<String>,
    val remainingMaps: List<String>,
    val rebooted: Boolean,
    val verified1D: Boolean,
    val status: WledStatus?,
)

data class RestoreBackupResult(
    val ok: Boolean,
    val backupId: String,
    val label: String,
    val restoredMode: String,
    val deletedMaps: List<String>,
    val restoredMaps: List<String>,
    val remainingMaps: List<String>,
    val presetsRestored: Boolean,
    val status: WledStatus?,
)

data class ActiveMarker(
    val x: Float,
    val y: Float,
    val found: Boolean,
    val label: String,
)

data class HeatmapOverlay(
    val delta: FloatArray,
    val width: Int,
    val height: Int,
    val threshold: Float,
)

data class CameraLockStatus(
    val locked: Boolean = false,
    val aeLocked: Boolean = false,
    val afLocked: Boolean = false,
    val awbLocked: Boolean = false,
    val message: String = "",
)
