package br.com.medidor.app.ui

import android.graphics.PointF
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.SystemClock
import br.com.medidor.app.domain.AimHistory
import br.com.medidor.app.domain.AimSurface
import br.com.medidor.app.domain.AimZoom
import br.com.medidor.app.domain.ArFrameValidity
import br.com.medidor.app.domain.ArMeasurementStability
import br.com.medidor.app.domain.AutomaticContourGeometry
import br.com.medidor.app.domain.ContourEdgeRefinement
import br.com.medidor.app.domain.LiveShapeTracker
import br.com.medidor.app.domain.MeasuredSurface
import br.com.medidor.app.domain.MeasurementMargin
import br.com.medidor.app.domain.MeasurementPath
import br.com.medidor.app.domain.MeshGeometry
import br.com.medidor.app.domain.Point3d
import br.com.medidor.app.domain.PointMeasurementGeometry
import br.com.medidor.app.domain.SurfacePlane
import br.com.medidor.app.domain.NormalizedPoint
import br.com.medidor.app.domain.KnownSheet
import br.com.medidor.app.domain.OutlineCorners
import br.com.medidor.app.domain.OutlineSurvey
import br.com.medidor.app.domain.OutlineVisibility
import br.com.medidor.app.domain.PendingOutline
import br.com.medidor.app.domain.ReferenceSheet
import br.com.medidor.app.domain.SheetReference
import br.com.medidor.app.domain.TankShape
import br.com.medidor.app.domain.TankSurvey
import br.com.medidor.app.domain.ViewLens
import com.google.ar.core.Coordinates2d
import com.google.ar.core.exceptions.NotYetAvailableException
import com.google.ar.core.Anchor
import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

internal data class ArMeasurementFrame(
    val points: List<PointF?> = emptyList(),
    val sides: List<Double> = emptyList(),
    val area: Double? = null,
    val message: String = "",
    val dimensionIndex: Int = 0,
    val automatic: Boolean = true,
    val canConfirm: Boolean = false,
    val viewportWidth: Int = 1,
    val viewportHeight: Int = 1,
    val selectionOutline: List<PointF> = emptyList(),
    val selectionSerial: Long = 0,
    /** Corners already recognized, joined by straight lines, while the measurement is not known yet. */
    val pendingOutline: List<PointF> = emptyList(),
    /** Card or sheet of known size recognized beside the object. */
    val referenceOutline: List<PointF> = emptyList(),
    /** The distance is taking long to be confirmed; a card beside the object would solve it. */
    val suggestReference: Boolean = false,
    /** The outline follows the camera; nothing was fixed in the environment. */
    val live: Boolean = false,
    /** The person asked for this measurement to stay until it is released. */
    val pinned: Boolean = false,
    /** From the phone to the middle of what is being measured or, while aiming, to the crosshair. */
    val away: Double? = null,
    /** Crosshair of the Pontos mode and the distance from the last point to it. */
    val aim: PointF? = null,
    val aimOnSurface: Boolean = false,
    val aimLength: Double? = null,
    /** Sum of all the stretches of the ruler, when there is more than one, and what it would be at the crosshair. */
    val total: Double? = null,
    val aimTotal: Double? = null,
    /** Magnifier over the camera, drawn by the renderer; whatever is drawn over it has to follow it. */
    val lens: ViewLens? = null,
    /** Approximate uncertainty of the longest side or of the total, in meters, and of the area, in m². */
    val margin: Double? = null,
    val areaMargin: Double? = null,
    /** Every edge in front of the camera, each with its length; the ruler in Auto. */
    val scan: ArEdgeScene? = null
)

