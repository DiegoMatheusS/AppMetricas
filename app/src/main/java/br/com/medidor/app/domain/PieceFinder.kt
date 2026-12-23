package br.com.medidor.app.domain

import kotlin.math.max
import kotlin.math.min

/**
 * Finds loose pieces, thin and hollow ones included, by how they stand out of the table around
 * them. Pieces piled up or of the color of the table are out of its reach.
 */
internal object PieceFinder {
    /** Smallest and largest piece, as parts of the picture. */
    private const val SMALLEST = 1.0 / 1200
    private const val LARGEST = .65
    private const val MOST_PIECES = 200
    /** How much the table may change from one place to the next; less when looking for faint pieces. */
    private const val STEP = 12.0
    private const val STEP_SHARE = .4
    /** Part of the table whose texture is taken as noise, not as pieces. */
    private const val NOISE = .95
    /** The brightest part of a well lit picture. In a darker one, everything stands out less. */
    private const val BRIGHT = 200.0
    private const val DARKEST = .45
    /** Share of the chosen sensitivity that is enough for a piece of ordinary size. */
    private const val ORDINARY = .8
    /** What is smaller than this part of the picture must stand out more, because it may be dirt. */
    private const val SMALL = 1.0 / 300
    private const val SMALL_CONTRAST = 1.7
    /** Dirt is also both much fainter and much smaller than the pieces around it. */
    private const val FAINT = .5
    private const val TINY = .25
    /** Below this, a piece is made of wire or hollow, and has no body that could be split. */
    private const val SOLID = .6
    private const val JOINED = 1.65
    private const val SAME_COLOR = 35

    /** [sample] is a piece known to be whole, whose size tells when others are touching. */
    fun find(pixels: IntArray, width: Int, height: Int, sensitivity: Int = 45, sample: Piece? = null): List<Piece> {
        require(width in 8..1024 && height in 8..1024 && pixels.size == width * height)
        require(sensitivity in 15..100)
        val table = LocalBackground.of(pixels, width, height, min(STEP, sensitivity * STEP_SHARE))
        val difference = IntArray(pixels.size) { table.difference(pixels[it], it % width, it / width) }
        val noise = share(NOISE) { count ->
            for (at in difference.indices) if (table.isTable(at % width, at / width)) count[difference[at]]++
        }
        val bright = share(.99) { count -> for (pixel in pixels) count[brightness(pixel)]++ }
        // A piece needs pixels that clearly stand out; from them it extends through fainter ones.
        val strong = max(sensitivity * ORDINARY * (bright / BRIGHT).coerceIn(DARKEST, 1.0), noise * 2.2)
        val weak = max(strong * .5, noise * 1.3)
        val picture = Picture(pixels, difference, width, height, strong)
        val parts = PieceSegmentation.components(BooleanArray(pixels.size) { difference[it] >= weak }, width, height)
        val whole = parts.mapNotNull { part -> picture.piece(part)?.let { it to part } }
        val single = sample ?: typical(whole.map { it.first })
        val pieces = whole.flatMap { (piece, part) ->
            if (single == null || piece.density < SOLID || piece.pixels < single.pixels * JOINED || piece.colorDistance(single) > SAME_COLOR ||
                sample != null && piece.looksLike(sample)) listOf(piece)
            else PieceSegmentation.split(part, width, height, single.pixels.toDouble()).let { split ->
                if (split.size < 2) listOf(piece) else split.mapNotNull(picture::piece)
            }
        }
        return withoutDirt(pieces, pixels.size * SMALL, strong * SMALL_CONTRAST)
            .sortedByDescending { it.area }.take(MOST_PIECES).withoutParts()
    }

    /** The most repeated piece, when there are at least two alike. */
    private fun typical(pieces: List<Piece>): Piece? {
        if (pieces.size < 3) return null
        return pieces.map { piece -> piece to pieces.count { it.looksLike(piece) && it.pixels.toDouble() / piece.pixels in .75..1.3 } }
            .filter { it.second > 1 }.sortedBy { it.first.pixels }.maxByOrNull { it.second }?.first
    }

    private fun withoutDirt(pieces: List<Piece>, small: Double, clear: Double): List<Piece> {
        val main = pieces.maxByOrNull { it.standsOut * it.size } ?: return pieces
        return pieces.filterNot {
            it.area < small && it.standsOut < clear || it.area < main.area * TINY && it.standsOut < main.standsOut * FAINT
        }
    }

    private val Piece.standsOut get() = contrast ?: 0.0

    /** A drawing or a reflection inside a piece is part of it. The largest pieces come first. */
    private fun List<Piece>.withoutParts(): List<Piece> = fold(emptyList()) { kept, piece ->
        val center = piece.outline.center()
        if (kept.any { it.outline.covers(center) && it.area > piece.area * 2 }) kept else kept + piece
    }

    /** The value that [part] of the counted ones do not exceed. */
    private fun share(part: Double, fill: (IntArray) -> Unit): Int {
        val count = IntArray(256).also(fill)
        var left = (count.sum() * part).toInt()
        var value = 0
        while (value < 255 && left >= count[value]) left -= count[value++]
        return value
    }

    private fun brightness(pixel: Int) = maxOf((pixel ushr 16) and 255, (pixel ushr 8) and 255, pixel and 255)

    private class Picture(
        private val pixels: IntArray, private val difference: IntArray,
        private val width: Int, private val height: Int, private val strong: Double
    ) {
        private val least = max(24.0, pixels.size * SMALLEST)

        /** Null for noise and for what the edge of the picture cuts, whose shape is unknown. */
        fun piece(part: IntArray): Piece? {
            if (part.size > pixels.size * LARGEST || part.size < least / 8) return null
            val top = part.min() / width
            val bottom = part.max() / width
            val first = IntArray(bottom - top + 1) { width }
            val last = IntArray(first.size) { -1 }
            for (at in part) {
                val row = at / width - top
                first[row] = min(first[row], at % width)
                last[row] = max(last[row], at % width)
            }
            val left = first.min()
            val right = last.max()
            if (left <= 1 || top <= 1 || right >= width - 2 || bottom >= height - 2) return null
            val outline = first.indices.filter { last[it] >= 0 }.flatMap { row ->
                val y = (top + row).toDouble()
                listOf(PlanPixel(first[row].toDouble(), y), PlanPixel(first[row].toDouble(), y + 1),
                    PlanPixel(last[row] + 1.0, y), PlanPixel(last[row] + 1.0, y + 1))
            }.convexHull()
            if (outline.area() < least) return null
            val contrast = IntArray(part.size) { difference[part[it]] }.apply { sort() }[part.size * 3 / 4].toDouble()
            if (contrast < strong) return null
            fun mean(shift: Int) = part.sumOf { (pixels[it] ushr shift) and 255 } / part.size
            return Piece(outline, part.size, mean(16), mean(8), mean(0), contrast)
        }
    }
}
