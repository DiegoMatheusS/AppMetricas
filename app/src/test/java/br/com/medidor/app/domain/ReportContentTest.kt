package br.com.medidor.app.domain

import br.com.medidor.app.data.MeasurementRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportContentTest {
    @Test fun rendersSavedMeasurementsAndDisclaimer() {
        val lines = ReportContent.measurements(listOf(
            MeasurementRecord("Tanque", "1280 litros estimados", "22/10/2026"),
            MeasurementRecord("Caixa", "3,5 m3", "22/10/2026")
        ))
        assertTrue(lines.any { it.contains("1280 litros") })
        assertTrue(lines.any { it.contains("3,5 m3") })
        assertTrue(lines.any { it.contains("nao e laudo") })
    }

    @Test fun distinguishesUncalibratedArchitecture() {
        val lines = ReportContent.architect("Projeto teste", ArchitectPlan())
        assertTrue(lines.any { it.contains("Escala pendente") })
        assertTrue(lines.any { it.contains("Projeto teste") })
    }

    @Test fun listsTheRoomsOfEachFloor() {
        fun wall(ax: Float, ay: Float, bx: Float, by: Float) = PlanWall(PlanPoint(ax, ay), PlanPoint(bx, by))
        val floor = PlanFloor("Terreo", imageWidth = 1000, imageHeight = 1000, knownMeters = 10.0,
            referenceStart = PlanPoint(0f, 0f), referenceEnd = PlanPoint(1f, 0f), roomNames = listOf(RoomName(PlanPoint(.2f, .2f), "Sala")),
            walls = listOf(wall(.1f, .1f, .9f, .1f), wall(.9f, .1f, .9f, .4f), wall(.9f, .4f, .1f, .4f), wall(.1f, .4f, .1f, .1f),
                wall(.5f, .1f, .5f, .4f)))
        val lines = ReportContent.architect("Casa", ArchitectPlan(listOf(floor)))
        assertTrue("$lines", lines.any { it == "Comodos: 2; area total: 24,00 m2" })
        assertTrue("$lines", lines.any { it == "- Sala: 12,00 m2; perimetro: 14,00 m" })
        assertTrue("$lines", lines.any { it.startsWith("- Comodo 2: 12,00 m2") })
        assertTrue(ReportContent.architect("Casa", ArchitectPlan()).none { it.startsWith("Comodos") })
    }

    @Test fun wrapsLongValuesWithoutDataLoss() {
        val value = "1234567890".repeat(28)
        val wrapped = ReportPagination.wrap(listOf(value), 40)
        assertTrue(wrapped.all { it.length <= 40 })
        assertEquals(value, wrapped.joinToString(""))
    }

    @Test fun splitsIntoMultiplePagesPreservingOrder() {
        val items = (1..120).map { "Linha $it" }
        val pages = ReportPagination.pages(items, linesPerPage = 35)
        assertEquals(4, pages.size)
        assertEquals(items, pages.flatten())
    }
}
