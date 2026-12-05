package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test

class ArMeasurementChecksTest {
    @Test fun aSquareKeepsTheSameRulerEdgeWhenContourOrderChanges() {
        val square = listOf(Point3d(0.0,0.0,0.0), Point3d(1.0,0.0,0.0),
            Point3d(1.0,0.0,1.0), Point3d(0.0,0.0,1.0))
        val first = ArMeasurementChecks.rulerEdge(square, null)!!
        val rotated = square.drop(2) + square.take(2)
        assertEquals(first.toSet(), ArMeasurementChecks.rulerEdge(rotated, first)!!.toSet())
    }

    @Test fun tankSectionsRejectTheBackgroundAndWrongWorldAxis() {
        val horizontal = listOf(Point3d(-1.0,0.0,0.0), Point3d(1.0,0.0,0.0))
        assertTrue(ArMeasurementChecks.tankSection(horizontal, Point3d(0.0,0.0,-.7), false))
        assertFalse(ArMeasurementChecks.tankSection(horizontal, Point3d(0.0,0.0,-4.0), false))
        assertFalse(ArMeasurementChecks.tankSection(horizontal, Point3d(0.0,0.0,0.0), true))
        val vertical = listOf(Point3d(0.0,0.0,0.0), Point3d(0.0,2.0,0.0))
        assertTrue(ArMeasurementChecks.tankSection(vertical, Point3d(0.0,1.0,0.0), true))
        assertFalse(ArMeasurementChecks.tankSection(vertical, Point3d(0.0,1.0,0.0), false))
        assertFalse(ArMeasurementChecks.tankSection(horizontal, Point3d(Double.NaN,0.0,0.0), false))
    }

    @Test fun depthInFrontOfThePlaneMarksARaisedCornerButNoiseDoesNot() {
        // Box top 20 cm in front of the table along the ray at 1 m.
        assertTrue(ArMeasurementChecks.raisedAbovePlane(.8f, 1f))
        // Depth noise of 1 cm on a flat table keeps the more precise plane point.
        assertFalse(ArMeasurementChecks.raisedAbovePlane(.99f, 1f))
        // Margin grows with range: 4 cm at 3 m is still noise.
        assertFalse(ArMeasurementChecks.raisedAbovePlane(2.96f, 3f))
        assertTrue(ArMeasurementChecks.raisedAbovePlane(2.8f, 3f))
        // Depth behind the plane or invalid never wins.
        assertFalse(ArMeasurementChecks.raisedAbovePlane(1.2f, 1f))
        assertFalse(ArMeasurementChecks.raisedAbovePlane(Float.NaN, 1f))
    }
}
