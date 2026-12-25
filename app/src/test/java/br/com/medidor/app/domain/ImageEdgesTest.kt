package br.com.medidor.app.domain

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageEdgesTest {
    /** Dark table from (100, 80) to (500, 380) on a light floor. */
    private val table: (Int, Int) -> Int = { x, y -> if (x in 100 until 500 && y in 80 until 380) 60 else 200 }

    private fun find(vararg lines: ImageEdge, luma: (Int, Int) -> Int = table) = ImageEdges.find(lines.toList(), 640, 480, luma)
    private fun line(ax: Number, ay: Number, bx: Number, by: Number, score: Double = .5) =
        ImageEdge(ax.toDouble(), ay.toDouble(), bx.toDouble(), by.toDouble(), score)

    @Test fun aProposalMovesToTheExactStep() {
        val edge = find(line(110, 82.5, 490, 78.5)).single()
        assertTrue(edge.sharp)
        assertEquals(80.0, edge.ay, .3)
        assertEquals(80.0, edge.by, .3)
        assertEquals(200.0, edge.left, 1.0)
        assertEquals(60.0, edge.right, 1.0)
    }

    @Test fun edgesThatMeetEndAtTheirCorner() {
        val found = find(line(106, 80, 495, 80), line(100, 87, 100, 372))
        val across = found.single { abs(it.ay - it.by) < 2 }
        assertEquals(100.0, across.ax, .3)
        assertTrue(across.cornerA && across.tipA)
        assertFalse(across.cornerB)
    }

    @Test fun anEndOnTheMiddleOfAnotherEdgeIsNotATip() {
        // A joint of the floor that disappears under the table.
        val scene = { x: Int, y: Int -> if (y < 80 && x in 298..301) 120 else table(x, y) }
        val joint = find(line(100, 80, 500, 80), line(298, 10, 298, 76), luma = scene).single { abs(it.ax - it.bx) < 3 }
        val (corner, tip) = if (joint.ay > joint.by) joint.cornerA to joint.tipA else joint.cornerB to joint.tipB
        assertTrue(corner)
        assertFalse(tip)
    }

    @Test fun piecesOfOneEdgeAreJoined() {
        val edge = find(line(105, 80, 280, 80), line(285, 81, 495, 80)).single()
        assertEquals(390.0, edge.length, 3.0)
    }

    @Test fun aWeakRepetitionIsLeftOut() {
        assertEquals(1, find(line(110, 80, 490, 80, .8), line(110, 89, 490, 90, .2)).size)
    }

    @Test fun detailsAndGuessesAreLeftOut() {
        assertTrue(find(line(110, 80, 122, 80)).isEmpty())
        assertTrue(find(line(110, 80, 490, 80, .05)).isEmpty())
    }

    @Test fun anEdgeThatLeavesTheImageIsOpen() {
        val wide = { _: Int, y: Int -> if (y < 80) 200 else 60 }
        val edge = find(line(-20, 80, 300, 80), luma = wide).single()
        assertTrue(edge.openA)
        assertFalse(edge.openB)
    }

    @Test fun onlyWhatIsInTheImageIsFollowed() {
        assertNotNull(ImageEdges.follow(line(110, 82, 490, 82), 640, 480, 4.0, table))
        assertNull(ImageEdges.follow(line(110, 230, 490, 230), 640, 480, 4.0, table))
    }
}
