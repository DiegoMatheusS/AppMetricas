package br.com.medidor.app.domain

import kotlin.math.abs
import kotlin.math.hypot

/** A position or direction in image pixels. Normalized coordinates would distort angles on non-square images. */
internal data class PlanPixel(val x: Double, val y: Double) {
    val length: Double get() = hypot(x, y)

    operator fun plus(other: PlanPixel) = PlanPixel(x + other.x, y + other.y)
    operator fun minus(other: PlanPixel) = PlanPixel(x - other.x, y - other.y)
    operator fun times(factor: Double) = PlanPixel(x * factor, y * factor)

    fun dot(other: PlanPixel) = x * other.x + y * other.y
    fun cross(other: PlanPixel) = x * other.y - y * other.x
    fun normal() = PlanPixel(-y, x)
    fun unit(): PlanPixel? = length.takeIf { it > 1e-9 }?.let { PlanPixel(x / it, y / it) }
    fun distanceTo(other: PlanPixel) = (this - other).length
}

/** Infinite line through [origin]; [direction] has length 1. */
internal data class PixelLine(val origin: PlanPixel, val direction: PlanPixel) {
    fun distanceTo(point: PlanPixel) = abs(direction.cross(point - origin))
    fun nearestTo(point: PlanPixel) = origin + direction * direction.dot(point - origin)

    /** Null when the lines are within about six degrees of parallel and meet too far away to be useful. */
    fun intersection(other: PixelLine): PlanPixel? {
        val cross = direction.cross(other.direction)
        if (abs(cross) < .1) return null
        return origin + direction * ((other.origin - origin).cross(other.direction) / cross)
    }
}

internal data class PixelSegment(val start: PlanPixel, val end: PlanPixel) {
    val vector: PlanPixel get() = end - start
    val line: PixelLine? get() = vector.unit()?.let { PixelLine(start, it) }

    /** Position of the closest point along the segment, 0 at the start and 1 at the end. */
    fun fractionOf(point: PlanPixel): Double {
        val squared = vector.dot(vector)
        return if (squared < 1e-9) 0.0 else ((point - start).dot(vector) / squared).coerceIn(0.0, 1.0)
    }

    fun at(fraction: Double) = start + vector * fraction
    fun nearestTo(point: PlanPixel) = at(fractionOf(point))
    fun distanceTo(point: PlanPixel) = nearestTo(point).distanceTo(point)
}

internal fun PlanFloor.pixel(point: PlanPoint) =
    PlanPixel(point.x.toDouble() * imageWidth, point.y.toDouble() * imageHeight)

internal fun PlanFloor.segment(wall: PlanWall) = PixelSegment(pixel(wall.start), pixel(wall.end))

/** Imported and recognized walls may miss each other by a pixel or two and still be the same corner. */
internal val PlanFloor.joinReach: Double get() = maxOf(1.5, maxOf(imageWidth, imageHeight) * .002)

/** Null when the pixel is outside the image, allowing only for rounding. */
internal fun PlanFloor.pointAt(pixel: PlanPixel): PlanPoint? {
    if (imageWidth <= 0 || imageHeight <= 0) return null
    val x = pixel.x / imageWidth
    val y = pixel.y / imageHeight
    if (!x.isFinite() || !y.isFinite() || x !in -1e-6..1.000001 || y !in -1e-6..1.000001) return null
    return PlanPoint(x.toFloat().coerceIn(0f, 1f), y.toFloat().coerceIn(0f, 1f))
}
