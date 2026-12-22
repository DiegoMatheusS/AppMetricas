package br.com.medidor.app.domain

import java.io.DataInputStream
import java.io.DataOutputStream
import java.text.NumberFormat
import java.util.Locale

data class ObjectScanInfo(
    val name: String, val createdAt: Long, val box: ObjectBox,
    /** Sides filmed out of [ObjectScanCoverage.SIDES]. */
    val sidesSeen: Int, val seenFromAbove: Boolean
)

/** Compact versioned file: the summary comes first so lists never load the points. */
object ObjectScanCodec {
    private const val MAGIC = 0x414D4F53
    private const val VERSION = 1
    const val MAXIMUM_POINTS = 20_000

    fun write(info: ObjectScanInfo, points: ScanPoints, output: DataOutputStream) {
        require(points.size in 1..MAXIMUM_POINTS)
        output.writeInt(MAGIC)
        output.writeInt(VERSION)
        output.writeUTF(info.name)
        output.writeLong(info.createdAt)
        with(info.box) { doubleArrayOf(centerX, centerZ, floorY, length, width, height, angleRadians) }
            .forEach(output::writeDouble)
        output.writeInt(info.sidesSeen)
        output.writeBoolean(info.seenFromAbove)
        output.writeInt(points.size)
        points.xyz.forEach(output::writeFloat)
        points.colors.forEach(output::writeInt)
        output.flush()
    }

    fun readInfo(input: DataInputStream): ObjectScanInfo {
        require(input.readInt() == MAGIC && input.readInt() == VERSION) { "Arquivo de escaneamento inválido." }
        val name = input.readUTF()
        val createdAt = input.readLong()
        val values = DoubleArray(7) { input.readDouble() }
        require(values.all { it.isFinite() } && values.slice(3..5).all { it > 0 }) { "Medidas inválidas." }
        return ObjectScanInfo(name, createdAt,
            ObjectBox(values[0], values[1], values[2], values[3], values[4], values[5], values[6]),
            input.readInt(), input.readBoolean())
    }

    fun read(input: DataInputStream): Pair<ObjectScanInfo, ScanPoints> {
        val info = readInfo(input)
        val count = input.readInt()
        require(count in 1..MAXIMUM_POINTS) { "Quantidade de pontos inválida." }
        val xyz = FloatArray(count * 3) { input.readFloat() }
        require(xyz.all { it.isFinite() }) { "Pontos inválidos." }
        return info to ScanPoints(xyz, IntArray(count) { input.readInt() })
    }
}

/** Whole centimetres: depth from motion does not support a finer reading. */
object ObjectScanText {
    private val locale = Locale.forLanguageTag("pt-BR")

    fun length(meters: Double): String =
        if (meters >= 1) "${NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 2; maximumFractionDigits = 2
        }.format(meters)} m" else "${Math.round(meters * 100)} cm"

    fun summary(box: ObjectBox): String =
        "${length(box.length)} × ${length(box.width)} × ${length(box.height)}"
}
