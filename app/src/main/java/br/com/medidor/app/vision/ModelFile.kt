package br.com.medidor.app.vision

import android.content.Context
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import org.tensorflow.lite.Interpreter

/** Opens a model that comes with the app, to run on the processor of the phone. */
internal fun openModel(context: Context, name: String): Interpreter = Interpreter(
    context.assets.openFd("models/$name").use { asset ->
        FileInputStream(asset.fileDescriptor).use {
            it.channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.declaredLength)
        }
    },
    // The other half of the cores is left for tracking the camera and drawing.
    Interpreter.Options().setNumThreads((Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4))
)

/** Memory shared with a model, for this many numbers. */
internal fun modelNumbers(count: Int): ByteBuffer = ByteBuffer.allocateDirect(count * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
