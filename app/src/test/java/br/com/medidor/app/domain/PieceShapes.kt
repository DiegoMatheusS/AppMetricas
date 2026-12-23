package br.com.medidor.app.domain

/** Shapes drawn on a grid, to test the search of pieces without the model. */
internal object PieceShapes {
    const val WIDTH = 192
    const val HEIGHT = 256

    fun answer(quality: Double = .95, width: Int = WIDTH, height: Int = HEIGHT, inside: (x: Int, y: Int) -> Boolean) =
        PieceAnswer(width, height, FloatArray(width * height) { if (inside(it % width, it / width)) 10f else -10f }, quality)

    fun disc(x: Int, y: Int, radius: Int): (Int, Int) -> Boolean =
        { column, row -> (column - x) * (column - x) + (row - y) * (row - y) <= radius * radius }

    fun box(left: Int, top: Int, width: Int, height: Int): (Int, Int) -> Boolean =
        { column, row -> column in left until left + width && row in top until top + height }

    infix fun ((Int, Int) -> Boolean).or(other: (Int, Int) -> Boolean): (Int, Int) -> Boolean = { x, y -> this(x, y) || other(x, y) }

    fun shape(quality: Double = .95, inside: (Int, Int) -> Boolean): PieceShape {
        val at = (0 until WIDTH * HEIGHT).first { inside(it % WIDTH, it / WIDTH) }
        return checkNotNull(PieceShape.of(answer(quality, inside = inside), at % WIDTH to at / WIDTH))
    }

    /** What contrast with the table finds: only the outline. */
    fun loose(inside: (Int, Int) -> Boolean): PieceShape =
        checkNotNull(PieceShape.of(shape(inside = inside).outline, WIDTH, HEIGHT, .76))
}
