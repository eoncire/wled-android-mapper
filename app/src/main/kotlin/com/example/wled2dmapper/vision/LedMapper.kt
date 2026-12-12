package com.example.wled2dmapper.vision

import com.example.wled2dmapper.model.BuiltLedMap
import com.example.wled2dmapper.model.GridConfig
import com.example.wled2dmapper.model.LedMapStats
import com.example.wled2dmapper.model.LedPlacement
import com.example.wled2dmapper.model.ScanRecord
import com.example.wled2dmapper.model.WledLedMap
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure Kotlin 2D matrix quantizer & WLED ledmap.json builder.
 * Exact port of public/js/mapper.js:
 *  - Aspect-preserving bounding box fit
 *  - Smart width x height suggestion (~3.2x cells per visible LED)
 *  - Flip X / Flip Y transformations
 *  - Expanding Chebyshev ring nearest-free-cell collision resolution
 *  - Omission of unfound LEDs (empty cells = -1)
 */
object LedMapper {

    data class Bounds(
        val minX: Double,
        val maxX: Double,
        val minY: Double,
        val maxY: Double,
        val spanX: Double,
        val spanY: Double,
        val aspect: Double,
    )

    data class GridDimensions(
        val width: Int,
        val height: Int,
    )

    private data class Candidate(
        val led: ScanRecord,
        val gx: Double,
        val gy: Double,
        val idealCol: Int,
        val idealRow: Int,
        val snapDistSq: Double,
    )

    fun computeBounds(foundLeds: List<ScanRecord>, frameAspect: Float = 1f): Bounds {
        val valid = foundLeds.filter { it.found && it.x != null && it.y != null }
        if (valid.isEmpty()) {
            return Bounds(0.0, 1.0, 0.0, 1.0, 1.0, 1.0, 1.0)
        }
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY

        val aspectD = if (frameAspect > 0f) frameAspect.toDouble() else 1.0
        for (led in valid) {
            val vx = led.x!!.toDouble() * aspectD
            val vy = led.y!!.toDouble()
            if (vx < minX) minX = vx
            if (vx > maxX) maxX = vx
            if (vy < minY) minY = vy
            if (vy > maxY) maxY = vy
        }

        val spanX = max(1e-6, maxX - minX)
        val spanY = max(1e-6, maxY - minY)
        return Bounds(minX, maxX, minY, maxY, spanX, spanY, spanX / spanY)
    }

    fun suggestGridDimensions(
        foundLeds: List<ScanRecord>,
        frameAspect: Float = 1f,
        maxDim: Int = 64,
        minDim: Int = 4,
        maxCells: Int = 1600,
    ): GridDimensions {
        val valid = foundLeds.filter { it.found && it.x != null && it.y != null }
        val count = valid.size
        if (count == 0) return GridDimensions(16, 16)
        if (count == 1) return GridDimensions(4, 4)

        val bounds = computeBounds(valid, frameAspect)
        val targetCells = min(maxCells.toDouble(), max(count * 3.2, 36.0))
        val clampedAspect = bounds.aspect.coerceIn(0.2, 5.0)

        var width = sqrt(targetCells * clampedAspect).roundToInt().coerceIn(minDim, maxDim)
        var height = (width / clampedAspect).roundToInt().coerceIn(minDim, maxDim)

        while (width * height < count && (width < maxDim || height < maxDim)) {
            if (width.toDouble() / height.toDouble() < clampedAspect && width < maxDim) {
                width += 1
            } else if (height < maxDim) {
                height += 1
            } else {
                width += 1
            }
        }
        return GridDimensions(width, height)
    }

