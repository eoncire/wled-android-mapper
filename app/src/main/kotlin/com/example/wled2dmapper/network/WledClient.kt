package com.example.wled2dmapper.network

import com.example.wled2dmapper.model.BackupMeta
import com.example.wled2dmapper.model.DeployResult
import com.example.wled2dmapper.model.LedCommandEntry
import com.example.wled2dmapper.model.Reset1DResult
import com.example.wled2dmapper.model.RestoreBackupResult
import com.example.wled2dmapper.model.ScanProtocol
import com.example.wled2dmapper.model.UploadFileResult
import com.example.wled2dmapper.model.WledBackup
import com.example.wled2dmapper.model.WledDevice
import com.example.wled2dmapper.model.WledLedMap
import com.example.wled2dmapper.model.WledMatrixInfo
import com.example.wled2dmapper.model.WledPanelConfig
import com.example.wled2dmapper.model.WledSegment
import com.example.wled2dmapper.model.WledStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure Kotlin port of server/wledClient.js with proven WLED 0.15.1 compatibility:
 *  - Explicit non-chunked Content-Length raw RFC-7578 multipart uploads to /upload (fallback /edit) + read-back verify
 *  - DELETE /edit multipart + query fallback
 *  - POST /settings/2D with SOMP=1/0, MPC, P0W, P0H, etc.
 *  - Safe /json/cfg restore that NEVER touches nw, ap, or wifi keys
 *  - Fast DDP UDP port 4048 streaming (480 LEDs/packet)
 *  - Compact range/single seg.i JSON illumination payloads
 */
