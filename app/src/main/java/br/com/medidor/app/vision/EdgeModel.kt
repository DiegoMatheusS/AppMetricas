package br.com.medidor.app.vision

import android.content.Context
import br.com.medidor.app.domain.EdgeModelInput
import br.com.medidor.app.domain.EdgePicture
import br.com.medidor.app.domain.MaskRegion
import br.com.medidor.app.domain.ObjectMask
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import org.tensorflow.lite.Interpreter

/**
 * Segmentation model that separates the object under a touch, running on the processor of the
 * phone. Create it, use it and close it on the same thread.
 */
internal class EdgeModel(context: Context) : Closeable {
    private companion object {
        const val FILE = "models/magic_touch.tflite"
        const val SIZE = 512
        /** The model answers from 0 to 1; the edge is where it is undecided. */
        const val EDGE = .5f
    }

    private val interpreter = Interpreter(
        context.assets.openFd(FILE).use { asset ->
            FileInputStream(asset.fileDescriptor).use {
                it.channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.declaredLength)
            }
        },
        // The other half of the cores is left for tracking the camera and drawing.
        Interpreter.Options().setNumThreads((Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4))
    )
    private val colors = FloatArray(SIZE * SIZE * EdgeModelInput.CHANNELS)
    private val input = ByteBuffer.allocateDirect(colors.size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
    private val output = ByteBuffer.allocateDirect(SIZE * SIZE * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())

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
