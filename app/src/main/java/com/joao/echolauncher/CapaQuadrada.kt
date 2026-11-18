package com.joao.echolauncher

import android.content.Context
import android.util.AttributeSet
import android.widget.ImageView

/**
 * ImageView que sempre sai quadrada, do tamanho da própria altura (4.4.2).
 *
 * A capa do Spotify vem quadrada; num cartão deitado ela precisava ser cortada, e o resultado
 * ficava estranho. Aqui ela ocupa a altura inteira do cartão e a largura acompanha, então a
 * imagem aparece completa, sem corte nenhum.
 */
class CapaQuadrada @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ImageView(context, attrs) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val lado = measuredHeight
        setMeasuredDimension(lado, lado)
    }
}
