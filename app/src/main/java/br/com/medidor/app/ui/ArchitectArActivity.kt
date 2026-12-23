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
import br.com.medidor.app.domain.ModelPlacement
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        plan = ArchitectPlanStore(applicationContext).load()
        val hasSheet = PlanModel.hasSheet(plan)
        state = ModelArState(hasSheet && intent.getBooleanExtra(EXTRA_ON_PAPER, false), floor.sheetWidthCm ?: A4_WIDTH_CM)
        createCamera("Câmera da maquete em AR", ArchitectArRenderer(::displayRotation, publish = { frame ->
            runOnUiThread { if (running) state.frame = if (state.onPaper && !frame.placed && sheetIsSparse) frame.copy(
                message = frame.message + " A planta tem poucos traços e pode demorar a ser reconhecida.") else frame }
        }, onMoved = { right, near -> runOnUiThread { stand(state.placement.moved(right, near)) } }))
        useDarkBars(window.decorView)
        val actions = ModelArActions(
            onBack = ::finish,
            onMode = ::choose,
            onPaperWidth = {
                state.paperWidthCm = it
                restart()
            },
            onPlace = { onRenderer { place() } },
            onPickUp = {
                onRenderer { release() }
                state.ground?.let { stand(standing(state.placement.isRealSize, it)) }
            },
            onAdjust = ::stand,
            onDrag = { from, to -> onRenderer { drag(from.x, from.y, to.x, to.y) } },
            onNudge = { right, near -> onRenderer { nudge(right, near) } }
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

    private fun choose(mode: ModelArMode) {
        val onPaper = mode == ModelArMode.ON_PAPER
        if (!onPaper) state.ground?.let { stand(standing(mode == ModelArMode.REAL_SIZE, it)) }
        if (state.onPaper != onPaper) {
            state.onPaper = onPaper
            restart()
        }
    }

    private fun standing(realSize: Boolean, ground: Pair<Double, Double>) = ground.let { (width, depth) ->
        if (realSize) state.placement.realSize(depth) else state.placement.miniature(maxOf(width, depth))
    }

    private fun stand(placement: ModelPlacement) {
        state.placement = placement
        onRenderer { stand(placement) }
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
            onRenderer { show(model, onPaper) }
            if (onPaper) {
                val size = ArPlacementMath.imageModelScale(state.paperWidthCm / 100, floor) ?: return@launch
                onRenderer { fitSheet(size.toFloat()) }
            } else {
                val first = state.ground == null
                val ground = model.bounds().let { it.width to it.depth }
                state.ground = ground
                stand(if (first) standing(realSize = false, ground) else state.placement)
            }
        }
    }

    override fun configure(session: Session, config: Config): Boolean {
        // The depth shows a table before its plane is recognised, and even without any texture on it.
        if (session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) config.depthMode = Config.DepthMode.AUTOMATIC
        if (!state.onPaper) return true
        val image = sheetImage
        if (image == null) state.problem = "Não encontrei a imagem da planta. Escaneie a folha de novo."
        else try {
            config.augmentedImageDatabase = AugmentedImageDatabase(session).apply { addSheet(image) }
        } catch (_: ImageInsufficientQualityException) {
            state.problem = "A planta tem poucos traços para ser reconhecida pela câmera. Use Miniatura."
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
