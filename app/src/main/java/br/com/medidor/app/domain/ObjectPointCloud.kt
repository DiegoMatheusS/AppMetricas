package br.com.medidor.app.domain

import kotlin.math.floor

/** Points in metres, Y up, with one ARGB colour each. */
class ScanPoints(val xyz: FloatArray, val colors: IntArray) {
    init { require(xyz.size == colors.size * 3) }
    val size: Int get() = colors.size
    fun x(index: Int) = xyz[index * 3]
    fun y(index: Int) = xyz[index * 3 + 1]
    fun z(index: Int) = xyz[index * 3 + 2]

    fun select(indices: IntArray): ScanPoints {
        val points = FloatArray(indices.size * 3)
        val tint = IntArray(indices.size)
        indices.forEachIndexed { target, source ->
            xyz.copyInto(points, target * 3, source * 3, source * 3 + 3)
            tint[target] = colors[source]
        }
        return ScanPoints(points, tint)
    }

    /** Evenly spaced subset, so previews and files stay small. */
    fun limited(maximum: Int): ScanPoints {
        require(maximum > 0)
        return if (size <= maximum) this
        else select(IntArray(maximum) { (it.toLong() * size / maximum).toInt() })
    }
}

/**
 * Averages depth samples in small cells. A cell is trusted only after it is seen from several
 * camera positions, which discards the floating samples that depth from motion leaves at borders.
 */
class ObjectPointCloud(private val cellMeters: Float = .01f, private val maximumCells: Int = 120_000) {
    private class Cell {
        var samples = 0
        var captures = 0
        var lastCapture = 0
        var x = 0.0; var y = 0.0; var z = 0.0
        var red = 0L; var green = 0L; var blue = 0L
    }

    private val cells = HashMap<Long, Cell>()
    private var capture = 0
    val captures: Int get() = capture

    init { require(cellMeters > 0f && maximumCells > 0) }

    fun beginCapture() { capture++ }

    fun add(x: Float, y: Float, z: Float, color: Int) {
        check(capture > 0) { "Inicie uma captura antes de adicionar pontos." }
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return
        val key = gridKey(x, y, z, cellMeters)
        val cell = cells[key] ?: if (cells.size >= maximumCells) return else Cell().also { cells[key] = it }
        cell.samples++
        cell.x += x; cell.y += y; cell.z += z
        cell.red += (color shr 16) and 255
        cell.green += (color shr 8) and 255
        cell.blue += color and 255
        if (cell.lastCapture != capture) {
            cell.lastCapture = capture
            cell.captures++
        }
    }

    fun confirmed(minimumCaptures: Int = 3): ScanPoints {
        val trusted = cells.values.filter { it.captures >= minimumCaptures }
        val xyz = FloatArray(trusted.size * 3)
        val colors = IntArray(trusted.size)
        trusted.forEachIndexed { index, cell ->
            xyz[index * 3] = (cell.x / cell.samples).toFloat()
            xyz[index * 3 + 1] = (cell.y / cell.samples).toFloat()
            xyz[index * 3 + 2] = (cell.z / cell.samples).toFloat()
            colors[index] = (255 shl 24) or ((cell.red / cell.samples).toInt() shl 16) or
                ((cell.green / cell.samples).toInt() shl 8) or (cell.blue / cell.samples).toInt()
        }
        return ScanPoints(xyz, colors)
    }

    fun clear() {
        cells.clear()
        capture = 0
    }
}

private const val GRID_OFFSET = 1 shl 20
private const val GRID_MASK = (1L shl 21) - 1

internal fun gridKey(x: Int, y: Int, z: Int): Long =
    ((x + GRID_OFFSET).toLong() and GRID_MASK shl 42) or
        ((y + GRID_OFFSET).toLong() and GRID_MASK shl 21) or
        ((z + GRID_OFFSET).toLong() and GRID_MASK)

internal fun gridKey(x: Float, y: Float, z: Float, cell: Float): Long =
    gridKey(floor(x / cell).toInt(), floor(y / cell).toInt(), floor(z / cell).toInt())
