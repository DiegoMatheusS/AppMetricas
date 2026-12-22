package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanReaderTest {
    /** Draws a plan at 100 pixels per meter. Coordinates in meters. */
    private class Sheet(private val width: Int, private val height: Int) {
        private val ink = ByteArray(width * height)
        private val body = ByteArray(width * height)

        fun fill(left: Double, top: Double, right: Double, bottom: Double, value: Int = 255, target: ByteArray = ink) {
            for (y in pixel(top) until pixel(bottom)) for (x in pixel(left) until pixel(right)) target[y * width + x] = value.toByte()
        }

        private fun pixel(meters: Double) = Math.round(meters * 100).toInt()

        fun line(x1: Double, y1: Double, x2: Double, y2: Double, thickness: Double = .02) =
            fill(minOf(x1, x2) - thickness / 2, minOf(y1, y2) - thickness / 2, maxOf(x1, x2) + thickness / 2, maxOf(y1, y2) + thickness / 2)

        fun box(left: Double, top: Double, right: Double, bottom: Double, thickness: Double = .02) {
            line(left, top, right, top, thickness); line(left, bottom, right, bottom, thickness)
            line(left, top, left, bottom, thickness); line(right, top, right, bottom, thickness)
        }

        /** A wall .15 m thick, filled in or drawn as two lines. */
        fun wall(x1: Double, y1: Double, x2: Double, y2: Double, hollow: Boolean = false) {
            val half = WALL / 2
            fill(x1 - half, y1 - half, x2 + half, y2 + half)
            fill(x1 - half, y1 - half, x2 + half, y2 + half, target = body)
            if (hollow) fill(x1 - half + .02, y1 - half + .02, x2 + half - .02, y2 + half - .02, value = 0)
        }

        fun hollowCrossing(x: Double, y: Double) = fill(x - WALL / 2 + .02, y - WALL / 2 + .02, x + WALL / 2 - .02, y + WALL / 2 - .02, value = 0)

        /** In a horizontal wall: clear space and the leaf of the door, open downwards. */
        fun door(from: Double, to: Double, y: Double) {
            fill(from, y - .1, to, y + .1, value = 0); fill(from, y - .1, to, y + .1, value = 0, target = body)
            line(from, y, from, y + (to - from))
        }

        fun window(from: Double, to: Double, y: Double) {
            fill(from, y - .1, to, y + .1, value = 0)
            for (offset in listOf(-WALL / 2 + .01, 0.0, WALL / 2 - .01)) line(from, y + offset, to, y + offset)
            fill(from, y - WALL / 2, to, y + WALL / 2, target = body)
        }

        fun read(strokes: (PlanRaster) -> List<PixelSegment> = { emptyList() }) =
            PlanReader(PlanRaster(width, height, ink), PlanRaster(width, height, body), 100.0).read(strokes)

        fun meters(wall: PlanWall) = listOf(wall.start.x * width, wall.start.y * height, wall.end.x * width, wall.end.y * height).map { it / 100.0 }

        companion object { const val WALL = .15 }
    }

    private fun Sheet.assertWalls(draft: PlanRecognitionDraft, vararg expected: List<Double>) {
        val found = draft.walls.map(::meters)
        assertEquals("$found", expected.size, found.size)
        for (wall in expected) assertTrue("$wall not in $found", found.any { it.zip(wall).all { (a, b) -> Math.abs(a - b) <= .12 } })
    }

    private fun Sheet.assertOpening(draft: PlanRecognitionDraft, type: OpeningType, x: Double, y: Double, width: Double) {
        val opening = draft.openings.single { it.type == type }
        val (x1, y1, x2, y2) = meters(draft.walls[opening.wallIndex])
        assertEquals(x, x1 + (x2 - x1) * opening.centerFraction, .06)
        assertEquals(y, y1 + (y2 - y1) * opening.centerFraction, .06)
        assertEquals(width, opening.widthMeters, .12)
    }

    private val outside = arrayOf(listOf(1.0, 1.0, 7.0, 1.0), listOf(1.0, 6.0, 7.0, 6.0), listOf(1.0, 1.0, 1.0, 6.0), listOf(7.0, 1.0, 7.0, 6.0))
    private val middle = listOf(4.0, 1.0, 4.0, 6.0)

    private fun house(hollow: Boolean) = Sheet(800, 750).apply {
        wall(1.0, 1.0, 7.0, 1.0, hollow); wall(1.0, 6.0, 7.0, 6.0, hollow)
        wall(1.0, 1.0, 1.0, 6.0, hollow); wall(7.0, 1.0, 7.0, 6.0, hollow); wall(4.0, 1.0, 4.0, 6.0, hollow)
        if (hollow) for (x in listOf(1.0, 4.0, 7.0)) for (y in listOf(1.0, 6.0)) hollowCrossing(x, y)
        door(5.0, 5.8, 6.0); window(1.8, 3.2, 1.0)
        // Bed, table, and the dimension line above the house.
        box(1.5, 2.0, 2.9, 3.9); box(5.0, 2.5, 6.0, 3.5); line(1.0, .5, 7.0, .5)
    }

    @Test fun readsFilledWallsWithTheirDoorAndWindowAndNothingElse() {
        val sheet = house(hollow = false)
        val draft = sheet.read()
        sheet.assertWalls(draft, *outside, middle)
        assertEquals(2, draft.openings.size)
        sheet.assertOpening(draft, OpeningType.DOOR, 5.4, 6.0, .8)
        sheet.assertOpening(draft, OpeningType.WINDOW, 2.5, 1.0, 1.4)
    }

    @Test fun readsWallsDrawnAsTwoLines() {
        val sheet = house(hollow = true)
        val draft = sheet.read()
        sheet.assertWalls(draft, *outside, middle)
        sheet.assertOpening(draft, OpeningType.DOOR, 5.4, 6.0, .8)
        sheet.assertOpening(draft, OpeningType.WINDOW, 2.5, 1.0, 1.4)
    }

    @Test fun readsWallsDrawnAsOneHeavyLineAmongThinnerOnes() {
        val sheet = Sheet(800, 750).apply {
            box(1.0, 1.0, 7.0, 6.0, thickness = .05); line(4.0, 1.0, 4.0, 6.0, thickness = .05)
            fill(5.0, 5.9, 5.8, 6.1, value = 0); line(5.0, 6.0, 5.0, 6.8)
            for (y in listOf(.93, 1.07)) line(1.8, y, 3.2, y)
            box(1.5, 2.0, 2.9, 3.9); line(1.0, .5, 7.0, .5)
        }
        val draft = sheet.read()
        sheet.assertWalls(draft, *outside, middle)
        assertEquals(2, draft.openings.size)
        sheet.assertOpening(draft, OpeningType.DOOR, 5.4, 6.0, .8)
        sheet.assertOpening(draft, OpeningType.WINDOW, 2.5, 1.0, 1.4)
    }

    @Test fun theFrameOfTheSheetIsNotAWallHoweverHeavyItIs() {
        val sheet = house(hollow = false).apply { box(.15, .15, 7.85, 7.35, thickness = .1) }
        sheet.assertWalls(sheet.read(), *outside, middle)
    }

    @Test fun anAngledWallReachesTheWallsAtItsEnds() {
        val sheet = Sheet(800, 750).apply {
            wall(1.0, 1.0, 5.0, 1.0); wall(1.0, 1.0, 1.0, 6.0); wall(1.0, 6.0, 7.0, 6.0); wall(7.0, 3.0, 7.0, 6.0)
            for (step in 0..200) {
                val x = 5.0 + step / 100.0
                val y = 1.0 + step / 100.0
                fill(x - .07, y - .07, x + .07, y + .07); wallDot(x, y)
            }
        }
        val draft = sheet.read { listOf(PixelSegment(PlanPixel(530.0, 128.0), PlanPixel(670.0, 272.0))) }
        sheet.assertWalls(draft, listOf(1.0, 1.0, 5.0, 1.0), listOf(1.0, 1.0, 1.0, 6.0), listOf(1.0, 6.0, 7.0, 6.0),
            listOf(7.0, 3.0, 7.0, 6.0), listOf(5.0, 1.0, 7.0, 3.0))
    }

    private fun Sheet.wallDot(x: Double, y: Double) = wall(x, y, x, y)

    @Test(timeout = 30_000) fun aFabricWithAWrongScaleStillEnds() {
        val fabric = PlanRaster(1200, 900, ByteArray(1200 * 900) { if (it % 1200 % 24 < 14 && it / 1200 % 6 < 2) -1 else 0 })
        assertTrue(PlanReader(fabric, fabric, 5.0).read().walls.size <= 300)
    }

    @Test fun aBlankSheetHasNoWalls() {
        assertEquals(PlanRecognitionDraft(emptyList(), emptyList()), Sheet(200, 200).read())
    }
}
