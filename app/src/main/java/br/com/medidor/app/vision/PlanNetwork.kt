package br.com.medidor.app.vision

import android.content.Context
import br.com.medidor.app.domain.PlanMasks
import br.com.medidor.app.domain.PlanRaster
import java.io.Closeable

/** Tells the walls, doors and windows of a square gray picture of a plan. */
internal interface PlanSight {
    /** Pixels on each side of the picture. */
    val size: Int
    /** [gray] goes row by row, from 0 (black) to 255 (white). */
    fun look(gray: ByteArray): PlanMasks
}

/** The network trained for the app, running on the processor of the phone. Use it from one thread at a time. */
internal class PlanNetwork(context: Context) : PlanSight, Closeable {
    private companion object {
        const val FILE = "floor_plan.tflite"
        const val KINDS = 3
    }

    private val interpreter = openModel(context, FILE)
    override val size: Int = interpreter.getInputTensor(0).shape()[1]

    override fun look(gray: ByteArray): PlanMasks {
        require(gray.size == size * size)
        val input = modelNumbers(gray.size)
        for (value in gray) input.putFloat((value.toInt() and 255).toFloat())
        input.rewind()
        val output = modelNumbers(gray.size * KINDS)
        interpreter.run(input, output)
        output.rewind()
        val masks = List(KINDS) { ByteArray(gray.size) }
        for (index in gray.indices) for (mask in masks) mask[index] = (output.float * 255).toInt().coerceIn(0, 255).toByte()
        val (walls, doors, windows) = masks.map { PlanRaster(size, size, it) }
        return PlanMasks(walls, doors, windows)
    }

    override fun close() = interpreter.close()
}
