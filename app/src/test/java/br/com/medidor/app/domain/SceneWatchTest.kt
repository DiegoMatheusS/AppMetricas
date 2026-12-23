package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneWatchTest {
    private val width = 240
    private val height = 320
    private val watch = SceneWatch()

    private fun table(shift: Int = 0, light: Int = 0, vararg pieces: Pair<Int, Int> = arrayOf(60 to 60, 150 to 200)) = IntArray(width * height) { at ->
        val x = at % width - shift
        val y = at / width
        val gray = light + if (pieces.any { (left, top) -> x in left until left + 40 && y in top until top + 30 }) 210 else 90
        -0x1000000 or (gray * 0x10101)
    }

    private fun changed(picture: IntArray) = watch.changed(picture, width, height, 1024)

    @Test fun nothingWasSeenAtFirst() = assertTrue(changed(table()))

    @Test fun aStillTableIsNotLookedAtAgain() {
        watch.looked(table(), width, height)
        assertFalse(changed(table()))
        assertFalse("A luz mudou por igual", changed(table(light = 25)))
    }

    @Test fun aPieceThatWasTakenAwayIsNoticed() {
        watch.looked(table(), width, height)
        assertTrue(changed(table(0, 0, 60 to 60)))
        assertTrue(changed(table(0, 0, 60 to 60, 150 to 200, 20 to 250)))
    }

    @Test fun aShakenHandIsNotAChange() {
        watch.looked(table(), width, height)
        watch.follow(PlaneMove(1.0, 0.0, 4.0 * 1024 / 320, 0.0, 1.0, 0.0))
        assertFalse(changed(table(shift = 4)))
    }

    @Test fun movingToAnotherPartIsAChange() {
        watch.looked(table(), width, height)
        repeat(3) { watch.follow(PlaneMove(1.0, 0.0, 30.0, 0.0, 1.0, 0.0)) }
        assertTrue(changed(table(shift = 28)))
        assertEquals(PlanPixel(90.0, 0.0), watch.move.of(PlanPixel(0.0, 0.0)))
        watch.looked(table(shift = 28), width, height)
        assertEquals(PlaneMove.NONE, watch.move)
    }
}
