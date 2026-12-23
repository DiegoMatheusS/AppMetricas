package br.com.medidor.app.vision

import android.content.res.AssetManager
import br.com.medidor.app.domain.PlanPoint
import br.com.medidor.app.domain.PlanText
import kotlin.math.ceil
import kotlin.math.roundToInt
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.dnn.Dnn
import org.opencv.dnn.Net
import org.opencv.imgproc.Imgproc

/**
 * Reads the texts of a plan with the two networks of PaddleOCR, on the phone itself: one tells where the lines of text
 * are and the other one reads each of them. Only what appears on a plan is accepted: digits, Latin letters and a few
 * signs.
 */
internal class PlanTextReader(finder: ByteArray, reader: ByteArray, characters: List<String>) {
    private companion object {
        /** Side of the squares that the finder takes. */
        const val TILE = 1408
        /** Shared by neighbouring squares, wider than the usual line of text. */
        const val OVERLAP = 192
        /** Longest side of each copy of the photo that is read, and how much a small photo may grow. */
        val SIDES = listOf(2.0 * TILE - OVERLAP, TILE.toDouble())
        const val MAX_ZOOM = 3.0
        val MEAN = doubleArrayOf(.485, .456, .406)
        val DEVIATION = doubleArrayOf(.229, .224, .225)
        val HALF = doubleArrayOf(.5, .5, .5)
        /** Chance of a pixel, and of a whole line, being text. */
        const val PIXEL = .3
        const val LINE = .5
        const val MIN_CORE = 3
        /** The network finds only the core of each line. This much of its height is missing around it. */
        const val GROWTH = .4
        /** Lighter than this is paper. */
        const val PAPER = 205.0
        /** Pixels inside a circle with a code, and how round it is: 1 is perfect and a square has .78. */
        const val MIN_CIRCLE = 200.0
        const val MAX_CIRCLE = 12000.0
        const val ROUND = .82
        const val CIRCLE_LINE = 3
        /** Room at both ends, compared to the height: in a tight circle the first letter is easily lost. */
        const val ENDS = .4
        /** Size of the picture that the reader takes. A longer line is squeezed, up to a limit: sizes are short. */
        const val HEIGHT = 48
        const val WIDTH = 320
        const val LONGEST = 1.6 * WIDTH / HEIGHT
        /** Chance of each letter, on average, for a line to count and to need no second look. */
        const val SURE = .5
        const val CLEAR = .9
        const val WHOLE = .8
        const val FINDER = "models/text_finder.onnx"
        const val READER = "models/text_reader.onnx"
        const val CHARACTERS = "models/text_characters.txt"
        const val SIGNS = ".,:/x×²³()'\"-+%&ãçáéíóúâêôàõÁÉÍÓÚÃÇ"
    }

    constructor(assets: AssetManager) : this(assets.open(FINDER).use { it.readBytes() }, assets.open(READER).use { it.readBytes() },
        assets.open(CHARACTERS).bufferedReader().use { it.readText() }.split('\n'))

    private val finder: Net = Dnn.readNetFromONNX(MatOfByte(*finder))
    private val reader: Net = Dnn.readNetFromONNX(MatOfByte(*reader))
    /** What each output of the reader stands for. The first one means nothing, the last one a space. */
    private val characters = listOf("") + characters + " "
    private val accepted = this.characters.indices.filter { index ->
        val character = this.characters[index]
        index == 0 || character == " " || character.length == 1 && (character[0] in '0'..'9' || character[0] in 'A'..'Z' ||
            character[0] in 'a'..'z' || character[0] in SIGNS)
    }.toIntArray()

    /** A line of text. [sureness] grows with its length and with how clear each letter is. */
    private class Line(val text: String, val box: Rect, val sureness: Double)

    /**
     * Texts of [photo], a gray picture, straight or a quarter turned to either side. The small ones need a big copy of
     * the photo, where the big ones are easily broken in pieces, so both sizes are read and the clearest answer stays.
     */
    fun read(photo: Mat): List<PlanText> = MatScope().use { scope ->
        val side = maxOf(photo.cols(), photo.rows()).toDouble()
        val lines = mutableListOf<Line>()
        SIDES.map { minOf(it / side, MAX_ZOOM) }.distinct().forEach { zoom ->
            val copy = scope.own(Mat())
            Imgproc.resize(photo, copy, Size(), zoom, zoom, if (zoom < 1) Imgproc.INTER_AREA else Imgproc.INTER_CUBIC)
            // What was already clear in the bigger copy does not have to be read again, unless it was only a part.
            val clear = lines.filter { it.sureness >= it.text.length * CLEAR }.map { it.box.times(zoom) }
            lines += lines(copy) { box -> clear.none { it.overlaps(box) && it.area() >= box.area() * WHOLE } }
                .map { Line(it.text, it.box.times(1 / zoom), it.sureness) }
        }
        val clearest = mutableListOf<Line>()
        lines.sortedByDescending { it.sureness }.forEach { line -> if (clearest.none { it.box.overlaps(line.box) }) clearest += line }
        clearest.map { line ->
            val center = PlanPoint(((line.box.x + line.box.width / 2.0) / photo.cols()).toFloat().coerceIn(0f, 1f),
                ((line.box.y + line.box.height / 2.0) / photo.rows()).toFloat().coerceIn(0f, 1f))
            PlanText(line.text, center, line.box.isUpward())
        }
    }

