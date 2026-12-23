package br.com.medidor.app.vision

import android.content.Context
import br.com.medidor.app.domain.EdgePicture
import br.com.medidor.app.domain.PieceAnswer
import br.com.medidor.app.domain.PieceModelView
import br.com.medidor.app.domain.PlanPixel
import java.io.Closeable
import java.nio.ByteBuffer

/**
 * Segmentation model that says what is at each point of a picture. Looking at the picture takes
 * most of the time and is done once; each question after that is quick. Use it from one thread.
 */
internal class PieceModel(context: Context) : Closeable {
    private companion object {
        const val COLUMNS = PieceModelView.WIDTH / PieceModelView.CELL
        const val ROWS = PieceModelView.HEIGHT / PieceModelView.CELL
        /** For each question, one answer for the most likely thing and one for the largest that makes sense. */
        const val ANSWERS = 2
        /** What the first part of the model tells the second: a grid of 48 by 64 with 256 features. */
        const val FEATURES = 256 * 48 * 64
    }

    private val eyes = openModel(context, "piece_encoder.tflite")
    private val mind = openModel(context, "piece_decoder.tflite")
    private val colors = FloatArray(PieceModelView.WIDTH * PieceModelView.HEIGHT * PieceModelView.CHANNELS)
    private val picture = modelNumbers(colors.size)
    private val features = modelNumbers(FEATURES)
    private val point = modelNumbers(2)
    private val answers = modelNumbers(ANSWERS * COLUMNS * ROWS)
    private val quality = modelNumbers(ANSWERS)

    fun look(at: EdgePicture) {
        PieceModelView(at.width, at.height).fill(at, colors)
        picture.rewind()
        picture.asFloatBuffer().put(colors)
        features.rewind()
        eyes.run(picture, features)
    }

    /** What is at a [place] of the input, in the picture seen last. */
    fun ask(place: PlanPixel): List<PieceAnswer> {
        point.rewind()
        point.asFloatBuffer().put(place.x.toFloat()).put(place.y.toFloat())
        val outputs = mapOf<Int, Any>(0 to answers.start(), 1 to quality.start())
        mind.runForMultipleInputsOutputs(arrayOf(features.start(), point.start()), outputs)
        val values = answers.start().asFloatBuffer()
        val qualities = quality.start().asFloatBuffer()
        return List(ANSWERS) { index -> PieceAnswer(COLUMNS, ROWS, FloatArray(COLUMNS * ROWS).also(values::get), qualities.get(index).toDouble()) }
    }

    /** The first answers are slower, while the runtime prepares the memory. */
    fun warmUp() {
        eyes.run(picture.start(), features.start())
        ask(PlanPixel(0.0, 0.0))
    }

    private fun ByteBuffer.start() = apply { rewind() }

    override fun close() {
        eyes.close()
        mind.close()
    }
}
