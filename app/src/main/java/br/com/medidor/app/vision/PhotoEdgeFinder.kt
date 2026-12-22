package br.com.medidor.app.vision

import android.content.Context
import android.graphics.Bitmap
import br.com.medidor.app.domain.AutomaticContourGeometry
import br.com.medidor.app.domain.EdgeCorners
import br.com.medidor.app.domain.NormalizedPoint
import br.com.medidor.app.domain.ObjectOutline
import br.com.medidor.app.domain.PixelPicture
import java.io.Closeable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Finds the object touched in a [photo] with the segmentation model, away from the main thread. */
internal class PhotoEdgeFinder(private val context: Context, private val photo: Bitmap) : Closeable {
    private companion object { const val TRACE_POINTS = 512 }

    /** One search at a time: the model and its memory are shared by all of them. */
    private val turn = Dispatchers.Default.limitedParallelism(1)
    private var model: EdgeModel? = null
    private var unavailable = false
    private val picture by lazy {
        val pixels = IntArray(photo.width * photo.height)
        photo.getPixels(pixels, 0, photo.width, 0, 0, photo.width, photo.height)
        PixelPicture(photo.width, photo.height, pixels)
    }

    /** Null when there is no whole object there or the phone cannot run the model. */
    suspend fun find(at: NormalizedPoint): ObjectOutline? = withContext(turn) {
        if (unavailable) null
        else try { search(at) } catch (_: Exception) { stop() } catch (_: LinkageError) { stop() }
    }

    private fun search(at: NormalizedPoint): ObjectOutline? {
        val edges = model ?: EdgeModel(context).also { model = it }
        val found = EdgeCorners { region, touch -> edges.mask(picture, region, touch) }
            .find(picture, at.x.toDouble() * photo.width to at.y.toDouble() * photo.height) ?: return null
        fun points(pixels: List<Pair<Double, Double>>) = pixels.map { (x, y) ->
            NormalizedPoint((x / photo.width).toFloat().coerceIn(0f, 1f), (y / photo.height).toFloat().coerceIn(0f, 1f))
        }
        return ObjectOutline(points(found.corners), points(AutomaticContourGeometry.thinned(found.trace, TRACE_POINTS)))
    }

    private fun stop(): ObjectOutline? {
        unavailable = true
        return null
    }

    override fun close() {
        CoroutineScope(turn).launch {
            unavailable = true
            model?.close()
            model = null
        }
    }
}
