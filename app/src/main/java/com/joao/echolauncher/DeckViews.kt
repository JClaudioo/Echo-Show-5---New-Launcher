package com.joao.echolauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup

/**
 * 4.1 · desenho dos monitores do PC (aba Janelas): o AOC e o Arzopa na posição de verdade,
 * com as janelas da frente. A da frente fica em vermelho.
 */
class MonitoresView(
    context: Context,
) : View(context) {
    var dados: PcJanelas? = null
        set(v) {
            field = v
            invalidate()
        }

    private val d = resources.displayMetrics.density
    private val borda =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3 * d
        }
    private val fundo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3FFFFFF.toInt() }
    private val jan = Paint(Paint.ANTI_ALIAS_FLAG)
    private val texto =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 12 * d
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
    private val nome =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 13 * d
            typeface = Typeface.DEFAULT_BOLD
            color = 0xFF2C3036.toInt()
            textAlign = Paint.Align.CENTER
        }

    override fun onDraw(canvas: Canvas) {
        val j = dados ?: return
        val ms = j.monitores
        if (ms.isEmpty()) return
        val minX = ms.minOf { it.x }
        val minY = ms.minOf { it.y }
        val maxX = ms.maxOf { it.x + it.w }
        val maxY = ms.maxOf { it.y + it.h }
        val rodape = 22 * d
        val vao = 12 * d // espaço entre os monitores no desenho (fica mais fácil de ver)
        val esc = minOf((width - 8 * d - vao * (ms.size - 1)) / (maxX - minX), (height - rodape - 8 * d) / (maxY - minY))
        val ox = (width - (maxX - minX) * esc - vao * (ms.size - 1)) / 2
        val oy = 4 * d
        // posição de cada monitor da esquerda para a direita
        val ordem = ms.indices.sortedBy { ms[it].x }

        fun ret(
            x: Int,
            y: Int,
            w: Int,
            h: Int,
            i: Int,
        ): RectF {
            val desl = vao * ordem.indexOf(i)
            return RectF(ox + (x - minX) * esc + desl, oy + (y - minY) * esc, ox + (x + w - minX) * esc + desl, oy + (y + h - minY) * esc)
        }
        val frente = j.janelas.firstOrNull { it.frente }
        ms.forEachIndexed { i, m ->
            val r = ret(m.x, m.y, m.w, m.h, i)
            canvas.drawRoundRect(r, 10 * d, 10 * d, fundo)
            borda.color = if (frente != null && frente.monitor == i) 0xFFC8261B.toInt() else 0xFF121417.toInt()
            canvas.drawRoundRect(r, 10 * d, 10 * d, borda)
            canvas.drawText(
                if (m.arzopa) {
                    "Arzopa"
                } else if (m.principal) {
                    "AOC (principal)"
                } else {
                    "Monitor"
                },
                r.centerX(),
                r.bottom + 17 * d,
                nome,
            )
            // as janelas deste monitor, da mais antiga para a mais nova (a da frente por cima)
            j.janelas.filter { it.monitor == i }.reversed().forEach { w ->
                val jr = ret(w.x, w.y, w.w, w.h, i)
                jr.intersect(r)
                jr.inset(5 * d, 5 * d)
                if (jr.width() < 6 * d || jr.height() < 6 * d) return@forEach
                jan.color = if (w.frente) 0x2EC8261B else 0x1F121417
                canvas.drawRoundRect(jr, 6 * d, 6 * d, jan)
                texto.color = if (w.frente) 0xFFB0201A.toInt() else 0xFF121417.toInt()
                val t = TextUtils.ellipsize(w.nome, texto, jr.width() - 6 * d, TextUtils.TruncateAt.END).toString()
                canvas.drawText(t, jr.centerX(), jr.centerY() + 4 * d, texto)
            }
        }
    }
}

/** Fileira que quebra a linha sozinha (os chips das cenas). */
class FlowRow(
    context: Context,
    private val espaco: Int,
) : ViewGroup(context) {
    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val largura = MeasureSpec.getSize(widthMeasureSpec)
        var x = 0
        var y = 0
        var linha = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.measure(MeasureSpec.makeMeasureSpec(largura, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
            if (x > 0 && x + c.measuredWidth > largura) {
                x = 0
                y += linha + espaco
                linha = 0
            }
            x += c.measuredWidth + espaco
            linha = maxOf(linha, c.measuredHeight)
        }
        setMeasuredDimension(largura, y + linha)
    }

    override fun onLayout(
        changed: Boolean,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
    ) {
        val largura = r - l
        var x = 0
        var y = 0
        var linha = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (x > 0 && x + c.measuredWidth > largura) {
                x = 0
                y += linha + espaco
                linha = 0
            }
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
            x += c.measuredWidth + espaco
            linha = maxOf(linha, c.measuredHeight)
        }
    }
}
