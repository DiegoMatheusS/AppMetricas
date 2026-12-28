package br.com.medidor.app.domain

import br.com.medidor.app.data.MeasurementRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportContentTest {
    private fun SheetPage.texts() = marks.filterIsInstance<SheetMark.Caption>().map { it.text }
    private fun List<SheetPage>.texts() = flatMap { it.texts() }

    @Test fun rendersSavedMeasurementsAndDisclaimer() {
        val pages = ReportContent.measurements(listOf(
            MeasurementRecord("Tanque", "1280 litros estimados", "22/10/2026"),
            MeasurementRecord("Caixa", "3,5 m³", "22/10/2026")
        ))
        val texts = pages.single().texts()
        assertTrue("1. Tanque" in texts && "1280 litros estimados" in texts && "3,5 m³" in texts)
        assertTrue(ReportContent.NOTICE in texts)
        assertTrue("Página 1 de 1" in texts)
        assertTrue("Nenhuma medição registrada." in ReportContent.measurements(emptyList()).texts())
    }

    @Test fun distinguishesUncalibratedArchitecture() {
        val texts = ReportContent.architect("Projeto teste", ArchitectPlan(), "22/12/2026").single().texts()
        assertTrue(texts.any { it.startsWith("Escala pendente") })
        assertTrue("Projeto teste" in texts)
    }

    @Test fun drawsEachFloorAndListsItsRoomsAndOpenings() {
        fun wall(ax: Float, ay: Float, bx: Float, by: Float) = PlanWall(PlanPoint(ax, ay), PlanPoint(bx, by))
        val floor = PlanFloor("Térreo", imageWidth = 1000, imageHeight = 1000, knownMeters = 10.0,
            referenceStart = PlanPoint(0f, 0f), referenceEnd = PlanPoint(1f, 0f), roomNames = listOf(RoomName(PlanPoint(.2f, .2f), "Sala")),
            walls = listOf(wall(.1f, .1f, .9f, .1f), wall(.9f, .1f, .9f, .4f), wall(.9f, .4f, .1f, .4f), wall(.1f, .4f, .1f, .1f),
                wall(.5f, .1f, .5f, .4f)), openings = listOf(PlanOpening(4, OpeningType.DOOR, .5, .8, 0.0, 2.1)))
        val pages = ReportContent.architect("Casa", ArchitectPlan(listOf(floor, PlanFloor("Cobertura"))), "22/12/2026")
        assertEquals("Uma folha desenhada e uma de quadros", 2, pages.size)
        assertTrue(pages[0].texts().containsAll(listOf("Sala", "Cômodo 2", "P1", "24,00 m²")))
        assertTrue(pages[1].texts().containsAll(listOf("Térreo", "Sala", "12,00 m²", "14,00 m", "Total", "24,00 m²",
            "Cobertura", "Portas e janelas do projeto", "P1", "0,80 m", "2,10 m")))
        assertTrue("Página 2 de 2" in pages[1].texts())
        assertTrue("Retângulo total: 8,00 × 3,00 m, com 24,00 m²." in pages[1].texts())
        val both = ReportContent.architect("Casa", ArchitectPlan(listOf(floor, floor.copy(title = "2º andar"))), "22/12/2026").texts()
        assertTrue(both.joinToString(" ").contains("Soma dos retângulos dos 2 andares: 48,00 m². Soma dos cômodos fechados: 48,00 m²."))
    }

    @Test fun wrapsLongValuesWithoutDataLoss() {
        val value = "1234567890".repeat(28)
        val wrapped = ReportPages.wrap(value, 40)
        assertTrue(wrapped.all { it.length <= 40 })
        assertEquals(value, wrapped.joinToString(""))
        assertEquals(listOf("uma linha", "outra linha"), ReportPages.wrap("uma linha\n outra  linha", 12))
        assertEquals(listOf(""), ReportPages.wrap("", 12))
    }

    @Test fun longTablesContinueWithTheirHeaderAndLoseNothing() {
        val report = ReportPages("Casa", "Quadros")
        report.text("Antes")
        report.heading("Quadro")
        report.table(listOf(0.0, .5), listOf("Nome", "Valor"), (1..120).map { listOf("Item $it", "$it m") })
        val pages = report.pages()
        assertTrue(pages.size > 2)
        assertEquals((1..120).map { "Item $it" }, pages.texts().filter { it.startsWith("Item") })
        assertTrue("O título das colunas se repete", pages.all { "Nome" in it.texts() })
        pages.forEach { page -> assertTrue(page.marks.filterIsInstance<SheetMark.Caption>().all { it.at.y < SheetPage.A4_LONG - 4 }) }
    }

    @Test fun aHeadingIsNeverLeftAloneAtTheEndOfAPage() {
        for (lines in 30..60) {
            val report = ReportPages("Casa", "")
            repeat(lines) { report.text("Linha $it") }
            report.heading("Título")
            report.text("Conteúdo")
            report.pages().forEach { page ->
                assertEquals("$lines linhas", "Título" in page.texts(), "Conteúdo" in page.texts())
            }
        }
        assertFalse(ReportPages("Vazio", "").pages().isEmpty())
    }
}