    private fun lines(gray: Mat, wanted: (Rect) -> Boolean): List<Line> = MatScope().use { scope ->
        boxes(gray).filter(wanted).filter { maxOf(it.width, it.height) <= minOf(it.width, it.height) * LONGEST }
            .mapNotNull { line(scope, gray, it) } + circled(gray, wanted)
    }

    /** Nearly always a text that goes up. The ones that go down make no sense until they are turned to the other side. */
    private fun line(scope: MatScope, gray: Mat, box: Rect): Line? {
        val usual = read(straight(scope, gray, box), box)
        if (!box.isUpward() || usual != null && usual.sureness >= usual.text.length * CLEAR) return usual
        return listOfNotNull(usual, read(straight(scope, gray, box, Core.ROTATE_90_COUNTERCLOCKWISE), box)).maxByOrNull { it.sureness }
    }

    /**
     * The codes of doors and windows usually are in a circle, which hides thin ones like "J1" from the finder. Without
     * the circle they are easy to read.
     */
    private fun circled(gray: Mat, wanted: (Rect) -> Boolean): List<Line> = MatScope().use { scope ->
        val ink = scope.own(Mat())
        Imgproc.threshold(gray, ink, PAPER, 255.0, Imgproc.THRESH_BINARY_INV)
        val outlines = mutableListOf<MatOfPoint>()
        val parents = scope.own(Mat())
        Imgproc.findContours(ink, outlines, parents, Imgproc.RETR_CCOMP, Imgproc.CHAIN_APPROX_NONE)
        outlines.onEach { scope.own(it) }.filterIndexed { index, _ -> parents.get(0, index)[3] >= 0 }.filter(::isCircle).mapNotNull { circle ->
            val box = Imgproc.boundingRect(circle)
            val inside = scope.own(Mat.zeros(box.size(), CvType.CV_8U))
            Imgproc.drawContours(inside, listOf(circle), 0, Scalar(255.0), Imgproc.FILLED, Imgproc.LINE_8, scope.own(Mat()), 0, Point(-box.x.toDouble(), -box.y.toDouble()))
            Imgproc.drawContours(inside, listOf(circle), 0, Scalar(0.0), CIRCLE_LINE, Imgproc.LINE_8, scope.own(Mat()), 0, Point(-box.x.toDouble(), -box.y.toDouble()))
            val alone = scope.own(Mat(box.size(), CvType.CV_8U, Scalar(255.0)))
            scope.own(gray.submat(box)).copyTo(alone, inside)
            val letters = scope.own(Mat())
            Core.bitwise_and(scope.own(ink.submat(box)), inside, letters)
            val text = Imgproc.boundingRect(letters)
            if (text.height < box.height / 5 || text.width < box.width / 3 || !wanted(box)) return@mapNotNull null
            val room = text.height * GROWTH
            read(straight(scope, alone, text.grown(room, room, alone)), box)
        }
    }

    private fun isCircle(outline: MatOfPoint): Boolean {
        val area = Imgproc.contourArea(outline)
        if (area !in MIN_CIRCLE..MAX_CIRCLE) return false
        val points = MatOfPoint2f(*outline.toArray())
        val around = Imgproc.arcLength(points, true).also { points.release() }
        return 4 * Math.PI * area / (around * around) >= ROUND
    }

    /** Where there is text in [gray], which is searched square by square. */
    private fun boxes(gray: Mat): List<Rect> {
        val places = starts(gray.rows()).flatMap { top -> starts(gray.cols()).map { left -> Rect(left, top,
            minOf(TILE, gray.cols() - left), minOf(TILE, gray.rows() - top)) } }
        val found = places.flatMap { place -> MatScope().use { scope ->
            boxes(scope, scope.own(gray.submat(place))).map { Rect(it.x + place.x, it.y + place.y, it.width, it.height) }
        } }
        // A line in two squares is found twice, one of them maybe cut.
        val whole = mutableListOf<Rect>()
        found.sortedByDescending { it.area() }.forEach { box -> if (whole.none { it.overlaps(box) }) whole += box }
        return whole.map { box ->
            val thickness = minOf(box.width, box.height)
            val around = thickness * GROWTH
            val ends = around + thickness * ENDS
            box.grown(if (box.isUpward()) around else ends, if (box.isUpward()) ends else around, gray)
        }
    }

