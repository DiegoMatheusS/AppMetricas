package br.com.medidor.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import br.com.medidor.app.domain.RoomPoint

/** Aim mark, live wall lengths and a small plan of the corners marked so far. */
internal class RoomScanOverlay(context: Context) : LiveScanOverlay<RoomScanFrame>(context, RoomScanFrame()) {
    private val wall = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 3 * density
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        frame.labels.forEach { drawLabel(canvas, it) }
        drawAim(canvas, frame.ready)
        if (frame.corners.size >= 2) drawPlan(canvas)
    }

    private fun drawPlan(canvas: Canvas) {
        val side = 96 * density
        val left = width - side - 14 * density
        val top = 14 * density
        canvas.drawRoundRect(left, top, left + side, top + side, 14 * density, 14 * density, backing)
        val points = frame.corners + listOfNotNull(frame.aimed)
        val minX = points.minOf { it.x }
        val minZ = points.minOf { it.z }
        val spanX = points.maxOf { it.x } - minX
        val spanZ = points.maxOf { it.z } - minZ
        val scale = side * .72 / maxOf(spanX, spanZ, .5)
        fun x(point: RoomPoint) = (left + side / 2 + (point.x - minX - spanX / 2) * scale).toFloat()
        fun y(point: RoomPoint) = (top + side / 2 + (point.z - minZ - spanZ / 2) * scale).toFloat()
        fun line(a: RoomPoint, b: RoomPoint) = canvas.drawLine(x(a), y(a), x(b), y(b), wall)
        frame.aimed?.let {
            wall.color = faded
            line(frame.corners.last(), it)
        }
        wall.color = lime
        (frame.room?.walls ?: frame.corners.zipWithNext()).forEach { (a, b) -> line(a, b) }
        wall.color = Color.WHITE
        frame.room?.let { room -> room.openings.map(room::ends).forEach { (a, b) -> line(a, b) } }
        wall.color = lime
        frame.corners.first().let { canvas.drawCircle(x(it), y(it), 4 * density, wall) }
    }
}
