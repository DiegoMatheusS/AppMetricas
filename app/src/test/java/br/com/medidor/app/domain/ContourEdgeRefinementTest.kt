package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class ContourEdgeRefinementTest {
    private val width = 640
    private val height = 480
    private val quad = listOf(180.3 to 120.6, 450.7 to 141.2, 431.4 to 352.8, 165.9 to 330.1)

    /** Antialiased convex polygon, given clockwise in image coordinates, with optional noise. */
    private fun render(polygon: List<Pair<Double, Double>>, inside: Int, outside: Int, noise: Double = 0.0): IntArray {
        val random = Random(7)
        return IntArray(width * height) { index ->
            var covered = 0
            for (sy in 0..3) for (sx in 0..3) {
                val x = index % width + (sx + .5) / 4
                val y = index / width + (sy + .5) / 4
                if (polygon.indices.all {
                        val a = polygon[it]
                        val b = polygon[(it + 1) % polygon.size]
                        (b.first - a.first) * (y - a.second) - (b.second - a.second) * (x - a.first) >= 0
                    }) covered++
            }
            (outside + (inside - outside) * covered / 16.0 + (random.nextDouble() * 2 - 1) * noise).toInt().coerceIn(0, 255)
        }
    }

    private fun refine(image: IntArray, corners: List<Pair<Double, Double>>) =
        ContourEdgeRefinement.refine(corners, width, height, ContourEdgeRefinement.searchRadius(640, 192)) { x, y ->
            image[y * width + x]
        }

    private fun worst(expected: List<Pair<Double, Double>>, actual: List<Pair<Double, Double>>) =
        expected.indices.maxOf { hypot(expected[it].first - actual[it].first, expected[it].second - actual[it].second) }

    /** Contours from the reduced frame land outside the object and on a coarse grid. */
    private val coarse = listOf(175.0 to 115.0, 455.0 to 138.3, 435.0 to 358.3, 161.7 to 335.0)

    @Test fun recoversCornersOfDarkAndLightObjectsWithSubpixelError() {
        assertTrue(worst(quad, coarse) > 5)
        assertTrue(worst(quad, refine(render(quad, 60, 190), coarse)) < .35)
        assertTrue(worst(quad, refine(render(quad, 210, 90), coarse)) < .35)
    }

    @Test fun cameraNoiseDoesNotMoveTheEdges() {
        assertTrue(worst(quad, refine(render(quad, 70, 170, noise = 12.0), coarse)) < .6)
    }

    @Test fun uniformImageKeepsTheOriginalContour() {
        assertEquals(coarse, refine(IntArray(width * height) { 128 }, coarse))
    }

    @Test fun aSideWithoutContrastDoesNotPreventTheOthersFromImproving() {
        val image = render(quad, 60, 190)
        // Erase the left side: both of its corners still slide along the refined top and bottom.
        for (y in 0 until height) for (x in 0 until 230) image[y * width + x] = 60
        val result = refine(image, coarse)
        assertTrue(worst(quad.slice(1..2), result.slice(1..2)) < .35)
        assertTrue(hypot(result[0].first - coarse[0].first, result[0].second - coarse[0].second) < 25)
    }

    @Test fun curvedOutlineIsNotStraightened() {
        fun circle(sides: Int, radius: Double) = List(sides) {
            val angle = 2 * Math.PI * it / sides
            320 + radius * cos(angle) to 240 + radius * sin(angle)
        }
        val corners = circle(6, 100.0)
        assertEquals(corners, refine(render(circle(90, 100.0), 60, 190), corners))
    }

    @Test fun invalidInputIsReturnedUnchanged() {
        val image = IntArray(width * height) { 128 }
        val invalid = listOf(Double.NaN to 1.0, 2.0 to 2.0, 3.0 to 1.0)
        assertSame(invalid, refine(image, invalid))
        val border = listOf(0.0 to 0.0, 640.0 to 0.0, 640.0 to 480.0, 0.0 to 480.0)
        assertEquals(border, refine(image, border))
    }
}
