package br.com.medidor.app.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/** A plan as most architects draw it: 8 x 6 m at 100 pixels per meter, with black walls and its sizes written. */
internal fun paintedPlan(): Bitmap {
    val plan = Bitmap.createBitmap(1000, 900, Bitmap.Config.ARGB_8888)
    val wall = Paint().apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 16f }
    val thin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 2f }
    val white = Paint().apply { color = Color.WHITE }
    val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textAlign = Paint.Align.CENTER; textSize = 24f }
    Canvas(plan).apply {
        fun upward(text: String, x: Float, y: Float) { save(); rotate(-90f, x, y); drawText(text, x, y + 8, letters); restore() }
        fun code(text: String, x: Float, y: Float) { drawCircle(x, y, 22f, thin); drawText(text, x, y + 8, Paint(letters).apply { textSize = 22f }) }
        drawColor(Color.WHITE)
        drawRect(100f, 150f, 900f, 750f, wall); drawLine(500f, 150f, 500f, 750f, wall)
        drawRect(230f, 140f, 370f, 160f, white); drawRect(640f, 740f, 720f, 760f, white); drawRect(490f, 400f, 510f, 480f, white)
        listOf(143f, 150f, 157f).forEach { drawLine(230f, it, 370f, it, thin) }
        drawLine(640f, 750f, 640f, 670f, thin); drawArc(560f, 670f, 720f, 830f, 270f, 90f, false, thin)
        drawLine(500f, 400f, 580f, 400f, thin); drawArc(420f, 320f, 580f, 480f, 0f, 90f, false, thin)
        code("J1", 300f, 110f); code("P1", 680f, 800f)
        drawText("8,16", 500f, 70f, letters); drawText("3,84", 300f, 190f, letters); drawText("3,84", 700f, 190f, letters)
        drawText("3,84", 300f, 730f, letters); upward("6,16", 60f, 450f); upward("5,84", 140f, 450f)
        drawText("COZINHA", 300f, 450f, letters); drawText("SALA", 720f, 450f, letters)
    }
    return plan
}
