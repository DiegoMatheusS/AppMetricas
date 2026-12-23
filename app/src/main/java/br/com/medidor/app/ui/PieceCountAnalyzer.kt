package br.com.medidor.app.ui

import android.content.Context
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import br.com.medidor.app.domain.LiveRegionStabilizer
import br.com.medidor.app.domain.Piece
import br.com.medidor.app.domain.PieceCounting
import br.com.medidor.app.domain.PieceFinder
import br.com.medidor.app.domain.PieceModelView
import br.com.medidor.app.domain.PlaneMove
import br.com.medidor.app.domain.PlanPixel
import br.com.medidor.app.domain.SceneWatch
import br.com.medidor.app.vision.CameraMotion
import java.io.Closeable
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.math.max

/** The pieces that count in what the camera shows, in a picture of this size. */
internal class PieceCountFrame(
    val width: Int, val height: Int,
    val pieces: List<Piece>,
    /** The number is final for what is on the screen; before that, it may still change. */
    val confirmed: Boolean,
    /** Nothing was looked at yet, so having no pieces means nothing. */
    val searching: Boolean,
    /** Only pieces like the one the person touched count. */
    val filtering: Boolean
)

/** A picture of the camera and the pieces that count in it. */
internal class PieceCountPhoto(val picture: LiveRgbFrame, val pieces: List<Piece>)

internal enum class PieceChoice { FOUND, LOOKING, NOT_FOUND }

/**
 * Counts the pieces the camera sees. The segmentation model needs a second or more to search a
 * picture, so its pieces follow the movement of the camera until the next search. On phones that
 * cannot run the model, and while it loads, the pieces are found by contrast with the table.
 * [show] and the answers come from other threads.
 */
internal class PieceCountAnalyzer(context: Context, private val show: (Result<PieceCountFrame>) -> Unit) : ImageAnalysis.Analyzer, Closeable {
    private companion object {
        const val FOLLOW_MILLIS = 80L
        const val CONTRAST_MILLIS = 300L
        /** A confirmed count by contrast survives a shaken hand for this long. */
        const val HOLD_MILLIS = 1500L
        const val SENSITIVITY = 45
        /** How far a finger may miss a piece, relative to the picture. */
        const val FINGER = .03
    }

    private class Touch(var point: PlanPixel, val answer: (PieceChoice) -> Unit)

    /** Everything below is only used from this thread. */
    val executor = Executors.newSingleThreadExecutor { Thread(it, "piece-count") }
    private val worker = PieceSearchWorker(context)
    private val counting = PieceCounting()
    private val motion = CameraMotion()
    private val watch = SceneWatch()
    private val stabilizer = LiveRegionStabilizer()
    private var lastAt = 0L
    private var size = 0 to 0
    private var searches = 0
    /** How many pieces the search had found the last time, when it had already seen the whole picture. */
    private var foundBefore: Int? = null
    private var overview = false
    /** The number that will not change unless the camera or the pieces move. */
    private var confirmed: Int? = null
    private var confirmedAt = 0L
    private var searching = true
    private var touch: Touch? = null
    private var photo: ((PieceCountPhoto) -> Unit)? = null

