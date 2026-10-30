package com.joao.echolauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.sin

/** Barrinhas de som animadas (vermelho e branco) do bloco "tocando no PC". */
class PcBars @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC8281F.toInt() }
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val periods = floatArrayOf(700f, 830f, 960f, 1090f, 900f)
    private val delays = floatArrayOf(0f, 110f, 220f, 330f, 440f)
    private val rect = RectF()

    /** Parado (música pausada no PC): barrinhas baixas. */
    var playing = true
        set(v) { field = v; invalidate() }

    override fun onDraw(canvas: Canvas) {
        val n = periods.size
        val gap = width / (n * 2f)
        val barW = (width - gap * (n - 1)) / n
        val now = SystemClock.uptimeMillis().toFloat()
        for (i in 0 until n) {
            val f = if (playing) 0.3f + 0.7f * (0.5f + 0.5f * sin(2 * Math.PI * (now - delays[i]) / periods[i]).toFloat()) else 0.3f
            val h = height * f
            val x = i * (barW + gap)
            val top = (height - h) / 2f
            rect.set(x, top, x + barW, top + h)
            canvas.drawRoundRect(rect, barW / 2, barW / 2, if (i % 2 == 0) red else white)
        }
        if (playing && isShown) postInvalidateOnAnimation()
    }
}
