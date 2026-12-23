package br.com.medidor.app.domain

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Chooses, among everything the model sees in a picture, what a person would call a piece. For the
 * model, the chocolate chip, the cookie and the group of cookies are all things; what tells them
 * apart is that pieces repeat and that they fill the place of the group.
 */
internal object PieceSelection {
    /** Shapes that share this much are the same one. */
    private const val SAME = .7
    private const val LARGEST = .45
    private const val INSIDE = .8
    /** Something inside is a part, and not the whole seen again, when it is smaller than this. */
    private const val SMALLER = .8
    /** Pieces of the same kind, side by side, differ less than this in area. */
    private const val ALIKE = 2.0
    /** Part of a group that its pieces take when there are two; more of them leave more space in between. */
    private const val GROUP_FILLED = .4
    private const val LEAST_FILLED = .25
    private const val WHOLE_SOLIDITY = .75
    /** Two halves that make a shape without any hollow are one object. */
    private const val HALVES_SOLIDITY = .94
    private const val OVERLAPPED = .35
    /** A piece takes less than this of a group. */
    private const val MOST_OF_GROUP = .75
    private const val COVERED = .5
    /** With at least this many others alike, what is unlike all of them is not what is being counted. */
    private const val MANY = 5
    /** Worth of each other shape alike when two overlap. */
    private const val SUPPORT = .05
    private const val MOST_SUPPORT = 4

    /** Different shapes seen, each one in its best version. */
    fun distinct(shapes: List<PieceShape>): List<PieceShape> {
        val kept = mutableListOf<PieceShape>()
        for (shape in shapes.sortedByDescending { it.quality }) if (kept.none { same(it, shape) }) kept += shape
        return kept
    }

    private fun same(a: PieceShape, b: PieceShape): Boolean {
        if (min(a.area, b.area) < max(a.area, b.area) * SAME) return false
        val shared = a.shared(b)
        return shared > (a.area + b.area - shared) * SAME
    }

    /**
     * The pieces among the [seen] shapes, in a picture with this many [cells]. The ones found by
     * [contrast] fill what the model missed and put together the parts of an object. A shape that
     * is [wanted] is a piece no matter how odd it is.
     */
    fun pieces(seen: List<PieceShape>, contrast: List<PieceShape>, cells: Int, wanted: (PieceShape) -> Boolean = { false }): List<PieceShape> {
        val clear = distinct(seen).filter { it.area < cells * LARGEST }
        val missed = distinct(unseen(clear)).filter { one -> clear.none { same(it, one) } }
        val shapes = (clear + missed).sortedByDescending { it.area }.supported()
        val found = completed(withoutOverlaps(wholes(shapes)).filterNot { it.shape.cut }, contrast.supported())
        return withoutLeftovers(found) { shape -> shape.byContrast || wanted(shape) || contrast.any { covers(it, shape) } }.map { it.shape }
    }

    /** Whether what the model sees is the same as what stands out from the table, which goes around it more loosely. */
    private fun covers(loose: PieceShape, shape: PieceShape): Boolean {
        val shared = shape.shared(loose)
        return shared > shape.area * INSIDE && shared > loose.area * loose.solidity * COVERED
    }

    /** Of pieces that touch, the model may show the group and all of them but one. The rest of the group is that one. */
    private fun unseen(shapes: List<PieceShape>): List<PieceShape> = shapes.flatMap { group ->
        val inside = shapes.filter { it.area < group.area * MOST_OF_GROUP && it.shared(group) > it.area * INSIDE }
        inside.mapNotNull { one ->
            val alike = mutableListOf(one)
            for (other in inside) if (kin(other, one) && alike.none { it.shared(other) > other.area * OVERLAPPED }) alike += other
            group.without(alike)?.takeIf { kin(it, one) }
        }
    }

    private class Supported(val shape: PieceShape, val support: Int)

    /** Counts, for each shape, how many others are like it somewhere else in the picture. */
    private fun List<PieceShape>.supported() = map { shape ->
        val alike = mutableListOf<PieceShape>()
        for (other in this) if (other !== shape && kin(other, shape) &&
            other.shared(shape) < min(other.area, shape.area) * .15 &&
            alike.none { it.shared(other) > min(it.area, other.area) * .3 }) alike += other
        Supported(shape, alike.size)
    }

    /** Same size and proportions, as two pieces of the same kind. */
    private fun kin(a: PieceShape, b: PieceShape) = close(a.area.toDouble(), b.area.toDouble(), 1.5) &&
        close(a.aspect, b.aspect, 1.35) && close(a.length, b.length, 1.35)

    private fun close(a: Double, b: Double, most: Double) = a / b in 1 / most..most

