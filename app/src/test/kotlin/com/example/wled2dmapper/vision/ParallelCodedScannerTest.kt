package com.example.wled2dmapper.vision

import com.example.wled2dmapper.model.LedScanTarget
import com.example.wled2dmapper.model.RoiRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp

class ParallelCodedScannerTest {

    private data class SimLed(
        val target: LedScanTarget,
        val visible: Boolean,
        val x: Double,
        val y: Double,
        val amp: Double = 190.0,
        val sigma: Double = 2.0,
    )

    private fun renderFrame(
        width: Int,
        height: Int,
        litIndices: Set<Int>,
        allLeds: List<SimLed>,
        ambientBase: Double = 28.0,
        extraGlare: List<Triple<Double, Double, Double>> = emptyList(),
    ): FloatArray {
        val out = FloatArray(width * height) { ambientBase.toFloat() }
        for (led in allLeds) {
            if (!led.visible || led.target.physicalIndex !in litIndices) continue
            val r = (led.sigma * 4.0).toInt().coerceAtLeast(6)
            val x0 = (led.x.toInt() - r).coerceAtLeast(0)
            val x1 = (led.x.toInt() + r).coerceAtMost(width - 1)
            val y0 = (led.y.toInt() - r).coerceAtLeast(0)
            val y1 = (led.y.toInt() + r).coerceAtMost(height - 1)
            val denom = 2.0 * led.sigma * led.sigma
            for (y in y0..y1) {
                val dy = y - led.y
                val rowOff = y * width
                for (x in x0..x1) {
                    val dx = x - led.x
                    val add = led.amp * exp(-(dx * dx + dy * dy) / denom)
                    out[rowOff + x] = (out[rowOff + x] + add.toFloat()).coerceAtMost(255f)
                }
            }
        }
        // Static bright ambient reflection (should cancel completely in Pos - Neg!)
        for ((gx, gy, gAmp) in extraGlare) {
            for (y in 0 until height) {
                val dy = y - gy
                val rowOff = y * width
                for (x in 0 until width) {
                    val dx = x - gx
                    val d2 = dx * dx + dy * dy
                    if (d2 < 100.0) {
                        val add = gAmp * exp(-d2 / 18.0)
                        out[rowOff + x] = (out[rowOff + x] + add.toFloat()).coerceAtMost(255f)
                    }
                }
            }
        }
        return out
    }

    @Test
    fun buildsAdaptiveBalancedBatchesKeepingSimultaneousLedsLow() {
        // 80-LED tree -> 4 batches (≤ 10 lit at once)
        val smallPlan = ParallelCodedScanner.buildPlan((0 until 80).map { LedScanTarget(it, it) })
        assertEquals(4, smallPlan.batches.size)
        assertEquals(48, smallPlan.totalFrames)

        // 300-LED tree -> 8 batches (≤ 19 lit at once)
        val medPlan = ParallelCodedScanner.buildPlan((0 until 300).map { LedScanTarget(it, it) })
        assertEquals(8, medPlan.batches.size)
        assertEquals(112, medPlan.totalFrames)
        assertEquals(112, ParallelCodedScanner.estimateFrameCount(300))

        // 765-LED tree -> 16 batches (≤ 24 lit at once, 3.4x fewer frames than sequential!)
        val bigTargets = (0 until 765).map { LedScanTarget(it, it) }
        val bigPlan = ParallelCodedScanner.buildPlan(bigTargets)
        assertEquals(16, bigPlan.batches.size)
        assertEquals(224, bigPlan.totalFrames)
        assertEquals(224, ParallelCodedScanner.estimateFrameCount(765))

        // Verify adjacent LEDs are widely separated and MSB planes are balanced
        for (batch in bigPlan.batches) {
            val indices = batch.targets.map { it.physicalIndex }
            for (i in 1 until indices.size) {
                assertTrue("Same-batch LEDs must be 16 apart", indices[i] - indices[i - 1] >= 16)
            }
            val msb = batch.pairs[batch.indexBits - 1]
            val diff = abs(msb.positiveTargets.size - msb.negativeTargets.size)
            assertTrue("MSB plane should be balanced, diff was $diff", diff <= 2)
            assertTrue("Peak simultaneous LEDs should stay <= 28", msb.positiveTargets.size <= 28)
        }
    }

