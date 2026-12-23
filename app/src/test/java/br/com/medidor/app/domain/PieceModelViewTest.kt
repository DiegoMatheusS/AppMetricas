package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PieceModelViewTest {
    @Test fun aTallPictureIsMadeAsLargeAsFits() {
        val view = PieceModelView(300, 600)
        assertEquals(512 to 1024, view.usedWidth to view.usedHeight)
        assertEquals(1024, PieceModelView.longest(300, 600))
        assertEquals(PlanPixel(256.0, 512.0), view.toModel(PlanPixel(150.0, 300.0)))
    }

    @Test fun aWidePictureIsTurned() {
        val view = PieceModelView(800, 600)
        assertEquals(768 to 1024, view.usedWidth to view.usedHeight)
        // The top left corner of the picture goes to the bottom left of the input.
        assertEquals(PlanPixel(0.0, 1024.0), view.toModel(PlanPixel(0.0, 0.0)))
    }

    @Test fun aPointOfTheInputGoesBackToTheSamePlace() {
        for ((width, height) in listOf(480 to 640, 640 to 480, 500 to 500, 200 to 900)) {
            val view = PieceModelView(width, height)
            val point = PlanPixel(123.0, 321.0 * height / 900)
            val back = view.toPicture(view.toModel(point))
            assertEquals(0.0, back.distanceTo(point), 1e-6)
        }
    }

    @Test fun theInputHasTheColorsOfThePicture() {
        // Red on the left half and blue on the right one.
        val picture = PixelPicture(80, 60, IntArray(80 * 60) { if (it % 80 < 40) 0xFFFF0000.toInt() else 0xFF0000FF.toInt() })
        val input = FloatArray(PieceModelView.WIDTH * PieceModelView.HEIGHT * PieceModelView.CHANNELS)
        PieceModelView(80, 60).fill(picture, input)
        fun color(x: Int, y: Int) = List(3) { input[(y * PieceModelView.WIDTH + x) * 3 + it] }
        assertEquals("A esquerda da foto fica embaixo", listOf(1f, 0f, 0f), color(300, 900))
        assertEquals(listOf(0f, 0f, 1f), color(300, 100))
    }

    @Test fun whatThePictureDoesNotFillIsNeutral() {
        val input = FloatArray(PieceModelView.WIDTH * PieceModelView.HEIGHT * PieceModelView.CHANNELS)
        PieceModelView(50, 100).fill(PixelPicture(50, 100, IntArray(5000) { -1 }), input)
        assertEquals(1f, input[(500 * PieceModelView.WIDTH + 500) * 3], 1e-4f)
        assertEquals(.485f, input[(500 * PieceModelView.WIDTH + 520) * 3], 1e-4f)
    }
}
