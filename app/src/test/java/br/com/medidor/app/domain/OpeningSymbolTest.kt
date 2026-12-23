package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class OpeningSymbolTest {
    private fun door(hingeAtStart: Boolean, toTheRight: Boolean, leaf: DoorLeaf = DoorLeaf.SINGLE) =
        OpeningSymbol.lines(OpeningType.DOOR, DoorSwing(hingeAtStart, toTheRight, leaf))

    @Test fun theArcGoesFromTheOpenLeafToTheOtherSideOfThePassage() {
        for (atStart in listOf(true, false)) for (right in listOf(true, false)) {
            val (leaf, arc) = door(atStart, right)
            val hinge = PlanPixel(if (atStart) 0.0 else 1.0, 0.0)
            assertEquals(hinge, leaf.first())
            assertEquals("Aberta para o lado certo", if (right) 1.0 else -1.0, leaf.last().y, 1e-9)
            assertEquals("Fecha no batente", 1 - hinge.x, arc.first().x, 1e-9)
            assertEquals(0.0, arc.last().distanceTo(leaf.last()), 1e-9)
            arc.forEach { assertEquals("Mesma largura da folha", 1.0, hypot(it.x - hinge.x, it.y), 1e-9) }
        }
    }

    @Test fun theLeavesOfADoubleDoorMeetInTheMiddle() {
        val (first, arc, second, other) = door(hingeAtStart = true, toTheRight = true, DoorLeaf.DOUBLE)
        assertEquals(listOf(0.0, 1.0), listOf(first.first().x, second.first().x))
        assertEquals(0.0, arc.first().distanceTo(other.first()), 1e-9)
        assertEquals(.5, first.last().y, 1e-9)
    }

    @Test fun aSlidingDoorAndAWindowStayInTheWall() {
        val lines = door(hingeAtStart = true, toTheRight = true, DoorLeaf.SLIDING) + OpeningSymbol.lines(OpeningType.WINDOW, null)
        assertTrue(lines.flatten().all { it.x in 0.0..1.0 && it.y in -.1..0.1 })
        assertTrue("Sem saber o lado, só o vão", OpeningSymbol.lines(OpeningType.DOOR, null).isEmpty())
    }
}
