package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.ln

/**
 * Pieces counted while the camera moves. It follows each piece from one picture to the next, so
 * what a closer look learned about it is not lost, and keeps only the ones like the piece chosen
 * by the person. Use it from one thread.
 */
internal class PieceCounting {
    companion object {
        /** Sensitivity at which even a piece almost of the color of the table appears, together with much that is not a piece. */
        const val FAINT = 15
        /** The chosen piece tells how much the others stand out, with some room for shade. */
        private const val SHADE = .5
        /** How far a piece may go between two pictures, and how much it may change, relative to its size. */
        private const val REACH = .5
        private const val RESIZED = 1.25
        /** Pieces of the same kind, nearer or farther from the camera. */
        private const val SAME_SIZE = 1.35
    }

    class Seen(val id: Int, val piece: Piece, val look: PieceLook?)

    private var seen = emptyList<Seen>()
    private var nextId = 0
    private var sample: Piece? = null
    /** Follows the size of the counted pieces, which grow when the camera gets closer. */
    private var sampleSize = 0.0
    /** The chosen piece blends with the table: at this contrast, only what a closer look confirms is a piece. */
    var faint = false
        private set
    val filtering get() = sample != null

    /** How the next picture should be searched when the person asked for the [usual] sensitivity. */
    fun sensitivity(usual: Int): Int {
        val chosen = sample
        return if (faint) FAINT else if (chosen == null) usual else minOf(usual, (chosen.contrast * SHADE).toInt()).coerceAtLeast(FAINT)
    }

    /** The chosen piece with the size that the others like it have now. */
    val model: Piece? get() = sample?.scaled(sampleSize)

    /** Pieces that still need a closer look, first the ones that count. */
    val waiting: List<Seen> get() {
        val chosen = sample
        return seen.filter { it.look == null && (!faint || chosen == null || it.piece.looksLike(chosen)) }
            .sortedByDescending { chosen == null || it.piece.looksLike(chosen) }
    }

    fun reset() {
        seen = emptyList()
        sample = null
        faint = false
    }

    /** Takes the pieces [found] in a new picture and answers which ones count. Each one keeps its place in the list. */
    fun update(found: List<Piece>): List<Piece> {
        val before = seen.toMutableList()
        seen = found.sortedBy { it.center.y }.map { piece ->
            val same = before.filter { piece.center.distanceTo(it.piece.center) <= it.piece.size * REACH && similarSize(piece.size, it.piece.size, RESIZED) }
                .minByOrNull { piece.center.distanceTo(it.piece.center) }
            if (same == null) Seen(nextId++, piece, null)
            else { before.remove(same); Seen(same.id, piece, same.look?.moved(piece.center - same.piece.center)) }
        }.sortedBy { it.id }
        return counted()
    }

    /** [look] is about the piece [of] an earlier picture; it may have moved since then. */
    fun learn(of: Seen, look: PieceLook) {
        seen = seen.map { if (it.id == of.id) Seen(it.id, it.piece, look.moved(it.piece.center - of.piece.center)) else it }
    }

    /** Counts only the pieces like the one at [point]. False when there is none within [margin] of it. */
    fun choose(point: PlanPixel, margin: Double): Boolean {
        val piece = pieces().at(point, margin) ?: return false
        faint = false
        choose(piece)
        return true
    }

    /** Counts only the pieces like [piece], which stands out too little to be found without a closer look. */
    fun chooseFaint(piece: Piece) {
        faint = true
        seen = emptyList()
        choose(piece)
    }

    private fun choose(piece: Piece) {
        sample = piece
        sampleSize = piece.size
    }

    fun counted(): List<Piece> {
        val pieces = pieces()
        val chosen = sample ?: return pieces
        val alike = pieces.filter { it.looksLike(chosen) }
        val nearest = alike.minByOrNull { abs(ln(it.size / sampleSize)) } ?: return emptyList()
        val scale = if (similarSize(nearest.size, sampleSize, SAME_SIZE)) sampleSize else nearest.size
        val same = alike.filter { similarSize(it.size, scale, SAME_SIZE) }
        sampleSize = same.map { it.size }.sorted()[same.size / 2]
        return same
    }

    /** The pieces seen, with the ones that were parts of the same object put together. */
    private fun pieces(): List<Piece> {
        val whole = mutableListOf<Piece>()
        val alone = mutableListOf<Piece>()
        for (one in seen) when (val look = one.look) {
            is PieceLook.PartOf -> {
                val at = whole.indexOfFirst { it.contains(look.outline.center()) }
                if (at < 0) whole += one.piece.within(look.outline) else whole[at] = whole[at].with(one.piece)
            }
            PieceLook.Confirmed -> alone += one.piece
            else -> if (!faint) alone += one.piece
        }
        return whole + alone.filter { piece -> whole.none { it.contains(piece.center) } }
    }

    private fun similarSize(a: Double, b: Double, most: Double) = a / b in 1 / most..most

    private fun PieceLook.moved(by: PlanPixel) = if (this is PieceLook.PartOf) PieceLook.PartOf(outline.map { it + by }) else this
}

/** The piece at [point] or, when a finger missed it by less than [margin], the closest one. */
internal fun List<Piece>.at(point: PlanPixel, margin: Double): Piece? =
    filter { it.contains(point) }.minByOrNull { it.area } ?: minByOrNull { it.distanceTo(point) }?.takeIf { it.distanceTo(point) <= margin }
