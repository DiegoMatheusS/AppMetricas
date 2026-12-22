package br.com.medidor.app.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutlineVisibilityTest {
    private val book = listOf(400f to 800f, 700f to 800f, 700f to 1200f, 400f to 1200f)
    private fun moved(x: Float) = book.map { it.first + x to it.second }

    @Test fun leavesOnlyAfterBeingOutOfViewForAWhile() {
        val visibility = OutlineVisibility()
        assertFalse(visibility.left(book, 1080, 2000, 1000))
        assertFalse(visibility.left(moved(900f), 1080, 2000, 1200))
        assertFalse(visibility.left(moved(900f), 1080, 2000, 2600))
        assertTrue(visibility.left(moved(900f), 1080, 2000, 2700))
    }

    @Test fun comingBackStartsTheWaitAgain() {
        val visibility = OutlineVisibility()
        visibility.left(moved(900f), 1080, 2000, 1000)
        assertFalse(visibility.left(moved(650f), 1080, 2000, 2000))
        assertFalse(visibility.left(moved(900f), 1080, 2000, 3000))
        assertTrue(visibility.left(moved(900f), 1080, 2000, 4500))
    }

    @Test fun aCloseLookAtALargeObjectKeepsIt() {
        val visibility = OutlineVisibility()
        val table = listOf(-500f to -500f, 3000f to -400f, 3000f to 4000f, -500f to 4000f)
        val edge = listOf(-500f to 900f, 3000f to 900f, 3000f to 9000f, -500f to 9000f)
        for (time in listOf(1000L, 9000L)) {
            assertFalse(visibility.left(table, 1080, 2000, time))
            assertFalse(visibility.left(edge, 1080, 2000, time))
        }
    }

    @Test fun behindTheCameraIsOutOfView() {
        val visibility = OutlineVisibility()
        visibility.left(listOf(null, null, null, null), 1080, 2000, 1000)
        assertTrue(visibility.left(listOf(null, 5000f to 900f, 6000f to 900f, null), 1080, 2000, 2500))
        visibility.reset()
        assertFalse(visibility.left(listOf(null, null, null, null), 1080, 2000, 2600))
    }
}
