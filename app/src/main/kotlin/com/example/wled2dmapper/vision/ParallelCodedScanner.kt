package com.example.wled2dmapper.vision

import com.example.wled2dmapper.model.LedScanTarget
import com.example.wled2dmapper.model.RoiRect
import com.example.wled2dmapper.model.ScanRecord
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure Kotlin Fast Parallel (Coded) LED Scanner inspired by chaosdisplay2018:
 *  - Interleaves LEDs into up to 4 batches (LIGHT_BATCHES = 4) so adjacent LEDs
 *    never bloom into each other and peak strip power stays at ~12.5%.
 *  - Encodes each batch with symmetrically centered binary bit-planes + 1 even-parity
 *    error-check bit, captured as complemented (Positive / Negative) differential pairs.
 *  - Differential subtraction (Pos - Neg) automatically cancels ambient light while
 *    keeping WLED Automatic Brightness Limiter (ABL) & camera exposure balanced.
 *  - Applies 3x3 spatial box smoothing to each bit-plane, rejects ambiguous/overlapping
 *    pixels via minimum bit-plane margin + parity check, and computes local squared-intensity
 *    sub-pixel centroids around each LED's peak pixel.
 */
object ParallelCodedScanner {

    data class BitPlanePair(
        val bitIndex: Int,
        val isParity: Boolean,
        val positiveTargets: List<LedScanTarget>,
        val negativeTargets: List<LedScanTarget>,
    )

    data class BatchPlan(
        val batchIndex: Int,
        val totalBatches: Int,
        val targets: List<LedScanTarget>,
        val indexBits: Int,
        val codeOffset: Int,
        val pairs: List<BitPlanePair>,
    )

    data class ScanPlan(
        val batches: List<BatchPlan>,
        val totalFrames: Int,
    )

    /**
     * Scales batch count dynamically with total LED count so peak simultaneous lit LEDs
     * stays around ~20–32 LEDs (preventing dense canopy bloom, camera saturation, and
     * neighbor overlap on large 300–1000+ LED trees while keeping small trees ultra-fast).
     */
    fun chooseBatchCount(ledCount: Int): Int = when {
        ledCount <= 8 -> 1
        ledCount <= 24 -> 2
        ledCount <= 140 -> 4
        ledCount <= 320 -> 8
        ledCount <= 640 -> 12
        else -> 16
    }

    /**
     * Builds the complete multi-batch differential bit-plane + parity capture schedule.
     */
    fun buildPlan(targets: List<LedScanTarget>, maxBatches: Int = 16): ScanPlan {
        if (targets.isEmpty()) return ScanPlan(emptyList(), 0)
        val batchCount = min(maxBatches.coerceIn(1, 16), chooseBatchCount(targets.size))
        val buckets = List(batchCount) { mutableListOf<LedScanTarget>() }
        targets.forEachIndexed { idx, target ->
            buckets[idx % batchCount].add(target)
        }

        val plans = mutableListOf<BatchPlan>()
        var totalFrames = 0

        buckets.forEachIndexed { bIdx, batchTargets ->
            if (batchTargets.isEmpty()) return@forEachIndexed
            val count = batchTargets.size
            val indexBits = requiredBits(count)
            val capacity = 1 shl indexBits
            // Center codes inside [0, 2^indexBits) so upper bit-planes stay ~50/50 balanced
            val codeOffset = (capacity - count) / 2

            val pairs = mutableListOf<BitPlanePair>()
            // Index bit-planes 0 until indexBits
            for (bit in 0 until indexBits) {
                val pos = mutableListOf<LedScanTarget>()
                val neg = mutableListOf<LedScanTarget>()
                batchTargets.forEachIndexed { localIdx, target ->
                    val code = localIdx + codeOffset
                    if (((code ushr bit) and 1) == 1) pos += target else neg += target
                }
                pairs += BitPlanePair(
                    bitIndex = bit,
                    isParity = false,
                    positiveTargets = pos,
                    negativeTargets = neg,
                )
            }
            // Even-parity check bit-plane
            val parityPos = mutableListOf<LedScanTarget>()
            val parityNeg = mutableListOf<LedScanTarget>()
            batchTargets.forEachIndexed { localIdx, target ->
                val code = localIdx + codeOffset
                if ((Integer.bitCount(code) and 1) == 1) parityPos += target else parityNeg += target
            }
            pairs += BitPlanePair(
                bitIndex = indexBits,
                isParity = true,
                positiveTargets = parityPos,
                negativeTargets = parityNeg,
            )

            totalFrames += pairs.size * 2
            plans += BatchPlan(
                batchIndex = bIdx,
                totalBatches = batchCount,
                targets = batchTargets,
                indexBits = indexBits,
                codeOffset = codeOffset,
                pairs = pairs,
            )
        }

        return ScanPlan(batches = plans, totalFrames = totalFrames)
    }

