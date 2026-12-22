package br.com.medidor.app.ui

import android.graphics.PointF
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import br.com.medidor.app.domain.AimHistory
import br.com.medidor.app.domain.ArFrameValidity
import br.com.medidor.app.domain.ArMeasurementChecks
import br.com.medidor.app.domain.ArMeasurementStability
import br.com.medidor.app.domain.AutomaticContourGeometry
import br.com.medidor.app.domain.ContourEdgeRefinement
import br.com.medidor.app.domain.ContourPixel
import br.com.medidor.app.domain.LiveShapeTracker
import br.com.medidor.app.domain.MeasuredSurface
import br.com.medidor.app.domain.MeshGeometry
import br.com.medidor.app.domain.PlanarContourResult
import br.com.medidor.app.domain.Point3d
import br.com.medidor.app.domain.PointMeasurementGeometry
import br.com.medidor.app.domain.SurfacePlane
import br.com.medidor.app.domain.ObjectOutline
import br.com.medidor.app.domain.ObjectSelectionGeometry
import br.com.medidor.app.domain.NormalizedPoint
import br.com.medidor.app.domain.TankShape
import br.com.medidor.app.domain.TankSurvey
import br.com.medidor.app.vision.VisualBoundaryDetector
import com.google.ar.core.Coordinates2d
import com.google.ar.core.HitResult
import com.google.ar.core.exceptions.NotYetAvailableException
import com.google.ar.core.Anchor
import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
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
    /** The outline follows the camera; nothing was fixed in the environment. */
    val live: Boolean = false,
    /** Crosshair of the Pontos mode and the distance from the last point to it. */
    val aim: PointF? = null,
    val aimOnSurface: Boolean = false,
    val aimLength: Double? = null
)

