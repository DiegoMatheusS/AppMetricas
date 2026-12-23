package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ConvexShapesTest {
    private fun assertCenter(x: Double, y: Double, shape: ConvexShape) = assertEquals(0.0, shape.center().distanceTo(PlanPixel(x, y)), 1e-9)

    @Test fun theCenterDoesNotDependOnHowManyCornersAPartHas() {
        val box = listOf(PlanPixel(10.0, 20.0), PlanPixel(50.0, 20.0), PlanPixel(50.0, 40.0), PlanPixel(10.0, 40.0))
        assertCenter(30.0, 30.0, box)
        // The same box with one of its sides described by many points.
        assertCenter(30.0, 30.0, box.take(2) + List(9) { PlanPixel(50.0, 22.0 + 2 * it) } + box.drop(2))
        assertCenter(30.0, 30.0, box.reversed())
    }

    @Test fun theCenterOfATriangle() =
        assertCenter(4.0, 1.0, listOf(PlanPixel(0.0, 0.0), PlanPixel(12.0, 0.0), PlanPixel(0.0, 3.0)))

    @Test fun aShapeWithoutAreaStillHasACenter() = assertCenter(5.0, 0.0, listOf(PlanPixel(0.0, 0.0), PlanPixel(10.0, 0.0)))
}
