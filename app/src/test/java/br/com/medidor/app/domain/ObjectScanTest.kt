package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.StringWriter
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class ObjectScanTest {
    private val random = Random(7)
    private val floor = -1.2
    private val gray = 0xFF808080.toInt()

    private fun ObjectPointCloud.noisy(x: Double, y: Double, z: Double, color: Int = gray, noise: Double = .005) = add(
        (x + random.nextGaussian() * noise).toFloat(), (y + random.nextGaussian() * noise).toFloat(),
        (z + random.nextGaussian() * noise).toFloat(), color)

    private fun ObjectPointCloud.scanFloor() = repeat(4_000) {
        noisy(random.nextDouble() * 3 - 1.5, floor, random.nextDouble() * 3 - 1.5)
    }

    /** Visible faces of an upright box (four sides and the top). */
    private fun ObjectPointCloud.scanBox(length: Double, width: Double, height: Double, degrees: Double, atX: Double = 0.0, atZ: Double = 0.0) {
        val angle = Math.toRadians(degrees)
        repeat(6_000) {
            val face = random.nextInt(5)
            val u = random.nextDouble() - .5
            val v = random.nextDouble()
            val (a, y, b) = when (face) {
                0 -> Triple(u * length, v * height, width / 2)
                1 -> Triple(u * length, v * height, -width / 2)
                2 -> Triple(length / 2, v * height, u * width)
                3 -> Triple(-length / 2, v * height, u * width)
                else -> Triple(u * length, height, (v - .5) * width)
            }
            noisy(atX + a * cos(angle) - b * sin(angle), floor + y, atZ + a * sin(angle) + b * cos(angle))
        }
    }

    private fun scan(captures: Int = 12, scene: ObjectPointCloud.() -> Unit): ScanPoints =
        ObjectPointCloud().apply { repeat(captures) { beginCapture(); scene() } }.confirmed()

    private fun seed(x: Double = 0.0, y: Double = .15, z: Double = 0.0) = Point3d(x, floor + y, z)

    @Test fun measuresRotatedBoxStandingOnTheFloor() {
        for (degrees in listOf(0.0, 25.0, 44.0, 80.0)) {
            val points = scan { scanFloor(); scanBox(.60, .40, .30, degrees) }
            val result = ObjectScanAnalysis.analyze(points, seed(z = .15), floor)
            assertNotNull("$degrees°", result)
            val box = result!!.box
            assertEquals("comprimento a $degrees°", .60, box.length, .015)
            assertEquals("largura a $degrees°", .40, box.width, .015)
            assertEquals("altura a $degrees°", .30, box.height, .015)
            assertEquals(0.0, box.centerX, .01)
            assertEquals(0.0, box.centerZ, .01)
        }
    }

    @Test fun ignoresNeighbourSeparatedByAGap() {
        val points = scan { scanFloor(); scanBox(.50, .30, .40, 10.0); scanBox(.50, .30, .40, 10.0, atZ = .55) }
        val box = ObjectScanAnalysis.analyze(points, seed(z = .10), floor)!!.box
        assertEquals(.50, box.length, .015)
        assertEquals(.30, box.width, .015)
    }

    @Test fun measuresCylinderDiameterAndHeight() {
        val points = scan {
            scanFloor()
            repeat(6_000) {
                val turn = random.nextDouble() * 2 * PI
                noisy(.2 * cos(turn), floor + random.nextDouble() * .5, .2 * sin(turn))
            }
        }
        val box = ObjectScanAnalysis.analyze(points, seed(x = .18), floor)!!.box
        assertEquals(.40, box.length, .02)
        assertEquals(.40, box.width, .02)
        assertEquals(.50, box.height, .015)
    }

    @Test fun boxCornersMatchItsMeasures() {
        val corners = ObjectBox(1.0, 2.0, floor, .6, .4, .3, .5).corners()
        assertEquals(8, corners.size)
        assertEquals(.6, MeshGeometry.distance(corners[0], corners[1]), 1e-9)
        assertEquals(.4, MeshGeometry.distance(corners[1], corners[2]), 1e-9)
        assertEquals(.3, MeshGeometry.distance(corners[0], corners[4]), 1e-9)
    }

    @Test fun rejectsEmptyFloorAndDistantSeed() {
        assertNull(ObjectScanAnalysis.analyze(scan { scanFloor() }, seed(), floor))
        val points = scan { scanFloor(); scanBox(.3, .3, .3, 0.0) }
        assertNull(ObjectScanAnalysis.analyze(points, seed(x = 1.0), floor))
    }

    @Test fun keepsOnlyCellsSeenFromSeveralCaptures() {
        val cloud = ObjectPointCloud()
        repeat(3) { cloud.beginCapture(); cloud.add(.005f, .005f, .005f, 0xFF204060.toInt()) }
        repeat(20) { cloud.add(.505f, .005f, .005f, gray) }
        val points = cloud.confirmed()
        assertEquals(1, points.size)
        assertEquals(0xFF204060.toInt(), points.colors[0])
        assertEquals(.005f, points.x(0), 1e-6f)
        cloud.clear()
        assertEquals(0, cloud.confirmed(1).size)
    }

    @Test fun respectsCellLimitAndSeparatesNegativeCoordinates() {
        val cloud = ObjectPointCloud(maximumCells = 2)
        cloud.beginCapture()
        cloud.add(-.005f, 0f, 0f, gray)
        cloud.add(.005f, 0f, 0f, gray)
        cloud.add(.105f, 0f, 0f, gray)
        assertEquals(2, cloud.confirmed(1).size)
    }

    @Test fun coverageNeedsHalfOfTheTurn() {
        val coverage = ObjectScanCoverage()
        for (step in 0 until 5) coverage.mark(cos(step * PI / 6 + .1), .2, sin(step * PI / 6 + .1))
        assertEquals(5, coverage.count)
        assertFalse(coverage.enough)
        assertFalse(coverage.seenFromAbove)
        coverage.mark(cos(5 * PI / 6 + .1), 1.0, sin(5 * PI / 6 + .1))
        assertTrue(coverage.enough)
        assertTrue(coverage.seenFromAbove)
    }

    @Test fun exportsPlyInMetersWithZUp() {
        val result = ObjectScanResult(ObjectBox(1.0, 2.0, floor, .6, .4, .3, 0.0),
            ScanPoints(floatArrayOf(1.1f, (floor + .3).toFloat(), 2.2f), intArrayOf(0xFF102030.toInt())))
        val lines = StringWriter().also { PlyExporter.write(result, it) }.toString().trim().lines()
        assertEquals("ply", lines.first())
        assertTrue("element vertex 1" in lines)
        assertEquals("0.1000 -0.2000 0.3000 16 32 48", lines.last())
    }

    @Test fun previewShowsNearestPoint() {
        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        val points = ScanPoints(floatArrayOf(0f, .5f, .5f, 0f, .5f, -.5f), intArrayOf(red, blue))
        val result = ObjectScanResult(ObjectBox(0.0, 0.0, 0.0, 1.0, 1.0, 1.0, 0.0), points)
        assertEquals(red, PointCloudRaster.render(result, 101, 0.0, 0.0, 1.0, 0)[50 * 101 + 50])
        assertEquals(blue, PointCloudRaster.render(result, 101, PI, 0.0, 1.0, 0)[50 * 101 + 50])
    }

    @Test fun savedScanKeepsMeasuresAndPoints() {
        val info = ObjectScanInfo("Caixa da oficina", 1_766_000_000_000, ObjectBox(.1, .2, floor, .6, .4, .3, .5), 9, true)
        val points = ScanPoints(floatArrayOf(.1f, .2f, .3f, -.1f, -.2f, -.3f), intArrayOf(gray, -1))
        val bytes = ByteArrayOutputStream().also { ObjectScanCodec.write(info, points, DataOutputStream(it)) }.toByteArray()
        val (readInfo, readPoints) = ObjectScanCodec.read(DataInputStream(bytes.inputStream()))
        assertEquals(info, readInfo)
        assertEquals(info, ObjectScanCodec.readInfo(DataInputStream(bytes.inputStream())))
        assertTrue(points.xyz.contentEquals(readPoints.xyz))
        assertTrue(points.colors.contentEquals(readPoints.colors))
        assertThrows(Exception::class.java) {
            ObjectScanCodec.read(DataInputStream(bytes.copyOf(bytes.size - 2).inputStream()))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ObjectScanCodec.read(DataInputStream(ByteArray(bytes.size).inputStream()))
        }
    }

    @Test fun showsWholeCentimetersBelowOneMeter() {
        assertEquals("60 cm × 40 cm × 1,25 m", ObjectScanText.summary(ObjectBox(0.0, 0.0, 0.0, .6, .404, 1.25, 0.0)))
    }
}
