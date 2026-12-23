package br.com.medidor.app.ui

import android.content.Context
import br.com.medidor.app.domain.Piece
import br.com.medidor.app.domain.PieceInspector
import br.com.medidor.app.domain.PieceLook
import br.com.medidor.app.domain.PixelPicture
import br.com.medidor.app.vision.EdgeModel
import java.io.Closeable
import java.util.concurrent.Executors

/**
 * Looks closer at pieces with the segmentation model, on a thread of its own so that the count
 * never waits for it. Without the model, the count by contrast goes on alone.
 */
internal class PieceInspectionWorker(context: Context) : Closeable {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "piece-inspection") }
    private var model: EdgeModel? = null
    @Volatile private var closed = false
    /** False while the model is loading and on phones that cannot run it. */
    @Volatile var ready = false
        private set
    @Volatile var busy = false
        private set

    init {
        executor.execute {
            guarded {
                model = EdgeModel(context).also { it.warmUp() }
                ready = true
            }
        }
    }

    /**
     * Answers in order, from the thread of this worker. False when it cannot take the [pieces] now:
     * only what the person [asked] for waits for its turn.
     */
    fun offer(picture: PixelPicture, pieces: List<Piece>, asked: Boolean = false, answer: (index: Int, look: PieceLook) -> Unit): Boolean {
        val edges = model
        if (!ready || busy && !asked || closed || edges == null || pieces.isEmpty()) return false
        busy = true
        executor.execute {
            val inspector = PieceInspector { region, touch -> edges.mask(picture, region, touch) }
            pieces.forEachIndexed { index, piece ->
                var look: PieceLook = PieceLook.Unsure
                if (ready && !closed) guarded { look = inspector.look(picture.width, picture.height, piece) }
                answer(index, look)
            }
            busy = false
        }
        return true
    }

    private fun guarded(work: () -> Unit) = try { work() } catch (_: Exception) { ready = false } catch (_: LinkageError) { ready = false }

    override fun close() {
        closed = true
        executor.execute { model?.close() }
        executor.shutdown()
    }
}
