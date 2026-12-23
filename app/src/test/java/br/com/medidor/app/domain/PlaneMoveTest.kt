package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaneMoveTest {
    private val turned = PlaneMove(0.0, -2.0, 5.0, 2.0, 0.0, 1.0)

    @Test fun oneMoveAfterAnotherIsASingleMove() {
        val slid = PlaneMove(1.0, 0.0, 3.0, 0.0, 1.0, -4.0)
        val point = PlanPixel(7.0, 11.0)
        assertEquals(slid.of(turned.of(point)), turned.then(slid).of(point))
        assertEquals(turned.of(slid.of(point)), slid.then(turned).of(point))
        assertEquals(turned, turned.then(PlaneMove.NONE))
    }

    @Test fun growthIsHowMuchLongerThingsLook() {
        assertEquals(2.0, turned.growth, 1e-9)
        assertEquals(1.0, PlaneMove.NONE.growth, 1e-9)
    }

    @Test fun theSameMoveInALargerPicture() {
        val point = PlanPixel(7.0, 11.0)
        assertEquals(turned.of(point) * 3.0, turned.scaled(3.0).of(point * 3.0))
    }

    @Test fun distanceIsTheOneOfTheCornerThatGoesFarthest() {
        assertEquals(5.0, PlaneMove(1.0, 0.0, 3.0, 0.0, 1.0, 4.0).distance(100, 50), 1e-9)
        assertEquals(10.0, PlaneMove.enlarging(1.1).distance(60, 80), 1e-9)
    }
}
