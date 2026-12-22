package br.com.medidor.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.MainActivity
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanPoint
import br.com.medidor.app.domain.PlanViewport
import br.com.medidor.app.domain.WallSession
import br.com.medidor.app.domain.WallStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real touches on the plan inside a scrolling page, as in the editor. */
@RunWith(AndroidJUnit4::class)
class WallEditorUiTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val screen = ScreenActions()

    @Test fun roughTouchesDrawASquareRoomThatCanBeAdjusted() {
        // Square like the space reserved for it, so image fractions are easy to find on screen.
        val plan = Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        var floor by mutableStateOf(PlanFloor("Teste", imageFile = "teste.jpg", imageWidth = 1000, imageHeight = 1000,
            knownMeters = 10.0, referenceStart = PlanPoint(0f, 0f), referenceEnd = PlanPoint(1f, 0f)))
        var session by mutableStateOf(WallSession())
        var adjusting by mutableStateOf(false)
        val scroll = ScrollState(0)
        val onStep: (WallStep) -> Unit = { floor = it.floor; session = it.session }
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
        try {
            instrumentation.runOnMainSync {
                val viewport = mutableStateOf(PlanViewport())
                activity.setContent { MedidorTheme { Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                    WallEditor(plan, floor, session, adjusting, showLines = true, showMeasurements = true,
                        viewport, onStep)
                    WallHistoryControls(floor, session, onStep, onClear = {})
                    SelectedWallControls(floor, session, onStep)
                    Spacer(Modifier.height(900.dp))
                } } }
            }
            val view = screen.bounds("Planta original importada")
            val side = minOf(view.width(), view.height()).toFloat()
            fun x(fraction: Float) = view.exactCenterX() + (fraction - .5f) * side
            fun y(fraction: Float) = view.exactCenterY() + (fraction - .5f) * side
            // Small screens do not show the plan and every button at once.
            fun showing(position: Int, action: () -> Unit) {
                instrumentation.runOnMainSync { scroll.dispatchRawDelta(position.toFloat()) }
                instrumentation.waitForIdleSync()
                action()
                instrumentation.runOnMainSync { scroll.dispatchRawDelta(-scroll.value.toFloat()) }
                instrumentation.waitForIdleSync()
            }

            listOf(.2f to .2f, .8f to .21f, .79f to .7f, .21f to .69f, .21f to .21f)
                .forEach { (px, py) -> screen.tap(x(px), y(py)) }
            assertEquals("Cinco toques fecham quatro paredes", 4, floor.walls.size)
            assertNull(session.chainFrom)
            val (top, right, bottom, left) = floor.walls
            assertEquals("Parede reta", top.start.y, top.end.y, .001f)
            assertEquals("Parede reta", right.start.x, right.end.x, .001f)
            assertEquals("Parede reta", bottom.start.y, bottom.end.y, .001f)
            assertEquals("O cômodo fecha no mesmo ponto", top.start, left.end)

            instrumentation.runOnMainSync { adjusting = true }
            instrumentation.waitForIdleSync()
            screen.tap(x(.5f), y(top.start.y))
            assertEquals("Toque seleciona a parede", 0, session.selected)
            showing(view.height()) { screen.node("Parede 1") }

            screen.drag(x(top.end.x), y(top.end.y), -.2f * side, .015f * side)
            val moved = floor.walls[0].end
            assertEquals("A ponta acompanha o dedo", top.end.x - .2f, moved.x, .03f)
            assertEquals("e continua reta", top.start.y, moved.y, .001f)
            assertEquals("A parede vizinha vem junto", moved, floor.walls[1].start)
            assertEquals("Arrastar a ponta não rola a página", 0, scroll.value)

            showing(view.height()) { screen.click("Desfazer") }
            assertEquals(listOf(top, right, bottom, left), floor.walls)
            showing(view.height()) { screen.click("Refazer") }
            assertEquals(moved, floor.walls[0].end)

            screen.tap(x(.5f), y(top.start.y))
            showing(view.height()) { screen.click("Excluir parede") }
            assertEquals(3, floor.walls.size)

            // Away from the walls a drag still belongs to the page.
            screen.drag(x(.5f), y(.6f), 0f, -.3f * side)
            assertNotEquals("A página ainda rola", 0, scroll.value)
            assertTrue("Rolar não altera paredes", floor.walls.size == 3)
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }
}