    override fun analyze(image: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastAt < if (worker.ready) FOLLOW_MILLIS else CONTRAST_MILLIS) { image.close(); return }
        lastAt = now
        try {
            image.use { if (worker.ready) follow(it) else byContrast(it, now) }
        } catch (failure: Exception) {
            confirmed = null
            show(Result.failure(failure))
        }
    }

    private fun follow(image: ImageProxy) {
        val (width, height) = LiveCameraFrameSampler.size(image) ?: error("unreadable picture")
        val longest = PieceModelView.longest(width, height)
        val small = sample(image, LiveCameraFrameSampler.MOTION)
        val large = size(width, height, longest)
        if (size != large) restart()
        size = large
        val scale = longest.toDouble() / LiveCameraFrameSampler.MOTION
        val move = motion.follow(small.pixels, small.width, small.height)?.scaled(scale)
            // An empty table has nothing to hold on to, but it stays the same.
            ?: PlaneMove.NONE.takeIf { !watch.changed(small.pixels, small.width, small.height, longest) }
        if (move == null) {
            lose()
            watch.looked(small.pixels, small.width, small.height)
            return report()
        }
        counting.move(move, size.first, size.second)
        watch.follow(move)
        touch?.let { it.point = move.of(it.point) }
        val asked = touch
        val again = watch.changed(small.pixels, small.width, small.height, longest)
        // A search that already saw the whole picture is only improving what may not be there anymore.
        if (asked != null || !worker.busy && (again || searching) || again && overview) {
            watch.looked(small.pixels, small.width, small.height)
            search(sample(image, longest), asked)
        }
        report()
        photo?.let { answer ->
            photo = null
            answer(PieceCountPhoto(sample(image, longest), counting.counted()))
        }
    }

    /** The camera moved too fast to know where the pieces are now. */
    private fun lose() {
        counting.forget()
        worker.stop()
        searches++
        touch?.answer?.invoke(PieceChoice.NOT_FOUND)
        touch = null
        confirmed = null
        searching = true
        overview = false
    }

    private fun search(picture: LiveRgbFrame, asked: Touch?) {
        val search = ++searches
        touch = null
        overview = false
        foundBefore = null
        var waiting = asked
        worker.search(picture, asked?.point, counting.sample) { found ->
            enqueue {
                if (search != searches) return@enqueue
                waiting?.let {
                    waiting = null
                    found.touched?.let { piece -> counting.choose(piece.moved(watch.move)) }
                    it.answer(if (found.touched != null) PieceChoice.FOUND else PieceChoice.NOT_FOUND)
                }
                learn(found, search)
            }
        }
    }

    private fun learn(found: PieceSearchWorker.Found, search: Int) {
        counting.update(found.pieces.map { it.moved(watch.move) }, search, found.complete)
        searching = searching && found.pieces.isEmpty() && !found.overview
        overview = found.overview
        // The number is right when looking more does not change it.
        if (found.overview) {
            if (found.complete || foundBefore == found.pieces.size && !counting.unsettled) confirmed = counting.counted().size
            foundBefore = found.pieces.size
        }
        report()
    }

    private fun report() {
        val pieces = counting.counted()
        if (confirmed != pieces.size) confirmed = null
        show(Result.success(PieceCountFrame(size.first, size.second, pieces, confirmed != null, searching, counting.filtering)))
    }

    private fun byContrast(image: ImageProxy, now: Long) {
        val frame = sample(image, LiveCameraFrameSampler.DETAILED)
        if (size != frame.width to frame.height) restart()
        size = frame.width to frame.height
        counting.update(PieceFinder.find(frame.pixels, frame.width, frame.height, counting.sensitivity(SENSITIVITY), counting.model), ++searches)
        val pieces = counting.counted()
        // The same number is not enough: the pieces must also stay in the same places.
        if (stabilizer.update(pieces.map { it.box }, frame.width, frame.height, image.imageInfo.timestamp / 1_000_000L)) {
            confirmed = pieces.size
            confirmedAt = now
        } else if (now - confirmedAt > HOLD_MILLIS) confirmed = null
        searching = false
        report()
        touch?.answer?.invoke(PieceChoice.NOT_FOUND)
        touch = null
        photo?.invoke(PieceCountPhoto(frame, pieces))
        photo = null
    }

    private fun sample(image: ImageProxy, longest: Int) = LiveCameraFrameSampler.sample(image, longest) ?: error("unreadable picture")

    private fun size(width: Int, height: Int, longest: Int): Pair<Int, Int> =
        (longest.toDouble() / max(width, height)).let { (width * it).toInt() to (height * it).toInt() }

    /** Counts only pieces like the one at a [point] of the picture on the screen. */
    fun choose(point: PlanPixel, answer: (PieceChoice) -> Unit) = enqueue {
        if (counting.choose(point, max(size.first, size.second) * FINGER)) {
            confirmed = counting.counted().size.takeIf { confirmed != null }
            answer(PieceChoice.FOUND)
        } else {
            touch = Touch(point, answer)
            answer(PieceChoice.LOOKING)
        }
    }

    /** Takes the next picture of the camera, to check it calmly. */
    fun takePhoto(answer: (PieceCountPhoto) -> Unit) = enqueue { photo = answer }

    /** Counts everything again. */
    fun startAgain() = enqueue(::restart)

    private fun restart() {
        lose()
        counting.reset()
        stabilizer.reset()
    }

    /** Runs the [work] on the thread of the count, unless the screen was closed meanwhile. */
    private fun enqueue(work: () -> Unit) {
        try { executor.execute(work) } catch (_: RejectedExecutionException) { }
    }

    override fun close() {
        worker.close()
        enqueue(motion::close)
        executor.shutdown()
    }
}
