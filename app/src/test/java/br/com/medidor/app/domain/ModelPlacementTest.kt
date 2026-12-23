package br.com.medidor.app.domain

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelPlacementTest {
    private val hand = Point3d(0.0, 1.4, 0.0)
    /** From the hand, [ahead] meters to the front for each meter down. */
    private fun aim(right: Double, down: Double, ahead: Double): AimRay {
        val size = Math.sqrt(right * right + down * down + ahead * ahead)
        return AimRay(hand, Point3d(right / size, -down / size, -ahead / size))
    }

    @Test fun theModelCanBeResizedTurnedAndRaisedWithinReason() {
        val start = ModelPlacement(50.0)
        assertEquals("Dois dedos dobram o tamanho", 25.0, start.resized(2.0).denominator, 1e-9)
        assertEquals("Nunca maior que o real", 1.0, start.resized(1000.0).denominator, 1e-9)
        assertEquals(500.0, start.resized(.001).denominator, 1e-9)
        assertEquals("Meia volta para um lado é meia volta para o outro", -170.0, start.turned(190.0).turnDegrees, 1e-9)
        assertEquals(10.0, start.turned(-350.0).turnDegrees, 1e-9)
        assertEquals(.01, start.raised(start.step).raised(start.step).up, 1e-9)
        assertEquals("No terreno os passos são maiores", .05, start.realSize(8.0).step, 1e-9)
    }

    @Test fun aRealBuildingStartsInFrontOfThePersonAndNotAroundThem() {
        val house = ModelPlacement(50.0, turnDegrees = 30.0, x = .2, up = .1).realSize(depthMeters = 8.0)
        assertTrue(house.isRealSize)
        assertEquals("A frente fica no lugar escolhido", -4.0, house.z, 1e-9)
        assertEquals("O giro escolhido continua", 30.0, house.turnDegrees, 1e-9)
        assertEquals("De volta à mesa, no próprio lugar", ModelPlacement(25.0, turnDegrees = 30.0), house.miniature(12.0))
    }

    @Test fun withoutASurfaceTheModelGoesWhereItShouldBe() {
        val table = ModelSpot.guess(aim(right = 0.0, down = 1.0, ahead = 1.0), realSize = false)
        assertEquals("Altura de uma mesa", .95, table.y, 1e-9)
        assertEquals(-.45, table.z, 1e-9)
        val ground = ModelSpot.guess(aim(right = 0.0, down = 1.0, ahead = 2.0), realSize = true)
        assertEquals("No chão", -.05, ground.y, 1e-9)
        assertEquals(-2.9, ground.z, 1e-9)
        listOf(aim(1.0, 0.0, 1.0), aim(1.0, -2.0, 1.0), aim(1.0, .01, 1.0)).forEach { level ->
            val far = ModelSpot.guess(level, realSize = false)
            assertEquals("Olhando para a frente ou para cima, ao alcance", 1.5, hypot(far.x, far.z), 1e-9)
        }
        val under = ModelSpot.guess(aim(0.0, 1.0, 0.0), realSize = false)
        assertTrue("$under", under.x.isFinite() && under.z.isFinite())
    }

    @Test fun theModelFollowsTheFingerAlongItsSurface() {
        val (x, z) = ModelSpot.drag(aim(0.0, 1.0, 1.0), aim(.5, 1.0, 1.5), level = .4)!!
        assertEquals(.5, x, 1e-9)
        assertEquals("Para longe é para a frente da câmera", -.5, z, 1e-9)
        assertNull("Acima do horizonte não há superfície", ModelSpot.drag(aim(0.0, 1.0, 1.0), aim(0.0, -.1, 1.0), level = .4))
        assertNull("Longe demais", ModelSpot.drag(aim(0.0, 1.0, 1.0), aim(0.0, .001, 1.0), level = .4))
    }
}
