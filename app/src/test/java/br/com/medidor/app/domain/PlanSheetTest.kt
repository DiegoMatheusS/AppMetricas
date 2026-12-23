package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanSheetTest {
    private fun wall(ax: Double, ay: Double, bx: Double, by: Double, size: Double) =
        PlanWall(PlanPoint((ax / size).toFloat(), (ay / size).toFloat()), PlanPoint((bx / size).toFloat(), (by / size).toFloat()))

    /** Rectangular building of [w] by [h] meters in the middle of a square image. */
    private fun building(w: Double, h: Double, vararg openings: PlanOpening): PlanFloor {
        val size = maxOf(w, h) + 2
        return PlanFloor("Térreo", "a.jpg", 2000, 2000, knownMeters = size, referenceStart = PlanPoint(0f, 0f),
            referenceEnd = PlanPoint(1f, 0f), openings = openings.toList(), walls = listOf(wall(1.0, 1.0, 1 + w, 1.0, size),
                wall(1 + w, 1.0, 1 + w, 1 + h, size), wall(1 + w, 1 + h, 1.0, 1 + h, size), wall(1.0, 1 + h, 1.0, 1.0, size)))
    }

    private fun sheet(floor: PlanFloor, project: String = "Casa") =
        PlanSheet.of(project, floor, OpeningSchedule(ArchitectPlan(listOf(floor))), "22/12/2026")!!
    private fun PlanSheet.fills() = page.marks.filterIsInstance<SheetMark.Fill>().map { it.points }
    private fun PlanSheet.captions() = page.marks.filterIsInstance<SheetMark.Caption>()
    private fun PlanSheet.caption(text: String) = captions().first { it.text == text }

    @Test fun wallsArePrintedAtExactlyTheStatedScale() {
        val sheet = sheet(building(8.0, 11.0))
        assertEquals(50, sheet.scale)
        assertNotNull(sheet.caption("Escala 1:50"))
        // Only the walls: the scale bar also has filled parts, much smaller.
        val walls = sheet.fills().filter { points -> points.maxOf { it.y } - points.minOf { it.y } > 2 }.flatten()
        assertEquals("8 m mais a espessura", 8.14 * 1000 / 50, walls.maxOf { it.x } - walls.minOf { it.x }, .01)
        assertEquals(11.14 * 1000 / 50, walls.maxOf { it.y } - walls.minOf { it.y }, .01)
    }

    @Test fun aDoorIsDrawnOpenAndStaysOnTheSheet() {
        val closed = PlanOpening(0, OpeningType.DOOR, .5, .8, 0.0, 2.1)
        // The first wall goes to the right along the top: its left side is outside.
        val outward = closed.copy(swing = DoorSwing(hingeAtStart = true, toTheRight = false))
        fun lines(door: PlanOpening) = sheet(building(8.0, 11.0, door)).page.marks.filterIsInstance<SheetMark.Line>()
        assertEquals("A folha e o arco", 2, lines(outward).size - lines(closed).size)
        val sheet = sheet(building(8.0, 11.0, outward))
        val leaf = (lines(outward) - lines(closed).toSet()).flatMap { it.points }.filter { it.y > SheetPage.MARGIN + .5 }
        val wall = sheet.fills().flatten().minOf { it.y } + .07 * 1000 / sheet.scale
        assertEquals("Aberta para fora, na escala", .8 * 1000 / sheet.scale, wall - leaf.minOf { it.y }, .01)
    }

    @Test fun everySizeOfBuildingFitsTheSheetAtARoundScale() {
        for ((w, h) in listOf(2.0 to 1.5, 4.0 to 3.0, 12.0 to 6.0, 6.0 to 20.0, 45.0 to 30.0, 90.0 to 200.0, 900.0 to 40.0)) {
            val sheet = sheet(building(w, h), "Projeto com um nome comprido demais para caber no rodapé da folha")
            // The sheet lies down only for a wide building, when that allows a larger drawing.
            if (sheet.page.width > sheet.page.height) assertTrue("$w x $h", w > h)
            assertEquals("Escala ${sheet.scale}", 0, sheet.scale % 5)
            val points = sheet.page.marks.flatMap { mark -> when (mark) {
                is SheetMark.Fill -> mark.points
                is SheetMark.Line -> mark.points
                is SheetMark.Caption -> {
                    val width = SheetPage.textWidth(mark.text, mark.size, mark.bold)
                    val start = when (mark.align) { SheetAlign.LEFT -> 0.0; SheetAlign.CENTER -> width / 2; SheetAlign.RIGHT -> width }
                    if (mark.angle == 0.0) listOf(mark.at.copy(x = mark.at.x - start), mark.at.copy(x = mark.at.x - start + width))
                    else listOf(mark.at.copy(y = mark.at.y - width / 2), mark.at.copy(y = mark.at.y + width / 2))
                }
            } }
            assertTrue("$w x $h fora da folha", points.all {
                it.x in 5.0..sheet.page.width - 5 && it.y in 5.0..sheet.page.height - 4 })
        }
    }

    @Test fun theSheetLiesDownWhenTheDrawingGetsLarger() {
        assertEquals(SheetPage.A4_LONG, sheet(building(12.0, 6.0)).page.width, 0.0)
        assertEquals(SheetPage.A4_SHORT, sheet(building(6.0, 12.0)).page.width, 0.0)
        assertEquals("Na mesma escala, fica em pé", SheetPage.A4_SHORT, sheet(building(2.0, 1.5)).page.width, 0.0)
    }

    @Test fun doorsAndWindowsOpenTheWall() {
        val door = PlanOpening(0, OpeningType.DOOR, .25, 1.0, 0.0, 2.1)
        val window = PlanOpening(0, OpeningType.WINDOW, .75, 1.2, .9, 1.2)
        val closed = sheet(building(8.0, 11.0))
        val open = sheet(building(8.0, 11.0, door, window))
        assertEquals("A parede de cima fica em três partes", closed.fills().size + 2, open.fills().size)
        val top = open.fills().filter { points -> points.maxOf { it.y } < 60 }
        // The wall goes from 25 to 185 mm: the door is centered at 65 and the window at 145.
        fun filled(x: Double) = top.any { points -> x > points.minOf { it.x } && x < points.maxOf { it.x } }
        assertFalse(filled(65.0))
        assertFalse(filled(145.0))
        assertTrue(filled(105.0))
        assertEquals(65.0, open.caption("P1").at.x, .01)
        assertEquals(145.0, open.caption("J1").at.x, .01)
    }

    @Test fun lengthsAreOutsideTheBuildingAndCodesInside() {
        val sheet = sheet(building(8.0, 11.0, PlanOpening(0, OpeningType.DOOR, .25, 1.0, 0.0, 2.1)))
        val top = sheet.fills().flatten().minOf { it.y }
        val lengths = sheet.captions().filter { it.text == "8,00 m" }
        assertEquals("Em cima e embaixo", 2, lengths.size)
        assertTrue(lengths.minOf { it.at.y } < top)
        assertTrue(sheet.caption("P1").at.y > top)
        assertEquals(2, sheet.captions().count { it.text == "11,00 m" })
    }

    @Test fun aRoomTooSmallForItsNameGetsItsNumberInTheTable() {
        val large = building(8.0, 11.0).let { PlanRooms.rename(it, PlanRooms.find(it).all.single(), "Sala") }
        assertEquals("88,00 m²", sheet(large).captions().single { it.text.endsWith("m²") && it.align == SheetAlign.CENTER }.text)
        assertNotNull(sheet(large).caption("Sala"))
        val size = 13.0
        val withShaft = large.copy(walls = large.walls + listOf(wall(1.0, 1.6, 1.6, 1.6, size), wall(1.6, 1.6, 1.6, 1.0, size)))
        val names = sheet(withShaft).captions().filter { it.bold && it.align == SheetAlign.CENTER }.map { it.text }
        assertEquals(setOf("Sala", "1"), names.toSet())
        assertEquals("Cômodo 1", PlanRooms.find(withShaft).title(0))
    }

    @Test fun nothingIsDrawnWithoutScaleOrWalls() {
        val floor = building(8.0, 11.0)
        val schedule = OpeningSchedule(ArchitectPlan())
        assertNull(PlanSheet.of("Casa", floor.copy(referenceEnd = null), schedule, ""))
        assertNull(PlanSheet.of("Casa", floor.copy(walls = emptyList()), schedule, ""))
    }

    @Test fun sameSizesShareACodeAcrossTheFloors() {
        val door = PlanOpening(0, OpeningType.DOOR, .25, .8, 0.0, 2.1)
        val wide = door.copy(centerFraction = .7, widthMeters = .9)
        val window = PlanOpening(1, OpeningType.WINDOW, .5, 1.2, .9, 1.2)
        val broken = PlanOpening(9, OpeningType.DOOR, .5, .7, 0.0, 2.1)
        val schedule = OpeningSchedule(ArchitectPlan(listOf(building(8.0, 11.0, wide, door, broken), building(5.0, 5.0, door, window))))
        assertEquals(listOf("P1" to 2, "P2" to 1, "J1" to 1), schedule.rows.map { (code, _, count) -> code to count })
        assertEquals("P2", schedule.code(wide))
        assertNull("Uma porta sem parede não é desenhada nem contada", schedule.code(broken))
    }
}
