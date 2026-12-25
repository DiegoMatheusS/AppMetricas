package br.com.medidor.app.domain

import kotlin.math.hypot

/** The image as the model that finds straight lines takes it, and what it answers. */
internal object LineModelAnswer {
    /** Side of the square input; the image is squeezed to fit it. */
    const val SIZE = 512
    /** Red, green and blue from 0 to 255 and one that is always 1. */
    const val CHANNELS = 4
    /** Most lines that it answers. */
    const val LINES = 200
    /** Side of the grid on which it says where the lines are. */
    const val GRID = 256
    /** Displacement, across and down, from the middle of a line to each end. */
    const val ENDS = 4
    /** Below this it is not a line; [ImageEdges] decides about the doubtful ones. */
    private const val LEAST_SCORE = .1f
    private const val SHORTEST = 5.0

    fun fill(picture: EdgePicture, into: FloatArray) {
        require(into.size == SIZE * SIZE * CHANNELS)
        val across = picture.width / SIZE.toDouble()
        val down = picture.height / SIZE.toDouble()
        val step = maxOf(across, down)
        val color = FloatArray(3)
        var at = 0
        for (row in 0 until SIZE) for (column in 0 until SIZE) {
            picture.read((column + .5) * across, (row + .5) * down, step, color)
            for (channel in color) into[at++] = channel * 255
            into[at++] = 1f
        }
    }

    /**
     * Lines in pixels of an image of [width] by [height]. [middles] has the row and the column of
     * each one on the grid, and [ends] the displacements of every cell.
     */
    fun lines(middles: IntArray, scores: FloatArray, ends: FloatArray, width: Int, height: Int): List<ImageEdge> {
        require(middles.size == scores.size * 2 && ends.size == GRID * GRID * ENDS)
        val across = width / GRID.toDouble()
        val down = height / GRID.toDouble()
        return scores.indices.mapNotNull { index ->
            val row = middles[index * 2]
            val column = middles[index * 2 + 1]
            if (scores[index] < LEAST_SCORE || row !in 0 until GRID || column !in 0 until GRID) return@mapNotNull null
            val at = (row * GRID + column) * ENDS
            if (hypot((ends[at] - ends[at + 2]).toDouble(), (ends[at + 1] - ends[at + 3]).toDouble()) < SHORTEST) return@mapNotNull null
            ImageEdge((column + ends[at]) * across, (row + ends[at + 1]) * down,
                (column + ends[at + 2]) * across, (row + ends[at + 3]) * down, scores[index].toDouble())
        }
    }
}
