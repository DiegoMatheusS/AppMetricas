package br.com.medidor.app.ui

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.MainActivity
import br.com.medidor.app.data.MeasurementPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The emulator does not have ARCore, so what the camera would find is written straight into the state of the screen. */
@RunWith(AndroidJUnit4::class)
class ModelArUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val screen = ScreenActions()
    private val state = ModelArState(onPaper = false, paperWidthCm = 21.0)
    private val asked = mutableListOf<String>()
    private var dragged = 0f
    private lateinit var activity: ComponentActivity

    private val camera = "Câmera com a maquete"
    private val toggle = "Alternar botões de medição"

    @Before fun open() {
        MeasurementPreferences(instrumentation.targetContext).controlsCollapsed = false
        activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
        val actions = ModelArActions(
            onBack = { asked += "voltar" },
            onMode = { mode ->
                state.onPaper = mode == ModelArMode.ON_PAPER
                state.placement = if (mode == ModelArMode.REAL_SIZE) state.placement.realSize(8.0) else state.placement.miniature(20.0)
            },
            onPaperWidth = { state.paperWidthCm = it },
            onPlace = { asked += "colocar" },
            onPickUp = { asked += "tirar" },
            onAdjust = { state.placement = it },
            onDrag = { from, to -> dragged += to.x - from.x },
            onNudge = { right, near -> state.placement = state.placement.moved(right, near) }
        )
        instrumentation.runOnMainSync {
            activity.setContent { MedidorTheme { ModelArScreen(state, hasSheet = true, actions) { Box(Modifier.fillMaxSize()) } } }
        }
        screen.node(camera)
    }

    @After fun close() = instrumentation.runOnMainSync { activity.finish() }

    private fun show(frame: ModelArFrame) {
        instrumentation.runOnMainSync { state.frame = frame }
        screen.settle()
    }

    @Test fun nothingCoversTheCameraAndTheButtonsCanBeHidden() {
        show(ModelArFrame("Escolha o lugar.", canPlace = true))
        val before = screen.bounds(camera)
        listOf("Maquete 1:50", "Escolha o lugar.", "Miniatura", "Tamanho real", "Folha impressa", "Colocar aqui", "Voltar",
            "Girar a maquete", "Subir ou descer a maquete", toggle).forEach { label ->
            val control = screen.bounds(label)
            assertTrue("$label abaixo da câmera: $control, câmera $before", control.height() > 0 && control.top >= before.bottom)
        }
        screen.click(toggle)
        screen.settle()
        val after = screen.bounds(camera)
        assertTrue("A câmera cresce: $before -> $after", after.height() > before.height() + 100)
        assertNull("Botões escondidos", screen.find("Girar a maquete"))
        assertTrue("Colocar continua à mão", screen.bounds("Colocar aqui").top >= after.bottom)
        screen.click("Colocar aqui")
        assertEquals(listOf("colocar"), asked)
    }

    @Test fun theModelIsPlacedEvenWithoutASurfaceAndAdjustedAfterwards() {
        show(ModelArFrame("Mova o celular devagar."))
        assertFalse("Sem saber onde a câmera está não há onde colocar", screen.isEnabled("Colocar aqui"))
        val view = screen.bounds(camera)
        screen.tap(view.exactCenterX(), view.exactCenterY())
        assertTrue("O toque também espera", asked.isEmpty())

        show(ModelArFrame("Ainda não reconheci a superfície.", canPlace = true))
        screen.tap(view.exactCenterX(), view.exactCenterY())
        screen.settle()
        assertEquals(listOf("colocar"), asked)

        show(ModelArFrame("Pronto.", placed = true))
        screen.drag(view.exactCenterX(), view.exactCenterY(), view.width() * .3f, 0f)
        assertTrue("A maquete acompanha o dedo: $dragged", dragged > view.width() * .2f)
        screen.click("Aumentar a maquete")
        screen.node("Maquete 1:25")
        screen.click("Diminuir a maquete")
        screen.click("Diminuir a maquete")
        screen.node("Maquete 1:75")
        screen.click("Subir ou descer a maquete")
        screen.click("Subir a maquete")
        screen.node("+0,5 cm")
        screen.click("Girar a maquete")
        screen.click("Girar para a direita")
        assertEquals(1.0, state.placement.turnDegrees, 1e-9)
        screen.click("Mover a maquete")
        screen.click("Mover para longe")
        assertEquals(-.005, state.placement.z, 1e-9)
        screen.click("Tirar e colocar em outro lugar")
        screen.click("Voltar")
        assertEquals(listOf("colocar", "tirar", "voltar"), asked)
    }

    @Test fun theBuildingCanHaveItsRealSize() {
        show(ModelArFrame("Pronto.", placed = true))
        screen.click("Tamanho real")
        screen.settle()
        assertTrue(state.placement.isRealSize)
        assertFalse("Maior que o real não existe", screen.isEnabled("Aumentar a maquete"))
        screen.click("Subir ou descer a maquete")
        screen.click("Descer a maquete")
        screen.node("−5,0 cm")
        screen.click("Miniatura")
        screen.node("Maquete 1:50")
    }

    @Test fun onTheSheetOnlyItsWidthIsAsked() {
        screen.click("Folha impressa")
        screen.node("Maquete no papel")
        assertNull("O tamanho vem da folha", screen.find("Aumentar a maquete"))
        screen.type("29,7")
        screen.click("Aplicar")
        assertEquals(29.7, state.paperWidthCm, 1e-9)
        screen.click("Miniatura")
        screen.node("Colocar aqui")
    }
}
