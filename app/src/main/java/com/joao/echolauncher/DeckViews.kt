package com.joao.echolauncher

import android.content.Context
import android.view.View
import android.view.ViewGroup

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
