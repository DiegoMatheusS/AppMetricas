package br.com.medidor.app.vision

import androidx.test.ext.junit.runners.AndroidJUnit4
import br.com.medidor.app.domain.PlaneMove
import br.com.medidor.app.domain.PlanPixel
import java.util.Random
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CameraMotionTest {
    private val width = 240
    private val height = 320
    private val random = Random(3)
    private val pieces = List(25) { Triple(random.nextInt(260) - 10, random.nextInt(340) - 10, 8 + random.nextInt(18)) }

    /** The table seen after the camera made this [move]. */
    private fun picture(move: PlaneMove, pieces: List<Triple<Int, Int, Int>> = this.pieces): IntArray {
        val origin = move.of(PlanPixel(0.0, 0.0))
        val across = move.of(PlanPixel(1.0, 0.0)) - origin
        val growth = across.x * across.x + across.y * across.y
        return IntArray(width * height) { at ->
            val x = at % width - origin.x
            val y = at / width - origin.y
            val column = (x * across.x + y * across.y) / growth
            val row = (y * across.x - x * across.y) / growth
            val piece = pieces.indexOfLast { (left, top, size) -> column >= left && column < left + size && row >= top && row < top + size }
            val gray = if (piece < 0) 70 else 110 + piece * 5
            -0x1000000 or (gray * 0x10101)
        }
    }

    private fun turned(by: Double, zoom: Double, x: Double, y: Double) =
        PlaneMove(zoom * cos(by), -zoom * sin(by), x, zoom * sin(by), zoom * cos(by), y)

    @Test fun theMovementOfTheTableIsKnown() = CameraMotion().use { motion ->
        assertNull("Não há imagem anterior", motion.follow(picture(PlaneMove.NONE), width, height))
        val move = turned(.02, 1.02, 5.0, -4.0)
        val found = motion.follow(picture(move), width, height)
        assertNotNull(found)
        for (corner in listOf(PlanPixel(20.0, 20.0), PlanPixel(220.0, 300.0), PlanPixel(20.0, 300.0)))
            assertEquals(0.0, found!!.of(corner).distanceTo(move.of(corner)), 1.0)
    }

    @Test fun anotherPlaceIsNotAMovement() = CameraMotion().use { motion ->
        motion.follow(picture(PlaneMove.NONE), width, height)
        val elsewhere = List(25) { Triple(random.nextInt(260) - 10, random.nextInt(340) - 10, 8 + random.nextInt(18)) }
        assertNull(motion.follow(picture(PlaneMove.NONE, elsewhere), width, height))
    }

    @Test fun anEmptyTableHasNothingToFollow() = CameraMotion().use { motion ->
        motion.follow(picture(PlaneMove.NONE, emptyList()), width, height)
        assertNull(motion.follow(picture(PlaneMove.NONE, emptyList()), width, height))
    }
}
