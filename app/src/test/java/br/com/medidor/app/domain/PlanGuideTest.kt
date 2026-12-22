package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlanGuideTest {
    private val photo = PlanFloor("Térreo", imageFile = "a.jpg", imageWidth = 1000, imageHeight = 1000)
    private val scaled = photo.copy(referenceStart = PlanPoint(0f, 0f), referenceEnd = PlanPoint(1f, 0f), knownMeters = 10.0)
    private val wall = PlanWall(PlanPoint(.1f, .1f), PlanPoint(.9f, .1f))
    private val door = PlanOpening(0, OpeningType.DOOR, .3, .8, 0.0, 2.1)

    @Test fun thePhotoGoesThroughScaleWallsAndModel() {
        assertNull("Sem foto não há o que seguir", PlanGuide.next(PlanFloor("Térreo")))
        assertEquals(PlanGuide.SCALE, PlanGuide.next(photo))
        assertEquals("Escala impressa na folha: já começa nas paredes", PlanGuide.WALLS, PlanGuide.next(scaled))
        assertEquals(PlanGuide.MODEL, PlanGuide.next(scaled.copy(walls = listOf(wall))))
    }

    @Test fun everyStepCanBeOpenedInItsTurn() {
        listOf(photo, scaled, scaled.copy(walls = listOf(wall))).forEach { floor ->
            val step = PlanGuide.next(floor)!!
            assertEquals(PlanTool.Choice(step.tool), PlanTool.open(step.tool, floor))
        }
    }

    @Test fun theSummaryOnlyMentionsWhatWasFound() {
        val model = scaled.copy(walls = listOf(wall, wall))
        assertEquals("Maquete pronta: 2 paredes. Se algo ficou errado, corrija em Ajustar ou Portas.", PlanGuide.summary(model))
        assertEquals("Maquete pronta: 2 paredes e 1 porta. Se algo ficou errado, corrija em Ajustar ou Portas.",
            PlanGuide.summary(model.copy(openings = listOf(door))))
        assertEquals("Maquete pronta: 2 paredes, 1 porta e 2 janelas. Se algo ficou errado, corrija em Ajustar ou Portas.",
            PlanGuide.summary(model.copy(openings = listOf(door, door.copy(type = OpeningType.WINDOW), door.copy(type = OpeningType.WINDOW)))))
    }
}
