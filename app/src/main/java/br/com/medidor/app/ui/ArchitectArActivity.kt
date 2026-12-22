package br.com.medidor.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import br.com.medidor.app.data.ArchitectPlanStore
import br.com.medidor.app.domain.ArPlacementMath
import br.com.medidor.app.domain.ArchitectPlan
import br.com.medidor.app.domain.ModelScale
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanImageFeatures
import br.com.medidor.app.domain.PlanModel
import com.google.ar.core.AugmentedImageDatabase
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.ImageInsufficientQualityException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The model of the saved project in the camera, on a surface or on its printed sheet. The image of the sheet never
 * leaves the device: ARCore looks for it in the camera by itself.
 */
internal class ArchitectArActivity : ArCameraActivity<ArchitectArRenderer>() {
    companion object {
        private const val EXTRA_ON_PAPER = "on_paper"

        /** [onPaper] only counts when [PlanModel.hasSheet]. */
        fun intent(context: Context, onPaper: Boolean = false): Intent =
            Intent(context, ArchitectArActivity::class.java).putExtra(EXTRA_ON_PAPER, onPaper)
    }

    private lateinit var plan: ArchitectPlan
    private lateinit var state: ModelArState
    private val floor: PlanFloor get() = plan.floors[plan.selectedFloor]
    private val sheetImage by lazy { ArchitectPlanStore(applicationContext).readImage(floor.imageFile) }
    private val sheetIsSparse by lazy { sheetImage?.let(::isSparse) == true }
    private var building: Job? = null
    /** Chosen by the person; until then the model gets the scale that fits on a table. */
    private var scaleChosen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        plan = ArchitectPlanStore(applicationContext).load()
        val hasSheet = PlanModel.hasSheet(plan)
        state = ModelArState(hasSheet && intent.getBooleanExtra(EXTRA_ON_PAPER, false), floor.sheetWidthCm ?: A4_WIDTH_CM)
        createCamera("Câmera da maquete em AR", ArchitectArRenderer(::displayRotation) { frame ->
            runOnUiThread { if (running) state.frame = if (state.onPaper && !frame.placed && sheetIsSparse) frame.copy(
                message = frame.message + " A planta tem poucos traços e pode demorar a ser reconhecida.") else frame }
        })
        useDarkBars(window.decorView)
        val actions = ModelArActions(
            onBack = ::finish,
            onMode = { onPaper ->
                if (state.onPaper != onPaper) {
                    state.onPaper = onPaper
                    restart()
                }
            },
            onPaperWidth = {
                state.paperWidthCm = it
                restart()
            },
            onPlace = { onRenderer { place() } },
            onPickUp = { onRenderer { release() } },
            onTurn = { degrees -> onRenderer { turn(degrees) } },
            onScale = {
                state.denominator = it
                scaleChosen = true
                resize()
            }
        )
        setContent {
            MedidorTheme {
                ModelArScreen(state, hasSheet, actions) {
                    AndroidView(factory = { camera }, modifier = Modifier.fillMaxSize())
                }
            }
        }
        build()
    }

    private fun restart() {
        state.problem = null
        reconfigure()
        build()
    }

    /** Large projects take a moment, so the camera opens before the model is ready. */
    private fun build() {
        val onPaper = state.onPaper
        building?.cancel()
        building = lifecycleScope.launch {
            val model = withContext(Dispatchers.Default) {
                if (onPaper) PlanModel.onSheet(plan) else PlanModel.of(plan, allFloors = true)
            }
            if (model.isEmpty) {
                state.problem = "Marque a escala e as paredes da planta para ver a maquete."
                return@launch
            }
            if (!onPaper && !scaleChosen) state.denominator = ModelScale.forTable(model.bounds().groundSide)
            onRenderer { show(model, onPaper) }
            resize()
        }
    }

    private fun resize() {
        val size = if (state.onPaper) ArPlacementMath.imageModelScale(state.paperWidthCm / 100, floor) ?: return
            else 1.0 / state.denominator
        onRenderer { resize(size.toFloat()) }
    }

    override fun configure(session: Session, config: Config): Boolean {
        if (!state.onPaper) return true
        val image = sheetImage
        if (image == null) state.problem = "Não encontrei a imagem da planta. Escaneie a folha de novo."
        else try {
            config.augmentedImageDatabase = AugmentedImageDatabase(session).apply { addSheet(image) }
        } catch (_: ImageInsufficientQualityException) {
            state.problem = "A planta tem poucos traços para ser reconhecida pela câmera. Use Mesa ou chão."
        }
        return true
    }

    private fun AugmentedImageDatabase.addSheet(image: Bitmap) {
        val pixels = image.copy(Bitmap.Config.ARGB_8888, false)
        try {
            addImage("planta", pixels, (state.paperWidthCm / 100).toFloat())
        } finally {
            pixels.recycle()
        }
    }

    /** A local guess; ARCore has the last word about the image. */
    private fun isSparse(image: Bitmap): Boolean {
        val side = 96
        val preview = Bitmap.createScaledBitmap(image, side, side, true)
        val pixels = IntArray(side * side)
        preview.getPixels(pixels, 0, side, 0, 0, side, side)
        if (preview !== image) preview.recycle()
        return PlanImageFeatures.edgeFraction(pixels, side, side) < .012
    }

    override fun explain(message: String) { state.frame = ModelArFrame(message) }

    override fun onUnsupported() {
        state.problem = "Este aparelho não tem suporte ao ARCore. Veja a maquete em Maquete 3D, no editor."
    }
}

private const val A4_WIDTH_CM = 21.0
