package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What is written on a plan of two rooms of 4 x 5 m, drawn with 100 pixels per meter and walls of 15 cm. */
class WrittenSizesTest {
    private fun point(x: Double, y: Double) = PlanPoint((x / 1000).toFloat(), (y / 1000).toFloat())
    private fun wall(x1: Double, y1: Double, x2: Double, y2: Double) = PlanWall(point(x1, y1), point(x2, y2))
    private val walls = listOf(wall(100.0, 200.0, 900.0, 200.0), wall(900.0, 200.0, 900.0, 700.0), wall(900.0, 700.0, 100.0, 700.0),
        wall(100.0, 700.0, 100.0, 200.0), wall(500.0, 200.0, 500.0, 700.0))

    /** The estimate says that the 8 m of the longest wall are [meters]. */
    private fun floor(meters: Double, vararg openings: PlanOpening) = PlanFloor("Térreo", imageWidth = 1000, imageHeight = 1000, knownMeters = meters,
        referenceStart = walls[0].start, referenceEnd = walls[0].end, walls = walls, openings = openings.toList(), scaleEstimated = true)
    private fun text(text: String, x: Double, y: Double, upward: Boolean = false) = PlanText(text, point(x, y), upward)
    private fun opening(type: OpeningType, center: Double, width: Double, swing: DoorSwing? = null) =
        PlanOpening(0, type, center, width, if (type == OpeningType.DOOR) 0.0 else .9, if (type == OpeningType.DOOR) 2.1 else 1.1, swing)

    @Test fun theScaleIsWhereTheWrittenSizesAgree() {
        val texts = listOf(text("8,15", 500.0, 150.0), text("3,85", 300.0, 230.0), text("3,85", 700.0, 230.0), text("4,85", 130.0, 450.0, upward = true),
            text("A: 18,67m²", 300.0, 450.0), text("Cozinha", 300.0, 420.0), text("2,37", 640.0, 520.0))
        val found = WrittenScale(floor(6.5), 15.0).find(texts)!!
        assertEquals(100.0, found.pixelsPerMeter, .5)
        assertEquals("O 2,37 não combina com nada", 5, found.sizes)
        assertEquals(100.0, WrittenScale(floor(11.0), 15.0).find(texts)!!.pixelsPerMeter, .5)
    }

    @Test fun withoutAgreementTheEstimateStays() {
        assertNull(WrittenScale(floor(8.0), 15.0).find(emptyList()))
        assertNull("Dois números podem coincidir por acaso",
            WrittenScale(floor(8.0), 15.0).find(listOf(text("3,85", 300.0, 230.0), text("3,85", 700.0, 230.0))))
        assertNull("Uma planta em pés", WrittenScale(floor(8.0), 15.0).find(listOf(text("13'-1\"", 300.0, 230.0), text("16'-5\"", 130.0, 450.0, upward = true))))
    }

    @Test fun codesAndSizesCorrectWhatWasSeen() {
        val seen = floor(8.0, opening(OpeningType.WINDOW, .2, .8), opening(OpeningType.DOOR, .75, 1.4))
        val read = WrittenOpenings.apply(seen, listOf(text("P1", 260.0, 170.0), text("J2 150x120", 700.0, 230.0)))
        assertEquals(listOf(OpeningType.DOOR, OpeningType.WINDOW), read.openings.map { it.type })
        assertEquals(0.0, read.openings[0].sillMeters, 0.0)
        assertEquals(1.5, read.openings[1].widthMeters, .0)
        assertEquals(1.2, read.openings[1].heightMeters, .0)
        assertEquals("O topo na altura das portas", .9, read.openings[1].sillMeters, .0001)
    }

    @Test fun aHalfMoonIsADoorWhateverIsWrittenNearIt() {
        val seen = floor(8.0, opening(OpeningType.DOOR, .2, .8, DoorSwing(true, true)))
        assertEquals(seen, WrittenOpenings.apply(seen, listOf(text("J1", 260.0, 170.0))))
        assertEquals("Longe demais", seen, WrittenOpenings.apply(seen, listOf(text("P3 90x210", 260.0, 400.0))))
    }

    @Test fun twoPiecesOfAWideWindowBecomeOne() {
        val seen = floor(8.0, opening(OpeningType.DOOR, .22, .7), opening(OpeningType.WINDOW, .34, .8))
        val window = WrittenOpenings.apply(seen, listOf(text("J4 180x60cm", 330.0, 180.0))).openings.single()
        assertEquals(OpeningType.WINDOW, window.type)
        assertEquals(1.8, window.widthMeters, .0001)
        assertEquals(.28, window.centerFraction, .02)
    }

    @Test fun aWindowIsAsWideAsItIsWrittenEvenWhenOnlyPartsOfItWereSeen() {
        val moon = DoorSwing(hingeAtStart = true, toTheRight = true)
        val seen = floor(8.0, opening(OpeningType.DOOR, .26, .45, moon), opening(OpeningType.DOOR, .34, .75, moon))
        val window = WrittenOpenings.apply(seen, listOf(text("J4 180x60cm", 330.0, 180.0))).openings.single()
        assertEquals(OpeningType.WINDOW, window.type)
        assertNull(window.swing)
        assertEquals(1.8, window.widthMeters, .0001)
        val apart = floor(8.0, opening(OpeningType.DOOR, .15, .7, moon), opening(OpeningType.WINDOW, .4, .8))
        assertEquals("Uma porta e uma janela, cada uma no seu lugar", 2, WrittenOpenings.apply(apart, listOf(text("J4 180x60cm", 330.0, 180.0))).openings.size)
    }
}