    @Test
    fun decodesDense765LedTreeWithSmallDistantPixels() {
        val w = 360
        val h = 640
        // Simulate a 765-LED tree where ~60% (459) are visible on the front face with small sigma=1.35px dots
        val simLeds = (0 until 765).map { i ->
            val t = i / 764.0
            val y = 30.0 + t * 580.0
            val halfW = 16.0 + t * 145.0
            // Spiral wrap around cone: front half visible, back half occluded
            val angle = i * 0.43
            val front = kotlin.math.cos(angle) > -0.2
            val x = 180.0 + kotlin.math.sin(angle) * halfW
            SimLed(
                target = LedScanTarget(i, i),
                visible = front,
                x = x,
                y = y,
                amp = 170.0,
                sigma = 1.35,
            )
        }

        val plan = ParallelCodedScanner.buildPlan(simLeds.map { it.target })
        var foundVisible = 0
        var totalVisible = 0
        var falsePositives = 0

        for (batch in plan.batches) {
            val pairFrames = batch.pairs.map { pair ->
                val pos = renderFrame(w, h, pair.positiveTargets.map { it.physicalIndex }.toSet(), simLeds, ambientBase = 24.0)
                val neg = renderFrame(w, h, pair.negativeTargets.map { it.physicalIndex }.toSet(), simLeds, ambientBase = 24.0)
                pos to neg
            }
            val recs = ParallelCodedScanner.decodeBatch(batch, pairFrames, w, h, threshold = 35f)
            for (rec in recs) {
                val sim = simLeds[rec.physicalIndex]
                if (sim.visible) {
                    totalVisible += 1
                    if (rec.found) foundVisible += 1
                } else if (rec.found) {
                    falsePositives += 1
                }
            }
        }

        val recall = foundVisible.toDouble() / totalVisible.toDouble()
        assertTrue("Expected >90% recall on dense 765-LED tree, got ${(recall * 100).toInt()}% ($foundVisible/$totalVisible)", recall > 0.90)
        assertEquals("Should have zero false positives on hidden LEDs", 0, falsePositives)
    }

    @Test
    fun decodesSixtyLedGridWithOccludedLedsAndStaticGlareAccurately() {
        val w = 240
        val h = 180
        // 60 LEDs arranged on a 10x6 spaced grid; every 5th LED is occluded/hidden
        val simLeds = (0 until 60).map { i ->
            val col = i % 10
            val row = i / 10
            SimLed(
                target = LedScanTarget(physicalIndex = i, relIdx = i),
                visible = (i % 5 != 0),
                x = 22.0 + col * 21.5 + (row % 2) * 3.3,
                y = 20.0 + row * 26.5 + (col % 3) * 1.4,
            )
        }

        val plan = ParallelCodedScanner.buildPlan(simLeds.map { it.target })
        assertTrue("Plan should take far fewer than 60 frames", plan.totalFrames < 60)

        val decodedAll = mutableMapOf<Int, com.example.wled2dmapper.model.ScanRecord>()
        for (batch in plan.batches) {
            val pairFrames = batch.pairs.map { pair ->
                val posSet = pair.positiveTargets.map { it.physicalIndex }.toSet()
                val negSet = pair.negativeTargets.map { it.physicalIndex }.toSet()
                val posFrame = renderFrame(w, h, posSet, simLeds, ambientBase = 32.0, extraGlare = listOf(Triple(120.0, 90.0, 140.0)))
                val negFrame = renderFrame(w, h, negSet, simLeds, ambientBase = 32.0, extraGlare = listOf(Triple(120.0, 90.0, 140.0)))
                posFrame to negFrame
            }
            val records = ParallelCodedScanner.decodeBatch(batch, pairFrames, w, h, threshold = 35f)
            records.forEach { decodedAll[it.physicalIndex] = it }
        }

        assertEquals(60, decodedAll.size)
        for (led in simLeds) {
            val rec = decodedAll[led.target.physicalIndex]!!
            if (led.visible) {
                assertTrue("Expected LED #${led.target.physicalIndex} to be found", rec.found)
                val px = rec.x!! * w
                val py = rec.y!! * h
                assertTrue("LED #${led.target.physicalIndex} x off: got $px expected ${led.x}", abs(px - led.x) < 0.8)
                assertTrue("LED #${led.target.physicalIndex} y off: got $py expected ${led.y}", abs(py - led.y) < 0.8)
            } else {
                assertFalse("Expected hidden LED #${led.target.physicalIndex} to be unfound", rec.found)
            }
        }
    }

