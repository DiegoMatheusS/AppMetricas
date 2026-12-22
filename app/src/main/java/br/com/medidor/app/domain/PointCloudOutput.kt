package br.com.medidor.app.domain

import java.io.Writer
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Coloured ASCII PLY in metres, Z up and centred on the object's base. */
object PlyExporter {
    fun write(result: ObjectScanResult, writer: Writer) {
        val points = result.points
        require(points.size > 0) { "O objeto não tem pontos para exportar." }
        writer.write("ply\nformat ascii 1.0\ncomment App Metricas - unidades em metros\n")
        writer.write("element vertex ${points.size}\nproperty float x\nproperty float y\nproperty float z\n")
        writer.write("property uchar red\nproperty uchar green\nproperty uchar blue\nend_header\n")
        for (i in 0 until points.size) {
            val color = points.colors[i]
            writer.write(String.format(Locale.US, "%.4f %.4f %.4f %d %d %d\n",
                points.x(i) - result.box.centerX, -(points.z(i) - result.box.centerZ), points.y(i) - result.box.floorY,
                (color shr 16) and 255, (color shr 8) and 255, color and 255))
        }
        writer.flush()
    }
}

/** Small software renderer for the orbit preview; nearer points hide the farther ones. */
object PointCloudRaster {
    fun render(result: ObjectScanResult, size: Int, yaw: Double, elevation: Double, zoom: Double, background: Int): IntArray {
        require(size > 0)
        val pixels = IntArray(size * size) { background }
        val nearest = FloatArray(size * size) { Float.POSITIVE_INFINITY }
        val box = result.box
        val diagonal = kotlin.math.sqrt(box.length * box.length + box.width * box.width + box.height * box.height)
        val scale = size * .9 / diagonal.coerceAtLeast(.01) * zoom
        val radius = (scale * .005).roundToInt().coerceIn(1, 5)
        val points = result.points
        for (i in 0 until points.size) {
            val x = points.x(i) - box.centerX
            val y = points.y(i) - box.floorY - box.height / 2
            val z = points.z(i) - box.centerZ
            val right = x * cos(yaw) - z * sin(yaw)
            val toward = x * sin(yaw) + z * cos(yaw)
            val up = y * cos(elevation) - toward * sin(elevation)
            val depth = -(toward * cos(elevation) + y * sin(elevation)).toFloat()
            val column = (size / 2 + right * scale).roundToInt()
            val row = (size / 2 - up * scale).roundToInt()
            for (r in row - radius..row + radius) for (c in column - radius..column + radius) {
                if (r !in 0 until size || c !in 0 until size) continue
                val target = r * size + c
                if (depth < nearest[target]) {
                    nearest[target] = depth
                    pixels[target] = points.colors[i]
                }
            }
        }
        return pixels
    }
}
