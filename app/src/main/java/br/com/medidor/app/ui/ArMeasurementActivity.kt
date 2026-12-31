package br.com.medidor.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowCompat
import br.com.medidor.app.data.LocalHistory
import br.com.medidor.app.data.MeasurementPreferences
import br.com.medidor.app.domain.MeasurementLabelLayout
import br.com.medidor.app.domain.MeasurementPath
import br.com.medidor.app.domain.MeasurementPointSize
import br.com.medidor.app.domain.ReferenceSheet
import br.com.medidor.app.domain.TankShape
import br.com.medidor.app.domain.ViewLens
import br.com.medidor.app.domain.CameraViewportMapping
import com.google.ar.core.ArCoreApk
import com.google.ar.core.CameraConfig
import com.google.ar.core.CameraConfigFilter
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.UnavailableException
import java.text.NumberFormat
import java.util.EnumSet
import java.util.Locale

internal class ArMeasurementActivity : ComponentActivity() {
    companion object {
        private const val EXTRA_AREA = "measure_area"
        private const val EXTRA_AUTOMATIC = "automatic_measurement"
        private val LIME = Color.rgb(192,245,101)
        private val INK = Color.rgb(20,37,31)
        private val MUTED = Color.rgb(38,57,46)
        const val EXTRA_NOTICE = "measurement_notice"
        const val EXTRA_SHAPE = "tank_shape"
        private const val NO_DISTANCE = "Distância do celular: —"
        const val EXTRA_DIMENSIONS = "tank_dimensions"

        fun intent(context: Context, area: Boolean = false, shape: TankShape? = null, automatic: Boolean = true) =
            Intent(context, ArMeasurementActivity::class.java)
                .putExtra(EXTRA_AREA, area)
                .putExtra(EXTRA_SHAPE, shape?.name)
                .putExtra(EXTRA_AUTOMATIC, automatic)
    }