    fun buildWledLedMap(
        foundLeds: List<ScanRecord>,
        config: GridConfig,
        frameAspect: Float = 1f,
    ): BuiltLedMap {
        val width = config.width.coerceIn(1, 256)
        val height = config.height.coerceIn(1, 256)
        val name = config.name.trim().ifEmpty { "WLED 2D Map" }
        val aspectD = if (frameAspect > 0f) frameAspect.toDouble() else 1.0

        val totalCells = width * height
        val map = IntArray(totalCells) { -1 }

        val valid = foundLeds.filter { it.found && it.x != null && it.y != null }
        if (valid.isEmpty()) {
            return BuiltLedMap(
                ledmap = WledLedMap(n = name, width = width, height = height, map = map.toList()),
                placements = emptyList(),
                stats = LedMapStats(
                    totalCells = totalCells,
                    mappedCount = 0,
                    emptyCells = totalCells,
                    collisionCount = 0,
                    overflowCount = 0,
                    maxDisplacement = 0f,
                ),
            )
        }

        val bounds = computeBounds(valid, frameAspect)
        val gridMaxX = max(0, width - 1)
        val gridMaxY = max(0, height - 1)

        val candidates = valid.map { led ->
            var normX = if (bounds.spanX > 1e-5) (led.x!!.toDouble() * aspectD - bounds.minX) / bounds.spanX else 0.5
            var normY = if (bounds.spanY > 1e-5) (led.y!!.toDouble() - bounds.minY) / bounds.spanY else 0.5

            if (config.flipX) normX = 1.0 - normX
            if (config.flipY) normY = 1.0 - normY

            val gx: Double
            val gy: Double
            if (config.preserveAspect && width > 1 && height > 1) {
                val scale = min(gridMaxX.toDouble() / bounds.spanX, gridMaxY.toDouble() / bounds.spanY)
                val usedW = bounds.spanX * scale
                val usedH = bounds.spanY * scale
                val offsetX = (gridMaxX - usedW) / 2.0
                val offsetY = (gridMaxY - usedH) / 2.0
                gx = offsetX + normX * usedW
                gy = offsetY + normY * usedH
            } else {
                gx = normX * gridMaxX
                gy = normY * gridMaxY
            }

            val idealCol = gx.roundToInt().coerceIn(0, gridMaxX)
            val idealRow = gy.roundToInt().coerceIn(0, gridMaxY)
            val dx = gx - idealCol
            val dy = gy - idealRow
            Candidate(
                led = led,
                gx = gx,
                gy = gy,
                idealCol = idealCol,
                idealRow = idealRow,
                snapDistSq = dx * dx + dy * dy,
            )
        }.sortedWith(compareBy<Candidate> { it.snapDistSq }.thenBy { it.led.physicalIndex })

        val placements = mutableListOf<LedPlacement>()
        var collisionCount = 0
        var overflowCount = 0
        var maxDisplacement = 0.0

        for (item in candidates) {
            val idealIdx = item.idealRow * width + item.idealCol
            var chosenCol = item.idealCol
            var chosenRow = item.idealRow
            var displaced = false

            if (map[idealIdx] == -1) {
                map[idealIdx] = item.led.physicalIndex
            } else {
                var bestDistSq = Double.POSITIVE_INFINITY
                var bestC = -1
                var bestR = -1

                val maxRadius = max(width, height)
                for (radius in 1..maxRadius) {
                    val minPossibleDist = max(0, radius - 1).toDouble()
                    if (bestC >= 0 && minPossibleDist * minPossibleDist >= bestDistSq) {
                        break
                    }
                    val rMin = max(0, item.idealRow - radius)
                    val rMax = min(height - 1, item.idealRow + radius)
                    val cMin = max(0, item.idealCol - radius)
                    val cMax = min(width - 1, item.idealCol + radius)

                    for (r in rMin..rMax) {
                        for (c in cMin..cMax) {
                            if (
                                r != item.idealRow - radius &&
                                r != item.idealRow + radius &&
                                c != item.idealCol - radius &&
                                c != item.idealCol + radius
                            ) {
                                continue
                            }
                            if (map[r * width + c] != -1) continue
                            val dx = c - item.gx
                            val dy = r - item.gy
                            val distSq = dx * dx + dy * dy
                            if (distSq < bestDistSq) {
                                bestDistSq = distSq
                                bestC = c
                                bestR = r
                            }
                        }
                    }
                }

                if (bestC >= 0 && bestR >= 0) {
                    chosenCol = bestC
                    chosenRow = bestR
                    map[chosenRow * width + chosenCol] = item.led.physicalIndex
                    displaced = true
                    collisionCount += 1
                } else {
                    overflowCount += 1
                    continue
                }
            }

            val displacement = hypot(chosenCol - item.gx, chosenRow - item.gy)
            if (displacement > maxDisplacement) maxDisplacement = displacement

            placements += LedPlacement(
                physicalIndex = item.led.physicalIndex,
                relIdx = item.led.relIdx,
                col = chosenCol,
                row = chosenRow,
                idealX = item.gx.toFloat(),
                idealY = item.gy.toFloat(),
                displaced = displaced,
                displacement = ((displacement * 100.0).roundToInt() / 100.0).toFloat(),
            )
        }

        return BuiltLedMap(
            ledmap = WledLedMap(n = name, width = width, height = height, map = map.toList()),
            placements = placements,
            stats = LedMapStats(
                totalCells = totalCells,
                mappedCount = placements.size,
                emptyCells = totalCells - placements.size,
                collisionCount = collisionCount,
                overflowCount = overflowCount,
                maxDisplacement = ((maxDisplacement * 100.0).roundToInt() / 100.0).toFloat(),
            ),
        )
    }
}
