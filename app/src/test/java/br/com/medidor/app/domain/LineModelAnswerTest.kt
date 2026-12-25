package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LineModelAnswerTest {
    private val ends = FloatArray(LineModelAnswer.GRID * LineModelAnswer.GRID * LineModelAnswer.ENDS)

    private fun line(row: Int, column: Int, vararg to: Float) = to.copyInto(ends, (row * LineModelAnswer.GRID + column) * LineModelAnswer.ENDS)

    @Test fun theAnswerBecomesLinesOfTheImage() {
        line(64, 128, -100f, 0f, 100f, 10f)
        val found = LineModelAnswer.lines(intArrayOf(64, 128, 200, 30), floatArrayOf(.8f, .05f), ends, 640, 480).single()
        assertEquals(28 * 2.5, found.ax, 1e-4)
        assertEquals(64 * 1.875, found.ay, 1e-4)
        assertEquals(228 * 2.5, found.bx, 1e-4)
        assertEquals(74 * 1.875, found.by, 1e-4)
        assertEquals(.8, found.score, 1e-6)
    }

    @Test fun dotsAndPlacesOutsideTheGridAreIgnored() {
        line(10, 10, -1f, 0f, 1f, 0f)
        assertTrue(LineModelAnswer.lines(intArrayOf(10, 10, -1, 300), floatArrayOf(.9f, .9f), ends, 640, 480).isEmpty())
    }

    @Test fun theImageIsSqueezedToTheSquare() {
        val pixels = IntArray(64 * 48) { if (it % 64 < 32) 0xFFFF0000.toInt() else 0xFF0000FF.toInt() }
        val input = FloatArray(LineModelAnswer.SIZE * LineModelAnswer.SIZE * LineModelAnswer.CHANNELS)
        LineModelAnswer.fill(PixelPicture(64, 48, pixels), input)
        val middle = LineModelAnswer.SIZE / 2 * LineModelAnswer.SIZE
        fun at(column: Int) = input.slice((middle + column) * LineModelAnswer.CHANNELS until (middle + column + 1) * LineModelAnswer.CHANNELS)
        assertEquals(listOf(255f, 0f, 0f, 1f), at(100))
        assertEquals(listOf(0f, 0f, 255f, 1f), at(400))
    }
}
