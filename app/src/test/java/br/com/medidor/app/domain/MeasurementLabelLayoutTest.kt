package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class MeasurementLabelLayoutTest {
    private fun label(x: Float, y: Float, outX: Float = 0f, outY: Float = 0f) =
        MeasurementLabelLayout.Label(x, y, 40f, 12f, outX, outY)

    @Test fun captionsOfASmallObjectDoNotCoverEachOther() {
        val labels = listOf(label(200f,190f,0f,-1f), label(215f,200f,1f,0f), label(200f,210f,0f,1f),
            label(185f,200f,-1f,0f), label(200f,200f))
        val centers = MeasurementLabelLayout.place(labels, 400f, 400f, 4f).map { it!! }
        for (i in centers.indices) for (j in i + 1 until centers.size)
            assertTrue(abs(centers[i].first - centers[j].first) >= 84f || abs(centers[i].second - centers[j].second) >= 28f)
    }

    @Test fun captionsNearTheBorderStayFullyVisible() {
        val (x, y) = MeasurementLabelLayout.place(listOf(label(398f, 2f)), 400f, 400f, 4f).single()!!
        assertEquals(360f, x, .01f)
        assertEquals(12f, y, .01f)
    }

    @Test fun captionsOfSidesOutsideTheScreenAreHidden() {
        assertNull(MeasurementLabelLayout.place(listOf(label(-5f, 100f)), 400f, 400f, 4f).single())
    }

    @Test fun fewerStepsHideACaptionInsteadOfTakingItFarAway() {
        val same = List(12) { label(200f, 200f) }
        fun shown(steps: Int) = MeasurementLabelLayout.place(same, 400f, 400f, 4f, steps).filterNotNull()
        assertTrue(shown(1).size < shown(5).size)
        for ((x, y) in shown(1)) assertTrue(abs(x - 200f) <= 84f && abs(y - 200f) <= 28f)
    }
}
