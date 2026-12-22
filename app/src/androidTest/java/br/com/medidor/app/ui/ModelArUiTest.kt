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
    private var turned = 0f
    private lateinit var activity: ComponentActivity

    private val camera = "Câmera com a maquete"
    private val toggle = "Alternar botões de medição"

    @Before fun open() {
        MeasurementPreferences(instrumentation.targetContext).controlsCollapsed = false
        activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
        val actions = ModelArActions(
            onBack = { asked += "voltar" },
            onMode = { state.onPaper = it },
            onPaperWidth = { state.paperWidthCm = it },
            onPlace = { asked += "colocar" },
            onPickUp = { asked += "mover" },
            onTurn = { turned += it },
            onScale = { state.denominator = it }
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
        listOf("Maquete 1:50", "Escolha o lugar.", "Mesa ou chão", "Folha impressa", "Colocar", "Voltar", "Girar a maquete",
            "Diminuir a maquete", "Aumentar a maquete", toggle).forEach { label ->
            val control = screen.bounds(label)
            assertTrue("$label abaixo da câmera: $control, câmera $before", control.height() > 0 && control.top >= before.bottom)
        }
        screen.click(toggle)
        screen.settle()
        val after = screen.bounds(camera)
        assertTrue("A câmera cresce: $before -> $after", after.height() > before.height() + 100)
        assertNull("Botões escondidos", screen.find("Girar a maquete"))
        assertTrue("Colocar continua à mão", screen.bounds("Colocar").top >= after.bottom)
        screen.click("Colocar")
        assertEquals(listOf("colocar"), asked)
    }

    @Test fun theModelIsPlacedTurnedAndScaled() {
        show(ModelArFrame("Aponte para uma mesa."))
        assertFalse("Sem superfície não há onde colocar", screen.node("Colocar").isEnabled)
        val view = screen.bounds(camera)
        screen.tap(view.exactCenterX(), view.exactCenterY())
        assertTrue("O toque também espera a superfície", asked.isEmpty())

        show(ModelArFrame("Escolha o lugar.", canPlace = true))
        screen.tap(view.exactCenterX(), view.exactCenterY())
        screen.settle()
        assertEquals(listOf("colocar"), asked)

        show(ModelArFrame("Pronto.", placed = true))
        screen.drag(view.exactCenterX(), view.exactCenterY(), view.width() * .3f, 0f)
        assertTrue("O lado de perto acompanha o dedo: $turned", turned > 20)
        screen.click("Aumentar a maquete")
        screen.node("Maquete 1:25")
        screen.click("Diminuir a maquete")
        screen.click("Diminuir a maquete")
        screen.node("Maquete 1:75")
        screen.click("Mudar de lugar")
        screen.click("Voltar")
        assertEquals(listOf("colocar", "mover", "voltar"), asked)
    }

    @Test fun onTheSheetOnlyItsWidthIsAsked() {
        screen.click("Folha impressa")
        screen.node("Maquete no papel")
        assertNull("O tamanho vem da folha", screen.find("Aumentar a maquete"))
        screen.type("29,7")
        screen.click("Aplicar")
        assertEquals(29.7, state.paperWidthCm, 1e-9)
        screen.click("Mesa ou chão")
        screen.node("Aumentar a maquete")
    }
}
