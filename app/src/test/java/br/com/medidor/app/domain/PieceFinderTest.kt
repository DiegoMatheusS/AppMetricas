package br.com.medidor.app.domain

import java.util.Random
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PieceFinderTest {
    /** Four paper clips on a worn mouse pad, whose cloth, dust and stains also stand out a little. */
    @Test fun thinHollowClipsAreFoundAndTheDirtOfTheTableIsNot() {
        for (seed in 1L..5L) for (light in listOf(.45, 1.0, 1.3)) {
            val picture = TablePicture(400, 500, seed).cloth(90.0).stain(130, 380, 5, 30, 45.0).stain(280, 440, 9, 8, 55.0)
            Clips.forEach { (x, y, turn) -> picture.clip(x, y, turn) }
            assertEquals("seed $seed, light $light", 4, picture.find(light = light).size)
        }
    }

    @Test fun aClipIsDescribedByTheSpaceItTakes() {
        val clip = TablePicture(400, 500, 1).cloth(90.0).also { it.clip(200, 250, .4) }.find().single()
        assertEquals(110.0, clip.length, 6.0)
        assertEquals(36.0, clip.breadth, 5.0)
        assertTrue("density ${clip.density}", clip.density < .6)
    }

    @Test fun aStainAloneIsNotAPiece() {
        val picture = TablePicture(400, 500, 3).cloth(90.0).stain(120, 200, 8, 8, 50.0).stain(280, 330, 4, 9, 45.0)
        assertEquals(0, picture.find().size)
    }

    @Test fun lightFromOneSideAndADarkCornerDoNotHideThePieces() {
        val picture = TablePicture(400, 500, 2).cloth(150.0) { x, y -> x * .12 - y * .06 }
        picture.paint { x, y -> x + (500 - y) < 90 }(230.0)
        listOf(120 to 130, 300 to 120, 200 to 260, 320 to 400).forEach { (x, y) -> picture.disc(x, y, 20, 60.0) }
        assertEquals(4, picture.find().size)
    }

    @Test fun touchingPiecesAreSplitWhenOthersShowTheirSize() {
        val picture = TablePicture(300, 300, 4).cloth(230.0)
        listOf(60 to 60, 220 to 60, 110 to 200, 151 to 200).forEach { (x, y) -> picture.disc(x, y, 21, 60.0) }
        assertEquals(4, picture.find().size)
    }

    @Test fun aDrawingInsideAPieceIsPartOfIt() {
        val picture = TablePicture(300, 300, 4).cloth(60.0)
        picture.disc(150, 150, 60, 200.0)
        picture.disc(150, 150, 45, 60.0)
        picture.disc(150, 150, 25, 200.0)
        assertEquals(1, picture.find().size)
    }

    @Test fun piecesCutByTheEdgeOfThePictureDoNotCount() {
        val picture = TablePicture(300, 300, 5).cloth(200.0)
        picture.disc(5, 150, 25, 50.0)
        picture.disc(150, 150, 25, 50.0)
        assertEquals(1, picture.find().size)
    }

    @Test fun anEmptyTableHasNoPieces() {
        for (tone in listOf(40.0, 120.0, 240.0)) assertEquals(0, TablePicture(400, 500, 6).cloth(tone) { x, _ -> x * .1 }.find().size)
    }

    @Test fun aLargePieceIsStillOnePiece() {
        val pixels = IntArray(100 * 80) { if (it % 100 in 15..84 && it / 100 in 10..69) -0x1000000 else -1 }
        assertEquals(1, PieceFinder.find(pixels, 100, 80).size)
    }

    private companion object {
        val Clips = listOf(Triple(130, 90, -.6), Triple(230, 210, -.5), Triple(110, 290, 0.0), Triple(300, 380, 3.1))
    }
}

/** A table seen from above, with the noise and the softness of a real camera. */
internal class TablePicture(private val width: Int, private val height: Int, seed: Long) {
    private val random = Random(seed)
    private val values = DoubleArray(width * height)

    fun cloth(tone: Double, light: (Int, Int) -> Double = { _, _ -> 0.0 }) = apply {
        for (at in values.indices) values[at] = tone + light(at % width, at / width) + random.nextGaussian() * 9
        repeat(60) { values[random.nextInt(values.size)] += 90.0 }
    }

    fun paint(inside: (Int, Int) -> Boolean): (Double) -> Unit = { tone ->
        for (at in values.indices) if (inside(at % width, at / width)) values[at] = tone + random.nextGaussian() * 3
    }

    fun disc(x: Int, y: Int, radius: Int, tone: Double) = paint { px, py -> hypot(px - x.toDouble(), py - y.toDouble()) <= radius }(tone)

    /** Dirt fades into the table instead of having an edge. */
    fun stain(x: Int, y: Int, acrossX: Int, acrossY: Int, strength: Double) = apply {
        for (at in values.indices) {
            val far = hypot((at % width - x) / acrossX.toDouble(), (at / width - y) / acrossY.toDouble())
            values[at] += strength * Math.exp(-far * far)
        }
    }

    /** Paper clip of 110 x 36 pixels made of a wire of 3, centered at [x], [y]. */
    fun clip(x: Int, y: Int, turn: Double) {
        val bends = listOf(-40 to -18, 25 to -18, 55 to 0, 25 to 18, -53 to 18, -55 to -15, 12 to -12, 24 to 0, 12 to 11, -42 to 13)
            .map { (a, b) -> PlanPixel(x + a * Math.cos(turn) - b * Math.sin(turn), y + a * Math.sin(turn) + b * Math.cos(turn)) }
        val wire = bends.zipWithNext(::PixelSegment)
        for (at in values.indices) {
            val point = PlanPixel(at % width + .0, at / width + .0)
            val cover = (2.0 - wire.minOf { it.distanceTo(point) }).coerceIn(0.0, 1.0)
            values[at] += (205 - values[at]) * cover
        }
    }

    fun pixels(light: Double = 1.0) = IntArray(values.size) { at ->
        val value = (values[at] * light).roundToInt().coerceIn(0, 255)
        -0x1000000 or (value shl 16) or (value shl 8) or value
    }

    fun find(light: Double = 1.0, sensitivity: Int = 45) = PieceFinder.find(pixels(light), width, height, sensitivity)
}
