package br.com.medidor.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.TypedValue
import android.view.View

internal data class ScreenLabel(val x: Float, val y: Float, val text: String)

/** Texts and buttons of the panel below the camera, for one camera frame. */
internal interface LiveScanFrame {
    val message: String
    val measures: String?
    val primaryLabel: String
    val primaryEnabled: Boolean
    val secondaryEnabled: Boolean
    /** Button that ends the scan while the primary one still marks something else; null hides it. */
    val finishLabel: String? get() = null
    val finishEnabled: Boolean get() = false
}

/** Drawings over the camera, with the look shared by the live scanners. */
internal abstract class LiveScanOverlay<F : LiveScanFrame>(context: Context, first: F) : View(context) {
    protected val density = resources.displayMetrics.density
    protected val lime = Color.rgb(192, 245, 101)
    protected val faded = Color.argb(90, 255, 255, 255)
    protected val backing = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(215, 20, 37, 31) }
    protected val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val aim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * density }

    var frame: F = first
        set(value) { field = value; invalidate() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    protected fun drawAim(canvas: Canvas, ready: Boolean) {
        aim.color = if (ready) lime else Color.WHITE
        canvas.drawCircle(width / 2f, height / 2f, 22 * density, aim)
        canvas.drawCircle(width / 2f, height / 2f, 2 * density, aim)
    }

    protected fun drawLabel(canvas: Canvas, item: ScreenLabel) {
        val halfWidth = label.measureText(item.text) / 2 + 9 * density
        val halfHeight = label.textSize * .85f
        val x = item.x.coerceIn(halfWidth, (width - halfWidth).coerceAtLeast(halfWidth))
        val y = item.y.coerceIn(halfHeight, (height - halfHeight).coerceAtLeast(halfHeight))
        canvas.drawRoundRect(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight, halfHeight, halfHeight, backing)
        canvas.drawText(item.text, x, y + label.textSize * .35f, label)
    }
}
