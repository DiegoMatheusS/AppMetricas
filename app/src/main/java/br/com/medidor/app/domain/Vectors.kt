package br.com.medidor.app.domain

import kotlin.math.atan2
import kotlin.math.sqrt

internal fun plus(a: Point3d, b: Point3d) = Point3d(a.x + b.x, a.y + b.y, a.z + b.z)
internal fun minus(a: Point3d, b: Point3d) = Point3d(a.x - b.x, a.y - b.y, a.z - b.z)
internal fun times(a: Point3d, k: Double) = Point3d(a.x * k, a.y * k, a.z * k)
internal fun dot(a: Point3d, b: Point3d) = a.x * b.x + a.y * b.y + a.z * b.z
internal fun cross(a: Point3d, b: Point3d) = Point3d(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)
internal fun norm(a: Point3d) = sqrt(dot(a, a))
internal fun angle(a: Point3d, b: Point3d) = atan2(norm(cross(a, b)), dot(a, b))
internal fun unit(a: Point3d): Point3d? {
    val size = norm(a)
    return if (size.isFinite() && size > 1e-9) times(a, 1 / size) else null
}
