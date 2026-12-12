package com.example.wled2dmapper.vision

import com.example.wled2dmapper.model.LedDetectionResult
import com.example.wled2dmapper.model.RoiRect
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure Kotlin image-processing utilities for Y-plane / RGBA differential LED detection.
 * Exact port of public/js/detector.js with 3x3 box smoothing, background noise floor & SNR check,
 * ROI crop box support, and intensity-squared sub-pixel centroid estimation.
 */
object LedDetector {

    data class BrightnessFrame(
        val map: FloatArray,
        val width: Int,
        val height: Int,
    )

    /**
     * Extracts and downscales an upright FloatArray brightness map directly from a CameraX
     * YUV_420_888 Y-plane ByteBuffer, applying sensor rotation (0/90/180/270) and optional
     * horizontal mirror (for front camera) so coordinates match PreviewView 1:1.
     */
    fun extractYPlaneBrightness(
        yBuffer: ByteBuffer,
        srcWidth: Int,
        srcHeight: Int,
        rowStride: Int,
        pixelStride: Int,
        rotationDegrees: Int,
        mirrorHorizontal: Boolean = false,
        maxDim: Int = 480,
    ): BrightnessFrame {
        val rot = ((rotationDegrees % 360) + 360) % 360
        val uprightW = if (rot == 90 || rot == 270) srcHeight else srcWidth
        val uprightH = if (rot == 90 || rot == 270) srcWidth else srcHeight

        val scale = min(1f, maxDim.toFloat() / max(uprightW, uprightH).toFloat())
        val outW = max(64, (uprightW * scale).roundToInt())
        val outH = max(64, (uprightH * scale).roundToInt())
        val out = FloatArray(outW * outH)

        val bufLen = yBuffer.limit()
        val scaleX = uprightW.toFloat() / outW.toFloat()
        val scaleY = uprightH.toFloat() / outH.toFloat()

        for (oy in 0 until outH) {
            val uy = min(uprightH - 1, (oy * scaleY).toInt())
            val outRow = oy * outW
            for (ox in 0 until outW) {
                val uxRaw = min(uprightW - 1, (ox * scaleX).toInt())
                val ux = if (mirrorHorizontal) (uprightW - 1 - uxRaw) else uxRaw

                val sx: Int
                val sy: Int
                when (rot) {
                    90 -> {
                        sx = uy
                        sy = srcHeight - 1 - ux
                    }
                    180 -> {
                        sx = srcWidth - 1 - ux
                        sy = srcHeight - 1 - uy
                    }
                    270 -> {
                        sx = srcWidth - 1 - uy
                        sy = ux
                    }
                    else -> {
                        sx = ux
                        sy = uy
                    }
                }

                val idx = sy * rowStride + sx * pixelStride
                out[outRow + ox] = if (idx in 0 until bufLen) {
                    (yBuffer.get(idx).toInt() and 0xFF).toFloat()
                } else {
                    0f
                }
            }
        }
        return BrightnessFrame(map = out, width = outW, height = outH)
    }

    /**
     * Computes combined Rec.709 luma + max(R,G,B) brightness map from RGBA bytes (0..255).
     */
    fun computeBrightnessMapFromRgba(rgba: ByteArray, width: Int, height: Int): FloatArray {
        val count = width * height
        val out = FloatArray(count)
        var p = 0
        for (i in 0 until count) {
            val r = (rgba[p].toInt() and 0xFF).toFloat()
            val g = (rgba[p + 1].toInt() and 0xFF).toFloat()
            val b = (rgba[p + 2].toInt() and 0xFF).toFloat()
            val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
            val maxCh = max(r, max(g, b))
            out[i] = 0.5f * luma + 0.5f * maxCh
            p += 4
        }
        return out
    }

    /**
     * Averages multiple brightness maps to suppress sensor noise.
     */
    fun averageBrightnessMaps(maps: List<FloatArray>): FloatArray {
        require(maps.isNotEmpty()) { "At least one frame is required to compute an average" }
        val len = maps[0].size
        val avg = FloatArray(len)
        val invN = 1f / maps.size.toFloat()
        for (cur in maps) {
            val limit = min(len, cur.size)
            for (i in 0 until limit) {
                avg[i] += cur[i] * invN
            }
        }
        return avg
    }

