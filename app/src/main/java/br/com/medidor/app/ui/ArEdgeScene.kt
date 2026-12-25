package br.com.medidor.app.ui

import android.graphics.PointF
import br.com.medidor.app.domain.EdgeDisplay
import br.com.medidor.app.domain.EdgeMap
import br.com.medidor.app.domain.EdgeReadout
import br.com.medidor.app.domain.MeasurementMargin
import br.com.medidor.app.domain.MeshGeometry
import br.com.medidor.app.domain.Point3d

/** A measured edge as it is in the view now. */
internal class ArEdgeLine(
    val start: PointF, val end: PointF, val meters: Double, val margin: Double?,
    /** Enough views agree about it; until then the value is still settling. */
    val firm: Boolean,
    /** It goes on beyond what was seen, or behind something, so it is at least this long. */
    val open: Boolean,
    /** The drawn ends are the real ones. */
    val startSeen: Boolean, val endSeen: Boolean,
    /** Long enough on the screen for a caption. */
    val labelled: Boolean
)

/** What the ruler in Auto draws in one frame. */
internal class ArEdgeScene(
    val lines: List<ArEdgeLine>,
    /** Edges recognized but not measured yet. */
    val hints: List<Pair<PointF, PointF>>,
    /** The one under the crosshair. */
    val aimed: ArEdgeLine?,
    /** Main sizes of the chosen object. */
    val sizes: List<Double>,
    val focused: Boolean,
    /** From the phone to what is under the crosshair or, if nothing is, to the chosen object. */
    val away: Double?
)

/** Puts the edges of the place in the view of the moment, with values that do not flicker. */
internal class ArEdgeSceneMaker {
    /** Where the camera is, and where it shows the part of a line that is in front of it. */
    class View(val eye: Point3d, val width: Int, val height: Int, val project: (Point3d, Point3d) -> Pair<PointF, PointF>?)

    private class Placed(val edge: EdgeMap.Edge, val line: EdgeDisplay.Line)

    private var edges = emptyList<EdgeMap.Edge>()
    private var hints = emptyList<EdgeMap.Hint>()
    private var values = emptyMap<Int, Double>()
    private val readout = EdgeReadout()
    private var aimedId: Int? = null

    fun reset() {
        edges = emptyList()
        hints = emptyList()
        values = emptyMap()
        readout.reset()
        aimedId = null
    }

    fun update(measured: List<EdgeMap.Edge>, recognized: List<EdgeMap.Hint>) {
        edges = measured
        hints = recognized
        values = readout.update(measured)
    }

    /**
     * [focus]: where the chosen object is; its edges are the only ones that were given to [update].
     * [whole]: it fits in the image, so it has sizes of its own. A floor or a wall has only edges.
     */
    fun make(view: View, focus: Point3d?, whole: Boolean): ArEdgeScene {
        fun place(id: Int, a: Point3d, b: Point3d) =
            view.project(a, b)?.let { (start, end) -> EdgeDisplay.Line(id, start.x, start.y, end.x, end.y) }
        val placed = edges.mapNotNull { edge -> place(edge.id, edge.seenA, edge.seenB)?.let { Placed(edge, it) } }.associateBy { it.edge.id }
        val shown = EdgeDisplay.worth(placed.values.map { it.line }, view.width, view.height)
        val id = EdgeDisplay.aimed(shown, view.width, view.height, aimedId).also { aimedId = it }
        val lines = shown.associate { it.id to drawn(it, placed.getValue(it.id), view) }
        val sizes = if (whole) EdgeReadout.sizes(edges, ::value) else emptyList()
        return ArEdgeScene(lines.values.toList(),
            EdgeDisplay.worth(hints.mapNotNull { place(it.id, it.a, it.b) }, view.width, view.height).map { PointF(it.ax, it.ay) to PointF(it.bx, it.by) },
            id?.let(lines::getValue), sizes, focus != null,
            (id?.let { placed.getValue(it).edge.middle } ?: focus)?.let { MeshGeometry.distance(it, view.eye) })
    }

    private fun value(edge: EdgeMap.Edge) = values[edge.id] ?: edge.length

    private fun drawn(line: EdgeDisplay.Line, from: Placed, view: View): ArEdgeLine {
        val edge = from.edge
        fun real(end: Point3d, seen: Point3d, open: Boolean, inside: Boolean) =
            !open && inside && MeshGeometry.distance(end, seen) < edge.length * .02
        return ArEdgeLine(PointF(line.ax, line.ay), PointF(line.bx, line.by), value(edge),
            MeasurementMargin.length(value(edge), MeshGeometry.distance(edge.middle, view.eye), 0.0, fromDepth = false, scaleError = edge.error),
            edge.firm, !edge.whole,
            real(edge.a, edge.seenA, edge.openA, line.ax == from.line.ax && line.ay == from.line.ay),
            real(edge.b, edge.seenB, edge.openB, line.bx == from.line.bx && line.by == from.line.by),
            EdgeDisplay.labelled(line, view.width, view.height))
    }
}
