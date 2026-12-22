package br.com.medidor.app.domain

import java.io.StringWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Architect3dGeometryTest {
    /** 100 px per meter. One wall in the upper-left part of the plan and another in the lower-right part. */
    private val floor = PlanFloor(
        title = "Térreo", imageWidth = 1000, imageHeight = 1000, knownMeters = 5.0,
        referenceStart = PlanPoint(0f, 0f), referenceEnd = PlanPoint(.5f, 0f),
        walls = listOf(PlanWall(PlanPoint(.1f, .2f), PlanPoint(.3f, .2f)), PlanWall(PlanPoint(.9f, .6f), PlanPoint(.7f, .9f))))
    private val faces = Architect3dGeometry.model(ArchitectPlan(listOf(floor)), true)

    @Test fun theModelIsNotTheMirrorImageOfThePlan() {
        val first = faces.take(6).flatMap { it.corners }
        assertTrue("À esquerda na planta, à esquerda na maquete", first.all { it.x < 0 })
        assertTrue("No alto da planta, ao fundo da maquete", first.all { it.y > 0 })
        val second = faces.drop(6).flatMap { it.corners }
        assertTrue(second.all { it.x > 0 && it.y < 0 })
    }

    @Test fun fromAboveTheModelLooksLikeThePlan() {
        val camera = OrbitCamera(0.0, Math.PI / 2, Point3d(0.0, 0.0, 0.0))
        val seen = camera.see(faces.first().corners.first())
        assertEquals(1.0 - 5.0, listOf(seen.right, camera.see(faces.first().corners[1]).right).min(), 1e-6)
        assertEquals(2.0 - 5.0, faces.take(6).flatMap { it.corners }.map { camera.see(it).down }.average(), 1e-6)
    }

    @Test fun everyFaceLooksOutOfItsWall() {
        assertEquals(12, faces.size)
        for (wall in faces.chunked(6)) {
            val points = wall.flatMap { it.corners }
            val center = Point3d(points.map { it.x }.average(), points.map { it.y }.average(), points.map { it.z }.average())
            for (face in wall) {
                val (a, b, c) = face.corners
                val u = Point3d(b.x - a.x, b.y - a.y, b.z - a.z)
                val v = Point3d(c.x - b.x, c.y - b.y, c.z - b.z)
                val outward = (u.y * v.z - u.z * v.y) * (a.x - center.x) + (u.z * v.x - u.x * v.z) * (a.y - center.y) +
                    (u.x * v.y - u.y * v.x) * (a.z - center.z)
                assertTrue("Face ${face.shade}", outward > 0)
            }
        }
    }

    @Test fun theExportedFileKeepsTheSameSide() {
        val text = StringWriter().also { ObjModelExporter.write(ArchitectPlan(listOf(floor)), it) }.toString()
        val (x, y) = text.lines().first { it.startsWith("v ") }.split(" ").drop(1).map(String::toDouble)
        assertTrue(x < 0 && y > 0)
    }
}
