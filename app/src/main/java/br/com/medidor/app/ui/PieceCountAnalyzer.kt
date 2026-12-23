package br.com.medidor.app.ui

import android.content.Context
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import br.com.medidor.app.domain.LiveRegionStabilizer
import br.com.medidor.app.domain.Piece
import br.com.medidor.app.domain.PieceCounting
import br.com.medidor.app.domain.PieceFinder
import br.com.medidor.app.domain.PieceLook
import br.com.medidor.app.domain.PixelPicture
import br.com.medidor.app.domain.PlanPixel
import br.com.medidor.app.domain.at
import java.io.Closeable
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.math.max

/** What the camera shows and the pieces that count in it, in pixels of the picture. */
internal class PieceCountFrame(
    val width: Int, val height: Int, val pixels: IntArray,
    val pieces: List<Piece>,
    /** The last count that stayed the same, with the pieces in the same places, for some pictures. */
    val confirmed: Int?,
    /** Only pieces like the one the person touched count. */
    val filtering: Boolean
)

internal enum class PieceChoice { FOUND, LOOKING, NOT_FOUND }

/**
 * Counts the pieces the camera sees, a few times per second. The contrast with the table finds all
 * of them at once and the segmentation model then looks closer at each one. [show] and the answer
 * of [choose] come from other threads.
 */
internal class PieceCountAnalyzer(context: Context, private val show: (Result<PieceCountFrame>) -> Unit) : ImageAnalysis.Analyzer, Closeable {
    private companion object {
        const val INTERVAL_MILLIS = 300L
        /** A confirmed count survives a shaken hand for this long. */
        const val HOLD_MILLIS = 1500L
        const val LOOKS_AT_ONCE = 4
        /** How far a finger may miss a piece, relative to the picture. */
        const val FINGER = .03
    }

    /** Everything below is only used from this thread. */
    val executor = Executors.newSingleThreadExecutor { Thread(it, "piece-count") }
    private val inspection = PieceInspectionWorker(context)
    private val counting = PieceCounting()
    private val stabilizer = LiveRegionStabilizer()
    private var sensitivity = 45
    private var lastAt = 0L
    private var confirmed: Int? = null
    private var confirmedAt = 0L
    private var size = 0 to 0
    /** Changes when what is being counted changes, so late answers about it are ignored. */
    private var round = 0

    override fun analyze(image: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastAt < INTERVAL_MILLIS) { image.close(); return }
        lastAt = now
        try {
            val timestamp = image.imageInfo.timestamp / 1_000_000L
            val frame = image.use { LiveCameraFrameSampler.sample(it, LiveCameraFrameSampler.DETAILED) } ?: error("unreadable picture")
            count(frame, timestamp, now)
        } catch (failure: Exception) {
            forgetConfirmed()
            show(Result.failure(failure))
        }
    }

    private fun count(frame: LiveRgbFrame, timestamp: Long, now: Long) {
        if (size != frame.width to frame.height) restart()
        size = frame.width to frame.height
        val pieces = counting.update(PieceFinder.find(frame.pixels, frame.width, frame.height, counting.sensitivity(sensitivity), counting.model))
        // The same number is not enough: the pieces must also stay in the same places.
        if (stabilizer.update(pieces.map { it.box }, frame.width, frame.height, timestamp)) {
            confirmed = pieces.size
            confirmedAt = now
        } else if (now - confirmedAt > HOLD_MILLIS) confirmed = null
        show(Result.success(PieceCountFrame(frame.width, frame.height, frame.pixels, pieces, confirmed, counting.filtering)))
        val next = counting.waiting.take(LOOKS_AT_ONCE)
        inspection.offer(PixelPicture(frame.width, frame.height, frame.pixels), next.map { it.piece }) { index, look ->
            enqueue { counting.learn(next[index], look) }
        }
    }

    /** Counts only pieces like the one at a [point] of the [frame] on the screen. */
    fun choose(frame: PieceCountFrame, point: PlanPixel, answer: (PieceChoice) -> Unit) = enqueue {
        val margin = max(frame.width, frame.height) * FINGER
        if (counting.choose(point, margin)) {
            chosen()
            answer(PieceChoice.FOUND)
            return@enqueue
        }
        val faint = PieceFinder.find(frame.pixels, frame.width, frame.height, PieceCounting.FAINT).at(point, margin)
        val mine = ++round
        val looking = faint != null && inspection.offer(PixelPicture(frame.width, frame.height, frame.pixels), listOf(faint), asked = true) { _, look ->
            enqueue {
                if (mine != round) return@enqueue
                val piece = when (look) {
                    PieceLook.Confirmed -> faint
                    is PieceLook.PartOf -> faint.within(look.outline)
                    PieceLook.Unsure -> null
                }
                if (piece != null) {
                    counting.chooseFaint(piece)
                    chosen()
                }
                answer(if (piece != null) PieceChoice.FOUND else PieceChoice.NOT_FOUND)
            }
        }
        answer(if (looking) PieceChoice.LOOKING else PieceChoice.NOT_FOUND)
    }

    private fun chosen() {
        round++
        forgetConfirmed()
    }

    /** Counts everything again. */
    fun restart(sensitivity: Int) = enqueue {
        this.sensitivity = sensitivity
        restart()
    }

    private fun restart() {
        round++
        counting.reset()
        forgetConfirmed()
    }

    private fun forgetConfirmed() {
        confirmed = null
        stabilizer.reset()
    }

    /** Runs the [work] on the thread of the count, unless the screen was closed meanwhile. */
    private fun enqueue(work: () -> Unit) {
        try { executor.execute(work) } catch (_: RejectedExecutionException) { }
    }

    override fun close() {
        inspection.close()
        executor.shutdown()
    }
}