internal class ArMeasurementRenderer(
    private val rotation: () -> Int,
    private val areaToolMode: Boolean,
    private val tankShape: TankShape?,
    private val tankDimensions: List<String>,
    /** Finds the edges of flat objects; null when only tanks are measured. */
    private val edges: ArEdgeWorker?,
    /** Measures every edge in view; only the ruler has it. */
    private val scan: ArEdgeScan?,
    private val publish: (ArMeasurementFrame) -> Unit
) : GLSurfaceView.Renderer {
    private companion object {
        const val LIVE_INTERVAL_MILLIS = 220L
        const val EDGE_INTERVAL_MILLIS = 200L
        /** With nothing to follow there is no hurry, and the phone stays cooler. */
        const val IDLE_EDGE_INTERVAL_MILLIS = 400L
        /** Images in a row without an object for the segmentation before the contrast is searched too. */
        const val EDGE_PATIENCE = 2
        const val AIM_INTERVAL_MILLIS = 80L
        const val SHEET_INTERVAL_MILLIS = 250L
        /** A recognized card only needs to be checked now and then. */
        const val KNOWN_SHEET_INTERVAL_MILLIS = 700L
        const val SUGGESTION_DELAY_MILLIS = 6000L
        /** Relative uncertainty of the distance from which the measurement is fixed without asking. */
        const val SURE_ERROR = .02
    }

    private val frameValidity = ArFrameValidity()
    /** The ruler in Auto shows all the edges, unless the phone cannot do it or the size comes from a card. */
    private val scanning get() = scan != null && scan.state != ArLineWorker.State.UNAVAILABLE &&
        automatic && !waitForSelection && referenceSheet == null && anchors.isEmpty()
    /** True once Auto fixed a whole object outline (all edges + area) for the ruler tool. */
    private var polygonMeasure = false
    private val areaMode get() = areaToolMode || polygonMeasure
    @Volatile var session: Session? = null
        set(value) {
            if (field !== value) {
                frameValidity.invalidate()
                latest = latest.copy(canConfirm = false)
                resetStabilityRequested = true
            }
            field = value
        }
    @Volatile private var resetStabilityRequested = false
    private var worldSession: Session? = null
    private val anchorStability = ArMeasurementStability()
    /** Outline of the object or dimension of the tank, measured again continuously while the camera moves. */
    private val live = LiveShapeTracker()
    private var livePose: Pose? = null
    /** The outline lies on the object's own surface, away from any plane tracked by ARCore. */
    private var liveRaised = false
    /** Relative uncertainty of the distance of the outline. */
    private var liveError = 0.0
    private val survey = OutlineSurvey()
    private val pending = PendingOutline()
    private val visibility = OutlineVisibility()
    /** Card or sheet that the person placed beside the object, and where it was found. */
    private var referenceSheet: ReferenceSheet? = null
    private val reference = SheetReference()
    private val sheetSearch = ArSheetSearch()
    private var sheetCheckedAt = 0L
    /** Since when the distance could not be measured. */
    private var unknownSince = 0L
    /** With a depth sensor the distance is always known, so the card is not suggested. */
    @Volatile var hasDepthSensor = false
    /** Both anchors hold a line measured from the outline of the tank, not two points of its surface. */
    private var tankLine = false
    /** How the fixed points were obtained: any of them from depth, and the farthest from the camera. */
    private var markedFromDepth = false
    private var markedDistance = 0.0
    private var markedError = 0.0
    /** Surface under the crosshair of the Pontos mode in this frame, and where it was before. */
    private var aim: Aim? = null
    private var aimCheckedAt = 0L
    private val aimHistory = AimHistory()
    /** A dimension of a tank has two ends; the ruler and the area take as many points as the person needs. */
    private val mostPoints get() = if (tankDimensions.isNotEmpty()) 2 else MeasurementPath.MOST_POINTS
    private val markedPoints get() = if (areaMode) corners.size else anchors.size
    /** Pinned points are finished: the crosshair and the lens leave the measurement clear. */
    private val aiming get() = !automatic && !polygonMeasure && !pinned && markedPoints < mostPoints
    /** Answers an action that could not be applied; the running messages would replace it too quickly. */
    private var briefNotice: String? = null
    private var briefNoticeUntil = 0L
    private var lastAnalysisTimestamp = 0L
    private val background = ArCameraBackground()
    private val selection = AtomicReference<PointF?>()
    /** When the finger came down on the button that marks the point. */
    private val mark = AtomicReference<Long?>()
    private val pin = AtomicBoolean()
    /** Kept until the person releases it, even out of sight or while the camera is lost. */
    private var pinned = false
    @Volatile var aimZoom = AimZoom.CLOSE
    /** Where the finger that drags a point is, from 0 to 1 in the view. */
    @Volatile private var dragged: PointF? = null
    /** Magnifier of this frame. */
    private var lens: ViewLens? = null
    private data class PointEdit(val index: Int, val normalized: PointF)
    private val edit = AtomicReference<PointEdit?>()
    private val anchors = mutableListOf<Anchor>()
    private val corners = mutableListOf<Pair<Double, Double>>()
    private val measuredDimensions = mutableListOf<Double>()
    private var viewportWidth = 1
    private var viewportHeight = 1
    private var notice: String? = null
    private var selectedView: PointF? = null
    /**
     * The point of the object that was touched or aimed at. It stays on the object while the camera
     * moves, so a part or a neighbour of the object does not take its place.
     */
    private var objectPlace: Point3d? = null
    /** Contour of the chosen tank; other objects are shown by their corners. */
    private var selectedTrace = emptyList<PointF>()
    private var selectionSerial = 0L
    @Volatile var selectionRadiusFraction = .015f
    @Volatile var waitForSelection = false
    @Volatile private var latest = ArMeasurementFrame()
    private var automatic = true
    /** The chosen mode; dragging a point stops [automatic] only until that measurement is used. */
    private var preferAutomatic = true
    private var lastAnalysis = 0L
    private var edgesAskedAt = 0L
    private var edgesTimestamp = 0L
    private var edgeMisses = 0
    /** Changes with every new measurement, so an answer about the previous one is ignored. */
    private var edgeRound = 0
    private val contours = ArContourSearch()
    /** Where the camera is in this frame. */
    private var sight = ArCameraView(Point3d(0.0, 0.0, 0.0), FloatArray(16), FloatArray(16), 1, 1)
    private val cameraPosition get() = sight.eye

    /** Measures the object under a touch; normalized in the actual camera View, independent of the GL buffer size. */
    fun requestSelection(x: Float, y: Float) {
        if (x in 0f..1f && y in 0f..1f) {
            latest = latest.copy(canConfirm = false)
            selection.set(PointF(x, y))
        }
    }

    /** Marks the point under the crosshair. [touchAgeMillis]: how long ago the finger came down. */
    fun requestMark(touchAgeMillis: Long) {
        latest = latest.copy(canConfirm = false)
        mark.set(SystemClock.elapsedRealtime() - touchAgeMillis.coerceAtLeast(0))
    }

    /** Keeps the measurement of the moment on the screen until [release] or [undo]. */
    fun requestPin() {
        latest = latest.copy(canConfirm = false)
        pin.set(true)
    }

    fun requestMove(index: Int, x: Float, y: Float) {
        if (x in 0f..1f && y in 0f..1f) {
            latest = latest.copy(canConfirm = false)
            edit.set(PointEdit(index,PointF(x,y)))
            dragged = PointF(x, y)
        }
    }

    /** The finger left the point that it was dragging. */
    fun endMove() {
        dragged = null
    }

    private fun forgetRequests() {
        selection.set(null)
        mark.set(null)
        pin.set(false)
    }

    /** Lets go of what is fixed or of the chosen object and goes on measuring. */
    fun release(enabled: Boolean) {
        if (!scanning || scan?.release() != true) setAutomatic(enabled)
    }

    /** Goes back to marking after the last point, with all the points kept. */
    fun resumeMarking() {
        pinned = false
        latest = latest.copy(canConfirm = false)
    }

    fun setAutomatic(enabled: Boolean) {
        clear()
        automatic = enabled
        preferAutomatic = enabled
    }

    fun undo() {
        selectedView = null
        selectedTrace = emptyList()
        edit.set(null)
        automatic = false
        pinned = false
        if (tankDimensions.isNotEmpty() && anchors.isEmpty() &&
            measuredDimensions.isNotEmpty()) {
            measuredDimensions.removeAt(measuredDimensions.lastIndex)
        } else if (areaMode && corners.size > 1) {
            corners.removeAt(corners.lastIndex)
        } else {
            anchors.removeLastOrNull()?.let { anchor ->
                try { anchor.detach() } catch (_: Exception) { }
            }
            corners.clear()
        }
        if (anchors.isEmpty()) {
            markedFromDepth = false
            markedDistance = 0.0
            markedError = 0.0
        }
        forgetRequests()
        anchorStability.reset()
        latest = ArMeasurementFrame()
        notice = null
    }

    /** The person placed this card or sheet beside the object; null stops looking for it. */
    fun setReference(sheet: ReferenceSheet?) {
        referenceSheet = sheet
        reference.reset()
        sheetSearch.reset()
        if (anchors.isEmpty()) resetStability()
    }

    fun clear() {
        selectedView = null
        objectPlace = null
        selectedTrace = emptyList()
        edit.set(null)
        anchors.forEach { anchor ->
            try { anchor.detach() } catch (_: Exception) { }
        }
        anchors.clear()
        corners.clear()
        aim = null
        unknownSince = 0L
        scan?.reset()
        aimHistory.reset()
        polygonMeasure = false
        pinned = false
        visibility.reset()
        tankLine = false
        markedFromDepth = false
        markedDistance = 0.0
        markedError = 0.0
        forgetRequests()
        latest = ArMeasurementFrame()
        notice = null
        resetStability()
    }

    private fun resetStability() {
        live.reset()
        livePose = null
        survey.reset()
        pending.reset()
        contours.reset()
        anchorStability.reset()
        edgeRound++
        edgeMisses = 0
    }

    /** Discard both confirmed and unconfirmed tank dimensions and start a new scan. */
    fun restartTankMeasurement() {
        measuredDimensions.clear()
        clear()
    }

    fun takeTankDimension(): List<Double>? {
        val length = measurement().sides.singleOrNull() ?: return null
        if (!length.isFinite() || length !in 0.02..30.0) {
            notice = "Dimensão fora do intervalo de 2 cm a 30 m. Refaça os pontos."
            return null
        }
        if (measuredDimensions.size >= tankDimensions.size) return null
        measuredDimensions += length
        clear()
        automatic = preferAutomatic
        return measuredDimensions.toList().takeIf { it.size == tankDimensions.size }
    }

    fun measurement(): ArMeasurementFrame =
        if (session != null && edit.get() == null && latest.canConfirm && frameValidity.canConfirm(SystemClock.elapsedRealtime())) latest
        else latest.copy(sides = emptyList(), total = null, area = null, scan = null, canConfirm = false)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(.04f, .08f, .1f, 1f)
        background.initialize()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        edit.set(null)
        forgetRequests()
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val arSession = session ?: return
        try {
            if (worldSession !== arSession) {
                clear()
                measuredDimensions.clear()
                frameValidity.reset()
                lastAnalysisTimestamp = 0L
                worldSession = arSession
            }
            if (resetStabilityRequested) {
                resetStability()
                resetStabilityRequested = false
            }
            arSession.setCameraTextureName(background.texture)
            arSession.setDisplayGeometry(rotation(), viewportWidth, viewportHeight)
            val frame = arSession.update()
            background.draw(frame)
            val camera = frame.camera
            val tracking = camera.trackingState == TrackingState.TRACKING
            if (!frameValidity.update(frame.timestamp, tracking, SystemClock.elapsedRealtime())) {
                forgetRequests()
                resetStability()
                showUnavailable(if (tracking) "Aguardando uma nova imagem da câmera…"
                    else "Mova devagar a câmera em um local bem iluminado até recuperar o rastreamento.")
                return
            }
            val projection = FloatArray(16).also { camera.getProjectionMatrix(it, 0, .05f, 100f) }
            val view = FloatArray(16).also { camera.getViewMatrix(it, 0) }
            sight = ArCameraView(point3d(camera.pose.translation), projection, view, viewportWidth, viewportHeight)
            if (!sight.valid) return
            val selected = selection.getAndSet(null)
            val markedAt = mark.getAndSet(null)
            val pinRequested = pin.getAndSet(false)
            if (anchors.any { it.trackingState == TrackingState.STOPPED }) {
                clear()
                notice = "A referência foi perdida. Marque os pontos novamente."
            }
            if (anchors.any { it.trackingState != TrackingState.TRACKING }) {
                resetStability()
                showUnavailable("Rastreamento dos pontos pausado. Aponte de volta para a superfície.")
                return
            }
            releaseWhenGone()
            findReference(frame)
            trackAim(frame)
            val moved = edit.getAndSet(null)
            if (moved != null) {
                moveRequested(frame,moved.index,PointF(moved.normalized.x*viewportWidth,moved.normalized.y*viewportHeight))
            } else if (pinRequested) {
                pinMeasurement()
            } else if (selected != null && (pinned || scan?.pinned == true)) {
                showBriefly("Esta medida está fixada. Toque em Soltar para medir outro objeto.")
            } else if (selected != null && scanning) {
                scan?.choose(PointF(selected.x * viewportWidth, selected.y * viewportHeight))
            } else if (selected != null && !waitForSelection) {
                showBriefly("Para escolher o objeto com um toque, use o modo Objeto.")
            } else if (selected != null) {
                clear()
                automatic = true
                selectedView = selected
                objectPlace = direction(selected.let { PointF(it.x * viewportWidth, it.y * viewportHeight) })
                    ?.let { Point3d(cameraPosition.x + it.x, cameraPosition.y + it.y, cameraPosition.z + it.z) }
                selectionSerial++
                lastAnalysis = 0L; lastAnalysisTimestamp = 0L
                detectAutomatically(frame)
            } else if (markedAt != null) {
                placePoint(markedAt)
            } else if (automatic && anchors.isEmpty() && !scanning && (!waitForSelection || selectedView != null)) {
                detectAutomatically(frame)
            }
            if (scanning) scan?.update(arSession, frame, sight, SystemClock.elapsedRealtime())
            showLens()
            updateOverlay(frame)
        } catch (_: CameraNotAvailableException) {
            showUnavailable("Câmera indisponível. Feche outros apps que usam a câmera e tente novamente.")
        } catch (_: Exception) {
            showUnavailable("A medição em AR foi interrompida. Volte e abra a ferramenta novamente.")
        }
    }

    /** The place of a point is chosen on an enlarged image, under the crosshair or beside the finger. */
    private fun showLens() {
        val finger = dragged
        lens = when {
            finger != null -> ViewLens.dragging(finger.x * viewportWidth, finger.y * viewportHeight, viewportWidth, viewportHeight)
            aiming -> ViewLens.aiming(viewportWidth, viewportHeight, aimZoom)
            else -> null
        }?.also { background.magnify(it, viewportWidth, viewportHeight) }
    }

    /** Looks for the card in one part of the image at a time, until it is found and while it stays there. */
    private fun findReference(frame: Frame) {
        val sheet = referenceSheet ?: return
        val now = SystemClock.elapsedRealtime()
        val known = reference.corners(now)
        if (now - sheetCheckedAt < (if (known == null) SHEET_INTERVAL_MILLIS else KNOWN_SHEET_INTERVAL_MILLIS)) return
        sheetCheckedAt = now
        val outlines = try {
            frame.acquireCameraImage().use { image ->
                val near = referenceInImage(frame, now)?.let { corners -> corners.sumOf { it.first } / 4 to corners.sumOf { it.second } / 4 }
                if (known != null && (near == null || near.first !in 0.0..image.width.toDouble() || near.second !in 0.0..image.height.toDouble())) return
                sheetSearch.find(image, near)
            }
        } catch (_: NotYetAvailableException) { return }
        outlines.mapNotNull { corners ->
            KnownSheet.locate(cameraPosition, toView(frame, corners).map { direction(it) ?: return@mapNotNull null }, sheet)
        }.minByOrNull { it.error }?.let { reference.observe(it, now) }
    }

    private fun referenceInImage(frame: Frame, now: Long): List<Pair<Double, Double>>? {
        return toImage(frame, referenceOutline(now)).takeIf { it.isNotEmpty() }
    }

    private fun detectAutomatically(frame: Frame) {
        followSelection()
        val now = SystemClock.elapsedRealtime()
        if (edges?.loading == true && selectedView == null) {
            notice = "Abrindo a IA que acha as bordas…"
            return
        }
        if (edges?.ready == true) {
            receiveEdges(edges, frame, now)
            if (anchors.isNotEmpty()) return
            requestEdges(edges, frame, now)
            if (edgeMisses < EDGE_PATIENCE) return
            // The contrast alone also finds shapes that are no object. It only helps where a person pointed at
            // one, or to look for the object beside the card.
            if (selectedView == null && referenceSheet == null) {
                pending.miss(now)
                live.miss(now)
                notice = "Enquadre um objeto inteiro, com as bordas visíveis."
                return
            }
        }
        if (now - lastAnalysis < LIVE_INTERVAL_MILLIS || frame.timestamp <= lastAnalysisTimestamp) return
        lastAnalysis = now
        lastAnalysisTimestamp = frame.timestamp
        try {
            val outline = frame.acquireCameraImage().use { image ->
                val target = selectedView
                val found = if (target == null) contours.main(image, referenceInImage(frame, now)) else {
                    val (x, y) = toImage(frame, listOf(PointF(target.x * viewportWidth, target.y * viewportHeight))).single()
                    contours.at(image, NormalizedPoint((x / image.width).toFloat(), (y / image.height).toFloat()),
                        selectionRadiusFraction, tankShape == null)
                } ?: return@use null
                if (target != null && tankShape != null) selectedTrace = toView(frame, found.trace)
                // The contour comes from a reduced frame; recover the edges from the full camera image.
                val plane = image.planes[0]
                val brightness = plane.buffer
                val luma = { x: Int, y: Int -> brightness.get(y * plane.rowStride + x * plane.pixelStride).toInt() and 255 }
                if (tankShape != null) return@use tankOutline(frame, found.trace) { point, outwards ->
                    ContourEdgeRefinement.refinePoint(point, outwards, image.width, image.height, found.searchRadius, luma)
                }
                DetectedOutline(toView(frame,
                    ContourEdgeRefinement.refine(OutlineCorners.simplified(found.corners), image.width, image.height, found.searchRadius, luma)))
            }
            if (outline == null) {
                selectedTrace = emptyList()
                pending.miss(now)
                live.miss(now)
                notice = if (tankShape == null) "Enquadre um objeto inteiro, com bordas visíveis e fundo contrastante."
                    else "Enquadre o tanque inteiro, visto de lado, com fundo contrastante."
                return
            }
            if (outline.tank != null) {
                measureTank(frame, outline.tank, now)
                return
            }
            measureOutline(frame, sight, outline.corners, now)
            selectedView?.let { keepPlace(sight, PointF(it.x * viewportWidth, it.y * viewportHeight)) }
        } catch (_: NotYetAvailableException) {
            rejectAutomatic("Preparando a imagem da câmera…")
        }
    }

    /** Asks for the edges of the object in this image; the answer comes a few frames later. */
    private fun requestEdges(edges: ArEdgeWorker, frame: Frame, now: Long) {
        val interval = if (edgeMisses < EDGE_PATIENCE) EDGE_INTERVAL_MILLIS else IDLE_EDGE_INTERVAL_MILLIS
        if (edges.busy || now - edgesAskedAt < interval || frame.timestamp <= edgesTimestamp) return
        val outline = visible(live.shape ?: pending.corners)
        val target = toImage(frame, listOf(edgeTarget(outline))).single()
        // The card is there to be compared with the object, not to be measured.
        if (selectedView == null && referenceInImage(frame, now)?.let { AutomaticContourGeometry.contains(it, target) } == true) {
            edgeMisses = EDGE_PATIENCE
            return
        }
        val near = toImage(frame, outline).takeIf { it.isNotEmpty() }
        val snapshot = try {
            frame.acquireCameraImage().use { ArSnapshot(frame, it, sight) }
        } catch (_: NotYetAvailableException) { return }
        edgesAskedAt = now
        edgesTimestamp = frame.timestamp
        edges.offer(ArEdgeWorker.Request(snapshot, target, near, edgeRound))
    }

    /** The camera has moved since the image was taken, so the answer is measured from where it was then. */
    private fun receiveEdges(edges: ArEdgeWorker, frame: Frame, now: Long) {
        val answer = edges.take()?.takeIf { it.request.round == edgeRound } ?: return
        if (answer.corners == null) {
            edgeMisses++
            pending.miss(now)
            live.miss(now)
            return
        }
        edgeMisses = 0
        val snapshot = answer.request.snapshot
        measureOutline(frame, snapshot.view, snapshot.toView(answer.corners), now)
        keepPlace(snapshot.view, snapshot.toView(listOf(answer.request.target)).single())
    }

    /** View points where the outline of a tank crosses the vertical and the level line through its [center]. */
    private class TankOutline(val center: PointF, val vertical: List<PointF>, val level: List<PointF>)
    private class DetectedOutline(val corners: List<PointF>, val tank: TankOutline? = null)

    private fun toView(frame: Frame, points: List<Pair<Double, Double>>): List<PointF> {
        val source = FloatArray(points.size * 2) { points[it / 2].let { (x, y) -> if (it % 2 == 0) x else y }.toFloat() }
        val output = FloatArray(source.size)
        frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS, source, Coordinates2d.VIEW, output)
        return List(points.size) { PointF(output[it * 2], output[it * 2 + 1]) }
    }

    private fun toImage(frame: Frame, points: List<PointF>): List<Pair<Double, Double>> {
        if (points.isEmpty()) return emptyList()
        val source = FloatArray(points.size * 2) { if (it % 2 == 0) points[it / 2].x else points[it / 2].y }
        val output = FloatArray(source.size)
        frame.transformCoordinates2d(Coordinates2d.VIEW, source, Coordinates2d.IMAGE_PIXELS, output)
        return List(points.size) { output[it * 2].toDouble() to output[it * 2 + 1].toDouble() }
    }

    /**
     * Tanks have curved outlines, so the ends come from the full contour instead of its corners.
     * [trace] is in image pixels; [refine] moves a point onto the edge crossed by a direction.
     */
    private fun tankOutline(
        frame: Frame, trace: List<Pair<Double, Double>>,
        refine: (Pair<Double, Double>, Pair<Double, Double>) -> Pair<Double, Double>
    ): DetectedOutline? {
        val centroid = AutomaticContourGeometry.centroid(trace) ?: return null
        val center = toView(frame, listOf(centroid)).first()
        val up = gravity(center) ?: return null
        val image = FloatArray(4)
        frame.transformCoordinates2d(Coordinates2d.VIEW, floatArrayOf(center.x, center.y, center.x + up.x, center.y + up.y),
            Coordinates2d.IMAGE_PIXELS, image)
        val x = (image[2] - image[0]).toDouble()
        val y = (image[3] - image[1]).toDouble()
        fun ends(direction: Pair<Double, Double>): List<PointF>? {
            val (a, b) = AutomaticContourGeometry.axisEndpoints(trace, direction) ?: return null
            val outwards = b.first - a.first to b.second - a.second
            return toView(frame, listOf(refine(a, -outwards.first to -outwards.second), refine(b, outwards)))
        }
        return DetectedOutline(emptyList(), TankOutline(center, ends(x to y) ?: return null, ends(-y to x) ?: return null))
    }

    /** Direction of the vertical on the screen at a view point, or null when looking straight up or down. */
    private fun gravity(at: PointF): PointF? {
        val ray = direction(at) ?: return null
        val size = sqrt(ray.x * ray.x + ray.y * ray.y + ray.z * ray.z)
        val eye = cameraPosition
        fun shifted(height: Double) = project(Point3d(eye.x + ray.x / size * 1.5,
            eye.y + ray.y / size * 1.5 + height, eye.z + ray.z / size * 1.5))
        val top = shifted(.2) ?: return null
        val bottom = shifted(-.2) ?: return null
        return PointF(top.x - bottom.x, top.y - bottom.y).takeIf { hypot(it.x, it.y) > minOf(viewportWidth, viewportHeight) * .05f }
    }

    /** Measures the current dimension of the tank from its outline and the depth along its front. */
    private fun measureTank(frame: Frame, outline: TankOutline, now: Long) {
        val diameter = measuredDimensions.firstOrNull()
        if (measuredDimensions.size >= tankDimensions.size) return
        val lying = tankShape == TankShape.HORIZONTAL
        val sphere = tankShape == TankShape.SPHERE
        val axis = if (lying) outline.level else outline.vertical
        val width = if (lying) outline.vertical else outline.level
        // Depth is reliable on the front of the tank; a sphere is only that near at its center.
        val fractions = if (sphere) listOf(.08f, .15f) else listOf(.15f, .3f, .45f, .6f)
        val front = (listOf(outline.center) + (if (sphere) axis + width else axis).flatMap { end ->
            fractions.map { PointF(outline.center.x + (end.x - outline.center.x) * it,
                outline.center.y + (end.y - outline.center.y) * it) }
        }).mapNotNull { point ->
            frame.hitTest(point.x, point.y).firstOrNull {
                it.distance in .2f..8f && it.trackable is DepthPoint && it.trackable.trackingState == TrackingState.TRACKING
            }?.let { point3d(it.hitPose.translation) }
        }
        if (front.size < TankSurvey.MIN_SAMPLES) {
            rejectAutomatic("Mova-se devagar até reconhecer a profundidade do tanque.")
            return
        }
        val eye = cameraPosition
        val (first, second) = (if (diameter == null) width else axis).map { direction(it) ?: return }
        val rays = first to second
        val ends = when {
            diameter != null -> if (lying) TankSurvey.length(eye, rays, front, diameter)
                else TankSurvey.height(eye, rays, front, diameter)
            sphere -> TankSurvey.sphereDiameter(eye, rays, front)
            lying -> TankSurvey.lyingDiameter(eye, rays, front)
            else -> TankSurvey.uprightDiameter(eye, rays, front)
        } ?: run {
            rejectAutomatic("Confira o enquadramento: o tanque precisa aparecer inteiro e visto de lado.")
            return
        }
        live.observe(ends, now)
        livePose = null
        liveRaised = false
        liveError = 0.0
        notice = null
    }

    /**
     * Places the outline on the surface of the object and updates the live measurement.
     * [seen]: where the camera was when it saw the outline at the points [screen] of the view.
     */
    private fun measureOutline(frame: Frame, seen: ArCameraView, screen: List<PointF>, now: Long) {
        val centroid = AutomaticContourGeometry.centroid(screen.map { it.x.toDouble() to it.y.toDouble() }) ?: run {
            rejectAutomatic("Enquadre uma superfície com contorno fechado e sem cruzamentos.")
            return
        }
        val eye = seen.eye
        val middle = seen.direction(PointF(centroid.first.toFloat(), centroid.second.toFloat())) ?: return
        val rays = screen.map { seen.direction(it) ?: return }
        // Outside the part already recognized the plane is only a possibility, so it comes last.
        val hits = frame.hitTest(floatPoint(eye), 0, floatPoint(middle), 0)
        val supports = hits.mapNotNull { hit ->
            val plane = hit.trackable as? Plane ?: return@mapNotNull null
            if (plane.trackingState != TrackingState.TRACKING || hit.distance !in .12f..8f) return@mapNotNull null
            plane.isPoseInPolygon(hit.hitPose) to
                SurfacePlane(point3d(hit.hitPose.translation), point3d(plane.centerPose.yAxis))
        }.sortedByDescending { it.first }.take(3).map { it.second }
        val (inside, around) = reliablePoints(frame).near(screen, seen::project)
        val placement = survey.observe(OutlineSurvey.Sighting(eye, rays, supports, inside, around,
            reference.surface(eye, middle, now)), now)
        if (placement == null) {
            // Any idea of the distance keeps the corners in place better than none; it measures nothing.
            val guess = survey.center?.let { MeshGeometry.distance(it, eye) } ?: hits.firstOrNull {
                it.distance in .12f..8f && (it.trackable is Plane || it.trackable is DepthPoint)
            }?.distance?.toDouble() ?: 1.0
            pending.observe(eye, rays, guess, now)
            val sheet = referenceSheet
            rejectAutomatic(if (sheet != null && reference.corners(now) == null) searching(sheet)
                else if (survey.center == null) "Bordas encontradas. Mova o celular uns 5 cm para os lados para medir a distância."
                else "Quase lá. Continue movendo o celular devagar para os lados.")
            return
        }
        val pose = surfacePose(placement.plane)
        val toLocal = pose.inverse()
        val local = placement.corners.map { toLocal.transformPoint(floatPoint(it)) }
        if (PointMeasurementGeometry.polygonAreaSquareMeters(local.map { it[0].toDouble() to it[2].toDouble() }) == null) {
            rejectAutomatic("Mova a câmera devagar para ver melhor a superfície do objeto.")
            return
        }
        pending.reset()
        live.observe(local.map { point3d(pose.transformPoint(floatArrayOf(it[0], 0f, it[2]))) }, now)
        livePose = pose
        liveRaised = placement.support == null
        liveError = placement.error
        notice = null
        if (live.settled && liveError <= SURE_ERROR) holdMeasurement()
    }

    private fun direction(point: PointF): Point3d? = sight.direction(point)

    private fun project(point: Point3d): PointF? = sight.project(point)

    /** A pose on the surface whose Y axis is its normal, like the poses of ARCore planes. */
    private fun surfacePose(plane: SurfacePlane): Pose {
        val n = plane.normal
        val w = 1 + n.y
        val size = sqrt(n.z * n.z + n.x * n.x + w * w)
        val rotation = if (size < 1e-3) floatArrayOf(1f, 0f, 0f, 0f)
            else floatArrayOf((n.z / size).toFloat(), 0f, (-n.x / size).toFloat(), (w / size).toFloat())
        return Pose(floatPoint(plane.point), rotation)
    }

    private fun center() = PointF(viewportWidth / 2f, viewportHeight / 2f)

    /** An object chosen by touch stays chosen while the camera moves around it, even before it is measured. */
    private fun followSelection() {
        if (selectedView == null) return
        val measured = if (tankShape != null) live.shape?.let(::middle) else null
        val place = (measured ?: objectPlace)?.let(::project) ?: return
        val x = place.x / viewportWidth
        val y = place.y / viewportHeight
        if (x in 0f..1f && y in 0f..1f) selectedView = PointF(x, y)
    }

    /** Moves the chosen point, seen [at] a point of the view, to the surface where the outline is now. */
    private fun keepPlace(seen: ArCameraView, at: PointF) {
        val outline = live.shape ?: pending.corners
        val ray = seen.direction(at) ?: return
        MeasuredSurface.through(outline)?.intersect(seen.eye, ray)?.let { objectPlace = it }
    }

    /** In Auto the object being measured is kept while the crosshair is on it. */
    private fun edgeTarget(outline: List<PointF>): PointF {
        selectedView?.let { return PointF(it.x * viewportWidth, it.y * viewportHeight) }
        val crosshair = center()
        fun pixels(point: PointF) = point.x.toDouble() to point.y.toDouble()
        val kept = AutomaticContourGeometry.contains(outline.map(::pixels), pixels(crosshair))
        return objectPlace?.takeIf { kept }?.let(::project) ?: crosshair
    }

    /** Keeps the value of the moment on the object while the camera goes on; only the numbers stop changing. */
    private fun holdMeasurement() {
        if (anchors.isNotEmpty() || !live.stable || !fixOutline()) return
        automatic = false
        selectedView = null
        selectedTrace = emptyList()
        live.reset()
        anchorStability.reset()
        notice = null
    }

    /** From here on only the person takes the measurement away. */
    private fun pinMeasurement() {
        if (scanning) {
            if (scan?.pin() != true) showBriefly("Ainda não há medidas para fixar. Mova o celular devagar para os lados.")
            return
        }
        if (automatic) holdMeasurement()
        val measured = if (areaMode) latest.area != null else latest.sides.isNotEmpty()
        if (anchors.isEmpty() || aiming && !measured) {
            showBriefly("A medida ainda está firmando. Continue apontando e toque em Fixar de novo.")
            return
        }
        pinned = true
        notice = null
    }

    /** In Auto the next object is measured as soon as the fixed one is out of sight. */
    private fun releaseWhenGone() {
        if (pinned || !polygonMeasure || !preferAutomatic || waitForSelection || tankShape != null) return
        val origin = anchors.firstOrNull()?.pose ?: return
        val points = corners.map { (x, z) ->
            project(point3d(origin.transformPoint(floatArrayOf(x.toFloat(), 0f, z.toFloat()))))?.let { it.x to it.y }
        }
        if (visibility.left(points, viewportWidth, viewportHeight, SystemClock.elapsedRealtime())) setAutomatic(true)
    }

    /** A corner that is dragged fixes the live outline, so it can be corrected. */
    private fun moveRequested(frame: Frame, index: Int, touch: PointF) {
        if (anchors.isNotEmpty() || live.shape == null) {
            movePoint(frame, index, touch)
            return
        }
        if (!fixOutline()) return
        movePoint(frame, index, touch)
        if (automatic) {
            // The new position was not on the surface: keep measuring live.
            val message = notice
            clear()
            message?.let(::showBriefly)
        } else live.reset()
    }

    /** Turns the live outline into points fixed in the environment. */
    private fun fixOutline(): Boolean {
        val outline = live.shape ?: return false
        val error = liveError
        if (outline.size == 2) {
            outline.forEach { anchors += checkNotNull(session).createAnchor(Pose.makeTranslation(floatPoint(it))) }
            tankLine = true
            outline.forEach { marked(it, fromDepth = true) }
        } else {
            val pose = livePose ?: return false
            val toLocal = pose.inverse()
            val local = outline.map { toLocal.transformPoint(floatPoint(it)) }
            anchors += checkNotNull(session).createAnchor(pose)
            corners.clear()
            corners += local.map { it[0].toDouble() to it[2].toDouble() }
            polygonMeasure = true
            outline.forEach { marked(it, fromDepth = liveRaised) }
            markedError = error
        }
        return true
    }

    private fun showBriefly(message: String) {
        briefNotice = message
        briefNoticeUntil = SystemClock.elapsedRealtime() + 2500
    }

    private fun briefMessage() = briefNotice?.takeIf { SystemClock.elapsedRealtime() < briefNoticeUntil }

    private fun searching(sheet: ReferenceSheet) =
        "Procurando: ${sheet.label.lowercase()}. Deixe a referência inteira na imagem, ao lado do objeto e na mesma altura."

    private fun rejectAutomatic(message: String) {
        live.miss(SystemClock.elapsedRealtime())
        notice = message
    }

    private fun point3d(point: FloatArray) = Point3d(point[0].toDouble(), point[1].toDouble(), point[2].toDouble())
    private fun floatPoint(point: Point3d) = floatArrayOf(point.x.toFloat(), point.y.toFloat(), point.z.toFloat())

    /** Marks what the crosshair pointed at when the finger came down; the finger never covers it. */
    private fun placePoint(touchedAt: Long) {
        if (!aiming) return
        val aimed = aim
        if (aimed == null) {
            showBriefly(when {
                areaMode && corners.isEmpty() -> "Ainda não reconheci uma superfície plana aqui. Mova o celular devagar para os lados."
                areaMode -> "Este ponto está fora da superfície do primeiro canto. Mire na mesma superfície."
                tankDimensions.isNotEmpty() -> "Sem profundidade nesse ponto. Aproxime-se e aponte para a superfície do tanque."
                else -> "Ainda não reconheci a superfície aqui. Mova o celular devagar até a mira ficar verde."
            })
            return
        }
        val position = floatPoint(aimHistory.at(touchedAt) ?: aimed.position)
        if (areaMode && corners.isNotEmpty()) {
            val local = anchors.first().pose.inverse().transformPoint(position)
            val x = local[0].toDouble()
            val z = local[2].toDouble()
            if (abs(local[1]) > .03f || hypot(x, z) > 8.0) {
                showBriefly("Escolha um canto da mesma superfície a até 8 m do primeiro ponto.")
                return
            }
            if (corners.any { hypot(x - it.first, z - it.second) < .01 }) {
                showBriefly("Marque um canto diferente, afastado pelo menos 1 cm.")
                return
            }
            corners += x to z
            marked(point3d(position), fromDepth = false) // The surface was already found with the first corner.
        } else {
            if (anchors.isNotEmpty() && distance(anchors.last().pose.translation, position) < .01) {
                showBriefly("Mire em um ponto a pelo menos 1 cm do último.")
                return
            }
            anchors += createAnchor(aimed, point3d(position))
            if (areaMode) corners += 0.0 to 0.0
            marked(point3d(position), fromDepth = aimed.plane == null)
        }
        anchorStability.reset()
        notice = null
    }

    private fun createAnchor(aimed: Aim, position: Point3d): Anchor {
        val pose = surfacePose(SurfacePlane(position, aimed.surface.normal))
        return aimed.plane?.createAnchor(pose) ?: checkNotNull(session).createAnchor(pose)
    }

    private fun marked(point: Point3d, fromDepth: Boolean) {
        markedFromDepth = markedFromDepth || fromDepth
        markedDistance = maxOf(markedDistance, MeshGeometry.distance(point, cameraPosition))
    }

    private fun movePoint(frame: Frame,index: Int,touch: PointF) {
        if (areaMode) {
            if (index !in corners.indices) return
            // All the corners share the surface of the anchor, so the new place comes from where the ray meets it.
            val origin = anchors.first().pose
            val surface = SurfacePlane(point3d(origin.translation), point3d(origin.yAxis))
            val moved = direction(touch)?.let { surface.intersect(cameraPosition, it) }
                ?.takeIf { MeshGeometry.distance(it, cameraPosition) <= 8.0 } ?: run {
                notice = "Arraste a ponta sobre a mesma superfície."; return
            }
            val local = origin.inverse().transformPoint(floatPoint(moved))
            corners[index] = local[0].toDouble() to local[2].toDouble()
        } else {
            if (index !in anchors.indices) return
            val replacement = (if (tankLine) dragTankEnd(index, touch) else surfaceAt(frame, touch)?.let {
                marked(it.position, it.plane == null)
                createAnchor(it, it.position)
            }) ?: run {
                notice = "A câmera ainda não reconheceu a superfície nessa posição."; return
            }
            anchors[index].detach()
            anchors[index] = replacement
        }
        automatic = false
        selectedView = null
        selectedTrace = emptyList()
        anchorStability.reset()
        notice = if (polygonMeasure) null else "Medida ajustada. As pontas continuam fixas no ambiente."
    }

    /** The ends of a tank line are not on its surface, so they move in front of the camera instead. */
    private fun dragTankEnd(index: Int, touch: PointF): Anchor? {
        if (anchors.size != 2) return null
        val fixed = point3d(anchors[1 - index].pose.translation)
        val moved = direction(touch)?.let {
            TankSurvey.drag(cameraPosition, it, fixed, point3d(anchors[index].pose.translation))
        } ?: return null
        return checkNotNull(session).createAnchor(Pose.makeTranslation(floatPoint(moved)))
    }

    /** Surface under a point of the view; [plane] is the tracked plane it belongs to, if any. */
    private class Aim(val position: Point3d, val surface: SurfacePlane, val plane: Plane?)

    /** Follows the surface under the crosshair, as in a tape measure, before anything is marked. */
    private fun trackAim(frame: Frame) {
        if (!aiming) {
            aim = null
            return
        }
        val now = SystemClock.elapsedRealtime()
        val at = center()
        val known = aim
        aim = if (known == null || now - aimCheckedAt >= AIM_INTERVAL_MILLIS) {
            aimCheckedAt = now
            if (areaMode && corners.isNotEmpty()) nextCorner(frame, at) else surfaceAt(frame, at)
        } else direction(at)?.let { known.surface.intersect(cameraPosition, it) }?.let { Aim(it, known.surface, known.plane) }
        aim?.let { aimHistory.add(it.position, MeshGeometry.distance(it.position, cameraPosition), now) }
    }

    /** All the corners of an area lie on the surface of the first one. */
    private fun nextCorner(frame: Frame, at: PointF): Aim? {
        val origin = anchors.first().pose
        val surface = SurfacePlane(point3d(origin.translation), point3d(origin.yAxis))
        val ray = direction(at) ?: return null
        return AimSurface.on(surface, cameraPosition, ray, reliablePoints(frame).toward(looks(at)))?.let { Aim(it, surface, null) }
    }

    private fun surfaceAt(frame: Frame, at: PointF): Aim? {
        val ray = direction(at) ?: return null
        val hits = frame.hitTest(at.x, at.y).filter {
            it.distance in .12f..8f && it.trackable.trackingState == TrackingState.TRACKING
        }
        val depth = hits.firstOrNull { it.trackable is DepthPoint }
        // The walls of a tank are curved, so no plane describes them.
        if (tankDimensions.isNotEmpty()) return depth?.let {
            val position = point3d(it.hitPose.translation)
            Aim(position, SurfacePlane(position, ray), null)
        }
        val planes = hits.filter { (it.trackable as? Plane)?.isPoseInPolygon(it.hitPose) == true }.take(3)
        val supports = planes.map { SurfacePlane(point3d(it.hitPose.translation), point3d((it.trackable as Plane).centerPose.yAxis)) }
        val found = AimSurface.locate(cameraPosition, ray, supports, depth?.distance?.toDouble(),
            reliablePoints(frame).toward(looks(at)),
            reference.surface(cameraPosition, ray, SystemClock.elapsedRealtime())) ?: return null
        return Aim(found.position, found.surface, found.support?.let { planes[it].trackable as Plane })
    }

    /** Points of the view around [at] where the depth is read. */
    private fun looks(at: PointF): List<PointF> {
        val scale = sight.scale
        return AimSurface.looks.map { (x, y) -> PointF(at.x + x.toFloat() * scale, at.y + y.toFloat() * scale) }
    }

    private fun reliablePoints(frame: Frame) = ArReliablePoints(frame, sight.eye, sight.forward, sight::direction)

    private fun referenceOutline(now: Long): List<PointF> {
        val corners = reference.corners(now)?.map(::project) ?: return emptyList()
        return if (corners.any { it == null }) emptyList() else corners.filterNotNull()
    }

    private fun updateOverlay(frame: Frame) {
        if (scanning) {
            publishScan()
            return
        }
        val outline = if (anchors.isEmpty()) live.shape else null
        if (outline != null) {
            publishLive(outline)
            return
        }
        val area = if (areaMode) PointMeasurementGeometry.polygonAreaSquareMeters(corners) else null
        val worldPoints = if (areaMode && corners.isNotEmpty()) {
            val origin = anchors.first().pose
            corners.map { (x, z) -> origin.transformPoint(floatArrayOf(x.toFloat(), 0f, z.toFloat())) }
        } else anchors.map { it.pose.translation }
        val sides = if (areaMode) {
            val count = if (area == null) (corners.size - 1).coerceAtLeast(0) else corners.size
            List(count) { index ->
                val a = corners[index]
                val b = corners[(index + 1) % corners.size]
                hypot(a.first - b.first, a.second - b.second)
            }
        } else MeasurementPath.stretches(worldPoints.map(::point3d))
        val total = if (!areaMode && sides.size > 1) sides.sum() else null

        val hasMeasurement = if (areaMode) area != null else sides.isNotEmpty()
        if (hasMeasurement) anchorStability.observe(worldPoints.map(::point3d), areaMode,
            frame.timestamp, SystemClock.elapsedRealtime())
        else anchorStability.reset()
        val canConfirm = hasMeasurement && anchorStability.stable && frameValidity.canConfirm(SystemClock.elapsedRealtime())
        val now = SystemClock.elapsedRealtime()
        if (anchors.isNotEmpty() || !automatic && aim != null) unknownSince = 0L
        else if (unknownSince == 0L && (!automatic || pending.corners.isNotEmpty())) unknownSince = now
        val sheet = referenceSheet
        val dimensionIndex = measuredDimensions.size
        val dimension = tankDimensions.getOrNull(dimensionIndex)
        val aimed = if (aiming && aim != null) aimHistory.at(SystemClock.elapsedRealtime()) else null
        val message = briefMessage() ?: if (hasMeasurement && !canConfirm) "Conferindo estabilidade da medida (${anchorStability.count}/3)…"
            else notice ?: when {
            dimension != null && sides.isNotEmpty() -> "Confira os dois extremos e confirme a medida."
            dimension != null && worldPoints.isEmpty() && automatic -> "Enquadre o tanque inteiro para detectar ${dimension.lowercase()}."
            dimension != null && worldPoints.isEmpty() -> "Mire no primeiro extremo de ${dimension.lowercase()} e toque em Marcar."
            dimension != null -> "Mire no extremo oposto, no mesmo eixo, e toque em Marcar."
            pinned && !polygonMeasure -> "Medida fixada. Soltar volta a marcar pontos; o X começa outra medida."
            pinned -> "Medida fixada. Pode mover a câmera à vontade. Toque em Soltar para medir de novo."
            tankShape == null && !automatic && !polygonMeasure && markedPoints >= mostPoints ->
                "Limite de $mostPoints pontos. Salve a medida ou toque em Voltar."
            area != null && polygonMeasure -> "Medida pronta. Toque em Fixar para ela não sair da tela, ou no X para medir outro objeto."
            area != null -> "Área fechada. Marque mais cantos, na ordem, ou toque em Salvar. Fixar tira a mira da frente."
            areaMode && corners.size >= 3 -> "O contorno ainda não fecha. Continue marcando os cantos, na ordem, ou toque em Voltar."
            automatic && selectedView != null -> "Procurando as bordas do objeto escolhido…"
            automatic -> if (waitForSelection) "Toque no objeto que deseja medir."
                else "Aponte para o objeto. As linhas e os centímetros aparecem nas bordas, sem tocar."
            sides.isNotEmpty() && !areaMode -> "Marque mais pontos para somar os trechos, ou toque em Salvar. Fixar tira a mira da frente."
            aimed == null && sheet != null && reference.corners(now) == null -> searching(sheet)
            aimed == null -> "Mova o celular devagar até a mira ficar verde."
            areaMode -> "Mire em cada canto, em sequência, e toque em Marcar."
            worldPoints.isEmpty() -> "Mire no início da medida e toque em Marcar."
            else -> "Mire no fim: a medida aparece ao vivo. Toque em Marcar para fixar."
        }
        val waiting = if (anchors.isEmpty() && automatic) visible(pending.corners) else emptyList()
        val highlighted = if (selectedView == null) emptyList() else if (anchors.isEmpty()) waiting.ifEmpty { selectedTrace }
            else worldPoints.map { project(point3d(it)) }.let { projected ->
                    if (projected.any { it == null }) emptyList() else projected.filterNotNull()
                }
        val aimLength = aimed?.let { target -> worldPoints.lastOrNull()?.let { distance(it, floatPoint(target)) } }
        latest = ArMeasurementFrame(worldPoints.map { project(point3d(it)) }, sides, area,
            message, dimensionIndex, automatic, canConfirm, viewportWidth, viewportHeight, highlighted, selectionSerial,
            pendingOutline = waiting,
            pinned = pinned,
            referenceOutline = referenceOutline(now),
            suggestReference = tankShape == null && sheet == null && !hasDepthSensor && unknownSince != 0L &&
                now - unknownSince >= SUGGESTION_DELAY_MILLIS,
            away = if (aiming) aimed?.let { MeshGeometry.distance(it, cameraPosition) } else distanceTo(worldPoints.map(::point3d)),
            aim = if (aiming) center() else null, aimOnSurface = aimed != null,
            lens = lens,
            aimLength = aimLength, total = total,
            aimTotal = if (areaMode || sides.isEmpty()) null else aimLength?.let { sides.sum() + it },
            margin = (total ?: sides.maxOrNull())?.let {
                MeasurementMargin.length(it, markedDistance, 0.0, markedFromDepth, markedError, if (total == null) 1 else sides.size)
            },
            areaMargin = area?.let { MeasurementMargin.area(it, markedDistance, 0.0, markedFromDepth, markedError) })
        publish(latest)
    }

    private fun middle(points: List<Point3d>) =
        Point3d(points.sumOf { it.x } / points.size, points.sumOf { it.y } / points.size, points.sumOf { it.z } / points.size)

    private fun distanceTo(points: List<Point3d>): Double? =
        if (points.isEmpty()) null else MeshGeometry.distance(middle(points), cameraPosition)

    /** Where the [points] are in the view, or nothing when any of them is behind the camera. */
    private fun visible(points: List<Point3d>): List<PointF> =
        points.map { project(it) ?: return emptyList() }

    private fun publishScan() {
        val edges = scan ?: return
        val now = SystemClock.elapsedRealtime()
        if (edges.missedTouch()) showBriefly("Não consegui separar esse objeto. Toque de novo, bem no meio dele.")
        val scene = edges.scene(sight)
        val measured = scene?.lines.orEmpty().isNotEmpty()
        if (measured || scene == null || scene.hints.isEmpty()) unknownSince = 0L else if (unknownSince == 0L) unknownSince = now
        val message = briefMessage() ?: when {
            edges.state == ArLineWorker.State.LOADING -> "Abrindo a IA que acha as bordas…"
            edges.pinned -> "Medidas fixadas. Pode mover a câmera à vontade. Toque em Soltar para continuar medindo."
            edges.choosing -> "Separando o objeto que você tocou…"
            scene == null || scene.lines.isEmpty() && scene.hints.isEmpty() ->
                if (edges.focused) "Aponte de volta para o objeto ou toque no X para ver todas as bordas."
                else "Aponte para o objeto ou para o piso, em um lugar claro."
            !measured -> "Bordas encontradas, ainda sem tamanho. Mova o celular devagar, uns 5 cm para os lados, para medir."
            edges.focused -> "Medindo só este objeto. Toque no X para ver todas as bordas de novo."
            else -> "Mire em uma borda para ler a medida aqui, ou toque no objeto para medir só ele."
        }
        val ready = scene != null && (scene.aimed != null || scene.sizes.isNotEmpty())
        latest = ArMeasurementFrame(message = message, automatic = automatic,
            canConfirm = ready && frameValidity.canConfirm(now), viewportWidth = viewportWidth, viewportHeight = viewportHeight,
            live = true, pinned = edges.pinned, away = scene?.away, scan = scene,
            suggestReference = !hasDepthSensor && unknownSince != 0L && now - unknownSince >= SUGGESTION_DELAY_MILLIS)
        publish(latest)
    }

    /** The outline lives in world coordinates, so the lines stay on the object between analyses. */
    private fun publishLive(outline: List<Point3d>) {
        unknownSince = 0L
        val area = livePose?.inverse()?.let { toLocal ->
            PointMeasurementGeometry.polygonAreaSquareMeters(outline.map {
                val local = toLocal.transformPoint(floatPoint(it))
                local[0].toDouble() to local[2].toDouble()
            })
        }
        val line = outline.size == 2
        val sides = List(if (line) 1 else outline.size) { index ->
            distance(floatPoint(outline[index]), floatPoint(outline[(index + 1) % outline.size]))
        }
        val away = outline.map { MeshGeometry.distance(it, cameraPosition) }.average()
        val fromDepth = liveRaised || tankShape != null
        val points = outline.map(::project)
        val canConfirm = (line || area != null) && live.stable && frameValidity.canConfirm(SystemClock.elapsedRealtime())
        val warning = briefMessage()
        val dimension = tankDimensions.getOrNull(measuredDimensions.size)?.lowercase()
        val message = warning ?: if (dimension != null) {
            if (canConfirm) "Medindo $dimension ao vivo. Toque em Confirmar para usar esta medida."
            else "Medindo $dimension ao vivo. Continue apontando para o tanque para firmar a medida."
        } else if (liveError > SURE_ERROR) "Quase lá. Mova o celular mais um pouco para os lados para fixar a medida."
            else "Firmando a medida. Continue apontando para o objeto."
        // Until the readings agree there are only corners and lines; a value that jumps helps nobody.
        val shown = live.confirmed || dimension != null
        val highlighted = if (selectedView == null || points.any { it == null }) emptyList() else points.filterNotNull()
        latest = ArMeasurementFrame(points, if (shown) sides else emptyList(), area.takeIf { shown }, message, measuredDimensions.size, automatic, canConfirm,
            viewportWidth, viewportHeight, highlighted, selectionSerial, live = true,
            pendingOutline = if (shown || points.any { it == null }) emptyList() else points.filterNotNull(),
            referenceOutline = referenceOutline(SystemClock.elapsedRealtime()), away = distanceTo(outline), lens = lens,
            margin = sides.maxOrNull()?.takeIf { shown }?.let { MeasurementMargin.length(it, away, live.spread, fromDepth, liveError) },
            areaMargin = area?.takeIf { shown }?.let { MeasurementMargin.area(it, away, live.spread, fromDepth, liveError) })
        publish(latest)
    }

    private fun showUnavailable(message: String) {
        edit.set(null)
        frameValidity.invalidate()
        resetStability()
        // The values of a pinned measurement stay readable while the place of its points is unknown.
        latest = if (pinned || scan?.pinned == true) latest.copy(points = latest.points.map { null }, message = message, canConfirm = false,
                selectionOutline = emptyList(), referenceOutline = emptyList(), away = null, lens = null, scan = null)
            else ArMeasurementFrame(message = message, dimensionIndex = measuredDimensions.size, automatic = automatic)
        publish(latest)
    }

    private fun distance(a: FloatArray, b: FloatArray): Double {
        val x = a[0].toDouble() - b[0]
        val y = a[1].toDouble() - b[1]
        val z = a[2].toDouble() - b[2]
        return sqrt(x * x + y * y + z * z)
    }
}