    /**
     * Detects a single illuminated LED by subtracting a dark baseline frame,
     * applying a 3x3 spatial box filter, checking SNR & blob size, and computing
     * a squared-intensity-weighted sub-pixel centroid.
     */
    fun detectLedInFrame(
        litMap: FloatArray,
        darkMap: FloatArray,
        width: Int,
        height: Int,
        threshold: Float = 35f,
        minBlobPixels: Int = 2,
        minSnr: Float = 2.5f,
        roi: RoiRect? = null,
        returnDelta: Boolean = false,
    ): LedDetectionResult {
        val count = width * height
        val delta = FloatArray(count)

        val minX = if (roi != null) max(1, floor(roi.x * width).toInt()) else 1
        val minY = if (roi != null) max(1, floor(roi.y * height).toInt()) else 1
        val maxX = if (roi != null) min(width - 2, ceil((roi.x + roi.w) * width).toInt()) else width - 2
        val maxY = if (roi != null) min(height - 2, ceil((roi.y + roi.h) * height).toInt()) else height - 2

        if (minX > maxX || minY > maxY) {
            return LedDetectionResult(
                found = false,
                x = null,
                y = null,
                pixelX = null,
                pixelY = null,
                peakDelta = 0f,
                rawPeak = 0f,
                noiseFloor = 0f,
                snr = 0f,
                blobPixels = 0,
                delta = if (returnDelta) delta else null,
            )
        }

        for (y in max(0, minY - 1)..min(height - 1, maxY + 1)) {
            val rowOff = y * width
            for (x in max(0, minX - 1)..min(width - 1, maxX + 1)) {
                val idx = rowOff + x
                val d = litMap[idx] - darkMap[idx]
                delta[idx] = if (d > 0f) d else 0f
            }
        }

        // 3x3 box-smoothed peak search (suppresses isolated 1px hot pixels)
        var bestSmooth = 0f
        var bestX = -1
        var bestY = -1

        for (y in minY..maxY) {
            val r0 = (y - 1) * width
            val r1 = y * width
            val r2 = (y + 1) * width
            for (x in minX..maxX) {
                val sum = delta[r0 + x - 1] + delta[r0 + x] + delta[r0 + x + 1] +
                    delta[r1 + x - 1] + delta[r1 + x] + delta[r1 + x + 1] +
                    delta[r2 + x - 1] + delta[r2 + x] + delta[r2 + x + 1]
                val avg = sum / 9f
                if (avg > bestSmooth) {
                    bestSmooth = avg
                    bestX = x
                    bestY = y
                }
            }
        }

        if (bestX < 0 || bestY < 0 || bestSmooth <= 0f) {
            return LedDetectionResult(
                found = false,
                x = null,
                y = null,
                pixelX = null,
                pixelY = null,
                peakDelta = 0f,
                rawPeak = 0f,
                noiseFloor = 0f,
                snr = 0f,
                blobPixels = 0,
                delta = if (returnDelta) delta else null,
            )
        }

        // Background noise floor outside a 14px exclusion radius around peak
        val exclRadiusSq = 14 * 14
        val stepX = max(2, (maxX - minX) / 36)
        val stepY = max(2, (maxY - minY) / 36)
        var bgSum = 0.0
        var bgSqSum = 0.0
        var bgCount = 0

        var y = minY
        while (y <= maxY) {
            val dy = y - bestY
            val rowOff = y * width
            var x = minX
            while (x <= maxX) {
                val dx = x - bestX
                if (dx * dx + dy * dy > exclRadiusSq) {
                    val v = delta[rowOff + x].toDouble()
                    bgSum += v
                    bgSqSum += v * v
                    bgCount += 1
                }
                x += stepX
            }
            y += stepY
        }

        val bgMean = if (bgCount > 0) bgSum / bgCount else 0.0
        val bgVar = if (bgCount > 0) max(0.0, bgSqSum / bgCount - bgMean * bgMean) else 0.0
        val bgStd = sqrt(bgVar)
        val effectiveNoise = max(1.5, bgMean + bgStd)
        val snr = (bestSmooth - bgMean) / effectiveNoise

        // Local 10px window sub-pixel centroid
        val winRadius = 10
        val wx0 = max(minX, bestX - winRadius)
        val wx1 = min(maxX, bestX + winRadius)
        val wy0 = max(minY, bestY - winRadius)
        val wy1 = min(maxY, bestY + winRadius)

        var rawPeak = 0f
        for (wy in wy0..wy1) {
            val rowOff = wy * width
            for (wx in wx0..wx1) {
                val v = delta[rowOff + wx]
                if (v > rawPeak) rawPeak = v
            }
        }

        val cutoff = max(threshold * 0.45, max(rawPeak * 0.4, bgMean + 3.0 * bgStd)).toFloat()
        var sumW = 0.0
        var sumWX = 0.0
        var sumWY = 0.0
        var blobPixels = 0

        for (wy in wy0..wy1) {
            val rowOff = wy * width
            for (wx in wx0..wx1) {
                val v = delta[rowOff + wx]
                if (v >= cutoff) {
                    val w = v.toDouble() * v.toDouble()
                    sumW += w
                    sumWX += w * wx
                    sumWY += w * wy
                    blobPixels += 1
                }
            }
        }

        val cx = if (sumW > 0.0) (sumWX / sumW).toFloat() else bestX.toFloat()
        val cy = if (sumW > 0.0) (sumWY / sumW).toFloat() else bestY.toFloat()

        val found = bestSmooth >= threshold &&
            blobPixels >= minBlobPixels &&
            snr >= minSnr

        return LedDetectionResult(
            found = found,
            x = if (found) cx / width.toFloat() else null,
            y = if (found) cy / height.toFloat() else null,
            pixelX = cx,
            pixelY = cy,
            peakDelta = (bestSmooth * 10f).roundToInt() / 10f,
            rawPeak = (rawPeak * 10f).roundToInt() / 10f,
            noiseFloor = (effectiveNoise * 10.0).roundToInt() / 10f,
            snr = (snr * 10.0).roundToInt() / 10f,
            blobPixels = blobPixels,
            delta = if (returnDelta) delta else null,
        )
    }
}
