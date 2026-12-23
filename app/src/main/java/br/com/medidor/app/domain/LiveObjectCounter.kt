package br.com.medidor.app.domain

import kotlin.math.abs

data class CountRegion(
    val left: Int, val top: Int, val right: Int, val bottom: Int, val area: Int,
    val outline: List<ContourPixel> = emptyList(),
    val meanRed: Int = -1, val meanGreen: Int = -1, val meanBlue: Int = -1,
    val principalAspect: Double? = null,
    val shapeFill: Double? = null
)

/**
 * Foreground segmentation against the border background, for the outline of one object of ordinary
 * size. Loose pieces are counted by [PieceFinder].
 * Removes isolated noise and traces component boundaries. Joined or similarly
 * colored objects may still count as a single region.
 */
object LiveObjectCounter {
    fun detect(pixels: IntArray, width: Int, height: Int, sensitivity: Int = 45): List<CountRegion> {
        require(width in 8..512 && height in 8..512 && pixels.size == width * height)
        require(sensitivity in 15..100)
        val background = BorderBackground.fit(pixels, width, height)
        val raw = BooleanArray(pixels.size) { background.difference(pixels[it], it % width, it / width) >= sensitivity }
        // 3x3 majority filter removes pepper noise and reconnects small gaps.
        val mask = BooleanArray(raw.size)
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            var neighbors = 0
            for (dy in -1..1) for (dx in -1..1)
                if (raw[(y + dy) * width + x + dx]) neighbors++
            mask[y * width + x] = neighbors >= 5
        }

        val components = PieceSegmentation.components(mask, width, height)
        val described = components.map { it to describe(it, pixels, width, height) }
        // Learn the current image scale from intact matching pieces before splitting joined regions.
        val inferred = if (described.size >= 3) {
            val intact = described.mapNotNull { it.second }.sortedBy { it.area }
            intact.firstNotNullOfOrNull { exemplar ->
                val appearance = SimilarObjectCounter.appearance(exemplar) ?: return@firstNotNullOfOrNull null
                val peers = intact.filter { SimilarObjectCounter.matches(appearance, it) &&
                    it.area.toDouble() / exemplar.area in .75..1.3 }
                peers.takeIf { it.size >= 2 }?.map { it.area.toDouble() }?.average()?.let { it to appearance }
            }
        } else null
        val area = inferred?.first
        val regions = described.flatMap { (component, region) ->
            val similarColor = inferred == null || region?.let {
                maxOf(abs(it.meanRed - inferred.second.red), abs(it.meanGreen - inferred.second.green),
                    abs(it.meanBlue - inferred.second.blue)) <= 35
            } == true
            if (area == null || component.size < area * 1.65 || !similarColor) listOfNotNull(region) else
                PieceSegmentation.split(component, width, height, area)
                    .mapNotNull { indices -> describe(indices, pixels, width, height) }
        }

        return regions.sortedByDescending { it.area }.take(100)
    }

    private fun describe(indices: IntArray, pixels: IntArray, width: Int, height: Int): CountRegion? {
        val minArea = maxOf(24, pixels.size / 600)
        if (indices.size < minArea || indices.size > pixels.size * .65) return null
        val left = indices.minOf { it % width }
        val right = indices.maxOf { it % width }
        val top = indices.minOf { it / width }
        val bottom = indices.maxOf { it / width }
        if (left <= 2 || top <= 2 || right >= width - 3 || bottom >= height - 3 ||
            right - left < 3 || bottom - top < 3) return null
        val membership = indices.toHashSet()
        val outline = indices.filter { index ->
            index - 1 !in membership || index + 1 !in membership ||
                index - width !in membership || index + width !in membership
        }.take(1600).map { ContourPixel(it % width, it / width) }
        val meanX = indices.sumOf { (it % width).toDouble() } / indices.size
        val meanY = indices.sumOf { (it / width).toDouble() } / indices.size
        val xx = indices.sumOf { val dx = it % width - meanX; dx * dx } / indices.size
        val yy = indices.sumOf { val dy = it / width - meanY; dy * dy } / indices.size
        val xy = indices.sumOf { (it % width - meanX) * (it / width - meanY) } / indices.size
        val delta = kotlin.math.sqrt((xx - yy) * (xx - yy) + 4 * xy * xy)
        val major = (xx + yy + delta) / 2
        val minor = (xx + yy - delta) / 2
        val aspect = kotlin.math.sqrt(major / minor.coerceAtLeast(.01))
        val fill = indices.size / (12 * kotlin.math.sqrt((xx * yy - xy * xy).coerceAtLeast(.01)))
        return CountRegion(left, top, right, bottom, indices.size, outline,
            (indices.sumOf { (pixels[it] ushr 16) and 255 } / indices.size),
            (indices.sumOf { (pixels[it] ushr 8) and 255 } / indices.size),
            (indices.sumOf { pixels[it] and 255 } / indices.size), aspect, fill.coerceIn(0.0, 1.0))
    }

}