    /**
     * Estimates total camera frames required for [ledCount] LEDs in Fast Parallel mode.
     */
    fun estimateFrameCount(ledCount: Int): Int {
        if (ledCount <= 0) return 0
        val batchCount = chooseBatchCount(ledCount)
        var total = 0
        for (b in 0 until batchCount) {
            val count = (ledCount - b + batchCount - 1) / batchCount
            if (count > 0) {
                val bits = requiredBits(count)
                total += (bits + 1) * 2
            }
        }
        return total
    }

    private fun requiredBits(count: Int): Int {
        if (count <= 1) return 1
        var bits = 0
        var cap = 1
        while (cap < count) {
            cap = cap shl 1
            bits += 1
        }
        return bits
    }

    private data class DecodedPixel(
        val x: Int,
        val y: Int,
        val signal: Float,
    )

    /**
     * Decodes a single completed batch from its captured (Positive, Negative) frame pairs.
     *
     * @param batch Batch plan from [buildPlan]
     * @param pairFrames List of (posMap, negMap) FloatArrays, one per pair in [batch.pairs]
     * @param width Frame width
     * @param height Frame height
     * @param threshold Minimum smoothed signal strength (0..255)
     * @param minBlobPixels Minimum valid pixels in the local peak window
     * @param minSnr Minimum signal-to-noise ratio over background noise floor
     * @param roi Optional normalized ROI crop box
     */
    fun decodeBatch(
        batch: BatchPlan,
        pairFrames: List<Pair<FloatArray, FloatArray>>,
        width: Int,
        height: Int,
        threshold: Float = 35f,
        minBlobPixels: Int = 2,
        minSnr: Float = 2.5f,
        roi: RoiRect? = null,
    ): List<ScanRecord> {
        require(pairFrames.size == batch.pairs.size) {
            "Expected ${batch.pairs.size} bit-plane pairs, got ${pairFrames.size}"
        }

        val numPlanes = pairFrames.size
        val count = width * height
        val minX = if (roi != null) max(1, floor(roi.x * width).toInt()) else 1
        val minY = if (roi != null) max(1, floor(roi.y * height).toInt()) else 1
        val maxX = if (roi != null) min(width - 2, ceil((roi.x + roi.w) * width).toInt()) else width - 2
        val maxY = if (roi != null) min(height - 2, ceil((roi.y + roi.h) * height).toInt()) else height - 2

        if (minX > maxX || minY > maxY) {
            return batch.targets.map { t ->
                ScanRecord(physicalIndex = t.physicalIndex, relIdx = t.relIdx, found = false, x = null, y = null)
            }
        }

        // 1. Compute 3x3 center-weighted Gaussian-like smoothed signed differential map for each bit-plane.
        // Center-weighted [1,2,1; 2,4,2; 1,2,1]/16 preserves small 2px LEDs on large/distant trees
        // much better than a flat box blur while still suppressing 1px sensor noise spikes.
        val smoothedPlanes = Array(numPlanes) { FloatArray(count) }
        val rawDiff = FloatArray(count)

        for (p in 0 until numPlanes) {
            val (posMap, negMap) = pairFrames[p]
            for (y in max(0, minY - 1)..min(height - 1, maxY + 1)) {
                val rowOff = y * width
                for (x in max(0, minX - 1)..min(width - 1, maxX + 1)) {
                    val idx = rowOff + x
                    rawDiff[idx] = posMap[idx] - negMap[idx]
                }
            }
            val out = smoothedPlanes[p]
            for (y in minY..maxY) {
                val r0 = (y - 1) * width
                val r1 = y * width
                val r2 = (y + 1) * width
                for (x in minX..maxX) {
                    val sum = rawDiff[r0 + x - 1] + 2f * rawDiff[r0 + x] + rawDiff[r0 + x + 1] +
                        2f * rawDiff[r1 + x - 1] + 4f * rawDiff[r1 + x] + 2f * rawDiff[r1 + x + 1] +
                        rawDiff[r2 + x - 1] + 2f * rawDiff[r2 + x] + rawDiff[r2 + x + 1]
                    out[r1 + x] = sum / 16f
                }
            }
        }

        // 2. Estimate global background noise floor across ROI using lower 50% of samples
        // (avoids glowing tree branches/halos inflating the noise floor on dense trees).
        val stepX = max(2, (maxX - minX) / 36)
        val stepY = max(2, (maxY - minY) / 36)
        val bgSamples = ArrayList<Float>(1600)
        var sy = minY
        while (sy <= maxY) {
            val rowOff = sy * width
            var sx = minX
            while (sx <= maxX) {
                val idx = rowOff + sx
                var meanAbs = 0f
                for (p in 0 until numPlanes) {
                    meanAbs += abs(smoothedPlanes[p][idx])
                }
                bgSamples.add(meanAbs / numPlanes)
                sx += stepX
            }
            sy += stepY
        }
        bgSamples.sort()
        val bgLimit = max(1, (bgSamples.size * 0.50f).toInt())
        var bgSum = 0.0
        var bgSqSum = 0.0
        for (i in 0 until bgLimit) {
            val v = bgSamples[i].toDouble()
            bgSum += v
            bgSqSum += v * v
        }
        val bgMean = bgSum / bgLimit
        val bgStd = sqrt(max(0.0, bgSqSum / bgLimit - bgMean * bgMean))
        val effectiveNoise = max(1.5, bgMean + bgStd)

        // 3. Decode every valid pixel in ROI to its batch-local LED index
        val bitMarginThreshold = max(5f, threshold * 0.22f)
        val meanSignalFloor = max(10f, threshold * 0.55f)
        val perLedPixels = Array(batch.targets.size) { mutableListOf<DecodedPixel>() }
        val perLedBestSignal = FloatArray(batch.targets.size)

        val indexBits = batch.indexBits
        val offset = batch.codeOffset

        for (y in minY..maxY) {
            val rowOff = y * width
            for (x in minX..maxX) {
                val idx = rowOff + x

                var minAbs = Float.POSITIVE_INFINITY
                var sumAbs = 0f
                var decodedCode = 0

                for (bit in 0 until indexBits) {
                    val v = smoothedPlanes[bit][idx]
                    val av = abs(v)
                    if (av < minAbs) minAbs = av
                    sumAbs += av
                    if (v > 0f) {
                        decodedCode = decodedCode or (1 shl bit)
                    }
                }

                // Parity bit-plane
                val pv = smoothedPlanes[indexBits][idx]
                val apv = abs(pv)
                if (apv < minAbs) minAbs = apv
                sumAbs += apv
                val parityBit = if (pv > 0f) 1 else 0

                val meanAbs = sumAbs / numPlanes
                if (minAbs < bitMarginThreshold || meanAbs < meanSignalFloor) {
                    continue
                }

                // Verify even parity check (rejects single-bit corruption / overlapping LEDs)
                if ((Integer.bitCount(decodedCode) and 1) != parityBit) {
                    continue
                }

                val localIdx = decodedCode - offset
                if (localIdx !in batch.targets.indices) {
                    continue
                }

                perLedPixels[localIdx].add(DecodedPixel(x, y, meanAbs))
                if (meanAbs > perLedBestSignal[localIdx]) {
                    perLedBestSignal[localIdx] = meanAbs
                }
            }
        }

        // 4. Compute local squared-intensity sub-pixel centroid around each LED's brightest pixel
        val winRadius = 12
        return batch.targets.mapIndexed { localIdx, target ->
            val pixels = perLedPixels[localIdx]
            if (pixels.isEmpty()) {
                return@mapIndexed ScanRecord(
                    physicalIndex = target.physicalIndex,
                    relIdx = target.relIdx,
                    found = false,
                    x = null,
                    y = null,
                    peakDelta = 0f,
                    snr = 0f,
                    noiseFloor = (effectiveNoise * 10.0).roundToInt() / 10f,
                    blobPixels = 0,
                )
            }

            // Find brightest decoded pixel for this LED (ignores faint wall reflections far away)
            var peakPixel = pixels[0]
            for (px in pixels) {
                if (px.signal > peakPixel.signal) peakPixel = px
            }

            val peakSignal = peakPixel.signal
            val snr = (peakSignal - bgMean) / effectiveNoise
            val cutoff = max(threshold * 0.45f, max(peakSignal * 0.4f, (bgMean + 3.0 * bgStd).toFloat()))

            var sumW = 0.0
            var sumWX = 0.0
            var sumWY = 0.0
            var blobPixels = 0

            for (px in pixels) {
                if (abs(px.x - peakPixel.x) <= winRadius && abs(px.y - peakPixel.y) <= winRadius) {
                    if (px.signal >= cutoff) {
                        val w = px.signal.toDouble() * px.signal.toDouble()
                        sumW += w
                        sumWX += w * px.x
                        sumWY += w * px.y
                        blobPixels += 1
                    }
                }
            }

            val cx = if (sumW > 0.0) (sumWX / sumW).toFloat() else peakPixel.x.toFloat()
            val cy = if (sumW > 0.0) (sumWY / sumW).toFloat() else peakPixel.y.toFloat()

            val found = peakSignal >= threshold &&
                blobPixels >= minBlobPixels &&
                snr >= minSnr

            ScanRecord(
                physicalIndex = target.physicalIndex,
                relIdx = target.relIdx,
                found = found,
                x = if (found) cx / width.toFloat() else null,
                y = if (found) cy / height.toFloat() else null,
                peakDelta = (peakSignal * 10f).roundToInt() / 10f,
                snr = (snr * 10.0).roundToInt() / 10f,
                noiseFloor = (effectiveNoise * 10.0).roundToInt() / 10f,
                blobPixels = blobPixels,
            )
        }
    }
}
