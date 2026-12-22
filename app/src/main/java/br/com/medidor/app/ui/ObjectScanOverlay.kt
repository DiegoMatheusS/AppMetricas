package br.com.medidor.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.TypedValue
import android.view.View
import br.com.medidor.app.domain.ObjectScanCoverage

/** Aim mark, live dimension labels and the ring that shows which sides were filmed. */
internal class ObjectScanOverlay(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val lime = Color.rgb(192, 245, 101)
    private val aim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * density }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 7 * density }
    private val backing = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(215, 20, 37, 31) }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    var frame = ObjectScanFrame()
        set(value) { field = value; invalidate() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!frame.scanning) {
            aim.color = if (frame.canStart) lime else Color.WHITE
            canvas.drawCircle(width / 2f, height / 2f, 22 * density, aim)
            canvas.drawCircle(width / 2f, height / 2f, 2 * density, aim)
            return
        }
        frame.labels.forEach { drawLabel(canvas, it) }
        if (frame.sides.isNotEmpty()) drawRing(canvas)
    }

    private fun drawLabel(canvas: Canvas, item: ObjectScanLabel) {
        val halfWidth = label.measureText(item.text) / 2 + 9 * density
        val halfHeight = label.textSize * .85f
        val x = item.x.coerceIn(halfWidth, (width - halfWidth).coerceAtLeast(halfWidth))
        val y = item.y.coerceIn(halfHeight, (height - halfHeight).coerceAtLeast(halfHeight))
        canvas.drawRoundRect(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight, halfHeight, halfHeight, backing)
        canvas.drawText(item.text, x, y + label.textSize * .35f, label)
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
            ring.color = if (seen) lime else Color.argb(90, 255, 255, 255)
            canvas.drawArc(centerX - radius, centerY - radius, centerX + radius, centerY + radius,
                90 + (side - current) * step - step / 2 + 2, step - 4, false, ring)
        }
        canvas.drawText("${frame.sides.count { it }}/${frame.sides.size}", centerX, centerY + label.textSize * .35f, label)
    }
}