    @Test
    fun rejectsOverlappingSameBatchLedsCleanlyWithoutFalseId() {
        val w = 160
        val h = 120
        // 8 LEDs -> 1 batch; LEDs 0 and 1 sit at the EXACT same pixel so they cancel on differing bit-planes
        val simLeds = listOf(
            SimLed(LedScanTarget(0, 0), true, 50.0, 50.0),
            SimLed(LedScanTarget(1, 1), true, 50.0, 50.0), // exact overlap with 0!
            SimLed(LedScanTarget(2, 2), true, 110.0, 40.0),
            SimLed(LedScanTarget(3, 3), true, 110.0, 85.0),
            SimLed(LedScanTarget(4, 4), false, 0.0, 0.0),
            SimLed(LedScanTarget(5, 5), false, 0.0, 0.0),
            SimLed(LedScanTarget(6, 6), false, 0.0, 0.0),
            SimLed(LedScanTarget(7, 7), false, 0.0, 0.0),
        )
        val plan = ParallelCodedScanner.buildPlan(simLeds.map { it.target })
        val batch = plan.batches.single()
        val pairFrames = batch.pairs.map { pair ->
            renderFrame(w, h, pair.positiveTargets.map { it.physicalIndex }.toSet(), simLeds) to
                renderFrame(w, h, pair.negativeTargets.map { it.physicalIndex }.toSet(), simLeds)
        }
        val records = ParallelCodedScanner.decodeBatch(batch, pairFrames, w, h, threshold = 35f).associateBy { it.physicalIndex }

        // Overlapping LEDs 0 & 1 should be cleanly rejected (for Sequential Re-scan Unfound), NOT falsely assigned to 4..7!
        assertFalse(records[0]!!.found)
        assertFalse(records[1]!!.found)
        assertTrue(records[2]!!.found)
        assertTrue(records[3]!!.found)
        for (hidden in 4..7) {
            assertFalse("Hidden LED #$hidden must NOT receive false decode from collision", records[hidden]!!.found)
        }
    }

    @Test
    fun respectsRoiCropBoxInParallelDecode() {
        val w = 160
        val h = 120
        val simLeds = listOf(
            SimLed(LedScanTarget(0, 0), true, 18.0, 18.0), // outside ROI
            SimLed(LedScanTarget(1, 1), true, 100.0, 70.0), // inside ROI
        )
        val plan = ParallelCodedScanner.buildPlan(simLeds.map { it.target })
        val batch = plan.batches.single()
        val pairFrames = batch.pairs.map { pair ->
            renderFrame(w, h, pair.positiveTargets.map { it.physicalIndex }.toSet(), simLeds) to
                renderFrame(w, h, pair.negativeTargets.map { it.physicalIndex }.toSet(), simLeds)
        }
        val records = ParallelCodedScanner.decodeBatch(
            batch = batch,
            pairFrames = pairFrames,
            width = w,
            height = h,
            threshold = 35f,
            roi = RoiRect(0.3f, 0.2f, 0.65f, 0.75f),
        ).associateBy { it.physicalIndex }

        assertFalse("LED outside ROI must not be decoded", records[0]!!.found)
        assertTrue("LED inside ROI must be decoded", records[1]!!.found)
        assertTrue(abs(records[1]!!.x!! * w - 100f) < 1.0f)
        assertTrue(abs(records[1]!!.y!! * h - 70f) < 1.0f)
    }
}
