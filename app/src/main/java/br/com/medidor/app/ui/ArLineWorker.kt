package br.com.medidor.app.ui

import android.content.Context
import android.os.SystemClock
import br.com.medidor.app.domain.EdgeFocus
import br.com.medidor.app.domain.EdgeKeeper
import br.com.medidor.app.domain.EdgeMap
import br.com.medidor.app.domain.EdgePicture
import br.com.medidor.app.domain.EdgeView
import br.com.medidor.app.domain.Point3d
import br.com.medidor.app.domain.TouchedObject
import br.com.medidor.app.vision.LineModel
import br.com.medidor.app.vision.PieceModel
import java.io.Closeable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicReference

/**
 * Finds and measures the straight edges of the camera images on a thread of its own, so the camera
 * never waits for it. The slower model that separates a touched object has another one.
 */
internal class ArLineWorker(private val context: Context) : Closeable {
    private companion object {
        /** A slower model would tell where the edges were, not where they are. */
        const val SLOWEST_MILLIS = 450L
    }

    enum class State { LOADING, READY, UNAVAILABLE }

    /** Camera image with what the phone knew about the place when it was taken. */
    class Image(val picture: EdgePicture, val view: EdgeView, val surfaces: List<EdgeMap.Surface>, val points: List<Point3d>,
        val round: Int, val time: Long)

    /** A point of an image where the object to measure is; [distance] is a first idea of how far it is. */
    class Touch(val picture: EdgePicture, val view: EdgeView, val x: Double, val y: Double, val distance: Double, val round: Int,
        /** It is the object that is already being measured, seen from another place. */
        val again: Boolean)

    /** [focus] is where the touched object is, or null when everything is measured; [whole] when it fits in the image. */
    class Answer(val round: Int, val edges: List<EdgeMap.Edge>, val hints: List<EdgeMap.Hint>,
        val focus: Point3d? = null, val whole: Boolean = false)

    private val lines = Executors.newSingleThreadExecutor { Thread(it, "straight-lines") }
    private val objects = Executors.newSingleThreadExecutor { Thread(it, "touched-object") }
    private val answer = AtomicReference<Answer?>()
    @Volatile private var imageMillis = 0L
    @Volatile var state = State.LOADING
        private set
    @Volatile var busy = false
        private set
    @Volatile var looking = false
        private set
    /** Set when there was no clear object under a new touch, until it is read. */
    private val missed = AtomicReference<Int?>()

    // Only used on the thread of the lines.
    private var lineModel: LineModel? = null
    private val map = EdgeMap()
    private val keeper = EdgeKeeper()
    private var focus: EdgeFocus? = null
    private var mapRound = 0
    // Only used on the thread of the objects.
    private var pieceModel: PieceModel? = null

    /** For the help of the screen: how the edges are being found on this phone. */
    val summary: String get() = when (state) {
        State.READY -> "Linhas da Régua: IA no próprio aparelho, sem internet ($imageMillis ms por imagem)."
        State.LOADING -> "Linhas da Régua: a IA ainda está abrindo."
        State.UNAVAILABLE -> "Linhas da Régua: a IA não funcionou bem neste aparelho" + (if (imageMillis > 0) " ($imageMillis ms por imagem)." else ".")
    }

    init {
        lines.guarded {
            val model = LineModel(context).also { lineModel = it }
            model.warmUp()
            imageMillis = timed(model::warmUp)
            state = if (imageMillis <= SLOWEST_MILLIS) State.READY else State.UNAVAILABLE
        }
    }

    fun offer(image: Image) {
        if (state != State.READY || busy) return
        busy = true
        lines.guarded(after = { busy = false }) {
            val model = checkNotNull(lineModel)
            if (!start(image.round)) return@guarded
            imageMillis = timed {
                map.observe(image.view, model.lines(image.picture), image.surfaces, image.points, image.time)
                keeper.update(image.view, map.edges, map.hints, image.time)
            }
            publish()
        }
    }

    /** Separates the object at a touched point; from then on only its edges are in the answers. */
    fun look(touch: Touch) {
        if (state != State.READY || looking) return
        looking = true
        try {
            objects.execute {
                val found = try { separate(touch) } catch (_: Exception) { null } catch (_: LinkageError) { null }
                lines.guarded(after = { looking = false }) { focusOn(touch, found) }
            }
        } catch (_: RejectedExecutionException) { looking = false } // The screen was closed.
    }

    /** Goes back to every edge. */
    fun forget(round: Int) = lines.guarded {
        if (round == mapRound) {
            focus = null
            publish()
        }
    }

    fun take(): Answer? = answer.getAndSet(null)
    /** True once after a touch where no object could be told apart. */
    fun takeMiss(round: Int): Boolean = missed.getAndSet(null) == round

    private fun separate(touch: Touch): TouchedObject? {
        val model = pieceModel ?: PieceModel(context).also { pieceModel = it }
        model.look(touch.picture)
        return TouchedObject.find(touch.picture.width, touch.picture.height, touch.x, touch.y, model::ask)
    }

    private fun focusOn(touch: Touch, found: TouchedObject?) {
        if (!start(touch.round)) return
        val current = focus
        if (touch.again) {
            if (current != null && found != null) current.add(EdgeFocus.Look(touch.view, found), keeper.edges)
        } else {
            val ray = touch.view.toward(touch.x, touch.y)
            if (found == null || ray == null) missed.set(touch.round)
            else focus = EdgeFocus(touch.view.eye, ray, touch.distance).also { it.add(EdgeFocus.Look(touch.view, found), keeper.edges) }
        }
        publish()
    }

    /** With a new [round] everything that was seen before is forgotten. False when a newer one has already started. */
    private fun start(round: Int): Boolean {
        if (round > mapRound) {
            mapRound = round
            map.reset()
            keeper.reset()
            focus = null
        }
        return round == mapRound
    }

    private fun publish() {
        val chosen = focus
        answer.set(if (chosen == null) Answer(mapRound, keeper.edges, keeper.hints) else {
            val own = chosen.own(keeper.edges)
            Answer(mapRound, own, keeper.hints.filter { chosen.belongs(it.a, it.b) }, chosen.place(own), chosen.whole)
        })
    }

    /** The screen goes back to the older way of measuring when the model cannot be loaded or stops working. */
    private fun ExecutorService.guarded(after: () -> Unit = {}, work: () -> Unit) = try {
        execute {
            try { work() } catch (_: Exception) { state = State.UNAVAILABLE } catch (_: LinkageError) { state = State.UNAVAILABLE }
            after()
        }
    } catch (_: RejectedExecutionException) { after() } // The screen was closed.

    private fun timed(work: () -> Unit): Long {
        val start = SystemClock.elapsedRealtime()
        work()
        return SystemClock.elapsedRealtime() - start
    }

    override fun close() {
        lines.execute { lineModel?.close() }
        lines.shutdown()
        objects.execute { pieceModel?.close() }
        objects.shutdown()
    }
}
