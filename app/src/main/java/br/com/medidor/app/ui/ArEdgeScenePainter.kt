package br.com.medidor.app.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import br.com.medidor.app.domain.MeasurementLabelLayout

/**
 * Draws every edge of the scene: thin and white when it was only recognized, green when it is
 * measured and thicker under the crosshair. The caption stays on its own line, and an edge without
 * room for it goes without one.
 */
internal class ArEdgeScenePainter(private val density: Float, textSize: Float, private val caption: (Double) -> String) {
    private companion object {
        val LIME = Color.rgb(192, 245, 101)
        val INK = Color.rgb(20, 37, 31)
    }

    private fun stroke(width: Float, tint: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = width * density
        strokeCap = Paint.Cap.ROUND
        color = tint
    }

    private val measured = stroke(3f, LIME)
    private val settling = stroke(2f, Color.argb(170, 192, 245, 101))
    private val glow = stroke(8f, Color.argb(150, 255, 255, 255))
    private val hint = stroke(1.5f, Color.argb(190, 255, 255, 255))
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK }
    private val ring = stroke(2f, Color.WHITE).apply { style = Paint.Style.STROKE }
    private val ringBacking = stroke(5f, Color.argb(150, 20, 37, 31)).apply { style = Paint.Style.STROKE }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        this.textSize = textSize
        textAlign = Paint.Align.CENTER
    }

    /** [map] takes a point of the scene to the canvas; [center] is where the crosshair is on it. */
    fun draw(canvas: Canvas, scene: ArEdgeScene, width: Int, height: Int, center: PointF?, map: (PointF) -> PointF?) {
        fun line(start: PointF, end: PointF, paint: Paint) {
            val a = map(start) ?: return
            val b = map(end) ?: return
            canvas.drawLine(a.x, a.y, b.x, b.y, paint)
        }
        for ((start, end) in scene.hints) line(start, end, hint)
        for (edge in scene.lines) if (edge !== scene.aimed) line(edge.start, edge.end, if (edge.firm) measured else settling)
        scene.aimed?.let {
            line(it.start, it.end, glow)
            line(it.start, it.end, if (it.firm) measured else settling)
        }
        for (edge in scene.lines) if (edge.firm) {
            if (edge.startSeen) map(edge.start)?.let { corner(canvas, it) }
            if (edge.endSeen) map(edge.end)?.let { corner(canvas, it) }
        }
        center?.let { crosshair(canvas, it, onEdge = scene.aimed != null) }
        captions(canvas, scene, width, height, map)
    }

    private fun corner(canvas: Canvas, at: PointF) {
        canvas.drawCircle(at.x, at.y, 4.5f * density, ink)
        canvas.drawCircle(at.x, at.y, 3 * density, measured)
    }

    private fun crosshair(canvas: Canvas, at: PointF, onEdge: Boolean) {
        ring.color = if (onEdge) LIME else Color.WHITE
        canvas.drawCircle(at.x, at.y, 9 * density, ringBacking)
        canvas.drawCircle(at.x, at.y, 9 * density, ring)
    }

    private fun captions(canvas: Canvas, scene: ArEdgeScene, width: Int, height: Int, map: (PointF) -> PointF?) {
        // The first ones get the room, and the one under the crosshair is what the person is looking at.
        val edges = (listOfNotNull(scene.aimed) + scene.lines.filter { it !== scene.aimed && it.labelled }).filter { it.firm }
        val texts = mutableListOf<String>()
        val labels = mutableListOf<MeasurementLabelLayout.Label>()
        for (edge in edges) {
            val a = map(edge.start) ?: continue
            val b = map(edge.end) ?: continue
            val text = (if (edge.open) "> " else "") + caption(edge.meters)
            texts += text
            labels += MeasurementLabelLayout.Label((a.x + b.x) / 2, (a.y + b.y) / 2, label.measureText(text) / 2 + 6 * density,
                label.textSize * .7f, a.y - b.y, b.x - a.x)
        }
        MeasurementLabelLayout.place(labels, width.toFloat(), height.toFloat(), 3 * density, steps = 1).forEachIndexed { index, place ->
            val (x, y) = place ?: return@forEachIndexed
            val size = labels[index]
            val chosen = index == 0 && scene.aimed?.firm == true
            canvas.drawRoundRect(x - size.halfWidth, y - size.halfHeight, x + size.halfWidth, y + size.halfHeight,
                5 * density, 5 * density, if (chosen) measured else ink)
            label.color = if (chosen) INK else Color.WHITE
            canvas.drawText(texts[index], x, y - (label.ascent() + label.descent()) / 2, label)
        }
    }
}
