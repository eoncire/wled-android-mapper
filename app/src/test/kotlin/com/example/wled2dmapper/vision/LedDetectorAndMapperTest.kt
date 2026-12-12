package com.example.wled2dmapper.vision

import com.example.wled2dmapper.model.GridConfig
import com.example.wled2dmapper.model.RoiRect
import com.example.wled2dmapper.model.ScanRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

class LedDetectorAndMapperTest {

    private data class Blob(val x: Double, val y: Double, val amp: Double, val sigma: Double)

    private fun makeRgbaFrame(width: Int, height: Int, bgLevel: Double = 20.0, blobs: List<Blob> = emptyList()): ByteArray {
        val rgba = ByteArray(width * height * 4)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var value = bgLevel
                for (b in blobs) {
                    val dx = x - b.x
                    val dy = y - b.y
                    value += b.amp * exp(-(dx * dx + dy * dy) / (2.0 * b.sigma * b.sigma))
                }
                val clamped = value.roundToInt().coerceIn(0, 255).toByte()
                val p = (y * width + x) * 4
                rgba[p] = clamped
                rgba[p + 1] = clamped
                rgba[p + 2] = clamped
                rgba[p + 3] = 255.toByte()
            }
        }
        return rgba
    }

    @Test
    fun detectsVisibleLedCentroidWithinSubPixelAccuracy() {
        val w = 160
        val h = 120
        val dark = LedDetector.computeBrightnessMapFromRgba(makeRgbaFrame(w, h, 25.0), w, h)
        val lit = LedDetector.computeBrightnessMapFromRgba(
            makeRgbaFrame(w, h, 25.0, listOf(Blob(92.4, 47.7, 210.0, 2.2))),
            w,
            h,
        )

        val res = LedDetector.detectLedInFrame(lit, dark, w, h, threshold = 35f)
        assertTrue(res.found)
        assertTrue("expected pixelX ~92.4, got ${res.pixelX}", abs(res.pixelX!! - 92.4f) < 0.6f)
        assertTrue("expected pixelY ~47.7, got ${res.pixelY}", abs(res.pixelY!! - 47.7f) < 0.6f)
        assertTrue(res.peakDelta > 100f)
    }

    @Test
    fun marksOccludedOrUnlitLedAsNotFound() {
        val w = 120
        val h = 90
        val dark = LedDetector.computeBrightnessMapFromRgba(makeRgbaFrame(w, h, 30.0), w, h)
        val lit = LedDetector.computeBrightnessMapFromRgba(makeRgbaFrame(w, h, 32.0), w, h)

        val res = LedDetector.detectLedInFrame(lit, dark, w, h, threshold = 35f)
        assertFalse(res.found)
        assertNull(res.x)
        assertNull(res.y)
    }

    @Test
    fun rejectsIsolatedSinglePixelHotPixelSpike() {
        val w = 100
        val h = 100
        val dark = LedDetector.computeBrightnessMapFromRgba(makeRgbaFrame(w, h, 20.0), w, h)
        val litRgba = makeRgbaFrame(w, h, 20.0)
        val p = (50 * w + 50) * 4
        litRgba[p] = 255.toByte()
        litRgba[p + 1] = 255.toByte()
        litRgba[p + 2] = 255.toByte()
        val lit = LedDetector.computeBrightnessMapFromRgba(litRgba, w, h)

        val res = LedDetector.detectLedInFrame(lit, dark, w, h, threshold = 35f, minBlobPixels = 2)
        assertFalse(res.found)
    }

    @Test
    fun respectsRoiCropBoxAndIgnoresBrightReflectionsOutside() {
        val w = 160
        val h = 120
        val dark = LedDetector.computeBrightnessMapFromRgba(makeRgbaFrame(w, h, 20.0), w, h)
        val lit = LedDetector.computeBrightnessMapFromRgba(
            makeRgbaFrame(
                w,
                h,
                20.0,
                listOf(
                    Blob(15.0, 15.0, 235.0, 3.0), // bright reflection outside ROI
                    Blob(100.0, 70.0, 140.0, 2.0), // real LED inside ROI
                ),
            ),
            w,
            h,
        )

        val res = LedDetector.detectLedInFrame(
            lit,
            dark,
            w,
            h,
            threshold = 35f,
            roi = RoiRect(0.3f, 0.2f, 0.65f, 0.75f),
        )
        assertTrue(res.found)
        assertTrue(abs(res.pixelX!! - 100f) < 1.0f)
        assertTrue(abs(res.pixelY!! - 70f) < 1.0f)
    }

    @Test
    fun extractsRotatedYPlaneBrightnessCorrectly() {
        // 160x80 landscape sensor rotated 90 degrees -> 80x160 portrait upright frame
        val srcW = 160
        val srcH = 80
        val yBytes = ByteArray(srcW * srcH) { 15.toByte() }
        // Place a bright spot at sensor (sx=40, sy=10) -> in 90-deg rotation:
        // sx = uy => uy = 40; sy = srcH - 1 - ux => ux = 79 - 10 = 69
        for (sy in 8..12) {
            for (sx in 38..42) {
                yBytes[sy * srcW + sx] = 240.toByte()
            }
        }
        val frame = LedDetector.extractYPlaneBrightness(
            yBuffer = ByteBuffer.wrap(yBytes),
            srcWidth = srcW,
            srcHeight = srcH,
            rowStride = srcW,
            pixelStride = 1,
            rotationDegrees = 90,
            maxDim = 480,
        )
        assertEquals(80, frame.width)
        assertEquals(160, frame.height)
        val dark = FloatArray(frame.width * frame.height) { 15f }
        val det = LedDetector.detectLedInFrame(frame.map, dark, frame.width, frame.height, threshold = 35f)
        assertTrue(det.found)
        assertTrue("expected pixelX ~69, got ${det.pixelX}", abs(det.pixelX!! - 69f) < 1.5f)
        assertTrue("expected pixelY ~40, got ${det.pixelY}", abs(det.pixelY!! - 40f) < 1.5f)
    }

    @Test
    fun omitsUnfoundLedsAndFillsEmptyCellsWithMinusOne() {
        val visible = listOf(
            ScanRecord(physicalIndex = 0, relIdx = 0, found = true, x = 0.5f, y = 0.1f),
            ScanRecord(physicalIndex = 2, relIdx = 2, found = true, x = 0.35f, y = 0.5f),
            ScanRecord(physicalIndex = 5, relIdx = 5, found = true, x = 0.65f, y = 0.5f),
            ScanRecord(physicalIndex = 9, relIdx = 9, found = true, x = 0.2f, y = 0.9f),
        )

        val built = LedMapper.buildWledLedMap(
            foundLeds = visible,
            config = GridConfig(name = "My Christmas Tree", width = 10, height = 12, preserveAspect = true),
            frameAspect = 0.75f,
        )

        assertEquals("My Christmas Tree", built.ledmap.n)
        assertEquals(10, built.ledmap.width)
        assertEquals(12, built.ledmap.height)
        assertEquals(120, built.ledmap.map.size)
        assertEquals(listOf(0, 2, 5, 9), built.ledmap.map.filter { it != -1 }.sorted())
        assertEquals(4, built.stats.mappedCount)
        assertEquals(116, built.stats.emptyCells)
        assertEquals(0, built.stats.overflowCount)
    }

    @Test
    fun resolvesCollisionsToNearestFreeCellWithoutLosingAnyLed() {
        val clustered = listOf(
            ScanRecord(10, 10, true, 0.55f, 0.55f),
            ScanRecord(11, 11, true, 0.551f, 0.551f),
            ScanRecord(12, 12, true, 0.552f, 0.55f),
            ScanRecord(13, 13, true, 0.549f, 0.552f),
            ScanRecord(14, 14, true, 0.0f, 0.0f),
            ScanRecord(15, 15, true, 1.0f, 1.0f),
        )

        val built = LedMapper.buildWledLedMap(
            clustered,
            GridConfig(width = 8, height = 8, preserveAspect = false),
        )
        assertEquals(listOf(10, 11, 12, 13, 14, 15), built.ledmap.map.filter { it != -1 }.sorted())
        assertEquals(3, built.stats.collisionCount)
        assertEquals(0, built.stats.overflowCount)
    }

    @Test
    fun suggestsTallerGridForVerticalTreeOrientation() {
        val treeLeds = (0 until 60).map { i ->
            val t = i / 59.0
            val y = (0.05 + t * 0.9).toFloat()
            val halfW = 0.04 + t * 0.25
            val x = (0.5 + sin(i * 1.1) * halfW).toFloat()
            ScanRecord(i, i, true, x, y)
        }
        val dims = LedMapper.suggestGridDimensions(treeLeds, frameAspect = 9f / 16f)
        assertTrue("Expected height > width, got ${dims.width}x${dims.height}", dims.height > dims.width)
        assertTrue(dims.width * dims.height >= treeLeds.size)
    }

    @Test
    fun supportsFlipXAndFlipYTransformations() {
        val leds = listOf(
            ScanRecord(0, 0, true, 0f, 0f),
            ScanRecord(1, 1, true, 1f, 1f),
        )
        val normal = LedMapper.buildWledLedMap(leds, GridConfig(width = 5, height = 5, preserveAspect = false, flipX = false, flipY = false))
        val flipped = LedMapper.buildWledLedMap(leds, GridConfig(width = 5, height = 5, preserveAspect = false, flipX = true, flipY = true))

        assertEquals(0, normal.ledmap.map[0])
        assertEquals(1, normal.ledmap.map[24])
        assertEquals(0, flipped.ledmap.map[24])
        assertEquals(1, flipped.ledmap.map[0])
    }
}
