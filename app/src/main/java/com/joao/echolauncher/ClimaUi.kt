package com.joao.echolauncher

import android.app.Activity
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Tela do clima (4.4.5): abre com um toque no cartão da tela inicial.
 *
 * O cartão passou a mostrar só o agora, porque a cena foi para dentro de um quadrado e não
 * sobrou largura para os dias. A previsão inteira mora aqui: as próximas horas com a chance
 * de chuva e os próximos dias com a faixa entre a mínima e a máxima.
 *
 * As linhas são montadas em código porque a quantidade depende do que a previsão trouxe.
 * As cores vêm do tema, pelas mesmas funções que o resto da tela usa.
 */
class ClimaUi(
    private val activity: Activity,
    private val escuro: () -> Boolean,
    private val atualizar: () -> Unit,
) {
    private val panel: View = activity.findViewById(R.id.climaPanel)
    private val quando: TextView = activity.findViewById(R.id.climaWhen)
    private val cena: WeatherSceneView = activity.findViewById(R.id.climaScene)
    private val temp: TextView = activity.findViewById(R.id.climaTemp)
    private val resumo: TextView = activity.findViewById(R.id.climaResumo)
    private val minMax: TextView = activity.findViewById(R.id.climaMinMax)
    private val horas: LinearLayout = activity.findViewById(R.id.climaHoras)
    private val dias: LinearLayout = activity.findViewById(R.id.climaDias)

    private val density = activity.resources.displayMetrics.density
    private var dados: WeatherData? = null

    val isOpen: Boolean get() = panel.visibility == View.VISIBLE

    init {
        panel.setOnClickListener { close() }
        activity.findViewById<View>(R.id.climaClose).setOnClickListener { close() }
    }

    fun open() {
        panel.visibility = View.VISIBLE
        cena.setRunning(true)
        atualizar()
        render()
    }

    /** A tela ficou em segundo plano: a cena para de desenhar. */
    fun setRunning(valor: Boolean) {
        if (isOpen) cena.setRunning(valor)
    }

    fun close() {
        panel.visibility = View.GONE
        cena.setRunning(false)
    }

    /** Guarda a previsão nova. Se a tela estiver aberta, redesenha na hora. */
    fun setDados(data: WeatherData, idadeMin: Long) {
        dados = data
        quando.text = when {
            idadeMin < 1 -> "atualizado agora"
            idadeMin < 60 -> "atualizado há $idadeMin min"
            else -> "atualizado há ${idadeMin / 60} h"
        }
        if (isOpen) render()
    }

    private fun render() {
        val d = dados ?: return
        cena.dark = escuro()
        cena.scene = d.scene
        cena.setRunning(true)

        temp.text = "${d.temp}°"
        resumo.text = d.summary
        resumo.setTextColor(activity.getColor(if (d.alert) corAcao() else corMedia()))

        val hoje = d.days.firstOrNull()
        minMax.text = listOfNotNull(
            hoje?.let { "máx ${it.max}° · mín ${it.min}°" },
            if (d.feels != 0 && d.feels != d.temp) "sensação ${d.feels}°" else null,
        ).joinToString(" · ")

        montarHoras(d)
        montarDias(d)
    }

    private fun montarHoras(d: WeatherData) {
        horas.removeAllViews()
        if (d.hours.isEmpty()) {
            horas.addView(aviso("A previsão por hora não veio desta vez"))
            return
        }
        d.hours.take(8).forEach { hora ->
            val coluna = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            }
            val chove = hora.rainChance >= CHUVA
            coluna.addView(TextView(activity).apply {
                text = "${hora.rainChance}%"
                textSize = 11f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(activity.getColor(if (chove) corAcao() else corFraca()))
            })

            // a barra cresce de baixo para cima, por isso a caixa com gravidade embaixo
            val caixa = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.BOTTOM
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
                ).apply {
                    topMargin = (4 * density).toInt()
                    bottomMargin = (4 * density).toInt()
                    marginStart = (5 * density).toInt()
                    marginEnd = (5 * density).toInt()
                }
            }
            val barra = View(activity).apply {
                setBackgroundResource(R.drawable.e4_barra)
                backgroundTintList = ColorStateList.valueOf(
                    activity.getColor(if (chove) corAcao() else corTrilho())
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    hora.rainChance.coerceIn(4, 100).toFloat(),
                )
            }
            val vazio = View(activity).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    (100 - hora.rainChance.coerceIn(4, 100)).toFloat(),
                )
            }
            caixa.addView(vazio)
            caixa.addView(barra)
            coluna.addView(caixa)

            coluna.addView(TextView(activity).apply {
                text = hora.label
                textSize = 11f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(activity.getColor(corFraca()))
            })
            horas.addView(coluna)
        }
    }

    private fun montarDias(d: WeatherData) {
        dias.removeAllViews()
        val lista = d.days.take(4)
        if (lista.isEmpty()) {
            dias.addView(aviso("A previsão dos dias não veio desta vez"))
            return
        }
        // a faixa de cada dia é desenhada dentro do intervalo da semana inteira,
        // senão um dia quente e um frio ficariam com a mesma barra
        val menor = lista.minOf { it.min }
        val maior = lista.maxOf { it.max }
        val total = (maior - menor).coerceAtLeast(1)

        lista.forEachIndexed { i, dia ->
            val linha = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
                )
            }
            linha.addView(TextView(activity).apply {
                text = dia.label
                textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(activity.getColor(corForte()))
                layoutParams = LinearLayout.LayoutParams((46 * density).toInt(), -2)
            })
            linha.addView(ImageView(activity).apply {
                setImageResource(iconeDe(dia.code))
                imageTintList = ColorStateList.valueOf(activity.getColor(corFraca()))
                layoutParams = LinearLayout.LayoutParams((18 * density).toInt(), (18 * density).toInt())
            })
            linha.addView(TextView(activity).apply {
                text = "${dia.rain}%"
                textSize = 12f
                gravity = Gravity.END
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(activity.getColor(if (dia.rain >= CHUVA) corAcao() else corFraca()))
                layoutParams = LinearLayout.LayoutParams((42 * density).toInt(), -2)
                    .apply { marginStart = (8 * density).toInt() }
            })
            linha.addView(TextView(activity).apply {
                text = "${dia.min}°"
                textSize = 14f
                gravity = Gravity.END
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(activity.getColor(corFraca()))
                layoutParams = LinearLayout.LayoutParams((34 * density).toInt(), -2)
                    .apply { marginStart = (10 * density).toInt() }
            })
            linha.addView(faixa(dia.min - menor, dia.max - dia.min, maior - dia.max, total))
            linha.addView(TextView(activity).apply {
                text = "${dia.max}°"
                textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(activity.getColor(corForte()))
                layoutParams = LinearLayout.LayoutParams((34 * density).toInt(), -2)
                    .apply { marginStart = (10 * density).toInt() }
            })
            dias.addView(linha)

            if (i < lista.lastIndex) {
                dias.addView(View(activity).apply {
                    setBackgroundResource(if (escuro()) R.drawable.e4_rule_dark else R.drawable.e4_rule)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, (1 * density).toInt()
                    )
                })
            }
        }
    }

    /**
     * A barra que vai da mínima à máxima do dia, posicionada dentro do intervalo da semana.
     * Os três pedaços usam peso, então não é preciso medir a tela antes de desenhar.
     */
    private fun faixa(antes: Int, meio: Int, depois: Int, total: Int): View {
        val caixa = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, (5 * density).toInt(), 1f)
                .apply {
                    marginStart = (10 * density).toInt()
                    marginEnd = (10 * density).toInt()
                }
        }
        fun pedaco(peso: Int, pintado: Boolean) = View(activity).apply {
            if (pintado) {
                setBackgroundResource(R.drawable.e4_barra)
                backgroundTintList = ColorStateList.valueOf(activity.getColor(corFaixa()))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, peso.toFloat())
        }
        caixa.addView(pedaco(antes, false))
        caixa.addView(pedaco(meio.coerceAtLeast(1), true))
        caixa.addView(pedaco(depois, false))
        // o total existe só para o leitor entender a escala; os pesos já somam ele
        if (total <= 0) caixa.alpha = 0f
        return caixa
    }

    private fun aviso(texto: String) = TextView(activity).apply {
        text = texto
        textSize = 12f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(activity.getColor(corFraca()))
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT
        )
    }

    private fun iconeDe(code: Int) = when (WeatherRepo.sceneFor(code, true)) {
        WeatherScene.SUN -> R.drawable.e4_sun
        WeatherScene.CLOUD -> R.drawable.e4_cloud
        WeatherScene.LIGHT_RAIN -> R.drawable.e4_rain
        WeatherScene.STORM -> R.drawable.e4_storm
        WeatherScene.NIGHT -> R.drawable.e4_moon
    }

    private fun corForte() = if (escuro()) R.color.e4_ink_dark else R.color.e4_ink
    private fun corMedia() = if (escuro()) R.color.e4_soft_dark else R.color.e4_soft
    private fun corFraca() = if (escuro()) R.color.e4_muted_dark else R.color.e4_muted
    private fun corAcao() = if (escuro()) R.color.e4_red_dark else R.color.e4_red_text
    private fun corTrilho() = if (escuro()) R.color.e4_muted_dark else R.color.e4_muted
    private fun corFaixa() = if (escuro()) R.color.e4_soft_dark else R.color.e4_soft

    private companion object {
        /** Mesmo limiar que o resto do launcher usa para dizer que vai chover. */
        const val CHUVA = 60
    }
}
