package br.com.medidor.app.vision

import android.content.Context
import br.com.medidor.app.domain.EdgePicture
import br.com.medidor.app.domain.ImageEdge
import br.com.medidor.app.domain.LineModelAnswer
import java.io.Closeable
import java.nio.ByteBuffer

/** Finds the straight lines of an image on the processor of the phone. Use it from one thread at a time. */
internal class LineModel(context: Context) : Closeable {
    private val interpreter = openModel(context, "straight_lines.tflite")
    private val colors = FloatArray(LineModelAnswer.SIZE * LineModelAnswer.SIZE * LineModelAnswer.CHANNELS)
    private val input = modelNumbers(colors.size)
    private val middles = modelNumbers(LineModelAnswer.LINES * 2)
    private val scores = modelNumbers(LineModelAnswer.LINES)
    private val ends = modelNumbers(LineModelAnswer.GRID * LineModelAnswer.GRID * LineModelAnswer.ENDS)

    fun lines(picture: EdgePicture): List<ImageEdge> {
        LineModelAnswer.fill(picture, colors)
        input.start().asFloatBuffer().put(colors)
        run()
        return LineModelAnswer.lines(
            IntArray(LineModelAnswer.LINES * 2).also(middles.start().asIntBuffer()::get),
            FloatArray(LineModelAnswer.LINES).also(scores.start().asFloatBuffer()::get),
            FloatArray(LineModelAnswer.GRID * LineModelAnswer.GRID * LineModelAnswer.ENDS).also(ends.start().asFloatBuffer()::get),
            picture.width, picture.height)
    }

    /** The first answers are slower, while the runtime prepares the memory. */
    fun warmUp() = run()

    private fun run() = interpreter.runForMultipleInputsOutputs(arrayOf(input.start()),
        mapOf<Int, Any>(0 to middles.start(), 1 to scores.start(), 2 to ends.start()))

    private fun ByteBuffer.start() = apply { rewind() }

    override fun close() = interpreter.close()
}
