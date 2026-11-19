package com.joao.echolauncher

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout

/**
 * Caixa que sempre fica quadrada: a largura acompanha a altura medida.
 *
 * 4.4.5: é ela que segura a cena do clima no cartão da tela inicial, do mesmo jeito que a
 * [CapaQuadrada] segura a capa do álbum. Com a cena presa num quadrado, o texto deixou de
 * ficar por cima do desenho — que era o motivo de o nome do dia sumir dentro da nuvem.
 */
class QuadradoLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0,
) : FrameLayout(context, attrs, defStyle) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val lado = measuredHeight
        if (lado <= 0) return
        setMeasuredDimension(lado, lado)
        val exato = MeasureSpec.makeMeasureSpec(lado, MeasureSpec.EXACTLY)
        super.onMeasure(exato, exato)
    }
}
