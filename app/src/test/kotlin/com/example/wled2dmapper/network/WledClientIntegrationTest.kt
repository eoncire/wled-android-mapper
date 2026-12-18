package com.example.wled2dmapper.network

import com.example.wled2dmapper.data.LocalStorage
import com.example.wled2dmapper.model.LedCommandEntry
import com.example.wled2dmapper.model.ScanProtocol
import com.example.wled2dmapper.model.WledLedMap
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.URLDecoder
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Full MockWebServer integration test suite matching proven WLED 0.15.1 firmware behavior:
 *  - GET /json & /edit?list=/
 *  - POST /json/state compact seg.i range illumination
 *  - POST /upload explicit non-chunked Content-Length + GET read-back verification + POST /settings/2D (SOMP=1)
 *  - Reset to 1D (DELETE /edit + SOMP=0 + unfreeze Seg 0)
 *  - Full Backup & Safe Revert NEVER sending nw / ap / wifi keys to /json/cfg
 */
class WledClientIntegrationTest {

    private lateinit var server: MockWebServer
    private lateinit var client: WledClient
    private lateinit var tempDir: File
    private lateinit var storage: LocalStorage

    private val mockFs = ConcurrentHashMap<String, String>()
    private val receivedStatePosts = CopyOnWriteArrayList<JsonObject>()
    private val received2dPosts = CopyOnWriteArrayList<Map<String, String>>()
    private val receivedCfgPosts = CopyOnWriteArrayList<JsonObject>()
    private val uploadRequests = CopyOnWriteArrayList<RecordedRequest>()
    private val deletedPaths = CopyOnWriteArrayList<String>()

    @Volatile
    private var mockMatrixJson: String? = null

    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        mockFs.clear()
        mockFs["/ledmap.json"] = """{"n":"Old Map","width":2,"height":2,"map":[0,1,2,3]}"""
        receivedStatePosts.clear()
        received2dPosts.clear()
        receivedCfgPosts.clear()
        uploadRequests.clear()
        deletedPaths.clear()
        mockMatrixJson = null

        tempDir = Files.createTempDirectory("wled_mapper_test").toFile()
        storage = LocalStorage(tempDir)
        client = WledClient()

        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path ?: ""
                val method = request.method ?: "GET"

