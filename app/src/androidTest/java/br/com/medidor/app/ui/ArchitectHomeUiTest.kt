package br.com.medidor.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.MainActivity
import br.com.medidor.app.data.ArchitectPlanStore
import br.com.medidor.app.data.ArchitectProjectManager
import br.com.medidor.app.data.MeasurementPreferences
import br.com.medidor.app.domain.ArchitectPlan
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanPoint
import br.com.medidor.app.domain.PlanWall
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Leaving the editor and coming back never loses a plan. */
@RunWith(AndroidJUnit4::class)
class ArchitectHomeUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val screen = ScreenRobot(instrumentation)
    private val projects by lazy { ArchitectProjectManager(instrumentation.targetContext) }
    private val plans by lazy { ArchitectPlanStore(instrumentation.targetContext) }
    private lateinit var previous: ArchitectPlan
    private lateinit var active: String
    private lateinit var existing: List<String>

    @Before fun remember() {
        MeasurementPreferences(instrumentation.targetContext).controlsCollapsed = false
        previous = plans.load()
        active = projects.activeId()
        existing = projects.list().map { it.id }
    }

    @After fun removeWhatTheTestCreated() {
        projects.select(active)
        projects.list().filter { it.id !in existing }.forEach { projects.delete(it.id) }
        plans.save(previous)
    }

    /** A room of [width] by 4 m. */
    private fun room(width: Float): ArchitectPlan {
        val image = Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val corners = listOf(PlanPoint(.1f, .1f), PlanPoint(.1f + width / 10, .1f), PlanPoint(.1f + width / 10, .5f), PlanPoint(.1f, .5f))
        return ArchitectPlan(listOf(PlanFloor("Térreo", plans.saveImage(image), 1000, 1000, knownMeters = width.toDouble(),
            referenceStart = corners[0], referenceEnd = corners[1],
            walls = corners.indices.map { PlanWall(corners[it], corners[(it + 1) % 4]) })))
    }

    @Test fun backFromTheEditorShowsTheSavedPlanAndASecondBackLeavesTheArchitect() {
        plans.save(room(5f))
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            screen.click("Arquiteto")
            screen.waitFor("Minhas plantas")
            screen.click("Continuar")
            screen.waitFor("Área da planta")
            val edited = plans.load()
            assertEquals(4, edited.floors.single().walls.size)

            // The button on the screen and the one of the system do the same.
            screen.click("Voltar")
            screen.waitFor("Continuar")
            screen.screenshot("arquiteto-minhas-plantas")
            assertEquals(edited, plans.load())
            screen.click("Continuar")
            screen.waitFor("Área da planta")
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            screen.waitFor("Continuar")
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            screen.waitFor("Contar peças")
            assertEquals(edited, plans.load())
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun aNewPlanIsAProjectOfItsOwnAndOnlyAnEmptyOneIsReused() {
        plans.save(ArchitectPlan())
        val first = room(5f)
        projects.start(first)
        assertEquals("O projeto vazio recebe a primeira planta", active, projects.activeId())
        assertEquals(first, plans.load())

        val second = room(6f)
        projects.start(second)
        assertTrue("A segunda abre outro projeto", projects.activeId() !in existing)
        assertEquals(second, plans.load())
        val saved = projects.saved()
        assertEquals("O aberto vem primeiro", second, saved.first().plan)
        assertEquals("A planta anterior continua inteira", first, saved.first { it.item.id == active }.plan)
    }
}
