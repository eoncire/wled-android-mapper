package com.example.wled2dmapper.data

import com.example.wled2dmapper.model.BackupMeta
import com.example.wled2dmapper.model.ScanSession
import com.example.wled2dmapper.model.WledBackup
import com.example.wled2dmapper.model.WledDevice
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant

/**
 * Local file-backed persistence for Working Devices, Saved Scan Sessions,
 * Reference Snapshots, and Full WLED Settings Backups.
 * Uses pure java.io.File so it is 100% unit-testable on the JVM.
 */
class LocalStorage(private val rootDir: File) {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
        isLenient = true
    }

    private val devicesFile: File get() = File(rootDir, "working_devices.json")
    private val scansFile: File get() = File(rootDir, "saved_scans.json")
    private val backupsDir: File get() = File(rootDir, "backups")
    private val snapshotsDir: File get() = File(rootDir, "snapshots")

    private fun sanitizeKey(raw: String?): String =
        raw.orEmpty().ifBlank { "device" }
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .take(64)
            .ifBlank { "device" }

    // ======================== Working Devices ========================

    @Synchronized
    fun getWorkingDevices(): List<WledDevice> {
        if (!devicesFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<WledDevice>>(devicesFile.readText())
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun saveWorkingDevices(devices: List<WledDevice>) {
        devicesFile.parentFile?.mkdirs()
        devicesFile.writeText(json.encodeToString(devices))
    }

    @Synchronized
    fun upsertWorkingDevice(device: WledDevice): WledDevice {
        val list = getWorkingDevices().toMutableList()
        val normalizedHost = device.host.ifBlank { device.ip }.trim()
        val id = device.id.ifBlank { device.mac ?: normalizedHost }
        val idx = list.indexOfFirst { d ->
            (!device.mac.isNullOrBlank() && d.mac == device.mac) ||
                d.id == id ||
                d.host == normalizedHost
        }
        val now = Instant.now().toString()
        val entry = device.copy(
            id = id,
            name = device.name.ifBlank { normalizedHost },
            host = normalizedHost,
            ip = device.ip.ifBlank { normalizedHost },
            addedAt = if (idx >= 0) list[idx].addedAt ?: now else now,
            updatedAt = now,
        )
        if (idx >= 0) {
            list[idx] = entry
        } else {
            list.add(entry)
        }
        saveWorkingDevices(list)
        return entry
    }

    @Synchronized
    fun removeWorkingDevice(idOrHost: String): List<WledDevice> {
        val updated = getWorkingDevices().filterNot { it.id == idOrHost || it.host == idOrHost }
        saveWorkingDevices(updated)
        return updated
    }

    // ======================== Saved Scan Sessions ========================

    @Synchronized
    fun getSavedScans(): List<ScanSession> {
        if (!scansFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<ScanSession>>(scansFile.readText())
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun saveSnapshotJpeg(scanId: String, jpegBytes: ByteArray): String {
        snapshotsDir.mkdirs()
        val file = File(snapshotsDir, "${sanitizeKey(scanId)}.jpg")
        file.writeBytes(jpegBytes)
        return file.absolutePath
    }

    @Synchronized
    fun saveScanSession(session: ScanSession): ScanSession {
        val scans = getSavedScans().toMutableList()
        val idx = scans.indexOfFirst { it.id == session.id }
        if (idx >= 0) {
            scans[idx] = session
        } else {
            scans.add(0, session)
        }
        val trimmed = scans.take(30)
        scansFile.parentFile?.mkdirs()
        scansFile.writeText(json.encodeToString(trimmed))
        return session
    }

    @Synchronized
    fun deleteScanSession(id: String): List<ScanSession> {
        val current = getSavedScans()
        current.firstOrNull { it.id == id }?.snapshotPath?.let { path ->
            runCatching { File(path).delete() }
        }
        val updated = current.filterNot { it.id == id }
        scansFile.parentFile?.mkdirs()
        scansFile.writeText(json.encodeToString(updated))
        return updated
    }

    // ======================== WLED Settings Backups ========================

    private fun getDeviceBackupDir(deviceId: String): File =
        File(backupsDir, sanitizeKey(deviceId))

    @Synchronized
    fun saveDeviceBackup(deviceId: String, backup: WledBackup): BackupMeta {
        val safeDev = sanitizeKey(deviceId)
        val safeId = sanitizeKey(backup.meta.id.ifBlank { "backup_${System.currentTimeMillis()}" })
        val dir = getDeviceBackupDir(safeDev)
        dir.mkdirs()
        val file = File(dir, "$safeId.json")

        val normalizedMeta = backup.meta.copy(
            id = safeId,
            deviceId = safeDev,
            ledmapFiles = backup.ledmaps.keys.toList(),
            hasPresets = backup.presets != null && backup.presets.isNotEmpty(),
        )
        val record = backup.copy(meta = normalizedMeta)
        file.writeText(json.encodeToString(record))
        return normalizedMeta
    }

    @Synchronized
    fun listDeviceBackups(deviceId: String? = null): List<BackupMeta> {
        if (!backupsDir.exists()) return emptyList()
        val dirs = if (deviceId != null) {
            listOf(getDeviceBackupDir(deviceId))
        } else {
            backupsDir.listFiles()?.filter { it.isDirectory } ?: emptyList()
        }

        val results = mutableListOf<BackupMeta>()
        for (dir in dirs) {
            if (!dir.exists()) continue
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: continue
            for (file in files) {
                val parsed = runCatching {
                    json.decodeFromString<WledBackup>(file.readText())
                }.getOrNull() ?: continue
                results += parsed.meta.copy(
                    ledmapFiles = parsed.ledmaps.keys.toList(),
                    hasPresets = parsed.presets != null && parsed.presets.isNotEmpty(),
                )
            }
        }

        return results.sortedWith(
            compareByDescending<BackupMeta> { it.isOriginal }
                .thenByDescending { it.createdAt },
        )
    }

    @Synchronized
    fun hasOriginalBackup(deviceId: String): Boolean =
        listDeviceBackups(deviceId).any { it.isOriginal }

    @Synchronized
    fun getDeviceBackup(deviceId: String, backupId: String): WledBackup? {
        val file = File(getDeviceBackupDir(deviceId), "${sanitizeKey(backupId)}.json")
        if (!file.exists()) return null
        return runCatching {
            json.decodeFromString<WledBackup>(file.readText())
        }.getOrNull()
    }

    @Synchronized
    fun deleteDeviceBackup(deviceId: String, backupId: String): List<BackupMeta> {
        val file = File(getDeviceBackupDir(deviceId), "${sanitizeKey(backupId)}.json")
        if (file.exists()) file.delete()
        return listDeviceBackups(deviceId)
    }
}
