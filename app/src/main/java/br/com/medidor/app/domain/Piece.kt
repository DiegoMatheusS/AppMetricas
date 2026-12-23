package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A loose piece on the table. The [outline] goes around it without following its hollows, so a
 * paper clip and a coin are both described by the space they take and by how much of it is filled.
 */
internal class Piece(
    val outline: ConvexShape,
    /** How many pixels of the picture belong to the piece itself. */
    val pixels: Int,
    val red: Int, val green: Int, val blue: Int,
    /** How much it stands out of the table. */
    val contrast: Double
) {
    val center: PlanPixel = outline.center()
    val area: Double = outline.area()
    /** Side of a square with the same area. */
    val size: Double = sqrt(area)
    private val extent = outline.extent()
    val length get() = extent.first
    val breadth get() = extent.second
    val aspect get() = length / breadth
    /** Part of the narrowest rectangle that the outline takes: 1 for a box, .79 for a disc, .5 for a triangle. */
    val squareness get() = (area / (length * breadth)).coerceAtMost(1.0)
    /** Part of the outline that is really covered: near 1 for a coin and .4 for a paper clip. */
    val density get() = (pixels / area).coerceAtMost(1.0)
    val box get() = CountRegion(outline.minOf { it.x }.toInt(), outline.minOf { it.y }.toInt(),
        outline.maxOf { it.x }.toInt() - 1, outline.maxOf { it.y }.toInt() - 1, area.toInt())

    fun contains(point: PlanPixel) = outline.covers(point)

    fun distanceTo(point: PlanPixel): Double =
        if (contains(point)) 0.0 else outline.sides().minOf { it.distanceTo(point) }

    /** The same piece when it is seen to be larger than it was. */
    fun within(outline: ConvexShape) = Piece(outline, pixels, red, green, blue, contrast)

    fun scaled(size: Double): Piece = (size / this.size).let { times ->
        Piece(outline.map { it * times }, (pixels * times * times).toInt(), red, green, blue, contrast)
    }

    /** This piece with the pixels of another [part] of it. */
    fun with(part: Piece): Piece {
        val all = pixels + part.pixels
        fun mean(own: Int, other: Int) = (own * pixels + other * part.pixels) / all
        return Piece(outline, all, mean(red, part.red), mean(green, part.green), mean(blue, part.blue),
            (contrast * pixels + part.contrast * part.pixels) / all)
    }

    fun colorDistance(other: Piece): Int =
        maxOf(abs(red - other.red), abs(green - other.green), abs(blue - other.blue))

    /** Same shape, color and brightness, whatever the size. */
    fun looksLike(other: Piece): Boolean =
        aspect / other.aspect in 1 / ASPECT..ASPECT &&
            density / other.density in 1 / DENSITY..DENSITY &&
            abs(squareness - other.squareness) <= SQUARENESS &&
            contrast / other.contrast in 1 / CONTRAST..CONTRAST && colorDistance(other) <= COLOR

    private companion object {
        const val ASPECT = 1.5
        const val DENSITY = 1.8
        const val SQUARENESS = .15
        const val CONTRAST = 1.8
        const val COLOR = 65
    }
}
