package br.com.medidor.app.ui

import android.content.Context
import br.com.medidor.app.domain.Piece
import br.com.medidor.app.domain.PieceFinder
import br.com.medidor.app.domain.PieceSearch
import br.com.medidor.app.domain.PixelPicture
import br.com.medidor.app.domain.PlaneMove
import br.com.medidor.app.domain.PlanPixel
import br.com.medidor.app.vision.PieceModel
import java.io.Closeable
import java.util.concurrent.Executors

/**
 * Searches the pieces of a picture with the segmentation model, on a thread of its own so that the
 * camera never waits for it. Without the model, [ready] stays false.
 */
internal class PieceSearchWorker(context: Context) : Closeable {
    /** What is known until now, in pixels of the picture. */
    class Found(
        val pieces: List<Piece>,
        /** What is at the point the person touched, only in the first answer. */
        val touched: Piece?,
        /** The whole picture was seen at least once. */
        val overview: Boolean,
        /** There is nothing left to search in this picture. */
        val complete: Boolean
    )

    private companion object {
        /** Questions to the model between one answer to the screen and the next. */
        const val FIRST_QUESTIONS = 8
        const val MORE_QUESTIONS = 24
        const val CONTRAST_SIZE = 512
    }

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "piece-search") }
    private var model: PieceModel? = null
    /** Changes with each search, so that the one before it stops. */
    @Volatile private var turn = 0
    /** False while the model is loading and on phones that cannot run it. */
    @Volatile var ready = false
        private set
    @Volatile var busy = false
        private set

    init {
        executor.execute {
            guarded {
                model = PieceModel(context).also { it.warmUp() }
                ready = true
            }
        }
    }

    /**
     * Looks first at the point [touched] by the person, if any. The [sample] is the kind of piece
     * that is being counted. Answers many times, from the thread of this worker.
     */
    fun search(picture: LiveRgbFrame, touched: PlanPixel?, sample: Piece?, answer: (Found) -> Unit) {
        val mine = ++turn
        busy = true
        executor.execute {
            if (mine == turn) guarded { run(picture, touched, sample, { mine != turn }, answer) }
            if (mine == turn) busy = false
        }
    }

    private fun run(picture: LiveRgbFrame, touched: PlanPixel?, sample: Piece?, stopped: () -> Boolean, answer: (Found) -> Unit) {
        val eyes = model ?: return
        eyes.look(PixelPicture(picture.width, picture.height, picture.pixels))
        val search = PieceSearch(picture.pixels, picture.width, picture.height, loose(picture), touched, sample, eyes::ask)
        if (touched != null) {
            search.advance(1)
            if (!stopped()) answer(Found(search.pieces(), search.touchedPiece(), overview = false, complete = false))
        }
        while (!stopped()) {
            repeat(if (search.overviewDone) MORE_QUESTIONS else FIRST_QUESTIONS) {
                if (!stopped() && !search.done) search.advance(1)
            }
            if (stopped()) return
            answer(Found(search.pieces(), null, search.overviewDone, search.done))
            if (search.done) return
        }
    }

    /** Pieces by contrast, which show where to look first. */
    private fun loose(picture: LiveRgbFrame): List<Piece> {
        val small = picture.reduced(CONTRAST_SIZE)
        val back = PlaneMove.enlarging(picture.width.toDouble() / small.width)
        return PieceFinder.find(small.pixels, small.width, small.height).map { it.moved(back) }
    }

    /** What the search found is not of interest anymore. */
    fun stop() {
        turn++
        busy = false
    }

    private fun guarded(work: () -> Unit) = try { work() } catch (_: Exception) { ready = false } catch (_: LinkageError) { ready = false }

    override fun close() {
        turn++
        executor.execute { model?.close() }
        executor.shutdown()
    }
}
