package br.com.medidor.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import br.com.medidor.app.domain.ObjectScanCoverage

/** Aim mark, live dimension labels and the ring that shows which sides were filmed. */
internal class ObjectScanOverlay(context: Context) : LiveScanOverlay<ObjectScanFrame>(context, ObjectScanFrame()) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 7 * density }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!frame.scanning) {
            drawAim(canvas, frame.canStart)
            return
        }
        frame.labels.forEach { drawLabel(canvas, it) }
        if (frame.sides.isNotEmpty()) drawRing(canvas)
    }

    /** The side being filmed is always at the bottom, where the person is standing. */
    private fun drawRing(canvas: Canvas) {
        val radius = 30 * density
        val centerX = width - radius - 20 * density
        val centerY = radius + 20 * density
        canvas.drawCircle(centerX, centerY, radius + 10 * density, backing)
        val step = 360f / ObjectScanCoverage.SIDES
        val current = frame.currentSide ?: 0
        frame.sides.forEachIndexed { side, seen ->
            ring.color = if (seen) lime else faded
            canvas.drawArc(centerX - radius, centerY - radius, centerX + radius, centerY + radius,
                90 + (side - current) * step - step / 2 + 2, step - 4, false, ring)
        }
        canvas.drawText("${frame.sides.count { it }}/${frame.sides.size}", centerX, centerY + label.textSize * .35f, label)
    }
}
