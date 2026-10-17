package com.joao.echolauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * Desenho do ar-condicionado do painel: a unidade branca com o número no visor
 * e o vento saindo animado quando está ligado. Grade de 280×250, escalada para a view.
 */
class AcView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    var on = false
        set(v) { field = v; invalidate() }
    var temp = 23
        set(v) { field = v; invalidate() }

    private var running = false
    private val start = SystemClock.uptimeMillis()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT; textSize = 15f }
    private val air = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        strokeCap = Paint.Cap.ROUND
        color = 0xCC9FD8F0.toInt()
    }
    private val curves: List<Path> = listOf(
        floatArrayOf(70f, 64f, 54f, 40f), floatArrayOf(100f, 98f, 92f, 86f), floatArrayOf(130f, 130f, 128f, 126f),
        floatArrayOf(160f, 162f, 166f, 170f), floatArrayOf(190f, 196f, 204f, 214f), floatArrayOf(220f, 228f, 240f, 254f),
        floatArrayOf(85f, 80f, 70f, 60f), floatArrayOf(205f, 212f, 222f, 234f),
    ).map { x -> Path().apply { moveTo(x[0], 98f); cubicTo(x[1], 140f, x[2], 185f, x[3], 238f) } }

    fun setRunning(value: Boolean) {
        if (running == value) return
        running = value
        if (value) postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = min(width / 280f, height / 250f)
        canvas.save()
        canvas.translate((width - 280 * s) / 2f, (height - 250 * s) / 2f)
        canvas.scale(s, s)

        // Corpo da unidade
        fill.color = 0xFFEEF3F8.toInt()
        canvas.drawRoundRect(RectF(20f, 20f, 260f, 90f), 14f, 14f, fill)
        fill.color = 0xFFD5DEE8.toInt()
        canvas.drawRoundRect(RectF(20f, 74f, 260f, 90f), 8f, 8f, fill)
        fill.color = 0xFF2A3A52.toInt()
        canvas.drawRoundRect(RectF(44f, 80f, 236f, 84f), 2f, 2f, fill)
        fill.color = 0xFFB9C6D4.toInt()
        canvas.drawCircle(44f, 40f, 2f, fill)
        text.color = if (on) 0xFF3FB6CC.toInt() else 0xFFB9C6D4.toInt()
        canvas.drawText(temp.toString(), 226f, 46f, text)

        // Vento: traços que "descem" pelas curvas
        if (on) {
            val t = (SystemClock.uptimeMillis() - start) / 1000f
            curves.forEachIndexed { i, p ->
                val phase = -((t / 1.6f + i * 0.25f) % 1f) * 52f
                air.pathEffect = DashPathEffect(floatArrayOf(10f, 16f), phase)
                canvas.drawPath(p, air)
            }
        }
        canvas.restore()

        if (running && on) postInvalidateDelayed(33)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        running = false
    }
}