    /** Takes each object whole and each group as its pieces. The [shapes] go from the largest to the smallest. */
    private fun wholes(shapes: List<Supported>): List<Supported> {
        val inside = shapes.mapIndexed { index, whole ->
            shapes.drop(index + 1).filter {
                it.shape.area < whole.shape.area * SMALLER && it.shape.shared(whole.shape) > it.shape.area * INSIDE
            }
        }
        val groups = HashSet<Supported>()
        for (index in shapes.indices.reversed()) {
            val direct = mutableListOf<Supported>()
            for (part in inside[index]) if (direct.none { it.shape.shared(part.shape) > part.shape.area * .5 }) direct += part
            if (isGroup(shapes[index], direct) || direct.any { it in groups && it.shape.area > shapes[index].shape.area * GROUP_FILLED })
                groups += shapes[index]
        }
        val parts = HashSet<Supported>()
        return shapes.filterIndexed { index, whole ->
            (whole !in groups && whole !in parts).also { if (it) parts += inside[index] }
        }
    }

    private fun isGroup(whole: Supported, parts: List<Supported>): Boolean {
        fun fills(pieces: List<Supported>) = pieces.size > 1 &&
            pieces.sumOf { it.shape.area } > whole.shape.area * max(LEAST_FILLED, GROUP_FILLED * sqrt(2.0 / pieces.size))
        val same = parts.largest { a, b -> kin(a, b) }
        // Two pieces that touch leave a hollow. When they do not, they are pieces if there are others of them alone.
        if (fills(same)) return same.size > 2 || whole.shape.solidity <= HALVES_SOLIDITY || same.maxOf { it.support } >= 2 * (whole.support + 1)
        val alike = parts.largest { a, b -> close(a.area.toDouble(), b.area.toDouble(), ALIKE) }
        if (!fills(alike)) return false
        val support = alike.maxOf { it.support }
        // Pens with cap and body: there are as many pens as there are caps.
        if (whole.support > 0 && whole.shape.solidity > WHOLE_SOLIDITY && support <= whole.support * 2 + 1) return false
        return alike.size > 2 || whole.shape.solidity <= HALVES_SOLIDITY || support > 2
    }

    /** The most shapes [alike] one of them, or the largest ones when there are as many. */
    private fun List<Supported>.largest(alike: (PieceShape, PieceShape) -> Boolean): List<Supported> =
        map { one -> filter { alike(it.shape, one.shape) } }.maxWithOrNull(compareBy({ it.size }, { it.sumOf { part -> part.shape.area } })).orEmpty()

    private fun withoutOverlaps(shapes: List<Supported>): List<Supported> {
        val kept = mutableListOf<Supported>()
        for (one in shapes.sortedByDescending { it.shape.quality + SUPPORT * min(MOST_SUPPORT, it.support) })
            if (kept.all { it.shape.shared(one.shape) < min(it.shape.area, one.shape.area) * OVERLAPPED }) kept += one
        return kept
    }

    private fun completed(pieces: List<Supported>, contrast: List<Supported>): List<Supported> = contrast.fold(pieces) { kept, loose ->
        val shared = kept.associateWith { it.shape.shared(loose.shape) }
        val inside = kept.filter { shared.getValue(it) > it.shape.area * INSIDE }
        when {
            shared.values.sum() < loose.shape.area * .1 -> kept + loose
            inside.size < 2 || (kept - inside.toSet()).any { shared.getValue(it) > it.shape.area * .1 } -> kept
            areParts(inside, loose) -> kept - inside.toSet() + loose
            else -> kept
        }
    }

    /** Whether the shapes [inside] of what stands out alone from the table are its parts, instead of pieces that touch. */
    private fun areParts(inside: List<Supported>, loose: Supported): Boolean {
        val areas = inside.map { it.shape.area }.sortedDescending()
        return areas[0] >= areas[1] * ALIKE ||
            inside.size == 2 && !kin(inside[0].shape, inside[1].shape) && loose.support >= 2 && inside.all { it.support < loose.support }
    }

    /**
     * What is left between the pieces, or of them, also looks like a thing to the model. What
     * [standsAlone] on the table is not that.
     */
    private fun withoutLeftovers(pieces: List<Supported>, standsAlone: (PieceShape) -> Boolean): List<Supported> {
        if (pieces.size < 3) return pieces
        val ordinary = pieces.map { it.shape.area }.sorted()[pieces.size / 2]
        val usual = pieces.filter { it.shape.area > ordinary / 2 }.maxOf { it.support }
        return pieces.filter { one ->
            val shape = one.shape
            val small = shape.area < ordinary / 2
            fun squeezed() = shape.surroundedBy(pieces.map { it.shape }.filter { it !== shape && it.area > shape.area * .7 }) > .25
            when {
                shape.area < ordinary / 8 -> false
                standsAlone(shape) -> true
                small && one.support < usual / 2 -> false
                one.support == 0 && (usual >= MANY || shape.solidity < .7) -> false
                else -> !((small || shape.solidity < .8) && squeezed())
            }
        }
    }
}