internal class ArMeasurementRenderer(
    private val rotation: () -> Int,
    private val areaToolMode: Boolean,
    private val tankShape: TankShape?,
    private val tankDimensions: List<String>,
    private val publish: (ArMeasurementFrame) -> Unit
) : GLSurfaceView.Renderer {
    private companion object {
        const val LIVE_INTERVAL_MILLIS = 220L
        const val MAX_DEPTH_SAMPLES = 20
    }

    private val frameValidity = ArFrameValidity()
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
    private var livePlane: Plane? = null
    private var livePose: Pose? = null
    /** The outline lies on the object's own surface, away from any plane tracked by ARCore. */
    private var liveRaised = false
    /** Both anchors hold a line measured from the outline of the tank, not two points of its surface. */
    private var tankLine = false
    /** Surface under the crosshair of the Pontos mode in this frame, and where it was before. */
    private var aimHit: HitResult? = null
    private val aimHistory = AimHistory()
    private val aiming get() = !automatic && !polygonMeasure &&
        (if (areaMode) corners.size < 12 else anchors.size < 2)
    /** Answers a drag that could not be applied; live messages would replace it too quickly. */
    private var dragNotice: String? = null
    private var dragNoticeUntil = 0L
    private var lastAnalysisTimestamp = 0L
    private val background = ArCameraBackground()
    private data class PointTap(val normalized: PointF, val selectObject: Boolean, val touchedAt: Long)
    private val tap = AtomicReference<PointTap?>()
    private data class PointEdit(val index: Int, val normalized: PointF)
    private val edit = AtomicReference<PointEdit?>()
    private val anchors = mutableListOf<Anchor>()
    private val corners = mutableListOf<Pair<Double, Double>>()
    private val measuredDimensions = mutableListOf<Double>()
    private var areaPlane: Plane? = null
    private var viewportWidth = 1
    private var viewportHeight = 1
    private var notice: String? = null
    private var selectedView: PointF? = null
    private var selectedTrace = emptyList<PointF>()
    private var selectionSerial = 0L
    @Volatile var selectionRadiusFraction = .015f
    @Volatile var waitForSelection = false
    @Volatile private var latest = ArMeasurementFrame()
    private var automatic = true
    /** The chosen mode; dragging a point stops [automatic] only until that measurement is used. */
    private var preferAutomatic = true
    private var lastAnalysis = 0L
    private var pendingBoundary: PlanarContourResult? = null
    private var cameraPosition = Point3d(0.0, 0.0, 0.0)
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val projectionView = FloatArray(16)
    private val inverseProjectionView = FloatArray(16)
    private val clipPoint = FloatArray(4)
    private val worldPoint = floatArrayOf(0f, 0f, 0f, 1f)

    /**
     * Coordinates are normalized in the actual camera View, independent of the GL buffer size.
     * [touchAgeMillis]: how long ago the finger came down.
     */
    fun requestPoint(x: Float, y: Float, selectObject: Boolean = false, touchAgeMillis: Long = 0) {
        if (x in 0f..1f && y in 0f..1f) {
            latest = latest.copy(canConfirm = false)
            tap.set(PointTap(PointF(x,y),selectObject,SystemClock.elapsedRealtime()-touchAgeMillis.coerceAtLeast(0)))
        }
    }
    fun requestMove(index: Int, x: Float, y: Float) {
        if (x in 0f..1f && y in 0f..1f) {
            latest = latest.copy(canConfirm = false)
            edit.set(PointEdit(index,PointF(x,y)))
        }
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
            areaPlane = null
        }
        tap.set(null)
        anchorStability.reset()
        latest = ArMeasurementFrame()
        notice = null
    }

    fun clear() {
        selectedView = null
        selectedTrace = emptyList()
        edit.set(null)
        anchors.forEach { anchor ->
            try { anchor.detach() } catch (_: Exception) { }
        }
        anchors.clear()
        corners.clear()
        areaPlane = null
        aimHit = null
        aimHistory.reset()
        polygonMeasure = false
        tankLine = false
        tap.set(null)
        latest = ArMeasurementFrame()
        notice = null
        resetStability()
    }

    private fun resetStability() {
        live.reset()
        livePlane = null
        livePose = null
        pendingBoundary = null
        anchorStability.reset()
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
        else latest.copy(sides = emptyList(), area = null, canConfirm = false)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(.04f, .08f, .1f, 1f)
        background.initialize()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        edit.set(null)
        tap.set(null)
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
                tap.set(null)
                resetStability()
                showUnavailable(if (tracking) "Aguardando uma nova imagem da câmera…"
                    else "Mova devagar a câmera em um local bem iluminado até recuperar o rastreamento.")
                return
            }
            cameraPosition = point3d(camera.pose.translation)
            camera.getProjectionMatrix(projection, 0, .05f, 100f)
            camera.getViewMatrix(view, 0)
            Matrix.multiplyMM(projectionView, 0, projection, 0, view, 0)
            val requested = tap.getAndSet(null)
            val touch = requested?.normalized?.let { PointF(it.x*viewportWidth,it.y*viewportHeight) }
            if (anchors.any { it.trackingState == TrackingState.STOPPED }) {
                clear()
                notice = "A referência foi perdida. Marque os pontos novamente."
            }
            if (anchors.any { it.trackingState != TrackingState.TRACKING }) {
                resetStability()
                showUnavailable("Rastreamento dos pontos pausado. Aponte de volta para a superfície.")
                return
            }
            trackAim(frame)
            val moved = edit.getAndSet(null)
            if (moved != null) {
                moveRequested(frame,moved.index,PointF(moved.normalized.x*viewportWidth,moved.normalized.y*viewportHeight))
            } else if (requested != null && touch != null) {
                if (automatic || requested.selectObject) {
                    clear()
                    automatic = true
                    selectedView = PointF(touch.x/viewportWidth,touch.y/viewportHeight)
                    selectionSerial++
                    lastAnalysis = 0L; lastAnalysisTimestamp = 0L
                    detectAutomatically(frame)
                } else placePoint(requested.touchedAt)
            } else if (automatic && anchors.isEmpty() && (!waitForSelection || selectedView != null)) {
                detectAutomatically(frame)
            }
            updateOverlay(frame)
        } catch (_: CameraNotAvailableException) {
            showUnavailable("Câmera indisponível. Feche outros apps que usam a câmera e tente novamente.")
        } catch (_: Exception) {
            showUnavailable("A medição em AR foi interrompida. Volte e abra a ferramenta novamente.")
        }
    }

    private fun detectAutomatically(frame: Frame) {
        followSelection()
        val now = SystemClock.elapsedRealtime()
        if (now - lastAnalysis < LIVE_INTERVAL_MILLIS || frame.timestamp <= lastAnalysisTimestamp) return
        lastAnalysis = now
        lastAnalysisTimestamp = frame.timestamp
        try {
            val outline = frame.acquireCameraImage().use { image ->
                val sampled = ArCameraImageSampler.sample(image)
                val target = selectedView
                val found = if (target == null) VisualBoundaryDetector.find(sampled.pixels, sampled.width, sampled.height, pendingBoundary)
                else {
                    val raw = FloatArray(2)
                    frame.transformCoordinates2d(Coordinates2d.VIEW,
                        floatArrayOf(target.x*viewportWidth,target.y*viewportHeight),Coordinates2d.IMAGE_PIXELS,raw)
                    val nx = raw[0]/image.width; val ny = raw[1]/image.height
                    val boundaries = VisualBoundaryDetector.findAll(sampled.pixels,sampled.width,sampled.height)
                        .filter { it.corners.size >= 3 }
                    if (nx !in 0f..1f || ny !in 0f..1f) null else {
                        fun normalized(p: ContourPixel) = NormalizedPoint(
                            ((p.x+.5f)/sampled.width).coerceIn(0f,1f),((p.y+.5f)/sampled.height).coerceIn(0f,1f))
                        val outlines = boundaries.map { boundary ->
                            ObjectOutline(boundary.corners.map(::normalized),boundary.trace.map(::normalized))
                        }
                        val chosen = ObjectSelectionGeometry.hits(outlines,NormalizedPoint(nx,ny),sampled.width,sampled.height,
                            (selectionRadiusFraction * maxOf(sampled.width,sampled.height)).toDouble(),tankShape == null).firstOrNull()
                        chosen?.let { boundaries[outlines.indexOf(it)] }
                    }
                } ?: return@use null
                if (target != null) {
                    val input = FloatArray(found.trace.size*2)
                    found.trace.forEachIndexed { index,p ->
                        input[index*2] = (p.x+.5f)*image.width/sampled.width
                        input[index*2+1] = (p.y+.5f)*image.height/sampled.height
                    }
                    val output = FloatArray(input.size)
                    frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS,input,Coordinates2d.VIEW,output)
                    selectedTrace = List(found.trace.size) { PointF(output[it*2],output[it*2+1]) }
                }
                pendingBoundary = found.region
                // The contour comes from a 192 px frame; recover the edges from the full camera image.
                val plane = image.planes[0]
                val brightness = plane.buffer
                val radius = ContourEdgeRefinement.searchRadius(image.width, sampled.width)
                val luma = { x: Int, y: Int -> brightness.get(y * plane.rowStride + x * plane.pixelStride).toInt() and 255 }
                fun fullSize(points: List<ContourPixel>) = points.map {
                    (it.x + .5) * image.width / sampled.width to (it.y + .5) * image.height / sampled.height
                }
                if (tankShape != null) return@use tankOutline(frame, fullSize(found.trace)) { point, outwards ->
                    ContourEdgeRefinement.refinePoint(point, outwards, image.width, image.height, radius, luma)
                }
                DetectedOutline(toView(frame,
                    ContourEdgeRefinement.refine(fullSize(found.corners), image.width, image.height, radius, luma)))
            }
            if (outline == null) {
                selectedTrace = emptyList()
                live.miss(now)
                notice = if (tankShape == null) "Enquadre um objeto inteiro, com bordas visíveis e fundo contrastante."
                    else "Enquadre o tanque inteiro, visto de lado, com fundo contrastante."
                return
            }
            if (outline.tank != null) {
                measureTank(frame, outline.tank, now)
                return
            }
            val centroid = AutomaticContourGeometry.centroid(outline.corners.map { it.x.toDouble() to it.y.toDouble() }) ?: run {
                rejectAutomatic("Enquadre uma superfície com contorno fechado e sem cruzamentos.")
                return
            }
            measureOutline(frame, outline.corners, PointF(centroid.first.toFloat(), centroid.second.toFloat()), now)
        } catch (_: NotYetAvailableException) {
            rejectAutomatic("Preparando a imagem da câmera…")
        }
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
        fun shifted(height: Double) = project(floatPoint(Point3d(eye.x + ray.x / size * 1.5,
            eye.y + ray.y / size * 1.5 + height, eye.z + ray.z / size * 1.5)))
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
        livePlane = null
        livePose = null
        liveRaised = false
        notice = null
    }

    /** Places the outline on the surface of the object and updates the live measurement. */
    private fun measureOutline(frame: Frame, screen: List<PointF>, center: PointF, now: Long) {
        fun hits(point: PointF) = frame.hitTest(point.x, point.y).filter {
            it.distance in .2f..8f && it.trackable.trackingState == TrackingState.TRACKING
        }
        val planeHit = hits(center).firstOrNull { (it.trackable as? Plane)?.isPoseInPolygon(it.hitPose) == true }
        val plane = (planeHit?.trackable as? Plane)?.let(::rootPlane)
        val support = planeHit?.let {
            SurfacePlane(point3d(it.hitPose.translation), point3d((it.trackable as Plane).centerPose.yAxis))
        }
        fun scaled(vararg fractions: Float) = fractions.flatMap { fraction ->
            screen.map { PointF(center.x + (it.x - center.x) * fraction, center.y + (it.y - center.y) * fraction) }
        }
        fun depthAt(points: List<PointF>): List<Point3d> {
            val step = (points.size + MAX_DEPTH_SAMPLES - 1) / MAX_DEPTH_SAMPLES
            return points.filterIndexed { index, _ -> index % step == 0 }
                .filter { it.x in 0f..viewportWidth.toFloat() && it.y in 0f..viewportHeight.toFloat() }
                .mapNotNull { point ->
                    hits(point).firstOrNull { it.trackable is DepthPoint }?.let { point3d(it.hitPose.translation) }
                }
        }
        val eye = cameraPosition
        val surface = MeasuredSurface.find(depthAt(listOf(center) + scaled(.35f, .6f, .8f)), eye, support,
            around = depthAt(scaled(1.3f, 1.6f))) ?: run {
            rejectAutomatic("Contorno visível. Mova devagar a câmera para reconhecer a superfície.")
            return
        }
        val positions = screen.map { point ->
            val position = if (surface.raised) direction(point)?.let { surface.plane.intersect(eye, it) }
                ?.takeIf { MeshGeometry.distance(it, eye) in .2..8.0 }
            else hits(point).firstOrNull {
                val candidate = it.trackable as? Plane
                candidate != null && rootPlane(candidate) == plane && candidate.isPoseInPolygon(it.hitPose)
            }?.let { point3d(it.hitPose.translation) }
            position ?: run {
                rejectAutomatic("Aguarde o reconhecimento de toda a superfície do contorno.")
                return
            }
        }
        val pose = if (surface.raised) surfacePose(surface.plane) else checkNotNull(planeHit).hitPose
        val toLocal = pose.inverse()
        val local = positions.map { toLocal.transformPoint(floatPoint(it)) }
        if (PointMeasurementGeometry.polygonAreaSquareMeters(local.map { it[0].toDouble() to it[2].toDouble() }) == null) {
            rejectAutomatic("Mova a câmera devagar para ver melhor a superfície do objeto.")
            return
        }
        live.observe(local.map { point3d(pose.transformPoint(floatArrayOf(it[0], 0f, it[2]))) }, now)
        livePlane = plane
        livePose = pose
        liveRaised = surface.raised
        notice = null
    }

    /** World direction of the camera ray through a point of the view. */
    private fun direction(point: PointF): Point3d? {
        if (!Matrix.invertM(inverseProjectionView, 0, projectionView, 0)) return null
        val x = point.x / viewportWidth * 2 - 1
        val y = 1 - point.y / viewportHeight * 2
        fun world(depth: Float): Point3d? {
            val output = FloatArray(4)
            Matrix.multiplyMV(output, 0, inverseProjectionView, 0, floatArrayOf(x, y, depth, 1f), 0)
            if (abs(output[3]) < 1e-9f) return null
            return Point3d((output[0] / output[3]).toDouble(), (output[1] / output[3]).toDouble(), (output[2] / output[3]).toDouble())
        }
        val near = world(-1f) ?: return null
        val far = world(.9f) ?: return null
        return Point3d(far.x - near.x, far.y - near.y, far.z - near.z)
    }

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

    /** An object chosen by touch stays chosen while the camera moves around it. */
    private fun followSelection() {
        if (selectedView == null) return
        val outline = live.shape ?: return
        val center = project(floatArrayOf(outline.map { it.x }.average().toFloat(),
            outline.map { it.y }.average().toFloat(), outline.map { it.z }.average().toFloat())) ?: return
        val x = center.x / viewportWidth
        val y = center.y / viewportHeight
        if (x in 0f..1f && y in 0f..1f) selectedView = PointF(x, y)
    }

    /** Dragging a corner is the only action that fixes the live outline, so it can be corrected. */
    private fun moveRequested(frame: Frame, index: Int, touch: PointF) {
        val outline = live.shape
        if (anchors.isNotEmpty() || outline == null) {
            movePoint(frame, index, touch)
            return
        }
        if (outline.size == 2) {
            outline.forEach { anchors += checkNotNull(session).createAnchor(Pose.makeTranslation(floatPoint(it))) }
            tankLine = true
        } else {
            val pose = livePose ?: return
            if (liveRaised) {
                showDragNotice("Objeto elevado: o ajuste por arraste não está disponível. A medida continua ao vivo.")
                return
            }
            val toLocal = pose.inverse()
            val local = outline.map { toLocal.transformPoint(floatPoint(it)) }
            anchors += checkNotNull(session).createAnchor(pose)
            areaPlane = livePlane
            corners.clear()
            corners += local.map { it[0].toDouble() to it[2].toDouble() }
            polygonMeasure = true
        }
        movePoint(frame, index, touch)
        if (automatic) {
            // The new position was not on the surface: keep measuring live.
            val message = notice
            clear()
            message?.let(::showDragNotice)
        } else live.reset()
    }

    private fun showDragNotice(message: String) {
        dragNotice = message
        dragNoticeUntil = SystemClock.elapsedRealtime() + 2500
    }

    private fun rejectAutomatic(message: String) {
        live.miss(SystemClock.elapsedRealtime())
        notice = message
    }

    private fun point3d(point: FloatArray) = Point3d(point[0].toDouble(), point[1].toDouble(), point[2].toDouble())
    private fun floatPoint(point: Point3d) = floatArrayOf(point.x.toFloat(), point.y.toFloat(), point.z.toFloat())

    /** Marks what the crosshair pointed at when the finger came down; the finger never covers it. */
    private fun placePoint(touchedAt: Long) {
        if (!aiming) return
        val hit = aimHit
        if (hit == null) {
            notice = when {
                areaMode && areaPlane == null -> "Mova a câmera para detectar uma superfície plana."
                areaMode -> "Marque todos os cantos na mesma superfície."
                tankDimensions.isNotEmpty() -> "Sem profundidade nesse ponto. Aproxime-se e aponte para a superfície do tanque."
                else -> "Mova a câmera até detectar a superfície e toque novamente."
            }
            return
        }
        val position = aimHistory.at(touchedAt)?.let(::floatPoint) ?: hit.hitPose.translation
        if (areaMode && areaPlane != null) {
            val local = anchors.first().pose.inverse().transformPoint(position)
            val x = local[0].toDouble()
            val z = local[2].toDouble()
            if (abs(local[1]) > .03f || hypot(x, z) > 8.0) {
                notice = "Escolha um canto da mesma superfície a até 8 m do primeiro ponto."
                return
            }
            if (corners.any { hypot(x - it.first, z - it.second) < .01 }) {
                notice = "Marque um canto diferente, afastado pelo menos 1 cm."
                return
            }
            corners += x to z
        } else {
            if (anchors.isNotEmpty() && distance(anchors.first().pose.translation, position) < .01) {
                notice = "Mire em um ponto a pelo menos 1 cm do primeiro."
                return
            }
            val pose = Pose(position, hit.hitPose.rotationQuaternion)
            val plane = hit.trackable as? Plane
            anchors += plane?.createAnchor(pose) ?: checkNotNull(session).createAnchor(pose)
            if (areaMode) {
                areaPlane = plane
                corners += 0.0 to 0.0
            }
        }
        anchorStability.reset()
        notice = null
    }

    private fun movePoint(frame: Frame,index: Int,touch: PointF) {
        fun hits() = frame.hitTest(touch.x,touch.y).filter { it.distance in .2f..8f && it.trackable.trackingState == TrackingState.TRACKING }
        if (areaMode) {
            if (index !in corners.indices) return
            val plane = areaPlane?.let(::rootPlane) ?: return
            val hit = hits().firstOrNull { val p = it.trackable as? Plane
                p != null && rootPlane(p) == plane && p.isPoseInPolygon(it.hitPose) } ?: run {
                notice = "Arraste a ponta sobre a mesma superfície."; return
            }
            val local = anchors.first().pose.inverse().transformPoint(hit.hitPose.translation)
            if (abs(local[1]) > .03f || hypot(local[0].toDouble(),local[2].toDouble()) > 8.0) return
            corners[index] = local[0].toDouble() to local[2].toDouble()
        } else {
            if (index !in anchors.indices) return
            val replacement = (if (tankLine) dragTankEnd(index, touch) else preciseHit(hits())?.createAnchor()) ?: run {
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

    /**
     * A tracked plane is far less noisy than a single depth sample. Use the plane whenever
     * the depth hit agrees with it; keep the depth hit only for points on raised objects
     * or where no plane was found. Tanks always use depth, since their walls are curved.
     */
    private fun preciseHit(hits: List<HitResult>): HitResult? {
        val tracked = hits.filter { it.trackable.trackingState == TrackingState.TRACKING }
        val depthHit = tracked.firstOrNull { it.trackable is DepthPoint }
        if (tankDimensions.isNotEmpty()) return depthHit
        val planeHit = tracked.firstOrNull { (it.trackable as? Plane)?.isPoseInPolygon(it.hitPose) == true }
        return when {
            planeHit == null -> depthHit
            depthHit == null -> planeHit
            ArMeasurementChecks.raisedAbovePlane(depthHit.distance, planeHit.distance) -> depthHit
            else -> planeHit
        }
    }

    /** Follows the surface under the crosshair, as in a tape measure, before anything is marked. */
    private fun trackAim(frame: Frame) {
        aimHit = if (aiming) aimedHit(frame) else null
        aimHit?.let {
            aimHistory.add(point3d(it.hitPose.translation), it.distance.toDouble(), SystemClock.elapsedRealtime())
        }
    }

    private fun aimedHit(frame: Frame): HitResult? {
        val at = center()
        val hits = frame.hitTest(at.x, at.y).filter { it.distance in .2f..8f }
        if (!areaMode) return preciseHit(hits)
        val selected = areaPlane?.let(::rootPlane)
        return hits.firstOrNull {
            val plane = it.trackable as? Plane
            plane != null && plane.trackingState == TrackingState.TRACKING && plane.isPoseInPolygon(it.hitPose) &&
                (selected == null || rootPlane(plane) == selected)
        }
    }

    private fun rootPlane(plane: Plane): Plane {
        var root = plane
        while (true) root = root.subsumedBy ?: return root
    }

    private fun updateOverlay(frame: Frame) {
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
        } else if (worldPoints.size == 2) {
            listOf(distance(worldPoints[0], worldPoints[1])).filter { it.isFinite() && it >= .01 }
        } else emptyList()

        val hasMeasurement = if (areaMode) area != null else sides.isNotEmpty()
        if (hasMeasurement) anchorStability.observe(worldPoints.map(::point3d), areaMode,
            frame.timestamp, SystemClock.elapsedRealtime())
        else anchorStability.reset()
        val canConfirm = hasMeasurement && anchorStability.stable && frameValidity.canConfirm(SystemClock.elapsedRealtime())
        val dimensionIndex = measuredDimensions.size
        val dimension = tankDimensions.getOrNull(dimensionIndex)
        val message = if (hasMeasurement && !canConfirm) "Conferindo estabilidade da medida (${anchorStability.count}/3)…"
            else notice ?: when {
            dimension != null && sides.isNotEmpty() -> "Confira os dois extremos e confirme a medida."
            dimension != null && worldPoints.isEmpty() && automatic -> "Enquadre o tanque inteiro para detectar ${dimension.lowercase()}."
            dimension != null && worldPoints.isEmpty() -> "Mire no primeiro extremo de ${dimension.lowercase()} e toque na tela."
            dimension != null -> "Mire no extremo oposto, no mesmo eixo, e toque na tela."
            area != null && polygonMeasure ->
                "Medida ajustada. Salve ou toque em Desfaz. para voltar à medição ao vivo."
            area != null -> "Área fechada. Você pode adicionar cantos em sequência ou salvar."
            areaMode && corners.size >= 3 -> "Confira a ordem dos cantos e desfaça os cruzamentos."
            automatic && selectedView == null -> if (waitForSelection) "Objeto ativo: toque para selecionar o que deseja medir."
                else "Aponte para o objeto. As linhas e os centímetros aparecem nas bordas, sem tocar."
            areaMode -> "Mire em cada canto, em sequência, e toque na tela para marcar."
            sides.isNotEmpty() -> "Confira a medida na linha ou desfaça o último ponto."
            worldPoints.isEmpty() -> "Mire no início da medida e toque na tela."
            else -> "Mova a mira: a medida aparece ao vivo. Toque na tela para marcar o fim."
        }
        val selection = if (selectedView == null) emptyList() else if (anchors.isEmpty()) selectedTrace
            else worldPoints.map(::project).let { projected ->
                    if (projected.any { it == null }) emptyList() else projected.filterNotNull()
                }
        val aimed = if (aiming && aimHit != null) aimHistory.at(SystemClock.elapsedRealtime()) else null
        latest = ArMeasurementFrame(worldPoints.map(::project), sides, area,
            message, dimensionIndex, automatic, canConfirm, viewportWidth, viewportHeight, selection, selectionSerial,
            aim = if (aiming) center() else null, aimOnSurface = aimed != null,
            aimLength = aimed?.let { target -> worldPoints.lastOrNull()?.let { distance(it, floatPoint(target)) } })
        publish(latest)
    }

    /** The outline lives in world coordinates, so the lines stay on the object between analyses. */
    private fun publishLive(outline: List<Point3d>) {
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
        val points = outline.map { project(floatPoint(it)) }
        val canConfirm = (line || area != null) && live.stable && frameValidity.canConfirm(SystemClock.elapsedRealtime())
        val warning = dragNotice?.takeIf { SystemClock.elapsedRealtime() < dragNoticeUntil }
        val dimension = tankDimensions.getOrNull(measuredDimensions.size)?.lowercase()
        val message = warning ?: if (dimension != null) {
            if (canConfirm) "Medindo $dimension ao vivo. Toque em Confirmar para usar esta medida."
            else "Medindo $dimension ao vivo. Continue apontando para o tanque para firmar a medida."
        } else if (canConfirm) "Medindo ao vivo. Mova a câmera à vontade e toque em Salvar para guardar."
            else "Medindo ao vivo. Continue apontando para o objeto para firmar a medida."
        val selection = if (selectedView == null || points.any { it == null }) emptyList() else points.filterNotNull()
        latest = ArMeasurementFrame(points, sides, area, message, measuredDimensions.size, automatic, canConfirm,
            viewportWidth, viewportHeight, selection, selectionSerial, live = true)
        publish(latest)
    }

    private fun showUnavailable(message: String) {
        edit.set(null)
        frameValidity.invalidate()
        resetStability()
        latest = ArMeasurementFrame(message = message, dimensionIndex = measuredDimensions.size, automatic = automatic)
        publish(latest)
    }

    private fun project(point: FloatArray): PointF? {
        point.copyInto(worldPoint, endIndex = 3)
        Matrix.multiplyMV(clipPoint, 0, projectionView, 0, worldPoint, 0)
        val w = clipPoint[3]
        if (w <= .05f) return null
        val x = (clipPoint[0] / w + 1) * viewportWidth / 2
        val y = (1 - clipPoint[1] / w) * viewportHeight / 2
        return if (x.isFinite() && y.isFinite()) PointF(x, y) else null
    }

    private fun distance(a: FloatArray, b: FloatArray): Double {
        val x = a[0].toDouble() - b[0]
        val y = a[1].toDouble() - b[1]
        val z = a[2].toDouble() - b[2]
        return sqrt(x * x + y * y + z * z)
    }
}
