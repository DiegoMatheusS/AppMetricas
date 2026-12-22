package br.com.medidor.app.domain

import org.junit.Assert.*
import org.junit.Test

class PlanRecognitionTest {
    @Test fun applyingSuggestionsKeepsExistingOpeningsAndHandlesReversedWalls() {
        val first = PlanPoint(.1f, .2f)
        val last = PlanPoint(.9f, .2f)
        val floor = PlanFloor("Térreo", imageWidth = 1000, imageHeight = 1000, knownMeters = 8.0,
            referenceStart = first, referenceEnd = last, walls = listOf(PlanWall(first, last)))
        val draft = PlanRecognitionDraft(listOf(PlanWall(last, first)), listOf(
            PlanOpening(0, OpeningType.DOOR, .2, .8, 0.0, 2.1)
        ))
        val applied = PlanRecognition.apply(floor, draft, setOf(0), doors = true, windows = true)
        assertEquals(1, applied.walls.size)
        assertEquals(.8, applied.openings.single().centerFraction, .0001)
        assertEquals(applied, PlanRecognition.apply(applied, draft, setOf(0), doors = true, windows = true))
        assertEquals(floor, PlanRecognition.apply(floor, draft, emptySet(), true, true))
    }

    @Test fun recognizedWallsAreJoinedSoThatTheRoomCloses() {
        val floor = PlanFloor("Térreo", imageWidth = 1000, imageHeight = 1000, knownMeters = 10.0,
            referenceStart = PlanPoint(0f, 0f), referenceEnd = PlanPoint(1f, 0f))
        // Meters / 10. Some strokes stop before the corner and others pass it.
        val draft = PlanRecognitionDraft(listOf(
            PlanWall(PlanPoint(.215f, .2f), PlanPoint(.61f, .2f)), PlanWall(PlanPoint(.21f, .7f), PlanPoint(.59f, .7f)),
            PlanWall(PlanPoint(.2f, .19f), PlanPoint(.2f, .685f)), PlanWall(PlanPoint(.6f, .215f), PlanPoint(.6f, .71f)),
            // A stub that reaches nothing stays as it was found.
            PlanWall(PlanPoint(.4f, .3f), PlanPoint(.4f, .4f))
        ), listOf(PlanOpening(0, OpeningType.DOOR, .5, .8, 0.0, 2.1)))
        val applied = PlanRecognition.apply(floor, draft, draft.walls.indices.toSet(), doors = true, windows = true)
        assertEquals(20.0, PlanRooms.find(applied).all.single().areaM2, .001)
        assertEquals(draft.walls.last(), applied.walls.last())
        assertEquals("A porta continua no mesmo lugar da planta", (.4125 - .2) / .4,
            applied.openings.single().centerFraction, .0001)
        assertEquals("Reconhecer de novo não repete paredes", applied,
            PlanRecognition.apply(applied, draft, draft.walls.indices.toSet(), doors = true, windows = true))
    }
}
