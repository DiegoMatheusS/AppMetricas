package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.ln

/**
 * Pieces counted while the camera moves. It follows each piece from one picture to the next and
 * keeps only the ones like the piece chosen by the person. Use it from one thread.
 */
internal class PieceCounting {
    private companion object {
        /** The chosen piece tells how much the others stand out, with some room for shade. */
        const val SHADE = .5
        const val LEAST_SENSITIVITY = 15
        /** How far a piece may go between two pictures, and how much it may change, relative to its size. */
        const val REACH = .5
        const val RESIZED = 1.25
        /** What has inside it two pieces smaller than this part of it is a group. */
        const val PART = .7
        /** Pieces of the same kind, nearer or farther from the camera. */
        const val SAME_SIZE = 1.35
    }

    /** [search] is the last one that found it. */
    private class Known(val id: Int, val piece: Piece, val search: Int)

    private var known = emptyList<Known>()
    private var nextId = 0
    /** The last search did not say yet what happened to all the pieces found before it. */
    var unsettled = false
        private set
    /** The chosen piece as it was when the person touched it. */
    var sample: Piece? = null
        private set
    /** Follows the size of the counted pieces, which grow when the camera gets closer. */
    private var sampleSize = 0.0
    val filtering get() = sample != null

    /** Contrast to look for in the next picture when the [usual] one is this. */
    fun sensitivity(usual: Int): Int {
        val contrast = sample?.contrast ?: return usual
        return minOf(usual, (contrast * SHADE).toInt()).coerceAtLeast(LEAST_SENSITIVITY)
    }

    /** The chosen piece with the size that the others like it have now. */
    val model: Piece? get() = sample?.scaled(sampleSize)

    fun reset() {
        forget()
        sample = null
    }

    /** The camera went somewhere else; the chosen piece is still the same. */
    fun forget() {
        known = emptyList()
        unsettled = false
    }

    /**
     * Takes the pieces [found] until now by a [search]. When it is [complete], what it did not find
     * is gone; before that, the pieces of the search before it stay, and a group is not taken for a piece.
     */
    fun update(found: List<Piece>, search: Int, complete: Boolean = true) {
        val before = known.toMutableList()
        val sure = if (complete) found else found.filter { piece ->
            known.count { it.search != search && it.piece.area < piece.area * PART && piece.contains(it.piece.center) } < 2
        }
        val now = sure.sortedBy { it.center.y }.map { piece ->
            val same = before.filter { piece.center.distanceTo(it.piece.center) <= it.piece.size * REACH && similarSize(piece.size, it.piece.size, RESIZED) }
                .minByOrNull { piece.center.distanceTo(it.piece.center) }
            before.remove(same)
            Known(same?.id ?: nextId++, piece, search)
        }
        val waiting = if (complete) emptyList() else before.filter { old ->
            old.search != search && sure.none { it.contains(old.piece.center) || old.piece.contains(it.center) }
        }
        known = (now + waiting).sortedBy { it.id }
        unsettled = waiting.isNotEmpty() || sure.size < found.size
    }

    /** The camera moved over a picture of this size. Pieces that left it do not count. */
    fun move(by: PlaneMove, width: Int, height: Int) {
        known = known.map { Known(it.id, it.piece.moved(by), it.search) }
            .filter { it.piece.center.x in 0.0..width.toDouble() && it.piece.center.y in 0.0..height.toDouble() }
    }

    /** Counts only the pieces like the one at [point]. False when there is none within [margin] of it. */
    fun choose(point: PlanPixel, margin: Double): Boolean {
        choose(known.map { it.piece }.at(point, margin) ?: return false)
        return true
    }

    /** Counts only the pieces like [piece]. */
    fun choose(piece: Piece) {
        sample = piece
        sampleSize = piece.size
    }

    /** The pieces that count. Each one keeps its place in the list. */
    fun counted(): List<Piece> {
        val pieces = known.map { it.piece }
        val chosen = sample ?: return pieces
        val alike = pieces.filter { it.looksLike(chosen) }
        val nearest = alike.minByOrNull { abs(ln(it.size / sampleSize)) } ?: return emptyList()
        val scale = if (similarSize(nearest.size, sampleSize, SAME_SIZE)) sampleSize else nearest.size
        val same = alike.filter { similarSize(it.size, scale, SAME_SIZE) }
        sampleSize = same.map { it.size }.sorted()[same.size / 2]
        return same
    }

    private fun similarSize(a: Double, b: Double, most: Double) = a / b in 1 / most..most
}

/** The piece at [point] or, when a finger missed it by less than [margin], the closest one. */
internal fun List<Piece>.at(point: PlanPixel, margin: Double): Piece? =
    filter { it.contains(point) }.minByOrNull { it.area } ?: minByOrNull { it.distanceTo(point) }?.takeIf { it.distanceTo(point) <= margin }