    private fun starts(length: Int): List<Int> {
        if (length <= TILE) return listOf(0)
        val count = ceil((length - OVERLAP) / (TILE - OVERLAP).toDouble()).toInt()
        return (0 until count).map { ((length - TILE) * it / (count - 1.0)).roundToInt() }
    }

    private fun boxes(scope: MatScope, gray: Mat): List<Rect> {
        val picture = scope.own(Mat())
        Core.copyMakeBorder(gray, picture, 0, TILE - gray.rows(), 0, TILE - gray.cols(), Core.BORDER_CONSTANT, Scalar(255.0))
        finder.setInput(blob(scope, picture, MEAN, DEVIATION))
        val chances = scope.own(scope.own(finder.forward()).reshape(1, TILE))
        val text = scope.own(Mat())
        Core.inRange(chances, Scalar(PIXEL), Scalar(2.0), text)
        val outlines = mutableListOf<MatOfPoint>()
        Imgproc.findContours(text, outlines, scope.own(Mat()), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        return outlines.map { Imgproc.boundingRect(scope.own(it)) }.filter { box ->
            minOf(box.width, box.height) >= MIN_CORE &&
                Core.mean(scope.own(chances.submat(box)), scope.own(text.submat(box))).`val`[0] >= LINE
        }
    }

    private fun Rect.isUpward() = height > width * 1.3

    private fun Rect.times(ratio: Double) = Rect((x * ratio).roundToInt(), (y * ratio).roundToInt(),
        (width * ratio).roundToInt(), (height * ratio).roundToInt())

    private fun Rect.grown(across: Double, down: Double, limits: Mat): Rect {
        val left = (x - across).roundToInt().coerceAtLeast(0)
        val top = (y - down).roundToInt().coerceAtLeast(0)
        return Rect(left, top, (x + width + across).roundToInt().coerceAtMost(limits.cols()) - left,
            (y + height + down).roundToInt().coerceAtMost(limits.rows()) - top)
    }

    /** Whether the middle of one of them is in the other one. */
    private fun Rect.overlaps(other: Rect) = contains(other.middle()) || other.contains(middle())
    private fun Rect.middle() = Point(x + width / 2.0, y + height / 2.0)

    /** The line of text in the height that the reader expects, with blank paper after it. */
    private fun straight(scope: MatScope, gray: Mat, box: Rect, turn: Int = Core.ROTATE_90_CLOCKWISE): Mat {
        val part = scope.own(gray.submat(box))
        val turned = if (!box.isUpward()) part else scope.own(Mat()).also { Core.rotate(part, it, turn) }
        val width = (HEIGHT * turned.cols() / turned.rows().toDouble()).roundToInt().coerceIn(1, WIDTH)
        val sized = scope.own(Mat())
        Imgproc.resize(turned, sized, Size(width.toDouble(), HEIGHT.toDouble()), 0.0, 0.0,
            if (turned.rows() > HEIGHT) Imgproc.INTER_AREA else Imgproc.INTER_CUBIC)
        return scope.own(Mat()).also { Core.copyMakeBorder(sized, it, 0, 0, 0, WIDTH - width, Core.BORDER_CONSTANT, Scalar(255.0)) }
    }

    private fun read(picture: Mat, box: Rect): Line? = MatScope().use { scope ->
        reader.setInput(blob(scope, picture, HALF, HALF))
        val output = scope.own(reader.forward())
        val chances = scope.own(output.reshape(1, output.size(1)))
        val step = FloatArray(chances.cols())
        val text = StringBuilder()
        var sureness = 0.0
        var before = 0
        for (row in 0 until chances.rows()) {
            chances.get(row, 0, step)
            // The same letter in a row counts once. Twice only with nothing between them.
            val best = accepted.maxBy { step[it] }
            if (best != 0 && best != before) {
                text.append(characters[best])
                sureness += step[best]
            }
            before = best
        }
        if (text.isBlank() || sureness < text.length * SURE) null else Line(text.trim().toString(), box, sureness)
    }

    /** The gray [picture] as the three equal colours that the networks take. */
    private fun blob(scope: MatScope, picture: Mat, mean: DoubleArray, deviation: DoubleArray): Mat {
        val height = picture.rows()
        val blob = scope.own(Mat(intArrayOf(1, 3, height, picture.cols()), CvType.CV_32F))
        val rows = scope.own(blob.reshape(1, 3 * height))
        for (colour in 0..2) picture.convertTo(scope.own(rows.rowRange(colour * height, (colour + 1) * height)), CvType.CV_32F,
            1 / (255 * deviation[colour]), -mean[colour] / deviation[colour])
        return blob
    }
}