class WledClient(
    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build(),
) {
    companion object {
        const val DDP_PORT = 4048
        const val DDP_MAX_LEDS_PER_PACKET = 480
        private val LEDMAP_FILE_REGEX = Regex("^/?ledmap\\d*\\.json$", RegexOption.IGNORE_CASE)
        private val UPLOAD_NAME_REGEX = Regex("^ledmap([1-9])?\\.json$", RegexOption.IGNORE_CASE)
        private val IPV4_REGEX = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
        private val JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            isLenient = true
        }
    }

    data class NormalizedHost(
        val clean: String,
        val hostname: String,
        val port: Int,
        val baseUrl: String,
    )

    data class MultipartField(
        val name: String,
        val value: ByteArray,
        val filename: String? = null,
        val contentType: String? = null,
    )

    data class MultipartPayload(
        val body: ByteArray,
        val contentType: String,
        val contentLength: Int,
    )

    data class PrepareScanResult(
        val savedState: JsonObject,
        val ledCount: Int,
        val protocol: ScanProtocol,
    )

    fun normalizeHost(rawHost: String): NormalizedHost {
        var clean = rawHost.trim()
        clean = clean.replace(Regex("^https?://", RegexOption.IGNORE_CASE), "")
            .replace(Regex("/.*$"), "")
        if (clean.isEmpty()) {
            throw IllegalArgumentException("WLED host/IP is required")
        }
        val parts = clean.split(":")
        val hostname = parts[0]
        val port = parts.getOrNull(1)?.toIntOrNull()
        val baseUrl = if (port != null) "http://$hostname:$port" else "http://$hostname"
        return NormalizedHost(clean = clean, hostname = hostname, port = port ?: 80, baseUrl = baseUrl)
    }

    /**
     * Builds a raw RFC-7578 multipart/form-data ByteArray with an exact Content-Length.
     * Prevents chunked Transfer-Encoding and filename percent-encoding issues on ESPAsyncWebServer.
     */
    fun buildMultipartBody(fields: List<MultipartField>): MultipartPayload {
        val boundary = "----WledMapperBoundary${System.currentTimeMillis().toString(36)}${UUID.randomUUID().toString().take(6)}"
        val out = ByteArrayOutputStream()
        val crlf = "\r\n".toByteArray(StandardCharsets.UTF_8)

        for (field in fields) {
            val header = buildString {
                append("--").append(boundary).append("\r\n")
                append("Content-Disposition: form-data; name=\"").append(field.name).append("\"")
                if (field.filename != null) {
                    append("; filename=\"").append(field.filename).append("\"")
                }
                append("\r\n")
                if (field.contentType != null) {
                    append("Content-Type: ").append(field.contentType).append("\r\n")
                }
                append("\r\n")
            }
            out.write(header.toByteArray(StandardCharsets.UTF_8))
            out.write(field.value)
            out.write(crlf)
        }

        out.write("--$boundary--\r\n".toByteArray(StandardCharsets.UTF_8))
        val bodyBytes = out.toByteArray()
        return MultipartPayload(
            body = bodyBytes,
            contentType = "multipart/form-data; boundary=$boundary",
            contentLength = bodyBytes.size,
        )
    }

    private fun clientWithTimeout(timeoutMs: Long): OkHttpClient {
        return baseClient.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
    }

    private suspend fun fetchJsonElement(
        host: String,
        endpoint: String,
        method: String = "GET",
        jsonBody: String? = null,
        timeoutMs: Long = 4500L,
    ): JsonElement = withContext(Dispatchers.IO) {
        val norm = normalizeHost(host)
        val reqBuilder = Request.Builder().url("${norm.baseUrl}$endpoint")
        if (method == "POST") {
            val bytes = (jsonBody ?: "{}").toByteArray(StandardCharsets.UTF_8)
            val body = bytes.toRequestBody("application/json; charset=utf-8".toMediaType())
            reqBuilder.post(body)
        } else {
            reqBuilder.get()
        }
        clientWithTimeout(timeoutMs).newCall(reqBuilder.build()).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                throw IOException("WLED HTTP ${res.code} on $endpoint${if (text.isNotEmpty()) ": ${text.take(120)}" else ""}")
            }
            JSON.parseToJsonElement(text)
        }
    }

    suspend fun getDeviceStatus(host: String, timeoutMs: Long = 4000L): WledStatus {
        val norm = normalizeHost(host)
        val root = fetchJsonElement(norm.clean, "/json", timeoutMs = timeoutMs).jsonObject
        val info = root["info"]?.jsonObject
            ?: throw IOException("Host ${norm.clean} did not return a valid WLED /json payload")
        val ledsObj = info["leds"]?.jsonObject
            ?: throw IOException("Host ${norm.clean} did not return WLED leds info")
        val stateObj = root["state"]?.jsonObject
            ?: throw IOException("Host ${norm.clean} did not return WLED state")

        val totalLeds = ledsObj["count"]?.jsonPrimitive?.intOrNull ?: 0
        val matrixObj = ledsObj["matrix"]?.jsonObject
        val matrixW = matrixObj?.get("w")?.jsonPrimitive?.intOrNull ?: 0
        val matrixH = matrixObj?.get("h")?.jsonPrimitive?.intOrNull ?: 0
        val matrix = if (matrixW > 0 && matrixH > 0) WledMatrixInfo(matrixW, matrixH) else null
        val is2d = matrix != null

        val rawSegs = stateObj["seg"]?.jsonArray ?: JsonArray(emptyList())
        val segments = rawSegs.mapIndexedNotNull { idx, elem ->
            val s = elem as? JsonObject ?: return@mapIndexedNotNull null
            val start = s["start"]?.jsonPrimitive?.intOrNull ?: 0
            val stop = s["stop"]?.jsonPrimitive?.intOrNull ?: return@mapIndexedNotNull null
            if (stop <= start) return@mapIndexedNotNull null
            val id = s["id"]?.jsonPrimitive?.intOrNull ?: idx
            val startY = s["startY"]?.jsonPrimitive?.intOrNull ?: 0
            val stopY = s["stopY"]?.jsonPrimitive?.intOrNull ?: 0
            val segIs2d = stopY > startY && stopY > 1
            val explicitLen = s["len"]?.jsonPrimitive?.intOrNull
            // On WLED 0.15/0.16, 2D segments report `len = stop - start` (X-width only),
            // so always compute width * height when the segment is 2D.
            val len = when {
                segIs2d -> (stop - start) * (stopY - startY)
                explicitLen != null && explicitLen > 0 -> explicitLen
                else -> max(0, stop - start)
            }
            WledSegment(
                id = id,
                name = s["n"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: "Segment $id",
                start = start,
                stop = stop,
                startY = startY,
                stopY = stopY,
                is2d = segIs2d,
                len = len,
                on = s["on"]?.jsonPrimitive?.booleanOrNull ?: true,
                sel = s["sel"]?.jsonPrimitive?.booleanOrNull ?: false,
                bri = s["bri"]?.jsonPrimitive?.intOrNull ?: 255,
                fx = s["fx"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }

        val mainseg = stateObj["mainseg"]?.jsonPrimitive?.intOrNull ?: 0
        val selectedSeg = segments.firstOrNull { it.sel }
            ?: segments.firstOrNull { it.id == mainseg }
            ?: segments.firstOrNull()

        return WledStatus(
            name = info["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: norm.hostname,
            host = norm.clean,
            ip = info["ip"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: norm.hostname,
            mac = info["mac"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() },
            ver = info["ver"]?.jsonPrimitive?.content ?: "unknown",
            arch = info["arch"]?.jsonPrimitive?.content ?: "unknown",
            ledCount = totalLeds,
            matrix = matrix,
            is2d = is2d,
            on = stateObj["on"]?.jsonPrimitive?.booleanOrNull ?: false,
            bri = stateObj["bri"]?.jsonPrimitive?.intOrNull ?: 128,
            ledmap = stateObj["ledmap"]?.jsonPrimitive?.intOrNull ?: 0,
            mainseg = mainseg,
            activeSegmentId = selectedSeg?.id ?: 0,
            segments = segments,
            rawState = stateObj,
        )
    }

    suspend fun probeWledInfo(host: String, timeoutMs: Long = 1500L, source: String? = null): WledDevice {
        val norm = normalizeHost(host)
        val info = fetchJsonElement(norm.clean, "/json/info", timeoutMs = timeoutMs).jsonObject
        val ledsObj = info["leds"]?.jsonObject ?: throw IOException("Not a WLED device")
        val count = ledsObj["count"]?.jsonPrimitive?.intOrNull ?: throw IOException("Not a WLED device")
        val ver = info["ver"]?.jsonPrimitive?.content ?: throw IOException("Not a WLED device")
        val ip = info["ip"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: norm.hostname
        val mac = info["mac"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        val resolvedHost = if (norm.port != 80) norm.clean else ip
        return WledDevice(
            id = mac ?: ip,
            name = info["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: norm.hostname,
            host = resolvedHost,
            ip = ip,
            mac = mac,
            ver = ver,
            arch = info["arch"]?.jsonPrimitive?.content ?: "unknown",
            ledCount = count,
            source = source,
        )
    }

    suspend fun listLedMaps(host: String): List<String> {
        val norm = normalizeHost(host)
        val endpoints = listOf("/edit?list=/", "/edit?func=list&path=/")
        for (ep in endpoints) {
            try {
                val elem = fetchJsonElement(norm.clean, ep, timeoutMs = 4000L)
                val arr = elem as? JsonArray ?: continue
                return arr.mapNotNull { item ->
                    val rawName = when (item) {
                        is JsonPrimitive -> item.content
                        is JsonObject -> item["name"]?.jsonPrimitive?.content
                        else -> null
                    }
                    rawName?.takeIf { LEDMAP_FILE_REGEX.matches(it) }?.removePrefix("/")
                }.sorted()
            } catch (_: Exception) {
                // Try fallback endpoint
            }
        }
        return emptyList()
    }

    /**
     * Uploads a file to WLED flash via POST /upload (primary) with fallback to POST /edit,
     * sending explicit non-chunked Content-Length, then reads back to verify.
     */
    suspend fun uploadFileToWled(
        host: String,
        remoteFilename: String,
        contentString: String,
        contentType: String = "application/json",
    ): UploadFileResult = withContext(Dispatchers.IO) {
        val norm = normalizeHost(host)
        val cleanName = remoteFilename.trimStart('/')
        require(cleanName.isNotEmpty()) { "Remote filename is required" }
        val remotePath = "/$cleanName"
        val contentBytes = contentString.toByteArray(StandardCharsets.UTF_8)

        val multipart = buildMultipartBody(
            listOf(
                MultipartField(
                    name = "data",
                    value = contentBytes,
                    filename = remotePath,
                    contentType = contentType,
                ),
            ),
        )

        val client = clientWithTimeout(12_000L)
        val endpoints = listOf("/upload", "/edit")
        var usedEndpoint: String? = null
        var lastError: Exception? = null

        for (endpoint in endpoints) {
            try {
                // Known-size ByteArray RequestBody guarantees exact Content-Length (non-chunked)
                val body = multipart.body.toRequestBody(multipart.contentType.toMediaType())
                val request = Request.Builder()
                    .url("${norm.baseUrl}$endpoint")
                    .header("Content-Length", multipart.contentLength.toString())
                    .post(body)
                    .build()
                client.newCall(request).execute().use { res ->
                    if (res.isSuccessful) {
                        usedEndpoint = endpoint
                    } else {
                        val txt = res.body?.string().orEmpty()
                        lastError = IOException("HTTP ${res.code} on $endpoint${if (txt.isNotEmpty()) ": ${txt.take(120)}" else ""}")
                    }
                }
                if (usedEndpoint != null) break
            } catch (e: Exception) {
                lastError = e
            }
        }

        if (usedEndpoint == null) {
            throw lastError ?: IOException("Failed to upload $remotePath to WLED")
        }

        // Read-back verification
        var verified = false
        try {
            val checkReq = Request.Builder().url("${norm.baseUrl}$remotePath").get().build()
            clientWithTimeout(4000L).newCall(checkReq).execute().use { checkRes ->
                if (checkRes.isSuccessful) {
                    val readText = checkRes.body?.string().orEmpty()
                    verified = readText.isNotEmpty()
                }
            }
        } catch (_: Exception) {
            // Some restricted builds may not serve directly
        }

        UploadFileResult(
            ok = true,
            filename = cleanName,
            endpoint = usedEndpoint,
            bytes = contentBytes.size,
            verified = verified,
        )
    }

    /**
     * Checks whether a file still exists on WLED flash by attempting a lightweight GET.
     */
    private suspend fun fileExistsOnWled(host: String, cleanName: String): Boolean = withContext(Dispatchers.IO) {
        val norm = normalizeHost(host)
        try {
            val req = Request.Builder().url("${norm.baseUrl}/$cleanName").get().build()
            clientWithTimeout(3000L).newCall(req).execute().use { res ->
                res.isSuccessful
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Deletes a file from WLED LittleFS/SPIFFS across all firmware generations:
     *  - WLED 0.16+: GET /edit?func=delete&path=/ledmap.json (new WLED File Editor)
     *  - WLED 0.14/0.15: DELETE /edit with multipart path=/ledmap.json
     *  - Legacy fallback: DELETE /edit?path=/ledmap.json
     * Verifies the file is actually gone after each attempt because some WLED builds
     * return HTTP 200 HTML even when an unsupported delete verb was ignored.
     */
    suspend fun deleteFileFromWled(host: String, remoteFilename: String): Boolean = withContext(Dispatchers.IO) {
        val norm = normalizeHost(host)
        val cleanName = remoteFilename.trimStart('/')
        require(cleanName.isNotEmpty()) { "Filename is required" }
        val remotePath = "/$cleanName"
        val encodedPath = URLEncoder.encode(remotePath, "UTF-8")

        val client = clientWithTimeout(6000L)
        var deleted = false
        var lastErr: Exception? = null

        // Attempt 1: WLED 0.16+ File Editor endpoint (GET /edit?func=delete&path=/ledmap.json)
        try {
            val req = Request.Builder()
                .url("${norm.baseUrl}/edit?func=delete&path=$encodedPath")
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                if (res.isSuccessful && !fileExistsOnWled(host, cleanName)) {
                    deleted = true
                } else if (!res.isSuccessful) {
                    lastErr = IOException("GET /edit?func=delete HTTP ${res.code}")
                }
            }
        } catch (e: Exception) {
            lastErr = e
        }

        // Attempt 2: WLED 0.14/0.15 SPIFFSEditor (DELETE /edit with multipart path)
        if (!deleted) {
            try {
                val multipart = buildMultipartBody(
                    listOf(
                        MultipartField(name = "path", value = remotePath.toByteArray(StandardCharsets.UTF_8)),
                    ),
                )
                val body = multipart.body.toRequestBody(multipart.contentType.toMediaType())
                val req = Request.Builder()
                    .url("${norm.baseUrl}/edit")
                    .header("Content-Length", multipart.contentLength.toString())
                    .delete(body)
                    .build()
                client.newCall(req).execute().use { res ->
                    if (res.isSuccessful && !fileExistsOnWled(host, cleanName)) {
                        deleted = true
                    } else if (!res.isSuccessful) {
                        lastErr = IOException("DELETE /edit HTTP ${res.code}")
                    }
                }
            } catch (e: Exception) {
                lastErr = e
            }
        }

        // Attempt 3: Fallback query string DELETE /edit?path=/ledmap.json
        if (!deleted) {
            try {
                val req = Request.Builder()
                    .url("${norm.baseUrl}/edit?path=$encodedPath")
                    .delete()
                    .build()
                client.newCall(req).execute().use { res ->
                    if (res.isSuccessful && !fileExistsOnWled(host, cleanName)) {
                        deleted = true
                    } else if (!res.isSuccessful) {
                        lastErr = IOException("DELETE /edit?path HTTP ${res.code}")
                    }
                }
            } catch (e: Exception) {
                lastErr = e
            }
        }

        if (!deleted && !fileExistsOnWled(host, cleanName)) {
            deleted = true
        }

        if (!deleted) {
            throw lastErr ?: IOException("Could not delete $remotePath from WLED")
        }
        true
    }

    /**
     * Configures WLED 2D Matrix settings (or resets to 1D Strip via SOMP=0) via POST /settings/2D.
     */
    suspend fun configure2dMatrix(
        host: String,
        enabled: Boolean,
        width: Int = 16,
        height: Int = 16,
        panels: List<WledPanelConfig>? = null,
    ) = withContext(Dispatchers.IO) {
        val norm = normalizeHost(host)
        val pairs = mutableListOf<Pair<String, String>>()

        if (!enabled) {
            pairs += "SOMP" to "0"
            pairs += "MPC" to "1"
        } else {
            val effectivePanels = if (!panels.isNullOrEmpty()) {
                panels
            } else {
                listOf(
                    WledPanelConfig(
                        b = false,
                        r = false,
                        v = false,
                        s = false,
                        w = width.coerceIn(1, 255),
                        h = height.coerceIn(1, 255),
                        x = 0,
                        y = 0,
                    ),
                )
            }
            pairs += "SOMP" to "1"
            pairs += "MPC" to effectivePanels.size.toString()
            effectivePanels.forEachIndexed { idx, p ->
                pairs += "P${idx}B" to if (p.b) "1" else "0"
                pairs += "P${idx}R" to if (p.r) "1" else "0"
                pairs += "P${idx}V" to if (p.v) "1" else "0"
                if (p.s) pairs += "P${idx}S" to "on"
                pairs += "P${idx}W" to p.w.coerceIn(1, 255).toString()
                pairs += "P${idx}H" to p.h.coerceIn(1, 255).toString()
                pairs += "P${idx}X" to p.x.coerceIn(0, 255).toString()
                pairs += "P${idx}Y" to p.y.coerceIn(0, 255).toString()
            }
        }

        val encoded = pairs.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val bytes = encoded.toByteArray(StandardCharsets.UTF_8)
        val req = Request.Builder()
            .url("${norm.baseUrl}/settings/2D")
            .header("Content-Length", bytes.size.toString())
            .post(bytes.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()

        clientWithTimeout(8000L).newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                val txt = res.body?.string().orEmpty()
                throw IOException("WLED 2D settings update failed (HTTP ${res.code}): ${txt.take(120)}")
            }
        }
    }

    /**
     * Reboots WLED cleanly and polls until it comes back online.
     */
    suspend fun rebootAndWait(host: String, timeoutMs: Long = 18_000L): WledStatus? {
        try {
            fetchJsonElement(host, "/json/state", method = "POST", jsonBody = """{"rb":true}""", timeoutMs = 3500L)
        } catch (_: Exception) {
            // Device may immediately close socket on reboot
        }

        val deadline = System.currentTimeMillis() + timeoutMs
        delay(2200L)

        while (System.currentTimeMillis() < deadline) {
            try {
                return getDeviceStatus(host, timeoutMs = 2000L)
            } catch (_: Exception) {
                delay(750L)
            }
        }
        return null
    }

    /**
     * Captures a full backup of WLED cfg, presets.json, live state, and existing ledmap*.json files.
     */
    suspend fun captureFullBackup(
        host: String,
        label: String? = null,
        isOriginal: Boolean = false,
    ): WledBackup = withContext(Dispatchers.IO) {
        val norm = normalizeHost(host)
        val status = getDeviceStatus(host, timeoutMs = 5000L)
        val cfg = try {
            fetchJsonElement(host, "/json/cfg", timeoutMs = 5000L).jsonObject
        } catch (_: Exception) {
            null
        }
        val ledmapNames = listLedMaps(host)

        val presets = try {
            val req = Request.Builder().url("${norm.baseUrl}/presets.json").get().build()
            clientWithTimeout(4000L).newCall(req).execute().use { res ->
                if (res.isSuccessful) {
                    val txt = res.body?.string().orEmpty()
                    if (txt.isNotBlank()) JSON.parseToJsonElement(txt) as? JsonObject else null
                } else null
            }
        } catch (_: Exception) {
            null
        }

        val ledmaps = linkedMapOf<String, String>()
        for (name in ledmapNames) {
            try {
                val req = Request.Builder().url("${norm.baseUrl}/$name").get().build()
                clientWithTimeout(4000L).newCall(req).execute().use { res ->
                    if (res.isSuccessful) {
                        val txt = res.body?.string().orEmpty()
                        if (txt.isNotEmpty()) ledmaps[name] = txt
                    }
                }
            } catch (_: Exception) {
                // skip unreadable map
            }
        }

        val deviceId = status.mac ?: status.ip
        val nowIso = Instant.now().toString()
        val autoLabel = label?.takeIf { it.isNotBlank() }
            ?: if (isOriginal) "Original (Pre-Map Backup)" else "Backup ${nowIso.take(16).replace('T', ' ')}"

        WledBackup(
            meta = BackupMeta(
                id = if (isOriginal) "original_pre_map" else "backup_${System.currentTimeMillis()}",
                label = autoLabel,
                isOriginal = isOriginal,
                deviceId = deviceId,
                deviceName = status.name,
                host = status.ip,
                mac = status.mac,
                ver = status.ver,
                arch = status.arch,
                ledCount = status.ledCount,
                is2d = status.is2d,
                matrix = status.matrix,
                createdAt = nowIso,
                ledmapFiles = ledmaps.keys.toList(),
                hasPresets = presets != null && presets.isNotEmpty(),
            ),
            cfg = cfg,
            presets = presets,
            state = status.rawState,
            ledmaps = ledmaps,
        )
    }

    /**
     * Checks /json/cfg and /json to see whether WLED currently reports 2D matrix mode.
     * Note: WLED 0.16+ returns `matrix: {"mpc": 0, "panels": []}` in 1D mode, so only
     * treat cfg.hw.led.matrix as 2D when mpc > 0 and panels is non-empty.
     */
    private suspend fun isWledCurrently2d(host: String): Boolean {
        return try {
            val status = getDeviceStatus(host, timeoutMs = 3000L)
            if (status.is2d) return true
            val cfg = fetchJsonElement(host, "/json/cfg", timeoutMs = 3000L).jsonObject
            val matrix = cfg["hw"]?.jsonObject?.get("led")?.jsonObject?.get("matrix") as? JsonObject
                ?: return false
            val mpc = matrix["mpc"]?.jsonPrimitive?.intOrNull ?: 0
            val panels = matrix["panels"] as? JsonArray
            mpc > 0 && !panels.isNullOrEmpty()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Waits for WLED 0.15.x main loop to flush `doSerializeConfig` to LittleFS (/cfg.json)
     * before triggering a reboot. Works around a firmware race in wled.cpp where
     * `if (doReboot && (!doInitBusses || !doSerializeConfig)) reset();` can reboot before
     * /settings/2D changes are written to flash if {"rb":true} arrives immediately.
     */
    private suspend fun waitFor2dConfigFlush(host: String, expected2d: Boolean) {
        for (attempt in 0 until 4) {
            delay(450L)
            val currently2d = isWledCurrently2d(host)
            if (currently2d == expected2d) {
                // Extra settle time so LittleFS cfg.json write completes cleanly before reboot
                delay(550L)
                return
            }
            if (attempt == 1 && !expected2d) {
                // Retry SOMP=0 once in case ESP32 was busy during first POST
                runCatching { configure2dMatrix(host, enabled = false) }
            }
        }
        delay(600L)
    }

    /**
     * Uploads ledmap*.json, configures WLED 2D Matrix (SOMP=1), reboots, activates slot, and unfreezes Segment 0.
     */
    suspend fun deployLedMapAndConfigure(
        host: String,
        filename: String = "ledmap.json",
        ledmap: WledLedMap,
        configure2d: Boolean = true,
        activate: Boolean = true,
        reboot: Boolean = true,
    ): DeployResult {
        val cleanName = filename.trimStart('/')
        require(UPLOAD_NAME_REGEX.matches(cleanName)) {
            "Filename must be ledmap.json or ledmap1.json through ledmap9.json"
        }

        val serialized = JSON.encodeToString(ledmap)

        // 1. Upload with explicit non-chunked Content-Length & read-back verify
        val uploadResult = uploadFileToWled(host, cleanName, serialized, "application/json")

        // 2. Configure 2D Matrix dimensions if requested
        var matrixConfigured = false
        if (configure2d && ledmap.width > 0 && ledmap.height > 0) {
            configure2dMatrix(host, enabled = true, width = ledmap.width, height = ledmap.height)
            matrixConfigured = true
        }

        // 3. Determine ledmap slot index (0 for ledmap.json, 1..9 for ledmap1..9.json)
        val match = UPLOAD_NAME_REGEX.find(cleanName)
        val slot = match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

        // 4. Wait for cfg.json flash flush before rebooting (avoids WLED 0.15.x doSerializeConfig race)
        var onlineStatus: WledStatus? = null
        if (reboot) {
            if (matrixConfigured) {
                waitFor2dConfigFlush(host, expected2d = true)
            }
            onlineStatus = rebootAndWait(host, timeoutMs = 20_000L)
        }

        // 5. Activate slot & unfreeze Segment 0 across the full 2D matrix
        var activatedSlot: Int? = null
        try {
            val statePayload = buildJsonObject {
                put("on", true)
                put("live", false)
                put("lor", 0)
                if (activate) {
                    put("ledmap", slot)
                    activatedSlot = slot
                }
                put(
                    "seg",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("id", 0)
                                if (matrixConfigured && ledmap.width > 0 && ledmap.height > 0) {
                                    put("start", 0)
                                    put("stop", ledmap.width)
                                    put("startY", 0)
                                    put("stopY", ledmap.height)
                                }
                                put("on", true)
                                put("frz", false)
                            },
                        )
                    },
                )
            }
            fetchJsonElement(host, "/json/state", method = "POST", jsonBody = statePayload.toString(), timeoutMs = 5000L)
            onlineStatus = try {
                getDeviceStatus(host, 4000L)
            } catch (_: Exception) {
                onlineStatus
            }
        } catch (_: Exception) {
            // Device may still be finishing startup
        }

        return DeployResult(
            ok = true,
            filename = cleanName,
            bytes = uploadResult.bytes,
            endpoint = uploadResult.endpoint,
            verified = uploadResult.verified,
            matrixConfigured = matrixConfigured,
            width = ledmap.width,
            height = ledmap.height,
            activatedSlot = activatedSlot,
            rebooted = reboot,
            status = onlineStatus,
        )
    }

    /**
     * Deletes ledmap file(s), switches 2D Configuration to 1D Strip (SOMP=0), reboots, and unfreezes Segment 0.
     */
    suspend fun resetToNormal1D(
        host: String,
        deleteAllLedMaps: Boolean = true,
        reboot: Boolean = true,
    ): Reset1DResult {
        val existingMaps = listLedMaps(host)
        val targets = if (deleteAllLedMaps) {
            existingMaps
        } else {
            existingMaps.filter { it.equals("ledmap.json", ignoreCase = true) }
        }

        val deletedMaps = mutableListOf<String>()
        val deleteErrors = mutableListOf<String>()
        for (name in targets) {
            try {
                deleteFileFromWled(host, name)
                deletedMaps += name
            } catch (e: Exception) {
                deleteErrors += "$name: ${e.message}"
            }
        }

        configure2dMatrix(host, enabled = false)

        var status: WledStatus? = null
        if (reboot) {
            // Wait until WLED's main loop flushes SOMP=0 to cfg.json on flash BEFORE sending {"rb":true}
            waitFor2dConfigFlush(host, expected2d = false)
            status = rebootAndWait(host, timeoutMs = 20_000L)
        }

        try {
            val curStatus = status ?: getDeviceStatus(host, 4000L)
            val unfreezePayload = buildJsonObject {
                put("on", true)
                put("live", false)
                put("lor", 0)
                put("ledmap", 0)
                put(
                    "seg",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("id", 0)
                                put("start", 0)
                                put("stop", curStatus.ledCount)
                                put("startY", 0)
                                put("stopY", 1)
                                put("on", true)
                                put("frz", false)
                            },
                        )
                        // Disable any leftover extra 2D segments so Seg 0 owns the full 1D strip
                        for (seg in curStatus.segments) {
                            if (seg.id != 0) {
                                add(
                                    buildJsonObject {
                                        put("id", seg.id)
                                        put("stop", 0)
                                        put("on", false)
                                    },
                                )
                            }
                        }
                    },
                )
            }
            fetchJsonElement(host, "/json/state", method = "POST", jsonBody = unfreezePayload.toString(), timeoutMs = 4500L)
            status = getDeviceStatus(host, 4000L)
        } catch (_: Exception) {
            // keep latest status
        }

        val remainingMaps = listLedMaps(host)
        val verified1D = status?.is2d == false
        return Reset1DResult(
            ok = true,
            deletedMaps = deletedMaps,
            deleteErrors = deleteErrors,
            remainingMaps = remainingMaps,
            rebooted = reboot,
            verified1D = verified1D,
            status = status?.copy(existingLedMaps = remainingMaps),
        )
    }

    /**
     * Safely restores WLED from a saved backup:
     *  - Deletes extra ledmaps not in backup, re-uploads backed-up ledmaps
     *  - Restores 1D/2D matrix config via /settings/2D
     *  - Restores ONLY safe non-network cfg sections (light, def, hw.led minus matrix) — NEVER touches nw/ap/wifi!
     *  - Optionally restores presets.json
     *  - Reboots cleanly and restores original live state with frz=false
     */
    suspend fun restoreFromBackup(
        host: String,
        backup: WledBackup,
        restorePresets: Boolean = false,
        reboot: Boolean = true,
    ): RestoreBackupResult {
        val backupLedMaps = backup.ledmaps
        val existingMaps = listLedMaps(host)

        // 1. Delete extra ledmaps not in backup
        val deletedMaps = mutableListOf<String>()
        for (name in existingMaps) {
            if (!backupLedMaps.containsKey(name)) {
                try {
                    deleteFileFromWled(host, name)
                    deletedMaps += name
                } catch (_: Exception) {
                }
            }
        }

        // 2. Re-upload backed-up ledmaps
        val restoredMaps = mutableListOf<String>()
        for ((name, content) in backupLedMaps) {
            if (content.isNotEmpty()) {
                uploadFileToWled(host, name, content, "application/json")
                restoredMaps += name
            }
        }

        // 3. Restore 1D vs 2D Matrix via /settings/2D
        val backedUpMatrix = backup.cfg?.get("hw")?.jsonObject
            ?.get("led")?.jsonObject
            ?.get("matrix")?.jsonObject
        val backedUpPanels = backedUpMatrix?.get("panels")?.jsonArray?.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            WledPanelConfig(
                b = obj["b"]?.jsonPrimitive?.booleanOrNull ?: false,
                r = obj["r"]?.jsonPrimitive?.booleanOrNull ?: false,
                v = obj["v"]?.jsonPrimitive?.booleanOrNull ?: false,
                s = obj["s"]?.jsonPrimitive?.booleanOrNull ?: false,
                w = obj["w"]?.jsonPrimitive?.intOrNull ?: 16,
                h = obj["h"]?.jsonPrimitive?.intOrNull ?: 16,
                x = obj["x"]?.jsonPrimitive?.intOrNull ?: 0,
                y = obj["y"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }
        val mpc = backedUpMatrix?.get("mpc")?.jsonPrimitive?.intOrNull ?: 0
        val was2d = backup.meta.is2d || (mpc > 0 && !backedUpPanels.isNullOrEmpty())

        if (was2d) {
            configure2dMatrix(
                host = host,
                enabled = true,
                width = backup.meta.matrix?.w ?: backedUpPanels?.firstOrNull()?.w ?: 16,
                height = backup.meta.matrix?.h ?: backedUpPanels?.firstOrNull()?.h ?: 16,
                panels = backedUpPanels,
            )
        } else {
            configure2dMatrix(host = host, enabled = false)
        }

        // 4. Restore ONLY safe non-network sections of cfg (NEVER nw, ap, wifi!)
        if (backup.cfg != null) {
            val safeEntries = linkedMapOf<String, JsonElement>()
            backup.cfg["light"]?.let { safeEntries["light"] = it }
            backup.cfg["def"]?.let { safeEntries["def"] = it }
            val hwLed = backup.cfg["hw"]?.jsonObject?.get("led")?.jsonObject
            if (hwLed != null) {
                val filteredLed = JsonObject(hwLed.filterKeys { it != "matrix" })
                safeEntries["hw"] = buildJsonObject { put("led", filteredLed) }
            }
            if (safeEntries.isNotEmpty()) {
                try {
                    fetchJsonElement(
                        host = host,
                        endpoint = "/json/cfg",
                        method = "POST",
                        jsonBody = JsonObject(safeEntries).toString(),
                        timeoutMs = 5000L,
                    )
                } catch (_: Exception) {
                }
            }
        }

        // 5. Optional presets.json restore
        var presetsRestored = false
        if (restorePresets && backup.presets != null) {
            uploadFileToWled(host, "presets.json", backup.presets.toString(), "application/json")
            presetsRestored = true
        }

        // 6. Wait for cfg.json flush to flash, then reboot cleanly
        val rebootStatus = if (reboot) {
            waitFor2dConfigFlush(host, expected2d = was2d)
            rebootAndWait(host, timeoutMs = 20_000L)
        } else null

        // 7. Restore original live state with all segments unfrozen
        if (backup.state != null) {
            val cleanMap = backup.state.toMutableMap()
            val segArr = backup.state["seg"] as? JsonArray
            if (segArr != null) {
                cleanMap["seg"] = JsonArray(
                    segArr.map { elem ->
                        val s = elem as? JsonObject ?: return@map elem
                        val sCopy = s.toMutableMap()
                        sCopy["frz"] = JsonPrimitive(false)
                        JsonObject(sCopy)
                    },
                )
            }
            try {
                restoreState(host, JsonObject(cleanMap))
            } catch (_: Exception) {
            }
        }

        val remainingMaps = listLedMaps(host)
        val finalStatus = try {
            getDeviceStatus(host, 4500L).copy(existingLedMaps = remainingMaps)
        } catch (_: Exception) {
            rebootStatus?.copy(existingLedMaps = remainingMaps)
        }

        return RestoreBackupResult(
            ok = true,
            backupId = backup.meta.id,
            label = backup.meta.label,
            restoredMode = if (was2d) "2D Matrix" else "1D Strip",
            deletedMaps = deletedMaps,
            restoredMaps = restoredMaps,
            remainingMaps = remainingMaps,
            presetsRestored = presetsRestored,
            status = finalStatus,
        )
    }

    /**
     * Sends raw RGB LED data to WLED over DDP (UDP port 4048).
     */
    suspend fun sendDdpFrame(host: String, rgbBytes: ByteArray) = withContext(Dispatchers.IO) {
        val norm = normalizeHost(host)
        val address = if (IPV4_REGEX.matches(norm.hostname)) {
            InetAddress.getByName(norm.hostname)
        } else {
            InetAddress.getByName(norm.hostname)
        }

        val totalBytes = rgbBytes.size
        val maxChunkBytes = DDP_MAX_LEDS_PER_PACKET * 3
        // For multi-packet strips (>480 LEDs), send twice with a short gap so a single dropped
        // Wi-Fi UDP packet never corrupts an entire bit-plane for upper LED indices.
        val repeats = if (totalBytes > maxChunkBytes) 2 else 1

        DatagramSocket().use { socket ->
            repeat(repeats) { pass ->
                if (pass > 0) delay(12L)
                var offset = 0
                while (offset < totalBytes) {
                    val end = min(offset + maxChunkBytes, totalBytes)
                    val chunkLen = end - offset
                    val isLast = end >= totalBytes

                    val packetBytes = ByteArray(10 + chunkLen)
                    packetBytes[0] = (0x40 or if (isLast) 0x01 else 0x00).toByte() // Version 1 + PUSH
                    packetBytes[1] = 0x00
                    packetBytes[2] = 0x01 // RGB 8-bit
                    packetBytes[3] = 0x01 // Output ID
                    packetBytes[4] = ((offset ushr 24) and 0xFF).toByte()
                    packetBytes[5] = ((offset ushr 16) and 0xFF).toByte()
                    packetBytes[6] = ((offset ushr 8) and 0xFF).toByte()
                    packetBytes[7] = (offset and 0xFF).toByte()
                    packetBytes[8] = ((chunkLen ushr 8) and 0xFF).toByte()
                    packetBytes[9] = (chunkLen and 0xFF).toByte()

                    System.arraycopy(rgbBytes, offset, packetBytes, 10, chunkLen)
                    val packet = DatagramPacket(packetBytes, packetBytes.size, address, DDP_PORT)
                    socket.send(packet)

                    offset = end
                }
            }
        }
    }

    /**
     * Compacts sorted LED indices with matching RGB colors into WLED seg.i range/single tokens.
     */
    internal fun buildCompactLedCommands(entries: List<Pair<Int, List<Int>>>): List<List<JsonElement>> {
        if (entries.isEmpty()) return emptyList()
        val sorted = entries.sortedBy { it.first }
        val commands = mutableListOf<List<JsonElement>>()
        var i = 0
        while (i < sorted.size) {
            val start = sorted[i].first
            val color = sorted[i].second
            var end = start + 1
            var j = i + 1
            while (
                j < sorted.size &&
                sorted[j].first == end &&
                sorted[j].second[0] == color[0] &&
                sorted[j].second[1] == color[1] &&
                sorted[j].second[2] == color[2]
            ) {
                end += 1
                j += 1
            }
            val colorJson = buildJsonArray {
                add(JsonPrimitive(color[0]))
                add(JsonPrimitive(color[1]))
                add(JsonPrimitive(color[2]))
            }
            if (end - start == 1) {
                commands += listOf(JsonPrimitive(start), colorJson)
            } else {
                commands += listOf(JsonPrimitive(start), JsonPrimitive(end), colorJson)
            }
            i = j
        }
        return commands
    }

    suspend fun prepareScan(
        host: String,
        segmentId: Int = 0,
        scanAll: Boolean = false,
        totalLeds: Int = 0,
        brightness: Int = 255,
        protocol: ScanProtocol = ScanProtocol.HTTP,
    ): PrepareScanResult {
        val status = getDeviceStatus(host, timeoutMs = 4500L)
        val savedState = status.rawState
        val ledCount = if (totalLeds > 0) totalLeds else status.ledCount
        val clampedBri = brightness.coerceIn(1, 255)

        if (protocol == ScanProtocol.DDP) {
            val payload = buildJsonObject {
                put("on", true)
                put("bri", clampedBri)
                put("transition", 0)
                put("lor", 0)
            }
            fetchJsonElement(host, "/json/state", method = "POST", jsonBody = payload.toString())
            sendDdpFrame(host, ByteArray(max(1, ledCount) * 3))
            return PrepareScanResult(savedState, ledCount, ScanProtocol.DDP)
        }

        val segUpdates = buildJsonArray {
            if (scanAll) {
                add(
                    buildJsonObject {
                        put("id", 0)
                        put("start", 0)
                        put("stop", ledCount)
                        put("on", true)
                        put("bri", 255)
                        put("fx", 0)
                        put("col", blackColorTriplet())
                        put("i", blackRangeArray(ledCount))
                    },
                )
                for (seg in status.segments) {
                    if (seg.id != 0) {
                        add(
                            buildJsonObject {
                                put("id", seg.id)
                                put("stop", 0)
                                put("on", false)
                            },
                        )
                    }
                }
            } else {
                for (seg in status.segments) {
                    if (seg.id == segmentId) {
                        add(
                            buildJsonObject {
                                put("id", seg.id)
                                put("on", true)
                                put("bri", 255)
                                put("fx", 0)
                                put("col", blackColorTriplet())
                                put("i", blackRangeArray(seg.len))
                            },
                        )
                    } else {
                        add(
                            buildJsonObject {
                                put("id", seg.id)
                                put("on", false)
                                put("col", blackColorTriplet())
                            },
                        )
                    }
                }
            }
        }

        val payload = buildJsonObject {
            put("on", true)
            put("bri", clampedBri)
            put("transition", 0)
            put("live", false)
            put("lor", 1)
            put("seg", segUpdates)
        }
        fetchJsonElement(host, "/json/state", method = "POST", jsonBody = payload.toString())
        return PrepareScanResult(savedState, ledCount, ScanProtocol.HTTP)
    }

    suspend fun illuminateLeds(
        host: String,
        protocol: ScanProtocol = ScanProtocol.HTTP,
        segmentId: Int = 0,
        scanAll: Boolean = false,
        segLen: Int = 1,
        totalLeds: Int = 1,
        brightness: Int = 255,
        leds: List<LedCommandEntry> = emptyList(),
    ) {
        val clampedBri = brightness.coerceIn(1, 255)

        if (protocol == ScanProtocol.DDP) {
            val count = max(1, totalLeds)
            val buf = ByteArray(count * 3)
            for (led in leds) {
                val pIdx = led.physicalIndex
                if (pIdx in 0 until count) {
                    val r = (led.color.getOrNull(0) ?: 255).coerceIn(0, 255)
                    val g = (led.color.getOrNull(1) ?: 255).coerceIn(0, 255)
                    val b = (led.color.getOrNull(2) ?: 255).coerceIn(0, 255)
                    buf[pIdx * 3] = r.toByte()
                    buf[pIdx * 3 + 1] = g.toByte()
                    buf[pIdx * 3 + 2] = b.toByte()
                }
            }
            sendDdpFrame(host, buf)
            return
        }

        val targetSegId = if (scanAll) 0 else segmentId
        val clearLen = max(1, if (scanAll) totalLeds else segLen)

        val normalizedEntries = leds.mapNotNull { l ->
            val idx = if (scanAll) l.physicalIndex else l.relIdx
            if (idx !in 0 until clearLen) return@mapNotNull null
            val color = if (l.color.size >= 3) {
                listOf(
                    l.color[0].coerceIn(0, 255),
                    l.color[1].coerceIn(0, 255),
                    l.color[2].coerceIn(0, 255),
                )
            } else {
                listOf(255, 255, 255)
            }
            idx to color
        }

        val commands = buildCompactLedCommands(normalizedEntries)
        val maxCommandsPerReq = 50

        if (commands.isEmpty()) {
            val payload = buildJsonObject {
                put("on", true)
                put("bri", clampedBri)
                put("transition", 0)
                put(
                    "seg",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("id", targetSegId)
                                put("on", true)
                                put("bri", 255)
                                put("fx", 0)
                                put("i", blackRangeArray(clearLen))
                            },
                        )
                    },
                )
            }
            fetchJsonElement(host, "/json/state", method = "POST", jsonBody = payload.toString())
            return
        }

        var offset = 0
        while (offset < commands.size) {
            val slice = commands.subList(offset, min(offset + maxCommandsPerReq, commands.size))
            val iArray = buildJsonArray {
                if (offset == 0) {
                    add(JsonPrimitive(0))
                    add(JsonPrimitive(clearLen))
                    add(
                        buildJsonArray {
                            add(JsonPrimitive(0))
                            add(JsonPrimitive(0))
                            add(JsonPrimitive(0))
                        },
                    )
                }
                for (tokens in slice) {
                    for (t in tokens) add(t)
                }
            }
            val payload = buildJsonObject {
                put("on", true)
                put("bri", clampedBri)
                put("transition", 0)
                put(
                    "seg",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("id", targetSegId)
                                put("on", true)
                                put("bri", 255)
                                put("fx", 0)
                                put("i", iArray)
                            },
                        )
                    },
                )
            }
            fetchJsonElement(host, "/json/state", method = "POST", jsonBody = payload.toString())
            offset += maxCommandsPerReq
        }
    }

    suspend fun restoreState(host: String, savedState: JsonObject?) {
        if (savedState == null) {
            val payload = buildJsonObject {
                put("live", false)
                put("lor", 0)
                put("seg", buildJsonArray { add(buildJsonObject { put("id", 0); put("frz", false) }) })
            }
            fetchJsonElement(host, "/json/state", method = "POST", jsonBody = payload.toString())
            return
        }

        val payload = buildJsonObject {
            savedState["on"]?.let { put("on", it) }
            savedState["bri"]?.let { put("bri", it) }
            put("transition", savedState["transition"] ?: JsonPrimitive(7))
            put("ledmap", savedState["ledmap"] ?: JsonPrimitive(0))
            put("live", false)
            put("lor", 0)

            val segs = savedState["seg"] as? JsonArray
            if (segs != null) {
                put(
                    "seg",
                    buildJsonArray {
                        for (elem in segs) {
                            val s = elem as? JsonObject ?: continue
                            add(
                                buildJsonObject {
                                    listOf("id", "start", "stop", "startY", "stopY", "on", "bri", "fx", "sx", "ix", "pal", "col")
                                        .forEach { k -> s[k]?.let { put(k, it) } }
                                    put("frz", s["frz"]?.jsonPrimitive?.booleanOrNull ?: false)
                                },
                            )
                        }
                    },
                )
            }
        }
        fetchJsonElement(host, "/json/state", method = "POST", jsonBody = payload.toString())
    }

    private fun blackColorTriplet(): JsonArray = buildJsonArray {
        repeat(3) {
            add(
                buildJsonArray {
                    add(JsonPrimitive(0))
                    add(JsonPrimitive(0))
                    add(JsonPrimitive(0))
                },
            )
        }
    }

    private fun blackRangeArray(length: Int): JsonArray = buildJsonArray {
        add(JsonPrimitive(0))
        add(JsonPrimitive(length))
        add(
            buildJsonArray {
                add(JsonPrimitive(0))
                add(JsonPrimitive(0))
                add(JsonPrimitive(0))
            },
        )
    }
}
