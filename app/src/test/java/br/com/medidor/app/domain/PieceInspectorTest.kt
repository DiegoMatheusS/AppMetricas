package br.com.medidor.app.domain

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PieceInspectorTest {
    /** A model that sees one disc, wherever it is asked to look. */
    private fun inspector(x: Double, y: Double, radius: Double) = PieceInspector { region, _ ->
        ObjectMask(64, 64, FloatArray(64 * 64) {
            val px = region.left + (it % 64 + .5) * region.width / 64
            val py = region.top + (it / 64 + .5) * region.height / 64
            ((radius - hypot(px - x, py - y)) / radius).toFloat().coerceIn(-.5f, .5f)
        }, region)
    }

    private fun box(left: Double, top: Double, right: Double, bottom: Double) = Piece(
        listOf(PlanPixel(left, top), PlanPixel(right, top), PlanPixel(right, bottom), PlanPixel(left, bottom)), 100, 200, 200, 200, 100.0)

    @Test fun theSameOutlineIsConfirmed() {
        assertEquals(PieceLook.Confirmed, inspector(100.0, 100.0, 30.0).look(200, 200, box(73.0, 73.0, 127.0, 127.0)))
    }

    @Test fun aDrawingOnACoinIsPartOfTheCoin() {
        val look = inspector(100.0, 100.0, 30.0).look(200, 200, box(80.0, 82.0, 98.0, 122.0))
        assertTrue("$look", look is PieceLook.PartOf)
        assertEquals(Math.PI * 900, (look as PieceLook.PartOf).outline.area(), 60.0)
    }

    @Test fun nothingWholeThereIsNotAnAnswer() {
        assertEquals(PieceLook.Unsure, inspector(100.0, 100.0, 30.0).look(200, 200, box(150.0, 150.0, 170.0, 170.0)))
    }
}