    private lateinit var surface: GLSurfaceView
    private lateinit var renderer: ArMeasurementRenderer
    /** Tanks have curved edges and are found by their contour. */
    private var edges: ArEdgeWorker? = null
    /** Finds every straight edge in view, for the ruler. */
    private var lines: ArLineWorker? = null
    private lateinit var overlay: ArMeasurementOverlay
    private lateinit var status: TextView
    private lateinit var distance: TextView
    private var distanceShownAt = 0L
    private lateinit var result: TextView
    private lateinit var confirm: Button
    private lateinit var undo: Button
    private lateinit var discard: ImageButton
    private lateinit var mark: Button
    private lateinit var zoom: Button
    private lateinit var pin: Button
    private var pinned = false
    private lateinit var automatic: Button
    private lateinit var manual: Button
    private lateinit var objectSelection: Button
    private lateinit var controlsToggle: Button
    private lateinit var suggestReference: Button
    private val controlRows = mutableListOf<LinearLayout>()
    private var controlsCollapsed = true
    private enum class InputMode { AUTOMATIC, OBJECT, POINTS }
    private var inputMode = InputMode.AUTOMATIC
    /** Card or sheet that the person placed beside the object. */
    private var reference: ReferenceSheet? = null
    private var session: Session? = null
    private var running = false
    private var askedForInstall = false
    private var askedForPermission = false
    private var saved = false
    private var wasFixed = false
    /** A touch on the camera does not mark points; it reminds which button does. */
    private var markHintUntil = 0L
    private var areaMode = false
    private var tankShape: TankShape? = null
    private var dimensions = emptyList<String>()
    private lateinit var pointPreferences: MeasurementPreferences

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) startSession()
        else status.text = "Permita o acesso à câmera para medir em AR."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        askedForInstall = savedInstanceState?.getBoolean("asked_install") == true
        askedForPermission = savedInstanceState?.getBoolean("asked_permission") == true
        tankShape = TankShape.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_SHAPE) }
        dimensions = when (tankShape) {
            TankShape.VERTICAL -> listOf("Diâmetro", "Altura")
            TankShape.HORIZONTAL -> listOf("Diâmetro", "Comprimento")
            TankShape.SPHERE -> listOf("Diâmetro")
            null -> emptyList()
        }
        areaMode = tankShape == null && intent.getBooleanExtra(EXTRA_AREA, false)
        pointPreferences = MeasurementPreferences(applicationContext)
        overlay = ArMeasurementOverlay(this, ::updateControls, onMove = { index,x,y ->
            if (running && !saved) cameraTouch(x,y)?.let { renderer.requestMove(index,it.first,it.second) }
        }, onMoveEnd = { renderer.endMove() }) { x, y ->
            if (running && !saved) when (inputMode) {
                InputMode.OBJECT, InputMode.AUTOMATIC -> if (tankShape == null || inputMode == InputMode.OBJECT) cameraTouch(x,y)?.let { renderer.requestSelection(it.first,it.second) }
                InputMode.POINTS -> markHintUntil = SystemClock.uptimeMillis() + 2500
            }
        }
        edges = if (tankShape == null) ArEdgeWorker(applicationContext) else null
        lines = if (tankShape == null && !areaMode) ArLineWorker(applicationContext) else null
        renderer = ArMeasurementRenderer(
            { display?.rotation ?: Surface.ROTATION_0 }, areaMode, tankShape, dimensions, edges, lines?.let(::ArEdgeScan), overlay::publish
        )
        inputMode = if (intent.getBooleanExtra(EXTRA_AUTOMATIC,true)) InputMode.AUTOMATIC else InputMode.POINTS
        renderer.setAutomatic(inputMode != InputMode.POINTS)
        renderer.aimZoom = runCatching { pointPreferences.aimZoom }.getOrDefault(renderer.aimZoom)
        surface = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setPreserveEGLContextOnPause(true)
            setRenderer(this@ArMeasurementActivity.renderer)
        }
        overlay.cameraView = surface
        overlay.pointSize = pointPreferences.pointSize
        surface.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updatePointRadius() }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(INK)
        }
        // Always in the same corner: a button that followed the object would run away from the finger.
        discard = ImageButton(this).apply {
            contentDescription = "Tirar esta medida e medir outro objeto"
            setImageDrawable(ContextCompat.getDrawable(context, android.R.drawable.ic_menu_close_clear_cancel)?.mutate()?.apply { setTint(LIME) })
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(INK)
                setStroke(dp(2), LIME)
            }
            visibility = View.GONE
            setOnClickListener { measureAnother() }
        }
        zoom = Button(this).apply {
            isAllCaps = false
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            minWidth = 0; minHeight = 0
            setPadding(0, 0, 0, 0)
            setTextColor(LIME)
            stateListAnimator = null
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(INK)
                setStroke(dp(2), LIME)
            }
            visibility = View.GONE
            setOnClickListener {
                renderer.aimZoom = renderer.aimZoom.next()
                runCatching { pointPreferences.aimZoom = renderer.aimZoom }
                showZoom()
            }
        }
        showZoom()
        val cameraFrame = FrameLayout(this).apply {
            contentDescription = "Visor livre da câmera"
            clipChildren = true
            addView(surface, FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT))
            addView(this@ArMeasurementActivity.overlay, FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT))
            addView(zoom, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(12), dp(12)) })
            addView(discard, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(12), dp(12), 0) })
        }
        root.addView(cameraFrame,LinearLayout.LayoutParams(MATCH_PARENT,0,1f))
        val footer = panel().apply {
            contentDescription = "Controles inferiores de medição"
            setPadding(dp(10),dp(10),dp(10),dp(10))
            val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            val titles = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            titles.addView(label(17f).apply {
                text = when {
                    tankShape != null -> "Tanque no ambiente"
                    areaMode -> "Área no ambiente"
                    else -> "Régua no ambiente"
                }
                typeface = Typeface.DEFAULT_BOLD
            })
            // Always there, so the camera view does not change size when the distance appears.
            distance = label(12f).apply { text = NO_DISTANCE }
            titles.addView(distance)
            header.addView(titles, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            controlsToggle = Button(context).apply {
                isAllCaps = false
                textSize = 13f
                minWidth = 0; minHeight = 0
                setPadding(dp(14),dp(6),dp(14),dp(6))
                backgroundTintList = ColorStateList.valueOf(MUTED)
                setTextColor(LIME)
                setOnClickListener { setControlsCollapsed(!controlsCollapsed, persist = true) }
            }
            header.addView(controlsToggle, LinearLayout.LayoutParams(WRAP_CONTENT, dp(40)))
            addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            result = label(19f).apply { typeface = Typeface.DEFAULT_BOLD; visibility = View.GONE }
            addView(result)
            status = label(13f).apply {
                text = "Reconhecendo a superfície. Mova a câmera devagar."
                minLines = 2
                minHeight = dp(44)
                setPadding(0,dp(5),0,dp(5))
                setLineSpacing(dp(2).toFloat(),1f)
            }
            addView(status)
            suggestReference = Button(context).apply {
                text = "Medir com um cartão ao lado"
                contentDescription = "Usar um cartão ao lado do objeto como referência de tamanho"
                isAllCaps = false
                textSize = 14f
                minHeight = 0
                backgroundTintList = ColorStateList.valueOf(MUTED)
                setTextColor(LIME)
                visibility = View.GONE
                setOnClickListener { useReference(ReferenceSheet.CARD) }
            }
            addView(suggestReference, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)).apply { setMargins(dp(3), 0, dp(3), dp(3)) })
            fun row() = LinearLayout(context).also { addView(it, LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT)) }
            // These stay on screen when the tools are hidden: nothing is measured or corrected without them.
            val main = row()
            undo = mainAction(main, "Voltar", "Voltar um ponto", 1f)
            undo.setOnClickListener { undoLast() }
            mark = mainAction(main, "Marcar", "Marcar ponto na mira", 1.5f)
            markOnClick(mark)
            pin = mainAction(main, "Fixar", "Fixar a medida na tela", 1.5f)
            pin.setOnClickListener {
                pin.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                when {
                    pinned && inputMode == InputMode.POINTS -> resumeMarking()
                    pinned -> measureAnother()
                    running -> renderer.requestPin()
                }
            }
            confirm = mainAction(main, if (tankShape == null) "Salvar" else "Confirmar",
                if (tankShape == null) "Salvar medição" else "Confirmar medida", 1.5f)
            confirm.setOnClickListener {
                if (saved) startOver()
                else {
                    confirm.isEnabled = false
                    surface.queueEvent { confirmMeasurement() }
                }
            }
            showMain(undo, visible = false, enabled = false, primary = false)
            showMain(mark, visible = false, enabled = false, primary = true)
            showMain(pin, visible = false, enabled = false, primary = true)
            showMain(confirm, visible = true, enabled = false, primary = true)
            fun action(row: LinearLayout, text: String, description: String, drawable: Int, run: () -> Unit): Button =
                Button(context).apply {
                    this.text = text
                    contentDescription = description
                    isAllCaps = false
                    textSize = 11f
                    maxLines = 1
                    minWidth = 0; minHeight = 0
                    setPadding(dp(2),dp(3),dp(2),dp(3))
                    backgroundTintList = ColorStateList.valueOf(MUTED)
                    setTextColor(Color.WHITE)
                    val icon = ContextCompat.getDrawable(context,drawable)?.mutate()?.apply {
                        setTint(LIME); setBounds(0,0,dp(18),dp(18))
                    }
                    setCompoundDrawables(null,icon,null,null)
                    compoundDrawablePadding = dp(2)
                    setOnClickListener { run() }
                    row.addView(this,LinearLayout.LayoutParams(0,dp(54),1f).apply {
                        setMargins(dp(2),dp(3),dp(2),dp(3))
                    })
                }
            val modes = row()
            controlRows += modes
            automatic = action(modes,"Auto","Medir automaticamente sem tocar",android.R.drawable.ic_menu_search) {
                setInputMode(InputMode.AUTOMATIC)
            }
            objectSelection = action(modes,"Objeto","Ativar seleção de objeto por toque",android.R.drawable.ic_menu_crop) {
                setInputMode(InputMode.OBJECT)
            }
            manual = action(modes,"Pontos","Ativar marcação de pontos",android.R.drawable.ic_menu_mylocation) {
                setInputMode(InputMode.POINTS)
            }
            action(modes,"Foto","Medir por foto com referência",android.R.drawable.ic_menu_camera) {
                photoFallback("Modo Foto: capture uma imagem e defina uma referência conhecida.")
            }
            action(modes,"Mais","Mais opções de medição",android.R.drawable.ic_menu_manage) {
                val options = listOfNotNull("Cartão ou folha ao lado".takeIf { tankShape == null }, "Tamanho do ponto", "Refazer medição", "Ajuda")
                AlertDialog.Builder(this@ArMeasurementActivity).setTitle("Opções")
                    .setItems(options.toTypedArray()) { _, index ->
                        when (options[index]) {
                            "Cartão ou folha ao lado" -> chooseReference()
                            "Tamanho do ponto" -> choosePointSize()
                            "Refazer medição" -> startOver()
                            else -> showHelp()
                        }
                    }.show()
            }
            action(modes,"Sair","Sair da medição",android.R.drawable.ic_menu_close_clear_cancel) { finish() }
        }
        root.addView(footer,LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT))
        setControlsCollapsed(runCatching { pointPreferences.controlsCollapsed }.getOrDefault(true), persist = false)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            root.setPadding(safe.left,safe.top,safe.right,safe.bottom)
            insets
        }
        setContentView(root)
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }

    override fun onResume() {
        super.onResume()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED) {
            startSession()
        } else if (!askedForPermission) {
            askedForPermission = true
            cameraPermission.launch(Manifest.permission.CAMERA)
        } else {
            status.text = "Permita o acesso à câmera para medir em AR."
        }
    }

    private fun startSession() {
        if (running || isFinishing) return
        try {
            if (session == null) {
                val arCore = ArCoreApk.getInstance()
                if (arCore.requestInstall(this, !askedForInstall) == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                    askedForInstall = true
                    status.text = "Instale ou atualize os Serviços do Google Play para RA."
                    return
                }
                val newSession = Session(this)
                try {
                    val depthAvailable = newSession.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
                    if (tankShape != null && !depthAvailable) {
                        newSession.close()
                        status.text = "Este aparelho precisa de suporte a profundidade ARCore para medir tanques. Use as dimensões manuais."
                        return
                    }
                    renderer.hasDepthSensor = newSession.getSupportedCameraConfigs(CameraConfigFilter(newSession)
                        .setDepthSensorUsage(EnumSet.of(CameraConfig.DepthSensorUsage.REQUIRE_AND_USE))).isNotEmpty()
                    newSession.configure(Config(newSession).apply {
                        focusMode = Config.FocusMode.AUTO
                        planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                        if (depthAvailable) depthMode = Config.DepthMode.AUTOMATIC
                    })
                    session = newSession
                } catch (e: Exception) {
                    newSession.close()
                    throw e
                }
            }
            val current = checkNotNull(session)
            current.resume()
            renderer.session = current
            running = true
            surface.onResume()
        } catch (_: UnavailableException) {
            photoFallback("Auto indisponível neste aparelho. Use Foto com uma referência conhecida.")
        } catch (_: Exception) {
            status.text = "Não foi possível abrir a câmera em AR. Feche outros apps que usam a câmera e tente novamente."
        }
    }

    override fun onPause() {
        if (running) {
            running = false
            surface.onPause()
            renderer.session = null
            overlay.publish(ArMeasurementFrame())
            session?.pause()
            confirm.isEnabled = false
            undo.isEnabled = false
        }
        super.onPause()
    }

    override fun onDestroy() {
        edges?.close()
        lines?.close()
        session?.close()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("asked_install", askedForInstall)
        outState.putBoolean("asked_permission", askedForPermission)
        super.onSaveInstanceState(outState)
    }

    private fun confirmMeasurement() {
        if (tankShape != null) {
            renderer.takeTankDimension()?.let { values ->
                runOnUiThread {
                    if (!isFinishing) {
                        setResult(RESULT_OK, Intent().putExtra(EXTRA_DIMENSIONS, values.toDoubleArray())
                            .putExtra(EXTRA_SHAPE, tankShape?.name))
                        finish()
                    }
                }
            }
            return
        }
        val frame = renderer.measurement()
        runOnUiThread {
            if (!running || isFinishing || saved) return@runOnUiThread
            val details = measurementText(frame)
            if (details != null) {
                LocalHistory(applicationContext).save(
                    if (areaMode) "Área em AR" else if (frame.area != null) "Objeto em AR" else "Régua em AR",
                    "Estimativa: $details" + if (frame.total == null) ""
                        else frame.sides.joinToString(" + ", prefix = ": ") { formatArLength(it) }
                )
                saved = true
                confirm.isEnabled = false
                // Live measuring continues; free the button for the next object.
                if (frame.live) surface.postDelayed({ saved = false }, 2500)
            }
        }
    }

    /** Auto outlines a whole object (several edges + area); Pontos adds up the stretches between the points. */
    private fun measurementText(frame: ArMeasurementFrame): String? {
        val margin = frame.margin?.let { " ± ${formatArMargin(it)}" }.orEmpty()
        return when {
            frame.scan != null -> scanText(frame.scan)
            areaMode -> frame.area?.let { area ->
                formatArArea(area) + frame.areaMargin?.let { " ± ${formatArArea(it, shownWith = area)}" }.orEmpty()
            }
            frame.area != null -> "Área ${formatArArea(frame.area)} · Lados " +
                frame.sides.joinToString(" × ") { formatArLength(it) } + margin
            frame.total != null -> "Total ${formatArLength(frame.total)}$margin · ${frame.sides.size} trechos"
            else -> frame.sides.singleOrNull()?.let { formatArLength(it) + margin }
        }
    }

    /** The main sizes of the chosen object or, without one, the edge under the crosshair. */
    private fun scanText(scan: ArEdgeScene): String? {
        if (scan.sizes.isNotEmpty()) return "Objeto " + if (scan.sizes.max() < 1)
            scan.sizes.joinToString(" × ") { arCentimeters.format(it * 100) } + " cm"
            else scan.sizes.joinToString(" × ") { formatArLength(it) }
        return scan.aimed?.let { edge ->
            "Borda " + (if (edge.open) "maior que " else "") + formatArLength(edge.meters) + edge.margin?.let { " ± ${formatArMargin(it)}" }.orEmpty()
        }
    }

    private fun updateControls(frame: ArMeasurementFrame) {
        if (!running) return
        // The saved object left the view and another one is being looked for.
        if (saved && frame.automatic && !frame.live) saved = false
        val dimension = dimensions.getOrNull(frame.dimensionIndex)
        val measurement = measurementText(frame)
        val caption = listOfNotNull(
            dimension?.let { "${frame.dimensionIndex + 1}/${dimensions.size} • $it" },
            // Without a value the line stays, or the camera view would change size every time.
            measurement ?: "Mire em uma borda".takeIf { frame.scan != null }
        ).joinToString(" · ")
        val message = when {
            saved -> "Medição salva neste aparelho."
            SystemClock.uptimeMillis() < markHintUntil -> "Mire com a cruz no centro e toque em Marcar."
            else -> frame.message
        }
        if (status.text != message) status.text = message
        showDistance(frame.away)
        if (result.text != caption) result.text = caption
        val visibility = if (caption.isEmpty()) View.GONE else View.VISIBLE
        if (result.visibility != visibility) result.visibility = visibility
        fun select(button: Button, active: Boolean) {
            if (button.isSelected == active && button.tag == true) return
            button.tag = true
            button.isSelected = active
            button.backgroundTintList = ColorStateList.valueOf(if (active) LIME else MUTED)
            button.setTextColor(if (active) INK else Color.WHITE)
            button.compoundDrawables[1]?.setTint(if (active) INK else LIME)
        }
        select(automatic,inputMode == InputMode.AUTOMATIC)
        select(objectSelection,inputMode == InputMode.OBJECT)
        select(manual,inputMode == InputMode.POINTS)
        val suggestion = if (frame.suggestReference && !saved) View.VISIBLE else View.GONE
        if (suggestReference.visibility != suggestion) suggestReference.visibility = suggestion
        val marking = inputMode == InputMode.POINTS && frame.aim != null
        // A saved measurement made of fixed points stays on screen until another one is started.
        val finished = saved && !frame.live
        showMain(mark, marking && !finished, enabled = !saved, primary = true)
        val zoomable = if (marking) View.VISIBLE else View.GONE
        if (zoom.visibility != zoomable) zoom.visibility = zoomable
        // The value appears by itself; this button keeps it on the screen until it is released.
        pinned = frame.pinned
        val pinText = if (pinned) "Soltar" else "Fixar"
        if (pin.text != pinText) pin.text = pinText
        val pinDescription = when {
            !pinned -> "Fixar a medida na tela"
            inputMode == InputMode.POINTS -> "Soltar a medida e marcar mais pontos"
            else -> "Soltar a medida e medir de novo"
        }
        if (pin.contentDescription != pinDescription) pin.contentDescription = pinDescription
        val holding = inputMode != InputMode.POINTS && tankShape == null && (frame.live || frame.points.isEmpty())
        showMain(pin, tankShape == null && (inputMode != InputMode.POINTS || measurement != null),
            enabled = pinned || frame.scan?.lines?.isNotEmpty() ?: (measurement != null && (!frame.live || frame.canConfirm)), primary = holding)
        // Live outlines have no points to take back; the fixed ones and the confirmed dimensions do.
        val undoable = !frame.live && frame.points.isNotEmpty() || tankShape != null && frame.dimensionIndex > 0
        // Separate points are taken back one by one; the X discards a whole object or all the points at once.
        val whole = tankShape == null && inputMode != InputMode.POINTS
        showMain(undo, !pinned && (inputMode == InputMode.POINTS || !whole && undoable), enabled = undoable, primary = false)
        val chosen = frame.scan?.focused == true && !pinned
        val discardable = if (tankShape == null && (whole && chosen || !frame.live && frame.points.isNotEmpty())) View.VISIBLE else View.GONE
        if (discard.visibility != discardable) discard.visibility = discardable
        // The measurement was fixed: the hand feels it even when the eyes are on the object.
        val fixed = whole && !frame.live && frame.area != null
        if (fixed && !wasFixed) surface.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        wasFixed = fixed
        val action = when {
            finished && pinned -> "Salvo"
            finished -> "Nova medida"
            tankShape == null -> "Salvar"
            else -> "Confirmar"
        }
        if (confirm.text != action) {
            confirm.text = action
            confirm.contentDescription = when {
                finished -> action
                tankShape == null -> "Salvar medição"
                else -> "Confirmar medida"
            }
        }
        showMain(confirm, !marking || finished || measurement != null,
            enabled = finished && !pinned || !saved && frame.canConfirm && measurement != null, primary = !marking && !holding || finished)
    }

    /** A few times per second: a number that changes on every frame cannot be read. */
    private fun showDistance(away: Double?) {
        val now = SystemClock.uptimeMillis()
        if (now - distanceShownAt < 300) return
        distanceShownAt = now
        val text = if (away == null) NO_DISTANCE
            else "Distância do celular: ${if (away < 1) "${arWhole.format(away * 100)} cm" else "${arNumber.format(away)} m"}"
        if (distance.text != text) distance.text = text
    }

    private fun showZoom() {
        zoom.text = renderer.aimZoom.label
        zoom.contentDescription = "Zoom da mira: ${renderer.aimZoom.label}. Toque para mudar"
    }

    private fun mainAction(row: LinearLayout, text: String, description: String, weight: Float) = Button(this).apply {
        this.text = text
        contentDescription = description
        isAllCaps = false
        maxLines = 1
        // Up to four of these share the row, also on narrow screens and with a larger system font.
        setAutoSizeTextTypeUniformWithConfiguration(10, 16, 1, TypedValue.COMPLEX_UNIT_SP)
        minWidth = 0; minHeight = 0
        setPadding(dp(4), 0, dp(4), 0)
        row.addView(this, LinearLayout.LayoutParams(0, dp(54), weight).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
    }

    /** Pressing a button moves the phone a little, so the moment of the touch goes along with the request. */
    @SuppressLint("ClickableViewAccessibility")
    private fun markOnClick(button: Button) {
        var touchedAt = 0L
        button.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) touchedAt = event.eventTime
            false
        }
        button.setOnClickListener {
            val age = if (touchedAt == 0L) 0L else SystemClock.uptimeMillis() - touchedAt
            touchedAt = 0L
            markHintUntil = 0L
            if (running && !saved) {
                button.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                renderer.requestMark(age)
            }
        }
    }

    private fun startOver() {
        saved = false
        surface.queueEvent {
            if (tankShape != null) renderer.restartTankMeasurement()
            renderer.setAutomatic(inputMode != InputMode.POINTS)
        }
    }

    private fun measureAnother() {
        saved = false
        surface.queueEvent { renderer.release(inputMode != InputMode.POINTS) }
    }

    /** The points stay where they are and the next one continues from the last. */
    private fun resumeMarking() {
        saved = false
        surface.queueEvent { renderer.resumeMarking() }
    }

    private fun undoLast() {
        saved = false
        surface.queueEvent {
            if (inputMode == InputMode.POINTS) renderer.undo()
            else {
                if (tankShape != null) renderer.undo()
                renderer.setAutomatic(true)
            }
        }
    }

    /** Runs for every camera frame, so it only touches the view when something changed. */
    private fun showMain(button: Button, visible: Boolean, enabled: Boolean, primary: Boolean) {
        val visibility = if (visible) View.VISIBLE else View.GONE
        if (button.visibility != visibility) button.visibility = visibility
        if (button.isEnabled != enabled) button.isEnabled = enabled
        val look = (if (primary) 1 else 0) + (if (enabled) 2 else 0)
        if (button.tag == look) return
        button.tag = look
        button.backgroundTintList = ColorStateList.valueOf(if (primary && enabled) LIME else MUTED)
        button.setTextColor(when {
            !enabled -> Color.argb(110, 255, 255, 255)
            primary -> INK
            else -> LIME
        })
    }

    private fun setInputMode(mode: InputMode) {
        inputMode = mode
        saved = false
        surface.queueEvent {
            renderer.waitForSelection = mode == InputMode.OBJECT
            renderer.setAutomatic(mode != InputMode.POINTS)
        }
    }

    private fun showHelp() {
        val points = "Em Pontos, mire com a cruz no centro e toque em Marcar: a lupa amplia o lugar sob a mira, o botão redondo muda o zoom (3×, 6× ou sem zoom) e a medida acompanha a mira. Marque quantos pontos precisar (até ${MeasurementPath.MOST_POINTS}): a régua mostra cada trecho e soma o total, e a área fecha o contorno na ordem dos cantos. Voltar retira o último ponto, Fixar tira a mira da frente e o X apaga todos."
        val card = "Se a distância demorar a firmar, coloque um cartão de banco ao lado do objeto, na mesma altura da face medida, e escolha Mais > Cartão ou folha ao lado: o tamanho conhecido dele dá a distância sem mover o celular. O valor depois de ± é uma margem aproximada."
        val outline = "O app marca as pontas do objeto e liga com retas, que ficam presas nele enquanto a câmera se move. Em branco, a medida ainda não é conhecida; quando ela firma, as linhas ficam verdes, os centímetros aparecem e a medida se fixa sozinha, sem congelar a câmera. Arraste uma ponta para corrigir: a lupa aparece ao lado do dedo. O X no canto tira a medida."
        val notes = "A leitura depende do suporte do aparelho. Foto usa uma referência conhecida no mesmo plano."
        val text = when {
            tankShape != null -> listOf("Enquadre o tanque inteiro, visto de lado. Auto mede uma dimensão por vez, ao vivo, sem tirar foto: quando o valor firmar, toque em Confirmar e siga para a próxima. As linhas vão até as bordas visíveis e o diâmetro já considera a curvatura. Arrastar uma ponta fixa a medida para corrigir; Voltar mede ao vivo de novo. Em Pontos, mire com a cruz no centro, ampliada pela lupa, e toque em Marcar; Voltar retira o último ponto. O valor depois de ± é uma margem aproximada.",
                "Você também pode voltar e digitar as dimensões.")
            lines != null -> listOf("Auto mostra todas as bordas retas que a câmera vê, em objetos, paredes e no piso. As linhas ficam fixas no lugar. Em branco e sem número, ainda não há como saber o tamanho: mova o celular uns 5 cm para os lados, devagar. Em verde, a borda já tem a medida, que não muda mais sozinha a cada imagem. Mire em uma borda para ler o valor no painel. O sinal > avisa que ela continua fora da imagem ou atrás de alguma coisa.",
                "Toque em um objeto para ficar só com as bordas dele; o X volta a mostrar todas. Fixar mantém as medidas na tela, mesmo ao mover a câmera, até você tocar em Soltar. Salvar guarda no histórico o que está no painel.",
                "Objeto contorna o que você tocar e mostra também a área. $outline", points, card, notes, lines?.summary, edges?.summary)
            else -> listOf("Aponte para o objeto e mova o celular uns 5 cm para os lados, devagar: é esse movimento que mede a distância. $outline O app já procura outro objeto quando o medido sai da tela, se a medida não estiver fixada. Fixar prende a medida na tela até você tocar em Soltar. Salvar guarda no histórico. Objeto mede o que você tocar.",
                points, card, notes, edges?.summary)
        }.filterNotNull().joinToString("\n\n")
        AlertDialog.Builder(this).setTitle(if (tankShape == null) "Como medir" else "Medir o tanque")
            .setMessage(text).setPositiveButton("Entendi", null).show()
    }

    private fun chooseReference() {
        val choices = listOf(null) + ReferenceSheet.entries
        val labels = choices.map { if (it == null) "Nenhuma" else "${it.label} (${size(it)})" }
        AlertDialog.Builder(this).setTitle("Referência ao lado do objeto")
            .setSingleChoiceItems(labels.toTypedArray(), choices.indexOf(reference)) { dialog, index ->
                useReference(choices[index])
                dialog.dismiss()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun size(sheet: ReferenceSheet) = when (sheet) {
        ReferenceSheet.A4 -> "21 × 29,7 cm"
        ReferenceSheet.CARD -> "de banco ou documento, 8,6 × 5,4 cm"
    }

    private fun useReference(sheet: ReferenceSheet?) {
        reference = sheet
        surface.queueEvent { renderer.setReference(sheet) }
    }

    private fun photoFallback(message: String) {
        setResult(RESULT_CANCELED,Intent().putExtra(EXTRA_NOTICE,message))
        finish()
    }

    /** Hides the tool rows so the camera fills more of the screen; the result stays visible. */
    private fun setControlsCollapsed(collapsed: Boolean, persist: Boolean) {
        controlsCollapsed = collapsed
        controlRows.forEach { it.visibility = if (collapsed) View.GONE else View.VISIBLE }
        status.minHeight = if (collapsed) 0 else dp(44)
        status.maxLines = if (collapsed) 2 else Int.MAX_VALUE
        status.ellipsize = if (collapsed) android.text.TextUtils.TruncateAt.END else null
        controlsToggle.text = if (collapsed) "▲ Botões" else "▼ Esconder"
        controlsToggle.contentDescription = if (collapsed) "Mostrar botões de medição"
            else "Esconder botões e ampliar a câmera"
        if (persist) runCatching { pointPreferences.controlsCollapsed = collapsed }
    }

    private fun label(size: Float) = TextView(this).apply {
        textSize = size
        setTextColor(Color.WHITE)
    }

    private fun panel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(INK)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun choosePointSize() {
        val choices = MeasurementPointSize.entries
        AlertDialog.Builder(this).setTitle("Tamanho do ponto")
            .setSingleChoiceItems(choices.map { it.label }.toTypedArray(), choices.indexOf(overlay.pointSize)) { dialog, index ->
                overlay.pointSize = choices[index]
                runCatching { pointPreferences.pointSize = choices[index] }
                updatePointRadius()
                overlay.invalidate()
                dialog.dismiss()
            }.setNegativeButton("Fechar", null).show()
    }

    private fun updatePointRadius() {
        renderer.selectionRadiusFraction = overlay.pointSize.radiusDp * resources.displayMetrics.density /
            maxOf(surface.width, surface.height, 1)
    }

    private fun cameraTouch(x: Float,y: Float): Pair<Float,Float>? {
        val from = IntArray(2).also(overlay::getLocationInWindow)
        val to = IntArray(2).also(surface::getLocationInWindow)
        return CameraViewportMapping.cameraPoint(x,y,from[0],from[1],to[0],to[1],surface.width,surface.height)
    }
}

// Formatting runs on the UI thread for the overlay, controls and history.
private val arNumber = NumberFormat.getNumberInstance(Locale("pt", "BR")).apply {
    maximumFractionDigits = 2
}

private val arCentimeters = NumberFormat.getNumberInstance(Locale("pt", "BR")).apply {
    maximumFractionDigits = 1
}

private val arWhole = NumberFormat.getIntegerInstance(Locale("pt", "BR"))

private fun formatArLength(meters: Double) = if (meters >= 1) "${arNumber.format(meters)} m"
    else "${arCentimeters.format(meters * 100)} cm"

/** Rounded up, so the margin never looks smaller than it is. */
private fun formatArMargin(meters: Double) = "${arCentimeters.format(kotlin.math.ceil(meters * 1000) / 10)} cm"

/** Two decimals of a square meter would round a sheet of paper by several percent. */
private fun formatArArea(squareMeters: Double, shownWith: Double = squareMeters) =
    if (shownWith < 1) "${(if (shownWith < .1) arCentimeters else arWhole).format(squareMeters * 10_000)} cm²"
    else "${arNumber.format(squareMeters)} m²"

private class ArMeasurementOverlay(
    context: Context,
    private val updateControls: (ArMeasurementFrame) -> Unit,
    private val onMove: (Int, Float, Float) -> Unit,
    private val onMoveEnd: () -> Unit,
    onTouch: (x: Float, y: Float) -> Unit
) : View(context) {
    var cameraView: View? = null
    var pointSize = MeasurementPointSize.NORMAL
    @Volatile private var frame = ArMeasurementFrame()
    private var displayedPoints = emptyList<android.graphics.PointF?>()
    private var dragged: Int? = null
    private var animatedSerial = -1L
    private var animationStart = 0L
    private val lime = Color.rgb(192, 245, 101)
    private val density = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lime; strokeWidth = 3 * density }
    private val pending = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.5f * density; color = Color.WHITE
        strokeJoin = Paint.Join.ROUND
    }
    private val pendingPoint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val outline = Path()
    private val referencePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3 * density; color = Color.rgb(125, 211, 252)
    }
    private val aimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * density }
    private val aimDot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val aimBacking = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 5 * density; color = Color.argb(150, 20, 37, 31)
    }
    private val backing = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(20, 37, 31) }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 14 * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
    }
    private val scenePainter = ArEdgeScenePainter(density, label.textSize, ::formatArLength)
    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            dragged = displayedPoints.indices.filter { displayedPoints[it] != null }.minByOrNull {
                val p = displayedPoints[it]!!
                kotlin.math.hypot(p.x-e.x,p.y-e.y)
            }?.takeIf { val p = displayedPoints[it]!!; kotlin.math.hypot(p.x-e.x,p.y-e.y) <= pointSize.hitRadiusDp*density }
            return true
        }
        override fun onScroll(e1: MotionEvent?,e2: MotionEvent,distanceX: Float,distanceY: Float): Boolean {
            val index = dragged ?: return false
            onMove(index,e2.x,e2.y)
            return true
        }
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            performClick()
            if (dragged == null) onTouch(e.x, e.y)
            return true
        }
    })

    fun publish(next: ArMeasurementFrame) {
        frame = next
        postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val handled = gestures.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (dragged != null) onMoveEnd()
            dragged = null
        }
        return handled
    }
    override fun performClick() = super.performClick()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val current = frame
        updateControls(current)
        val camera = cameraView ?: return
        val cameraOrigin = IntArray(2).also(camera::getLocationInWindow)
        val overlayOrigin = IntArray(2).also(::getLocationInWindow)
        fun map(point: PointF): PointF? = point.let {
            CameraViewportMapping.overlayPoint(it.x/current.viewportWidth,it.y/current.viewportHeight,
                overlayOrigin[0],overlayOrigin[1],cameraOrigin[0],cameraOrigin[1],camera.width,camera.height)
                ?.let { mapped -> PointF(mapped.first,mapped.second) }
        }
        val points = current.points.map { it?.let(::map) }
        displayedPoints = points
        if (current.selectionSerial != animatedSerial) {
            animatedSerial = current.selectionSerial
            animationStart = 0L
        }
        val selection = current.selectionOutline.mapNotNull(::map)
        if (selection.size >= 2) {
            if (animationStart == 0L) animationStart = SystemClock.uptimeMillis()
            val progress = ((SystemClock.uptimeMillis()-animationStart)/950f).coerceIn(0f,1f)
            ObjectSelectionEffect.draw(canvas,selection,RectF(0f,0f,width.toFloat(),height.toFloat()),progress,density)
            if (progress < 1) postInvalidateOnAnimation()
        }
        val shapes = Shapes(current, points, current.pendingOutline.mapNotNull(::map),
            current.referenceOutline.mapNotNull(::map), current.aim?.let(::map))
        val lens = current.lens?.let { lens ->
            val center = map(PointF(lens.x, lens.y))
            val source = map(PointF(lens.sourceX, lens.sourceY))
            if (center == null || source == null) null
            else ViewLens(source.x, source.y, center.x, center.y, lens.radius * camera.width / current.viewportWidth, lens.zoom)
        }
        if (current.scan != null) {
            scenePainter.draw(canvas, current.scan, width, height,
                map(PointF(current.viewportWidth / 2f, current.viewportHeight / 2f)), ::map)
            return
        }
        if (lens == null) drawShapes(canvas, shapes, 1f) else drawThroughLens(canvas, shapes, lens)
        drawCaptions(canvas, current, points, points.filterNotNull(), shapes.aim, lens)
    }

    /** What is drawn over the camera image, in pixels of this view. */
    private class Shapes(val frame: ArMeasurementFrame, val points: List<PointF?>, val pending: List<PointF>,
        val reference: List<PointF>, val aim: PointF?)

    /** Inside the lens the drawing is enlarged together with the image, so it stays on the same things. */
    private fun drawThroughLens(canvas: Canvas, shapes: Shapes, lens: ViewLens) {
        outline.rewind()
        outline.addCircle(lens.x, lens.y, lens.radius, Path.Direction.CW)
        val circle = Path(outline)
        canvas.save()
        canvas.clipOutPath(circle)
        drawShapes(canvas, shapes, 1f)
        canvas.restore()
        canvas.save()
        canvas.clipPath(circle)
        canvas.translate(lens.x, lens.y)
        canvas.scale(lens.zoom, lens.zoom)
        canvas.translate(-lens.sourceX, -lens.sourceY)
        drawShapes(canvas, shapes, lens.zoom)
        canvas.restore()
        aimPaint.color = if (shapes.aim == null || shapes.frame.aimOnSurface) lime else Color.WHITE
        canvas.drawCircle(lens.x, lens.y, lens.radius, aimBacking)
        canvas.drawCircle(lens.x, lens.y, lens.radius, aimPaint)
        // The middle stays open: that is the exact place of the point.
        for (paint in listOf(aimBacking, aimPaint)) for ((x, y) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1))
            canvas.drawLine(lens.x + x * 5 * density, lens.y + y * 5 * density,
                lens.x + x * 18 * density, lens.y + y * 18 * density, paint)
        canvas.drawCircle(lens.x, lens.y, 1.5f * density, aimDot.apply { color = aimPaint.color })
    }

    /** [enlarged]: scale of the canvas, so lines and points keep their thickness on the screen. */
    private fun drawShapes(canvas: Canvas, shapes: Shapes, enlarged: Float) {
        val current = shapes.frame
        val points = shapes.points
        line.strokeWidth = 3 * density / enlarged
        pending.strokeWidth = 2.5f * density / enlarged
        referencePaint.strokeWidth = 3 * density / enlarged
        drawClosed(canvas, shapes.pending, pending)
        if (points.isEmpty()) for (corner in shapes.pending) drawPoint(canvas, corner, pendingPoint, enlarged)
        drawClosed(canvas, shapes.reference, referencePaint)
        current.sides.indices.forEach { index ->
            val start = points[index] ?: return@forEach
            val end = points[(index + 1) % points.size] ?: return@forEach
            canvas.drawLine(start.x, start.y, end.x, end.y, line)
        }
        for (point in points) if (point != null) drawPoint(canvas, point, line, enlarged)
        if (shapes.aim != null) drawAim(canvas, shapes.aim, current, points.lastOrNull())
    }

    private fun drawPoint(canvas: Canvas, point: PointF, paint: Paint, enlarged: Float) {
        val radius = pointSize.radiusDp * density
        canvas.drawCircle(point.x, point.y, (radius + 2 * density) / enlarged, backing)
        canvas.drawCircle(point.x, point.y, radius / enlarged, paint)
    }

    /**
     * Edges without a value: white while the object is still being measured, and blue around the
     * card or sheet that gives the size.
     */
    private fun drawClosed(canvas: Canvas, edges: List<PointF>, paint: Paint) {
        if (edges.size < 3) return
        outline.rewind()
        edges.forEachIndexed { index, point -> if (index == 0) outline.moveTo(point.x, point.y) else outline.lineTo(point.x, point.y) }
        outline.close()
        canvas.drawPath(outline, paint)
    }

    /** Crosshair of the Pontos mode, unless the lens already has one, and a live line from the last point. */
    private fun drawAim(canvas: Canvas, aim: PointF, current: ArMeasurementFrame, last: PointF?) {
        if (last != null && current.aimLength != null) canvas.drawLine(last.x, last.y, aim.x, aim.y, line)
        if (current.lens != null) return
        for (paint in listOf(aimBacking, aimPaint)) {
            aimPaint.color = if (current.aimOnSurface) lime else Color.WHITE
            canvas.drawCircle(aim.x, aim.y, 16 * density, paint)
            canvas.drawLine(aim.x - 6 * density, aim.y, aim.x + 6 * density, aim.y, paint)
            canvas.drawLine(aim.x, aim.y - 6 * density, aim.x, aim.y + 6 * density, paint)
        }
    }

    /** Captions are drawn last and kept apart, so points and other values never cover them. */
    private fun drawCaptions(canvas: Canvas, current: ArMeasurementFrame, points: List<PointF?>,
                             visible: List<PointF>, aim: PointF?, lens: ViewLens?) {
        if (visible.isEmpty()) return
        val centerX = visible.map { it.x }.average().toFloat()
        val centerY = visible.map { it.y }.average().toFloat()
        val texts = mutableListOf<String>()
        val labels = mutableListOf<MeasurementLabelLayout.Label>()
        fun add(text: String, x: Float, y: Float, outX: Float, outY: Float) {
            texts += text
            labels += MeasurementLabelLayout.Label(x, y, label.measureText(text) / 2 + 6 * density,
                label.textSize * .7f, outX, outY)
        }
        if (lens != null) {
            texts += "" // Nothing is written over the lens.
            labels += MeasurementLabelLayout.Label(lens.x, lens.y, lens.radius, lens.radius)
        }
        current.sides.forEachIndexed { index, meters ->
            val start = points[index] ?: return@forEachIndexed
            val end = points[(index + 1) % points.size] ?: return@forEachIndexed
            val x = (start.x + end.x) / 2
            val y = (start.y + end.y) / 2
            add(formatArLength(meters), x, y, x - centerX, y - centerY)
        }
        val last = points.lastOrNull()
        if (aim != null && last != null) current.aimLength?.let {
            val text = formatArLength(it) + current.aimTotal?.let { total -> " · total ${formatArLength(total)}" }.orEmpty()
            if (lens == null) add(text, (last.x + aim.x) / 2, (last.y + aim.y) / 2, 0f, -1f)
            // Always in the same place while aiming: the eyes are on the lens.
            else add(text, lens.x, lens.y + lens.radius + label.textSize * 1.2f, 0f, 1f)
        }
        if (current.area != null && visible.size >= 3) add(formatArArea(current.area), centerX, centerY, 0f, 0f)
        MeasurementLabelLayout.place(labels, width.toFloat(), height.toFloat(), 3 * density).forEachIndexed { index, center ->
            val (x, y) = center?.takeIf { texts[index].isNotEmpty() } ?: return@forEachIndexed
            val size = labels[index]
            canvas.drawRoundRect(x - size.halfWidth, y - size.halfHeight, x + size.halfWidth, y + size.halfHeight,
                5 * density, 5 * density, backing)
            canvas.drawText(texts[index], x, y - (label.ascent() + label.descent()) / 2, label)
        }
    }
}
