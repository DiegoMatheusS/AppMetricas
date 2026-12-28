package br.com.medidor.app.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.domain.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.*
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class NativeVisionTest {
    @Test fun multiplePhotoObjectsAndZoomedCropsKeepOriginalCoordinates() {
        val photo = Bitmap.createBitmap(800,600,Bitmap.Config.ARGB_8888)
        Canvas(photo).apply {
            drawColor(Color.WHITE)
            val paint = Paint().apply { color = Color.rgb(30,60,90) }
            drawRect(80f,280f,240f,420f,paint)
            drawRect(400f,240f,720f,480f,paint)
        }
        try {
            val outlines = PhotoObjectScanner.scan(photo)
            val left = ObjectSelectionGeometry.hits(outlines,NormalizedPoint(.2f,.55f),800,600,3.0,true).first()
            val right = ObjectSelectionGeometry.hits(outlines,NormalizedPoint(.7f,.55f),800,600,3.0,true).first()
            assertTrue(left.corners.maxOf { it.x } < .32f)
            assertTrue(right.corners.minOf { it.x } > .48f)
            val cropped = PhotoObjectScanner.scan(photo,.4f,.2f,.98f,.98f)
            val detail = ObjectSelectionGeometry.hits(cropped,NormalizedPoint(.7f,.55f),800,600,3.0,true).first()
            assertEquals(right.corners.minOf { it.x },detail.corners.minOf { it.x },.01f)
            assertEquals(right.corners.maxOf { it.y },detail.corners.maxOf { it.y },.01f)
            assertTrue(ObjectSelectionGeometry.areaPixels(right,800,600)!! > ObjectSelectionGeometry.areaPixels(left,800,600)!! * 2)
            assertFalse(photo.isRecycled)
        } finally { photo.recycle() }
    }

    @Test fun selectionEffectDimsOnlyTheAreaOutsideTheContour() {
        val bitmap = Bitmap.createBitmap(200,160,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        br.com.medidor.app.ui.ObjectSelectionEffect.draw(canvas,listOf(
            android.graphics.PointF(40f,30f),android.graphics.PointF(160f,30f),
            android.graphics.PointF(160f,130f),android.graphics.PointF(40f,130f)),
            android.graphics.RectF(0f,0f,200f,160f),1f,1f)
        try {
            assertEquals(Color.WHITE,bitmap.getPixel(100,80))
            assertTrue(Color.red(bitmap.getPixel(10,10)) in 160..190)
            assertTrue(Color.green(bitmap.getPixel(40,80)) > Color.red(bitmap.getPixel(40,80)))
        } finally { bitmap.recycle() }
    }

    @Test fun boundaryDetectionRunsWithThePackagedNativeLibrary() {
        val bitmap = Bitmap.createBitmap(200, 160, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawRect(45f, 35f, 155f, 125f, Paint().apply { color = Color.rgb(40, 70, 90) })
        }
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val boundary = VisualBoundaryDetector.find(pixels, bitmap.width, bitmap.height)
            assertNotNull(boundary)
            assertEquals(4, boundary!!.corners.size)
            assertTrue(boundary.region.minX in 42..48)
            assertTrue(boundary.region.maxY in 122..128)
        } finally { bitmap.recycle() }
    }

    @Test fun cardBesideTheObjectIsNotTakenForTheObject() {
        val pixels = IntArray(192 * 144) { index ->
            val x = index % 192
            val y = index / 192
            val gray = if (x in 70..129 && y in 45..84) 60 else if (x in 145..174 && y in 55..74) 90 else 190
            Color.rgb(gray, gray, gray)
        }
        val main = VisualBoundaryDetector.find(pixels, 192, 144)!!
        assertTrue(main.region.minX in 67..73)
        val other = VisualBoundaryDetector.find(pixels, 192, 144, ignored = main.region)!!
        assertTrue(other.region.minX in 142..148)
    }

    @Test fun smallObjectsKeepTheirFourCornersDespiteImageNoise() {
        val random = kotlin.random.Random(3)
        repeat(12) { scene ->
            val angle = -.5 + scene * .09
            val pixels = IntArray(192 * 144) { index ->
                val x = index % 192 - 90.0
                val y = index / 192 - 70.0
                val inside = kotlin.math.abs(x * kotlin.math.cos(angle) + y * kotlin.math.sin(angle)) <= 7.5 + scene * .25 &&
                    kotlin.math.abs(-x * kotlin.math.sin(angle) + y * kotlin.math.cos(angle)) <= 7
                val gray = (if (inside) 70 else 180) + random.nextInt(-4, 5)
                Color.rgb(gray, gray, gray)
            }
            val boundary = VisualBoundaryDetector.find(pixels, 192, 144)
            assertNotNull("Cena $scene", boundary)
            assertEquals("Cena $scene", 4, boundary!!.corners.size)
            assertTrue("Cena $scene", boundary.region.maxX - boundary.region.minX in 15..27)
        }
    }

    @Test fun findsTheSheetAroundAPlanAndIgnoresDrawnFrames() {
        val corners = floatArrayOf(105f,125f, 490f,90f, 545f,685f, 65f,725f)
        val cutOff = floatArrayOf(105f,-60f, 490f,-80f, 545f,685f, 65f,725f)
        fun photo(table: Int, corners: FloatArray): Bitmap = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888).also { photo ->
            val canvas = Canvas(photo)
            canvas.drawColor(table)
            val matrix = Matrix()
            assertTrue(matrix.setPolyToPoly(floatArrayOf(0f,0f,210f,0f,210f,297f,0f,297f), 0, corners, 0, 4))
            canvas.concat(matrix)
            canvas.drawRect(0f, 0f, 210f, 297f, Paint().apply { color = Color.rgb(238, 238, 234) })
            canvas.drawRect(25f, 40f, 185f, 250f, Paint().apply {
                color = Color.rgb(20, 20, 20); strokeWidth = 4f; style = Paint.Style.STROKE
            })
        }
        val dark = photo(Color.rgb(90, 70, 55), corners)
        val white = photo(Color.rgb(238, 238, 234), corners)
        val cut = photo(Color.rgb(90, 70, 55), cutOff)
        try {
            val found = PlanSheetDetector.detect(dark)
            assertNotNull("Folha sobre a mesa", found)
            found!!.forEachIndexed { index, point ->
                assertEquals("Canto $index x", corners[index * 2] / 600, point.x, .012f)
                assertEquals("Canto $index y", corners[index * 2 + 1] / 800, point.y, .012f)
            }
            assertNull("A moldura desenhada não é a folha", PlanSheetDetector.detect(white))
            assertNull("Folha cortada pela foto", PlanSheetDetector.detect(cut))
        } finally { dark.recycle(); white.recycle(); cut.recycle() }
    }

    /** What the app does when "Analisar" is touched, with the packaged networks. */
    private fun analyzed(photo: Bitmap): PlanFloor {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val read = PlanNetwork(context).use { network -> PlanImageRecognition(network) { PlanTextReader(context.assets).read(it) }.read(photo) }
        assertFalse("Preto e branco", read.coloured)
        return PlanRecognition.apply(PlanFloor("Teste", imageWidth = photo.width, imageHeight = photo.height), read)!!
    }

    /** 8 x 6 m at 100 pixels per meter: painted walls, a window with the code J1 and two doors with their arcs. */
    @Test fun aPaintedPlanBecomesAFloorInTheScaleOfItsWrittenSizes() {
        val bitmap = paintedPlan()
        try {
            val floor = analyzed(bitmap)
            assertEquals("Paredes: ${floor.walls}", 5, floor.walls.size)
            assertFalse("A escala vem das medidas escritas", floor.scaleEstimated)
            assertEquals(100.0, FloorPlanMath.pixelsPerMeter(floor)!!, 3.0)
            assertEquals("Aberturas: ${floor.openings}", listOf(OpeningType.DOOR, OpeningType.DOOR, OpeningType.WINDOW), floor.openings.map { it.type }.sorted())
            assertTrue("Meia lua é porta", floor.openings.filter { it.type == OpeningType.DOOR }.all { it.swing != null && abs(it.widthMeters - .8) < .08 })
            assertEquals(1.4, floor.openings.single { it.type == OpeningType.WINDOW }.widthMeters, .08)
        } finally { bitmap.recycle() }
    }

    @Test fun furnitureTextsAndTheFrameOfTheSheetAreNotWalls() {
        val bitmap = Bitmap.createBitmap(1000, 900, Bitmap.Config.ARGB_8888)
        val thin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 2f }
        val white = Paint().apply { color = Color.rgb(250, 248, 240) }
        Canvas(bitmap).apply {
            drawColor(white.color)
            drawRect(15f, 15f, 985f, 885f, Paint(thin).apply { strokeWidth = 5f })
            // A house of 7 x 6 m at 100 pixels per meter, with hollow walls of 15 cm, two rooms and a door between them.
            drawRect(142.5f, 142.5f, 857.5f, 757.5f, thin)
            drawRect(157.5f, 157.5f, 492.5f, 742.5f, thin); drawRect(507.5f, 157.5f, 842.5f, 742.5f, thin)
            drawRect(480f, 400f, 520f, 480f, white)
            drawLine(492.5f, 400f, 507.5f, 400f, thin); drawLine(492.5f, 480f, 507.5f, 480f, thin)
            drawLine(507.5f, 400f, 587.5f, 400f, thin); drawArc(427.5f, 320f, 587.5f, 480f, 0f, 90f, false, thin)
            // Bed, table, dimension line and the name of a room.
            drawRect(200f, 200f, 340f, 390f, thin); drawRect(210f, 210f, 262f, 245f, thin); drawRect(278f, 210f, 330f, 245f, thin)
            drawRect(640f, 560f, 740f, 660f, thin); drawCircle(690f, 610f, 30f, thin)
            drawLine(150f, 80f, 850f, 80f, thin)
            drawText("COZINHA 12,40", 560f, 300f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 26f })
        }
        try {
            val floor = analyzed(bitmap)
            assertEquals("Paredes: ${floor.walls}", 5, floor.walls.size)
            assertEquals("Aberturas: ${floor.openings}", listOf(OpeningType.DOOR), floor.openings.map { it.type })
            assertTrue("Nada escrito que sirva de medida", floor.scaleEstimated)
            assertEquals("Estimada pelas portas e paredes", 100.0, FloorPlanMath.pixelsPerMeter(floor)!!, 20.0)
            assertNull("Nem escada", floor.stair)
        } finally { bitmap.recycle() }
    }

    @Test fun theTreadsOfAPlanAreItsStairs() {
        val bitmap = paintedPlan()
        val thin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; strokeWidth = 2f }
        val left = 760f
        val top = 220f
        Canvas(bitmap).apply { for (step in 0..8) drawLine(left, top + step * 28, left + 100, top + step * 28, thin) }
        try {
            val stair = analyzed(bitmap).stair
            assertNotNull("Escada", stair)
            assertEquals(left, minOf(stair!!.from.x, stair.to.x) * bitmap.width, 12f)
            assertEquals(top, minOf(stair.from.y, stair.to.y) * bitmap.height, 12f)
            assertEquals(top + 8 * 28, maxOf(stair.from.y, stair.to.y) * bitmap.height, 12f)
        } finally { bitmap.recycle() }
    }

    @Test fun reconstructsNonPlanarGeometryFromThreeRenderedPhotographs() {
        val model = PhotoReconstruction.reconstruct(listOf(0, 1, 2), 60.0,
            load = { slot -> cubePhoto((slot - 1) * .22) }, progress = {})
        model.validate()
        assertTrue(model.registeredPhotos >= 2)
        assertTrue(model.triangles.size >= 10)
        assertTrue(model.vertices.maxOf { it.z } - model.vertices.minOf { it.z } > .02)
    }

    @Test fun recognizesAngledWallsUnderUnevenLighting() {
        val bitmap = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(600 * 400) { index ->
            val value = 140 + (index % 600) / 6
            Color.rgb(value, value, value)
        }
        bitmap.setPixels(pixels, 0, 600, 0, 0, 600, 400)
        Canvas(bitmap).apply {
            rotate(17f, 300f, 200f)
            drawRect(130f, 100f, 470f, 300f, Paint().apply {
                color = Color.rgb(30, 30, 30); strokeWidth = 8f; style = Paint.Style.STROKE
            })
        }
        try {
            val floor = analyzed(bitmap)
            assertEquals("Paredes: ${floor.walls}", 4, floor.walls.size)
            assertTrue("${floor.walls}", floor.walls.all { abs(it.start.x - it.end.x) > .05 && abs(it.start.y - it.end.y) > .05 })
        } finally { bitmap.recycle() }
    }

    @Test fun identicalPhotographsDoNotCreateInventedDepth() {
        val result = runCatching {
            PhotoReconstruction.reconstruct(listOf(0, 1, 2), 60.0,
                load = { cubePhoto(0.0) }, progress = {})
        }
        assertTrue(result.isFailure)
    }

    private fun cubePhoto(angle: Double): Bitmap {
        val camera = doubleArrayOf(sin(angle) * 4.5, 1.2, cos(angle) * 4.5)
        fun normalized(v: DoubleArray): DoubleArray {
            val norm = sqrt(v.sumOf { it * it })
            return v.map { it / norm }.toDoubleArray()
        }
        fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
            a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        val forward = normalized(camera.map { -it }.toDoubleArray())
        val right = normalized(cross(forward, doubleArrayOf(0.0, 1.0, 0.0)))
        val down = cross(forward, right)
        val focal = 512.0 / (2 * tan(Math.PI / 6))
        fun project(point: DoubleArray): Triple<Float, Float, Double> {
            val relative = DoubleArray(3) { point[it] - camera[it] }
            fun dot(axis: DoubleArray) = axis.indices.sumOf { axis[it] * relative[it] }
            val z = dot(forward)
            return Triple((256 + focal * dot(right) / z).toFloat(),
                (256 + focal * dot(down) / z).toFloat(), z)
        }
        val vertices = listOf(
            doubleArrayOf(-1.0,-1.0,-1.0), doubleArrayOf(1.0,-1.0,-1.0),
            doubleArrayOf(1.0,1.0,-1.0), doubleArrayOf(-1.0,1.0,-1.0),
            doubleArrayOf(-1.0,-1.0,1.0), doubleArrayOf(1.0,-1.0,1.0),
            doubleArrayOf(1.0,1.0,1.0), doubleArrayOf(-1.0,1.0,1.0))
        val faces = listOf(listOf(0,1,2,3), listOf(4,5,6,7), listOf(0,4,7,3),
            listOf(1,5,6,2), listOf(3,2,6,7), listOf(0,1,5,4))
        val output = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.rgb(220, 225, 220))
        faces.withIndex().sortedByDescending { (_, face) -> face.map { project(vertices[it]).third }.average() }
            .forEach { (index, face) ->
                val texture = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
                try {
                    val surface = Canvas(texture)
                    surface.drawColor(Color.rgb(170, 170, 160))
                    val random = Random(index + 132)
                    val paint = Paint()
                    repeat(1200) {
                        paint.color = Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256))
                        val x = random.nextInt(250).toFloat()
                        val y = random.nextInt(250).toFloat()
                        surface.drawRect(x, y, x + random.nextInt(3, 12), y + random.nextInt(3, 12), paint)
                    }
                    val source = floatArrayOf(0f,0f,256f,0f,256f,256f,0f,256f)
                    val target = FloatArray(8)
                    face.forEachIndexed { corner, vertex ->
                        val point = project(vertices[vertex])
                        target[corner * 2] = point.first
                        target[corner * 2 + 1] = point.second
                    }
                    val transform = Matrix()
                    assertTrue(transform.setPolyToPoly(source, 0, target, 0, 4))
                    canvas.drawBitmap(texture, transform, Paint(Paint.FILTER_BITMAP_FLAG))
                } finally { texture.recycle() }
            }
        return output
    }
}
