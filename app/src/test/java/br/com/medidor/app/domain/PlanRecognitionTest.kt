package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanRecognitionTest {
    private val floor = PlanFloor("Térreo", imageFile = "a.jpg", imageWidth = 1000, imageHeight = 1000)
    private fun line(x1: Double, y1: Double, x2: Double, y2: Double) = PixelSegment(PlanPixel(x1, y1), PlanPixel(x2, y2))
    private fun door(wall: Int, start: Double, end: Double) = FoundOpening(wall, start, end, OpeningType.DOOR)

    /** A room of 4 x 5 m at 100 pixels per meter. Some walls stop before the corner and others pass it. */
    private val room = listOf(line(215.0, 200.0, 610.0, 200.0), line(210.0, 700.0, 590.0, 700.0),
        line(200.0, 190.0, 200.0, 685.0), line(600.0, 215.0, 600.0, 710.0),
        // A stub that reaches nothing stays as it was found.
        line(400.0, 300.0, 400.0, 400.0))
    private fun photo(openings: List<FoundOpening> = emptyList(), size: Int = 1000) =
        PlanPhoto(PlanReading(room, openings, 15.0), size, size, false)

    @Test fun theStairsAreKeptInThePlaceOfThePhoto() {
        val read = photo(emptyList())
        val found = PlanRecognition.apply(floor, PlanPhoto(read.plan, read.width, read.height, false,
            stair = PixelSegment(PlanPixel(250.0, 350.0), PlanPixel(350.0, 600.0))))!!
        assertEquals(PlanStair(PlanPoint(250f / read.width, 350f / read.height), PlanPoint(350f / read.width, 600f / read.height)), found.stair)
        assertEquals("A que foi marcada à mão fica", found.stair, PlanRecognition.apply(found, read)!!.stair)
        assertEquals("Contorno e duas diagonais", 6, found.stairLines().size)
    }

    @Test fun theFloorIsReadyForTheModelWithoutAnyScale() {
        val found = PlanRecognition.apply(floor, photo(listOf(door(0, 157.5, 237.5), door(1, 100.0, 180.0))))!!
        assertTrue(found.calibrated)
        assertTrue("O tamanho é uma estimativa", found.scaleEstimated)
        assertEquals("Paredes de 15 cm e portas de 80 cm", 100.0, FloorPlanMath.pixelsPerMeter(found)!!, .01)
        assertEquals("As paredes se encontram e o cômodo fecha", 20.0, PlanRooms.find(found).all.single().areaM2, .01)
        assertEquals(PlanWall(PlanPoint(.4f, .3f), PlanPoint(.4f, .4f)), found.walls.last())
        assertEquals("A porta continua no mesmo lugar da planta", (412.5 - 200) / 400, found.openings.first().centerFraction, .0001)
        assertEquals(listOf(.8, .8), found.openings.map { Math.round(it.widthMeters * 1000) / 1000.0 })
        assertEquals("Analisar de novo troca em vez de repetir", found, PlanRecognition.apply(found, photo(listOf(door(0, 157.5, 237.5), door(1, 100.0, 180.0)))))
    }

    @Test fun aMeasureThatIsKnownIsWorthMoreThanTheGuess() {
        val known = floor.copy(knownMeters = 20.0, referenceStart = PlanPoint(0f, 0f), referenceEnd = PlanPoint(1f, 0f))
        val found = PlanRecognition.apply(known, photo(listOf(door(0, 157.5, 237.5))))!!
        assertFalse(found.scaleEstimated)
        assertEquals(50.0, FloorPlanMath.pixelsPerMeter(found)!!, .001)
        assertEquals(1.6, found.openings.single().widthMeters, .001)
    }

    @Test fun aSmallerCopyOfThePhotoGivesTheSameFloor() {
        val half = PlanPhoto(PlanReading(room.map { PixelSegment(it.start * .5, it.end * .5) }, listOf(door(0, 78.75, 118.75)), 7.5), 500, 500, false)
        val found = PlanRecognition.apply(floor, half)!!
        assertEquals(PlanRecognition.apply(floor, photo())!!.walls, found.walls)
        assertEquals(.8, found.openings.single().widthMeters, .001)
    }

    @Test fun nothingChangesWhenThereIsNoPlanInThePhoto() {
        assertNull(PlanRecognition.apply(floor, PlanPhoto(null, 1000, 1000, false)))
    }

    @Test fun anOpeningAtTheEndOfAWallStillFits() {
        val found = PlanRecognition.apply(floor, photo(listOf(door(0, -5.0, 75.0))))!!
        val range = FloorPlanMath.openingRange(found, found.openings.single())!!
        assertTrue("$range", range.start >= 0 && range.endInclusive <= 4.0)
    }

    @Test fun openingsFollowACorrectedSizeOnlyWhileItWasAGuess() {
        val found = PlanRecognition.apply(floor, photo(listOf(door(0, 157.5, 237.5))))!!
        val start = PlanPoint(.2f, .2f)
        val end = PlanPoint(.6f, .2f)
        val corrected = PlanSize.corrected(found, start, end, 8.0)!!
        assertFalse(corrected.scaleEstimated)
        assertEquals("O dobro do tamanho em tudo", 1.6, corrected.openings.single().widthMeters, .001)
        assertEquals("A porta que alguém mediu não muda", 1.6, PlanSize.corrected(corrected, start, end, 4.0)!!.openings.single().widthMeters, .001)
        assertNull(PlanSize.corrected(found, start, start, 4.0))
    }

    @Test fun theSummaryTellsWhatWasFoundAndWhatToCheck() {
        val wall = PlanWall(PlanPoint(.1f, .1f), PlanPoint(.9f, .1f))
        val door = PlanOpening(0, OpeningType.DOOR, .3, .8, 0.0, 2.1)
        val model = floor.copy(walls = listOf(wall, wall))
        assertEquals("Encontrei 2 paredes. Se algo ficou errado, corrija em Ajustar ou Portas.", PlanRecognition.summary(model))
        val whole = model.copy(openings = listOf(door, door.copy(type = OpeningType.WINDOW), door.copy(type = OpeningType.WINDOW)))
        assertTrue(PlanRecognition.summary(whole).startsWith("Encontrei 2 paredes, 1 porta e 2 janelas. "))
        assertTrue(PlanRecognition.summary(whole.copy(scaleEstimated = true)).contains("tamanho foi estimado"))
        assertTrue(PlanRecognition.summary(whole, coloured = true).contains("colorida"))
        assertTrue(PlanRecognition.summary(whole, written = true).endsWith("O tamanho veio das medidas da planta."))
    }
}