                if (method == "GET" && path == "/json") {
                    val matrixPart = mockMatrixJson?.let { ""","matrix":$it""" } ?: ""
                    return MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "state": {
                            "on": true,
                            "bri": 180,
                            "transition": 7,
                            "mainseg": 0,
                            "ledmap": 0,
                            "seg": [
                              {"id":0,"n":"Tree Main","start":0,"stop":150,"len":150,"on":true,"sel":true,"bri":255,"fx":2,"col":[[255,160,0]]},
                              {"id":1,"n":"Star Topper","start":150,"stop":170,"len":20,"on":true,"sel":false,"bri":255,"fx":0,"col":[[255,255,255]]}
                            ]
                          },
                          "info": {
                            "ver": "0.15.1",
                            "name": "Mock Christmas Tree",
                            "ip": "127.0.0.1",
                            "mac": "testmockaabbcc",
                            "arch": "esp32",
                            "leds": {"count": 170$matrixPart}
                          }
                        }
                        """.trimIndent(),
                    )
                }

                if (method == "GET" && path == "/json/cfg") {
                    return MockResponse().setResponseCode(200).setBody(
                        """{"nw":{"ins":[{"ssid":"HomeWiFi","pskl":12}]},"ap":{"ssid":"WLED-AP","pskl":8},"hw":{"led":{"total":170,"maxpwr":2500}},"light":{"scale-bri":100},"def":{"ps":1}}""",
                    )
                }

                if (method == "POST" && path == "/json/cfg") {
                    val body = request.body.readUtf8()
                    receivedCfgPosts.add(json.parseToJsonElement(body).jsonObject)
                    return MockResponse().setResponseCode(200).setBody("""{"success":true}""")
                }

                if (method == "GET" && path == "/presets.json") {
                    return MockResponse().setResponseCode(200).setBody("""{"0":{},"1":{"n":"Warm White"}}""")
                }

                if (method == "GET" && path == "/edit?list=/") {
                    val entries = mutableListOf("""{"type":"file","name":"/cfg.json"}""", """{"type":"file","name":"/presets.json"}""")
                    for (k in mockFs.keys) {
                        entries += """{"type":"file","name":"$k"}"""
                    }
                    return MockResponse().setResponseCode(200).setBody("[${entries.joinToString(",")}]")
                }

                if (method == "GET" && mockFs.containsKey(path)) {
                    return MockResponse().setResponseCode(200).setBody(mockFs[path]!!)
                }

                if (method == "POST" && path == "/json/state") {
                    val body = request.body.readUtf8()
                    receivedStatePosts.add(json.parseToJsonElement(body).jsonObject)
                    return MockResponse().setResponseCode(200).setBody("""{"success":true}""")
                }

                if (method == "POST" && path == "/settings/2D") {
                    val body = request.body.readUtf8()
                    val parsed = body.split("&")
                        .filter { it.contains("=") }
                        .associate { pair ->
                            val idx = pair.indexOf('=')
                            URLDecoder.decode(pair.substring(0, idx), "UTF-8") to
                                URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                        }
                    received2dPosts.add(parsed)
                    mockMatrixJson = if (parsed["SOMP"] == "1") {
                        """{"w":${parsed["P0W"]},"h":${parsed["P0H"]}}"""
                    } else null
                    return MockResponse().setResponseCode(200).setBody("Saved!")
                }

                if (method == "POST" && (path == "/upload" || path == "/edit")) {
                    uploadRequests.add(request)
                    val body = request.body.readUtf8()
                    val fnMatch = Regex("""filename="([^"]+)"""").find(body)
                    val rawPath = fnMatch?.groupValues?.get(1) ?: "/ledmap.json"
                    val filePath = if (rawPath.startsWith("/")) rawPath else "/$rawPath"
                    val parts = body.split("\r\n\r\n")
                    val content = if (parts.size > 1) parts[1].substringBefore("\r\n--") else ""
                    mockFs[filePath] = content
                    return MockResponse().setResponseCode(200).setBody("File Uploaded!")
                }

                if (method == "DELETE" && path.startsWith("/edit")) {
                    val body = request.body.readUtf8()
                    val match = Regex("""name="path"\r\n\r\n([^\r\n]+)""").find(body)
                    val target = match?.groupValues?.get(1)
                    if (target != null) {
                        deletedPaths.add(target)
                        mockFs.remove(target)
                    }
                    return MockResponse().setResponseCode(200).setBody("OK")
                }

                return MockResponse().setResponseCode(404).setBody("Not Found")
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        tempDir.deleteRecursively()
    }

    private fun hostPort(): String = "${server.hostName}:${server.port}"

    @Test
    fun queriesLiveStatusSegmentsAndExistingLedMaps() = runTest {
        val status = client.getDeviceStatus(hostPort())
        val maps = client.listLedMaps(hostPort())

        assertEquals("Mock Christmas Tree", status.name)
        assertEquals(170, status.ledCount)
        assertEquals(2, status.segments.size)
        assertEquals(0, status.activeSegmentId)
        assertEquals(150, status.segments[0].len)
        assertEquals(listOf("ledmap.json"), maps)
    }

    @Test
    fun illuminatesSingleLedAndCompactsConsecutiveRanges() = runTest {
        client.illuminateLeds(
            host = hostPort(),
            protocol = ScanProtocol.HTTP,
            segmentId = 0,
            segLen = 150,
            totalLeds = 170,
            brightness = 220,
            leds = listOf(LedCommandEntry(42, 42, listOf(255, 255, 255))),
        )
        val i0 = receivedStatePosts[0]["seg"]!!.jsonArray[0].jsonObject["i"]!!.jsonArray
        assertEquals("[0,150,[0,0,0],42,[255,255,255]]", i0.toString())

        client.illuminateLeds(
            host = hostPort(),
            protocol = ScanProtocol.HTTP,
            segmentId = 0,
            segLen = 150,
            totalLeds = 170,
            brightness = 220,
            leds = listOf(
                LedCommandEntry(10, 10, listOf(255, 35, 35)),
                LedCommandEntry(11, 11, listOf(255, 35, 35)),
                LedCommandEntry(12, 12, listOf(255, 35, 35)),
                LedCommandEntry(25, 25, listOf(255, 35, 35)),
            ),
        )
        val i1 = receivedStatePosts[1]["seg"]!!.jsonArray[0].jsonObject["i"]!!.jsonArray
        assertEquals("[0,150,[0,0,0],10,13,[255,35,35],25,[255,35,35]]", i1.toString())
    }

    @Test
    fun deploysLedMapWithExplicitContentLengthVerifiesAndConfigures2D() = runTest {
        val map = WledLedMap(n = "Test Tree", width = 9, height = 22, map = listOf(0, -1, 2, 5))
        val res = client.deployLedMapAndConfigure(
            host = hostPort(),
            filename = "ledmap2.json",
            ledmap = map,
            configure2d = true,
            activate = true,
            reboot = false,
        )

        assertTrue(res.ok)
        assertEquals("ledmap2.json", res.filename)
        assertEquals("/upload", res.endpoint)
        assertTrue(res.verified)
        assertTrue(res.matrixConfigured)
        assertEquals(2, res.activatedSlot)

        // Verify explicit non-chunked Content-Length header on /upload
        val req = uploadRequests.first()
        assertNotNull("Expected explicit Content-Length header", req.getHeader("Content-Length"))
        assertNull("Must NOT use chunked Transfer-Encoding on ESPAsyncWebServer", req.getHeader("Transfer-Encoding"))

        assertEquals("1", received2dPosts[0]["SOMP"])
        assertEquals("9", received2dPosts[0]["P0W"])
        assertEquals("22", received2dPosts[0]["P0H"])
        assertTrue(mockFs.containsKey("/ledmap2.json"))
    }

    @Test
    fun resetsToNormal1DDeletesAllLedMapsAndUnfreezesSeg0() = runTest {
        mockFs["/ledmap2.json"] = """{"map":[0,1]}"""
        mockMatrixJson = """{"w":9,"h":22}"""
        receivedStatePosts.clear()
        received2dPosts.clear()

        val res = client.resetToNormal1D(hostPort(), deleteAllLedMaps = true, reboot = false)

        assertTrue(res.ok)
        assertTrue(res.verified1D)
        assertTrue(res.deletedMaps.contains("ledmap.json"))
        assertTrue(res.deletedMaps.contains("ledmap2.json"))
        assertTrue(res.remainingMaps.isEmpty())
        assertEquals("0", received2dPosts[0]["SOMP"])
        assertNull(mockMatrixJson)

        val segs = receivedStatePosts.last()["seg"]!!.jsonArray
        val seg0 = segs[0].jsonObject
        assertEquals("0", seg0["startY"]!!.jsonPrimitive.content)
        assertEquals("1", seg0["stopY"]!!.jsonPrimitive.content)
        assertEquals("170", seg0["stop"]!!.jsonPrimitive.content)
        assertEquals("false", seg0["frz"]!!.jsonPrimitive.content)
    }

    @Test
    fun capturesAndRevertsBackupWithoutEverTouchingWifiCredentials() = runTest {
        val captured = client.captureFullBackup(hostPort(), isOriginal = true)
        val meta = storage.saveDeviceBackup(captured.meta.deviceId, captured)
        assertTrue(meta.isOriginal)
        assertTrue(storage.hasOriginalBackup(captured.meta.deviceId))

        // Add an extra map that wasn't in the backup
        mockFs["/ledmap5.json"] = """{"map":[0,1]}"""
        // Delete the original map to verify it gets re-uploaded
        mockFs.remove("/ledmap.json")

        val loaded = storage.getDeviceBackup(meta.deviceId, meta.id)!!
        val res = client.restoreFromBackup(hostPort(), loaded, restorePresets = false, reboot = false)

        assertTrue(res.ok)
        assertTrue(res.deletedMaps.contains("ledmap5.json"))
        assertTrue(res.restoredMaps.contains("ledmap.json"))
        assertFalse(mockFs.containsKey("/ledmap5.json"))
        assertTrue(mockFs.containsKey("/ledmap.json"))

        // Crucial safety invariant: Wi-Fi network config (nw / ap / wifi) MUST NEVER be posted!
        assertTrue("Expected safe /json/cfg POST", receivedCfgPosts.isNotEmpty())
        val cfgPost = receivedCfgPosts.first()
        assertFalse("nw must never be touched", cfgPost.containsKey("nw"))
        assertFalse("ap must never be touched", cfgPost.containsKey("ap"))
        assertFalse("wifi must never be touched", cfgPost.containsKey("wifi"))
        assertTrue("light should be restored", cfgPost.containsKey("light"))
        assertTrue("def should be restored", cfgPost.containsKey("def"))
        assertEquals(170, cfgPost["hw"]!!.jsonObject["led"]!!.jsonObject["total"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun supportsWled16FileDeleteAnd2DSegmentTotalLength() = runTest {
        val wled16Fs = ConcurrentHashMap<String, String>()
        wled16Fs["/ledmap.json"] = """{"n":"Tree","width":8,"height":24,"map":[0,1]}"""
        var wled16Is2d = true

        val srv16 = MockWebServer()
        srv16.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path ?: ""
                val method = request.method ?: "GET"

                if (method == "GET" && path == "/json") {
                    val matrixPart = if (wled16Is2d || wled16Fs.containsKey("/ledmap.json")) ""","matrix":{"w":8,"h":24}""" else ""
                    val segJson = if (wled16Is2d || wled16Fs.containsKey("/ledmap.json")) {
                        """{"id":0,"start":0,"stop":8,"startY":0,"stopY":24,"len":8,"on":true,"sel":true}"""
                    } else {
                        """{"id":0,"start":0,"stop":116,"startY":0,"stopY":1,"len":116,"on":true,"sel":true}"""
                    }
                    val ledCount = if (wled16Is2d || wled16Fs.containsKey("/ledmap.json")) 192 else 116
                    return MockResponse().setResponseCode(200).setBody(
                        """{"state":{"on":true,"bri":220,"mainseg":0,"ledmap":0,"seg":[$segJson]},"info":{"ver":"16.0.1","name":"WLED-Gledopto","ip":"127.0.0.1","mac":"a4f00f5686ac","arch":"esp32","leds":{"count":$ledCount$matrixPart}}}""",
                    )
                }
                if (method == "GET" && path == "/json/cfg") {
                    return MockResponse().setResponseCode(200).setBody(
                        """{"hw":{"led":{"total":116,"matrix":{"mpc":0,"panels":[]}}}}""",
                    )
                }
                if (method == "GET" && (path == "/edit?list=/" || path == "/edit?func=list&path=/")) {
                    val items = wled16Fs.keys.map { """{"name":"${it.removePrefix("/")}","type":"file","size":100}""" }
                    return MockResponse().setResponseCode(200).setBody("[${items.joinToString(",")}]")
                }
                if (method == "GET" && path.startsWith("/edit?func=delete&path=")) {
                    val target = URLDecoder.decode(path.substringAfter("path="), "UTF-8")
                    wled16Fs.remove(target)
                    return MockResponse().setResponseCode(200).setBody("OK")
                }
                if (method == "GET" && wled16Fs.containsKey(path)) {
                    return MockResponse().setResponseCode(200).setBody(wled16Fs[path]!!)
                }
                if (method == "POST" && path == "/settings/2D") {
                    val body = request.body.readUtf8()
                    wled16Is2d = body.contains("SOMP=1")
                    return MockResponse().setResponseCode(200).setBody("Saved!")
                }
                if (method == "POST" && path == "/json/state") {
                    return MockResponse().setResponseCode(200).setBody("""{"success":true}""")
                }
                return MockResponse().setResponseCode(404).setBody("Not Found")
            }
        }
        srv16.start()
        try {
            val host16 = "${srv16.hostName}:${srv16.port}"
            // 1. Verify 2D segment with len=8 (X-width) computes full 8*24=192 LEDs!
            val before = client.getDeviceStatus(host16)
            assertTrue(before.is2d)
            assertEquals(192, before.segments[0].len)

            // 2. Reset to 1D must delete /ledmap.json via GET /edit?func=delete&path=... and verify 1D!
            val res = client.resetToNormal1D(host16, deleteAllLedMaps = true, reboot = false)
            assertTrue(res.ok)
            assertTrue(res.verified1D)
            assertEquals(listOf("ledmap.json"), res.deletedMaps)
            assertTrue(res.remainingMaps.isEmpty())
            assertEquals(116, res.status?.ledCount)
            assertFalse(res.status!!.is2d)
        } finally {
            srv16.shutdown()
        }
    }
}
