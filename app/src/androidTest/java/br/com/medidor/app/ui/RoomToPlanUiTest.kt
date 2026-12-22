package br.com.medidor.app.ui

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.MainActivity
import br.com.medidor.app.data.ArchitectPlanStore
import br.com.medidor.app.data.ArchitectProjectManager
import br.com.medidor.app.data.MeasurementPreferences
import br.com.medidor.app.data.RoomScan
import br.com.medidor.app.data.RoomScanStore
import br.com.medidor.app.domain.FloorPlanMath
import br.com.medidor.app.domain.OpeningType
import br.com.medidor.app.domain.RoomOpening
import br.com.medidor.app.domain.RoomPoint
import br.com.medidor.app.domain.RoomShape
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** From a room measured by the camera to a plan that can be edited, through the screens a person uses. */
@RunWith(AndroidJUnit4::class)
class RoomToPlanUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val screen = ScreenRobot(instrumentation)
    private val rooms by lazy { RoomScanStore(instrumentation.targetContext) }
    private val projects by lazy { ArchitectProjectManager(instrumentation.targetContext) }
    private val plans by lazy { ArchitectPlanStore(instrumentation.targetContext) }
    private lateinit var previous: String

    @Before fun saveARoom() {
        MeasurementPreferences(instrumentation.targetContext).controlsCollapsed = false
        previous = projects.activeId()
        rooms.list().forEach { rooms.delete(it.id) }
        rooms.save(RoomScan(NAME, 1_766_000_000_000, RoomShape(listOf(
            RoomPoint(0.0, 0.0), RoomPoint(5.0, 0.0), RoomPoint(5.0, 4.0), RoomPoint(0.0, 4.0)), 2.6, listOf(
            RoomOpening(0, OpeningType.DOOR, .5, .8, 0.0, 2.1), RoomOpening(2, OpeningType.WINDOW, 1.0, 2.0, .9, 1.2))), .03))
    }

    @After fun removeWhatTheTestCreated() {
        rooms.list().forEach { rooms.delete(it.id) }
        projects.select(previous)
        projects.list().filter { it.name == NAME }.forEach { projects.delete(it.id) }
    }

    @Test fun aScannedRoomBecomesAProjectWithTheSameMeasures() {
        val before = plans.load()
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            screen.click("Scanner 3D")
            screen.click("Cômodo")
            screen.click(NAME)
            screen.click("Editar planta")
            screen.waitFor("Ajustar paredes")
            screen.screenshot("comodo-no-arquiteto")

            assertEquals(NAME, projects.list().first { it.id == projects.activeId() }.name)
            val floor = plans.load().floors.single()
            assertEquals(4, floor.walls.size)
            assertEquals(5.0, FloorPlanMath.wallLengthMeters(floor, floor.walls[0])!!, .01)
            assertEquals(4.0, FloorPlanMath.wallLengthMeters(floor, floor.walls[1])!!, .01)
            assertEquals(2.6, floor.wallHeightMeters, 1e-6)
            assertEquals(listOf(OpeningType.DOOR to 0, OpeningType.WINDOW to 2), floor.openings.map { it.type to it.wallIndex })
            assertNotNull("A folha quadriculada precisa abrir", plans.readImage(floor.imageFile))
            assertEquals("O cômodo escaneado continua salvo", 1, rooms.list().size)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
        projects.select(previous)
        assertEquals("O projeto que estava aberto não muda", before, plans.load())
    }

    private companion object { const val NAME = "Sala medida" }
}
