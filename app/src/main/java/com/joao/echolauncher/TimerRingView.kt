package com.joao.echolauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/** Anel de progresso do timer: trilho escuro + arco colorido (fração restante). */
class TimerRingView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    /** 0..1 — quanto do tempo ainda falta. */
    var fraction = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var color = 0xFFC8281F.toInt()
        set(v) { field = v; invalidate() }
    var strokeDp = 12f
        set(v) { field = v; invalidate() }

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFE6E4E0.toInt() }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val box = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val sw = strokeDp * resources.displayMetrics.density
        val size = min(width, height) - sw
        box.set((width - size) / 2f, (height - size) / 2f, (width + size) / 2f, (height + size) / 2f)
        track.strokeWidth = sw
        arc.strokeWidth = sw
        arc.color = color
        canvas.drawOval(box, track)
        if (fraction > 0f) canvas.drawArc(box, -90f, 360f * fraction, false, arc)
    }
}
