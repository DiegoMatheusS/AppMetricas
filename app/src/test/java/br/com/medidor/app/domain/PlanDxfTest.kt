package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.StringWriter

class PlanDxfTest {
    /** A house of 8 by 6 m, with a wall in the middle, a door and a window. */
    private val house = PlanFloor("Térreo", imageWidth = 1000, imageHeight = 1000, knownMeters = 10.0,
        referenceStart = PlanPoint(0f, 0f), referenceEnd = PlanPoint(1f, 0f), walls = listOf(
            wall(.1f, .1f, .9f, .1f), wall(.9f, .1f, .9f, .7f), wall(.9f, .7f, .1f, .7f), wall(.1f, .7f, .1f, .1f), wall(.5f, .1f, .5f, .7f)
        ), openings = listOf(PlanOpening(4, OpeningType.DOOR, .5, .8, 0.0, 2.1), PlanOpening(0, OpeningType.WINDOW, .25, 1.2, .9, 1.2)),
        roomNames = listOf(RoomName(PlanPoint(.3f, .4f), "Salão")))

    private fun wall(ax: Float, ay: Float, bx: Float, by: Float) = PlanWall(PlanPoint(ax, ay), PlanPoint(bx, by))
    private fun dxf(vararg floors: PlanFloor) =
        StringWriter().also { PlanDxf.write("Casa", ArchitectPlan(floors.toList()), "22/12/2026", it) }.toString()

    private fun groups(text: String) = text.removeSuffix("\r\n").split("\r\n").chunked(2) { (code, value) -> code.toInt() to value }
    private fun texts(text: String) = groups(text).windowed(2).filter { it[0].first == 1 }.map { it[0].second }

    @Test fun theAppReadsBackTheSameWallsAndRooms() {
        val text = dxf(house)
        val lines = DxfPreview.parse(text)
        val unit = DxfPreview.declaredUnit(text)!!
        val layout = DxfWallImport.layout(lines)
        assertEquals(DxfDrawingUnit.METER, DxfWallImport.plausible(unit, layout))
        val import = DxfWallImport.convert(lines, layout, PlanDxf.WALL_LINES, unit)
        val back = PlanFloor("Volta", imageWidth = layout.width, imageHeight = layout.height, knownMeters = import.referenceMeters,
            referenceStart = import.referenceStart, referenceEnd = import.referenceEnd, walls = import.walls)
        assertEquals(house.walls.size, back.walls.size)
        house.walls.zip(back.walls).forEach { (before, after) ->
            assertEquals(FloorPlanMath.wallLengthMeters(house, before)!!, FloorPlanMath.wallLengthMeters(back, after)!!, .002)
        }
        assertEquals(listOf(24.0, 24.0), PlanRooms.find(back).all.map { Math.round(it.areaM2 * 100) / 100.0 })
    }

    @Test fun oneUnitIsOneMeterAndTheDrawingStandsUpright() {
        val lines = DxfPreview.parse(dxf(house))
        val walls = lines.filter { it.layer == "PAREDES" }
        assertEquals(0.0, walls.minOf { minOf(it.x1, it.x2) }, 1e-3)
        assertEquals(8.14, walls.maxOf { maxOf(it.x1, it.x2) }, 1e-3)
        assertEquals(6.14, walls.maxOf { maxOf(it.y1, it.y2) }, 1e-3)
        // The window is in the upper wall of the plan, so it has to be at the top, where y is larger.
        val window = lines.filter { it.layer == "JANELAS" }
        assertTrue(window.all { it.y1 in 5.99..6.15 && it.y2 in 5.99..6.15 })
        assertEquals("Quatro lados e o vidro", 5, window.size)
        assertEquals(1, lines.count { it.layer == "PORTAS" })
    }

    @Test fun textsHaveTheMeasurementsAndTheRooms() {
        val texts = texts(dxf(house))
        assertTrue(texts.containsAll(listOf("8,00 m", "6,00 m", "Salão", "24,00 m²", "Cômodo 2", "P1", "J1", "Térreo", ReportContent.NOTICE)))
        assertTrue(texts.any { "Casa" in it && PlanDxf.METERS_NOTE in it })
    }

    @Test fun floorsAreSideBySideWithoutTouching() {
        val lines = DxfPreview.parse(dxf(house, PlanFloor("Sem escala"), house.copy(title = "Superior")))
            .filter { it.layer == PlanDxf.WALL_LINES }
        assertEquals(10, lines.size)
        val first = lines.take(5).maxOf { maxOf(it.x1, it.x2) }
        assertTrue(lines.drop(5).minOf { minOf(it.x1, it.x2) } > first + 1)
    }

    @Test fun everyLayerAndLineTypeUsedIsDeclared() {
        val groups = groups(dxf(house))
        val entities = groups.indexOf(2 to "ENTITIES")
        fun declared(kind: String) = groups.windowed(2).filter { it[0] == 0 to kind }.map { it[1].second }.toSet()
        assertTrue(declared("LAYER").containsAll(groups.drop(entities).filter { it.first == 8 }.map { it.second }))
        assertTrue(declared("LTYPE").containsAll(groups.filter { it.first == 6 }.map { it.second }))
        assertEquals(0 to "EOF", groups.last())
        assertEquals(groups.count { it == 0 to "SECTION" }, groups.count { it == 0 to "ENDSEC" })
        assertEquals(groups.count { it == 0 to "TABLE" }, groups.count { it == 0 to "ENDTAB" })
    }

    @Test fun namesAreWrittenInTheDeclaredEncoding() {
        fun named(name: String) = PlanRooms.rename(house, PlanRooms.find(house).all.first(), name)
        val bytes = ByteArrayOutputStream()
        bytes.writer(PlanDxf.CHARSET).use { PlanDxf.write("Casa", ArchitectPlan(listOf(named("Salão"))), "", it) }
        assertTrue("Salão" in String(bytes.toByteArray(), PlanDxf.CHARSET))
        assertTrue("Sala \\U+0416" in texts(dxf(named("Sala Ж"))))
        assertTrue("Um emoji não existe no formato", "Sala" in texts(dxf(named("Sala \uD83D\uDE00"))))
    }

    @Test fun nothingToDrawIsRefused() {
        val unscaled = house.copy(referenceEnd = null)
        assertFalse(PlanDxf.canExport(ArchitectPlan(listOf(unscaled, house.copy(walls = emptyList(), openings = emptyList())))))
        assertThrows(IllegalArgumentException::class.java) { dxf(unscaled) }
        assertTrue(PlanDxf.canExport(ArchitectPlan(listOf(unscaled, house))))
    }
}
