package br.com.medidor.app.domain

/**
 * Finds the pieces of one picture by asking the segmentation model what is at each point of it.
 * The first questions skip what is already known, so the result comes soon; the others, asked
 * while there is time, find what the first ones missed. Use it from one thread.
 */
internal class PieceSearch(
    private val pixels: IntArray, private val width: Int, private val height: Int,
    /** Pieces found by contrast in the same picture. */
    loose: List<Piece>,
    /** Looks at this point first. */
    first: PlanPixel? = null,
    /** Kind of piece the person asked for. */
    private val sample: Piece? = null,
    /** Answers about a point of the input of the model. */
    private val ask: (PlanPixel) -> List<PieceAnswer>
) {
    private companion object {
        /** Distance between questions, in pixels of the input. */
        const val STEP = 64
        const val GOOD = .8
        const val LOOSE_QUALITY = .76
        /** A thing larger than this part of the picture is the table, or something under it. */
        const val TABLE = .3
        /** The table is known where the model is this sure; near a small piece, it hesitates. */
        const val SURE = 6f
    }

    private val view = PieceModelView(width, height)
    private val columns = view.usedWidth / PieceModelView.CELL
    private val rows = view.usedHeight / PieceModelView.CELL
    private val contrast = loose.mapNotNull { piece ->
        PieceShape.of(piece.outline.map { view.toModel(it) * (1.0 / PieceModelView.CELL) }, columns, rows, LOOSE_QUALITY)
    }
    private val known = BooleanArray(columns * rows)
    private var seen = emptyList<PieceShape>()
    private val touched = first?.let(view::toModel)
    private val soon = ArrayDeque(listOfNotNull(touched) + loose.map { view.toModel(it.center) } + grid())
    private val later = ArrayDeque<PlanPixel>()

    /** The whole picture was seen once. */
    val overviewDone get() = soon.isEmpty()
    /** There is nothing left to ask. */
    val done get() = soon.isEmpty() && later.isEmpty()

    /** From sparse to dense. */
    private fun grid(): List<PlanPixel> = listOf(4, 2, 1).flatMap { every ->
        fun places(length: Int) = (every / 2 * STEP + STEP / 2 until length step every * STEP).map { it.toDouble() }
        places(view.usedHeight).flatMap { y -> places(view.usedWidth).map { x -> PlanPixel(x, y) } }
    }.distinct()

    /** Asks at most [questions] more times. */
    fun advance(questions: Int) {
        var left = questions
        while (left > 0 && !done) {
            val early = soon.isNotEmpty()
            val point = if (early) soon.removeFirst() else later.removeFirst()
            if (early && point !== touched && known[index(point)]) { later += point; continue }
            question(point)
            left--
        }
    }

    private fun question(point: PlanPixel) {
        val cell = cell(point)
        val good = mutableListOf<PieceShape>()
        for (answer in ask(point)) {
            PieceShape.of(answer, cell, columns, rows)?.let { shape ->
                seen += shape
                if (shape.quality > GOOD && shape.area < known.size * TABLE) good += shape
            }
            if (answer.quality > GOOD) markTable(answer)
        }
        // Inside a group there is still much to ask about.
        good.minByOrNull { it.area }?.forEach { x, y -> known[y * columns + x] = true }
    }

    private fun markTable(answer: PieceAnswer) {
        var size = 0
        for (y in 0 until rows) for (x in 0 until columns) if (answer.values[y * answer.width + x] > 0) size++
        if (size <= known.size * TABLE) return
        for (y in 0 until rows) for (x in 0 until columns) if (answer.values[y * answer.width + x] > SURE) known[y * columns + x] = true
    }

    private fun cell(point: PlanPixel) =
        (point.x / PieceModelView.CELL).toInt().coerceIn(0, columns - 1) to (point.y / PieceModelView.CELL).toInt().coerceIn(0, rows - 1)

    private fun index(point: PlanPixel) = cell(point).let { (x, y) -> y * columns + x }

    fun pieces(): List<Piece> {
        seen = PieceSelection.distinct(seen)
        val kind = clearestTouched()?.let(::piece) ?: sample
        return PieceSelection.pieces(seen, contrast, columns * rows) { kind != null && piece(it).looksLike(kind) }.map(::piece)
    }

    /** What is at the first point, for when the person touched something that was not taken as a piece. */
    fun touchedPiece(): Piece? {
        val point = view.toPicture(touched ?: return null)
        return pieces().filter { it.contains(point) }.minByOrNull { it.area } ?: clearestTouched()?.let(::piece)
    }

    private fun clearestTouched(): PieceShape? {
        val at = cell(touched ?: return null)
        return seen.filter { at in it && !it.cut && it.area < columns * rows * TABLE }.maxByOrNull { it.quality }
    }

    private fun piece(shape: PieceShape): Piece {
        var red = 0L
        var green = 0L
        var blue = 0L
        shape.forEach { x, y ->
            val at = view.toPicture(PlanPixel(x + .5, y + .5) * PieceModelView.CELL.toDouble())
            val color = pixels[at.y.toInt().coerceIn(0, height - 1) * width + at.x.toInt().coerceIn(0, width - 1)]
            red += (color ushr 16) and 255
            green += (color ushr 8) and 255
            blue += color and 255
        }
        val count = shape.area
        return Piece(shape.outline.map { view.toPicture(it * PieceModelView.CELL.toDouble()) }, (count * view.cell * view.cell).toInt(),
            (red / count).toInt(), (green / count).toInt(), (blue / count).toInt(), contrast = null)
    }
}
