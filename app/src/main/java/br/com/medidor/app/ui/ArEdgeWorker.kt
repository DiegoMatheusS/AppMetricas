package br.com.medidor.app.ui

import android.content.Context
import android.os.SystemClock
import br.com.medidor.app.domain.EdgeCorners
import br.com.medidor.app.vision.EdgeModel
import java.io.Closeable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Finds the corners of objects with the segmentation model on a thread of its own, one image at a
 * time, so the camera never waits for it.
 */
internal class ArEdgeWorker(context: Context) : Closeable {
    private companion object {
        /** A slower answer arrives too late to follow the object; the search by contrast is better then. */
        const val SLOWEST_MILLIS = 600L
    }

    /** [target] and [near], where the followed object should be, are in pixels of the image. */
    class Request(val snapshot: ArSnapshot, val target: Pair<Double, Double>, val near: List<Pair<Double, Double>>?, val round: Int)
    /** [corners] is null when there is no whole object in the place. */
    class Answer(val request: Request, val corners: List<Pair<Double, Double>>?)

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "object-edges") }
    private val answer = AtomicReference<Answer?>()
    private var model: EdgeModel? = null
    @Volatile private var imageMillis = 0L
    /** False while the model is loading and on phones that cannot run it well. */
    @Volatile var ready = false
        private set
    @Volatile var loading = true
        private set
    @Volatile var busy = false
        private set
    /** For the help of the screen: how the edges are being found on this phone. */
    val summary: String get() = if (ready) "Bordas: IA no próprio aparelho, sem internet ($imageMillis ms por imagem)."
        else if (imageMillis > 0) "Bordas: por contraste, porque a IA ficou lenta neste aparelho ($imageMillis ms por imagem)."
        else "Bordas: por contraste, porque a IA ainda não está pronta neste aparelho."

    init {
        executor.execute {
            guarded {
                val opened = EdgeModel(context).also { model = it }
                opened.warmUp()
                imageMillis = timed(opened::warmUp)
                ready = imageMillis <= SLOWEST_MILLIS
            }
            loading = false
        }
    }

    fun offer(request: Request) {
        val edges = model
        if (!ready || busy || edges == null) return
        busy = true
        executor.execute {
            guarded {
                val picture = request.snapshot.picture
                var corners: List<Pair<Double, Double>>? = null
                imageMillis = timed { corners = EdgeCorners { region, touch -> edges.mask(picture, region, touch) }.find(picture, request.target, request.near)?.corners }
                answer.set(Answer(request, corners))
            }
            busy = false
        }
    }

    fun take(): Answer? = answer.getAndSet(null)

    /** The app keeps measuring without the model when it cannot be loaded or stops working. */
    private fun guarded(work: () -> Unit) = try { work() } catch (_: Exception) { ready = false } catch (_: LinkageError) { ready = false }

    private fun timed(work: () -> Unit): Long {
        val start = SystemClock.elapsedRealtime()
        work()
        return SystemClock.elapsedRealtime() - start
    }

    override fun close() {
        ready = false
        executor.execute { model?.close() }
        executor.shutdown()
    }
}
