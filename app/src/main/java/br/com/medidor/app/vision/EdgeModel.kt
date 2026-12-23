package br.com.medidor.app.vision

import android.content.Context
import br.com.medidor.app.domain.EdgeModelInput
import br.com.medidor.app.domain.EdgePicture
import br.com.medidor.app.domain.MaskRegion
import br.com.medidor.app.domain.ObjectMask
import java.io.Closeable

/**
 * Segmentation model that separates the object under a touch, running on the processor of the
 * phone. Use it from one thread at a time.
 */
internal class EdgeModel(context: Context) : Closeable {
    private companion object {
        const val FILE = "magic_touch.tflite"
        const val SIZE = 512
        /** The model answers from 0 to 1; the edge is where it is undecided. */
        const val EDGE = .5f
    }

    private val interpreter = openModel(context, FILE)
    private val colors = FloatArray(SIZE * SIZE * EdgeModelInput.CHANNELS)
    private val input = modelNumbers(colors.size)
    private val output = modelNumbers(SIZE * SIZE)

    fun mask(picture: EdgePicture, region: MaskRegion, touch: Pair<Double, Double>): ObjectMask {
        EdgeModelInput.fill(picture, region, touch, SIZE, colors)
        input.rewind()
        input.asFloatBuffer().put(colors)
        output.rewind()
        interpreter.run(input, output)
        output.rewind()
        val values = FloatArray(SIZE * SIZE)
        output.asFloatBuffer().get(values)
        for (index in values.indices) values[index] -= EDGE
        return ObjectMask(SIZE, SIZE, values, region)
    }

    /** The first answers are slower, while the runtime prepares the memory. */
    fun warmUp() {
        input.rewind()
        output.rewind()
        interpreter.run(input, output)
    }

    override fun close() = interpreter.close()
}
