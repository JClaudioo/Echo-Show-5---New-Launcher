package com.joao.echolauncher

import android.app.Activity
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Modo Casa: o atalho "Casa" da barra de cima, o cartão largo da tela inicial e o painel.
 *
 * 4.3: a lâmpada saiu do projeto.
 * 4.4.2: a música saiu do painel (ela tem cartão próprio na tela inicial, com a capa) e no
 * lugar dela entraram o timer e o despertador — três cartões do mesmo tamanho. O painel
 * passou a usar a mesma escala de cor do resto, pintada pelo aplicarTema() do MainActivity;
 * aqui só ficam as cores que mudam de estado (o vermelho do ar ligado, por exemplo).
 */
class CasaUi(
    private val activity: Activity,
    private val acUi: AcUi,
    private val music: MusicWatcher,
    private val escuro: () -> Boolean,
    private val quandoTexto: (Long) -> String,
    private val abrirAlarmes: () -> Unit,
    private val mudou: () -> Unit,
    private val screenOff: () -> Unit,
) {
    private val ac get() = acUi.ac

    // Atalho da barra de cima
    private val chip: View = activity.findViewById(R.id.casaChip)
    private val pillAc: TextView = activity.findViewById(R.id.casaPillAc)

    // 4.3.1: o cartão da tela inicial ficou largo e ganhou os botões do ar
    private val roomHome: TextView = activity.findViewById(R.id.casaRoomHome)
    private val acSubHome: TextView = activity.findViewById(R.id.casaAcSubHome)
    private val powerHome: ImageButton = activity.findViewById(R.id.casaHomePower)

    // Painel
    private val panel: View = activity.findViewById(R.id.casaPanel)
    private val title: TextView = activity.findViewById(R.id.casaTitle)

    // Cartão do ar
    private val acBlock: View = activity.findViewById(R.id.casaAc)
    private val acIcon: ImageView = activity.findViewById(R.id.casaAcIcon)
    private val acPower: ImageButton = activity.findViewById(R.id.casaAcPower)
    private val acTemp: TextView = activity.findViewById(R.id.casaAcTemp)
    private val acSub: TextView = activity.findViewById(R.id.casaAcSub)

    // Cartão do timer
    private val tParado: View = activity.findViewById(R.id.painelTimerParado)
    private val tRodando: View = activity.findViewById(R.id.painelTimerRodando)
    private val tPresets: View = activity.findViewById(R.id.painelTimerPresets)
    private val tBotoes: View = activity.findViewById(R.id.painelTimerBotoes)
    private val tTempo: TextView = activity.findViewById(R.id.painelTimerTempo)
    private val tSub: TextView = activity.findViewById(R.id.painelTimerSub)
    private val tBarra: ProgressBar = activity.findViewById(R.id.painelTimerBarra)
    private val tPausar: TextView = activity.findViewById(R.id.painelTimerPausar)

    // Cartão do despertador
    private val aHora: TextView = activity.findViewById(R.id.painelAlarmeHora)
    private val aQuando: TextView = activity.findViewById(R.id.painelAlarmeQuando)
    private val aLista: LinearLayout = activity.findViewById(R.id.painelAlarmeLista)

    private val handler = Handler(Looper.getMainLooper())
    private val relogio = SimpleDateFormat("HH:mm", Locale("pt", "BR"))
    private val density = activity.resources.displayMetrics.density

    /** Enquanto o painel está aberto, a contagem do timer anda de meio em meio segundo. */
    private val tique = object : Runnable {
        override fun run() {
            renderTimer()
            if (isOpen) handler.postDelayed(this, 500)
        }
    }

    val isOpen: Boolean get() = panel.visibility == View.VISIBLE

    init {
        chip.setOnClickListener { open() }

        // 4.3.1: −, + e liga/desliga direto na tela inicial, sem abrir o painel
        powerHome.setOnClickListener { if (ac.configured) acUi.togglePower() else notConfigured() }
        activity.findViewById<View>(R.id.casaHomeMinus).setOnClickListener {
            if (ac.configured) ac.setTarget(ac.state.target - 1) else notConfigured()
        }
        activity.findViewById<View>(R.id.casaHomePlus).setOnClickListener {
            if (ac.configured) ac.setTarget(ac.state.target + 1) else notConfigured()
        }

        panel.setOnClickListener { close() }
        activity.findViewById<View>(R.id.casaClose).setOnClickListener { close() }

        // Ar: os botões agem na hora; o resto do cartão abre o painel completo do ar
        acBlock.setOnClickListener { openAcPanel() }
        acPower.setOnClickListener { if (ac.configured) acUi.togglePower() else notConfigured() }
        activity.findViewById<View>(R.id.casaAcMinus).setOnClickListener {
            if (ac.configured) ac.setTarget(ac.state.target - 1) else notConfigured()
        }
        activity.findViewById<View>(R.id.casaAcPlus).setOnClickListener {
            if (ac.configured) ac.setTarget(ac.state.target + 1) else notConfigured()
        }

        // Timer
        mapOf(
            R.id.painelTimer5 to 5, R.id.painelTimer10 to 10,
            R.id.painelTimer15 to 15, R.id.painelTimer30 to 30,
        ).forEach { (id, min) ->
            activity.findViewById<View>(id).setOnClickListener {
                TimerStore.start(activity, min)
                avisarTimer()
            }
        }
        activity.findViewById<View>(R.id.painelTimerOutro).setOnClickListener {
            TimerDialogs.showCustom(activity) { avisarTimer() }
        }
        tPausar.setOnClickListener {
            if (TimerStore.isPaused(activity)) TimerStore.resume(activity) else TimerStore.pause(activity)
            avisarTimer()
        }
        activity.findViewById<View>(R.id.painelTimerCancelar).setOnClickListener {
            TimerStore.cancel(activity)
            avisarTimer()
        }

        // Despertador
        activity.findViewById<View>(R.id.painelAlarmeNovo).setOnClickListener { abrirAlarmes() }
        aHora.setOnClickListener { abrirAlarmes() }

        // Cenas
        activity.findViewById<View>(R.id.casaSceneSleep).setOnClickListener { sceneSleep() }
        activity.findViewById<View>(R.id.casaSceneOff).setOnClickListener { sceneAllOff() }

        // Ícones dos textos no tamanho certo (o XML usa o tamanho cheio do desenho)
        sizeIcon(pillAc, 14)
        sizeIcon(activity.findViewById(R.id.casaSceneSleep), 16)
        sizeIcon(activity.findViewById(R.id.casaSceneOff), 16)

        render()
    }

    fun open() {
        panel.visibility = View.VISIBLE
        ac.refresh()
        render()
        handler.removeCallbacks(tique)
        handler.post(tique)
    }

    fun close() {
        panel.visibility = View.GONE
        handler.removeCallbacks(tique)
    }

    private fun openAcPanel() {
        if (!ac.configured) {
            notConfigured()
            return
        }
        close()
        acUi.onBack = { open() }
        acUi.open()
    }

    /** Dormir: ar no modo dormir (se estiver ligado), pausa a música e apaga a tela. */
    fun sceneSleep() {
        if (ac.configured && ac.state.on && !ac.state.sleep) ac.setSleep(true)
        if (music.isPlaying) music.playPause()
        close()
        screenOff()
    }

    /** Modo noturno pelo celular (toque longo no widget Casa): só apaga a tela. */
    fun nightNow() {
        close()
        screenOff()
    }

    /** Desligar tudo: desliga o ar e pausa a música. */
    fun sceneAllOff() {
        if (ac.configured && ac.state.on) ac.setPower(false)
        if (music.isPlaying) music.playPause()
        Toast.makeText(activity, "Ar desligado e música pausada", Toast.LENGTH_SHORT).show()
    }

    private fun notConfigured() {
        Toast.makeText(activity, "Ar não configurado: falta o devices.json (veja o README)", Toast.LENGTH_LONG).show()
    }

    private fun avisarTimer() {
        renderTimer()
        mudou()
        handler.removeCallbacks(tique)
        if (isOpen) handler.post(tique)
    }

    /** Atualiza o atalho, o cartão da tela inicial e os três cartões do painel. */
    fun render() {
        val s = ac.state
        val link = ac.link

        // 4.3.1: o cartão largo mostra a temperatura em letra grande e o resto numa linha ao lado
        val acText = when {
            link == AirConditioner.Link.NOT_CONFIGURED -> "—"
            link == AirConditioner.Link.OFFLINE && ac.lastUpdate == 0L -> "—"
            link == AirConditioner.Link.UNKNOWN -> "Ar"
            s.on -> "${s.target}°"
            else -> "Off"
        }
        pillAc.text = acText
        pillAc.setTextColor(activity.getColor(if (s.on) corForte() else corFraca()))

        val desligaAs = if (s.on) AcOffTimer.label(activity) else ""
        acSubHome.text = when {
            link == AirConditioner.Link.NOT_CONFIGURED -> "Toque para configurar o ar"
            link == AirConditioner.Link.OFFLINE && ac.lastUpdate == 0L -> "Sem conexão com o ar"
            !s.on -> "Ar desligado"
            desligaAs.isNotBlank() -> "${s.modeLabel()} · ${s.fanLabel()}\nDesliga sozinho às $desligaAs"
            else -> "${s.modeLabel()} · ventilador ${s.fanLabel().lowercase()}"
        }

        roomHome.text = if (s.room != null) "${s.room} °C no quarto" else "no quarto"
        pintarPower(powerHome, s.on)
        powerHome.alpha = if (ac.configured) 1f else 0.45f

        // Painel: título com a temperatura do quarto
        title.text = if (s.room != null) "Casa  ·  Quarto ${s.room} °C" else "Casa"

        // Painel: cartão do ar
        acIcon.imageTintList = ColorStateList.valueOf(
            activity.getColor(if (s.on) corAcao() else corFraca())
        )
        pintarPower(acPower, s.on)
        acPower.alpha = if (ac.configured) 1f else 0.45f
        acTemp.text = if (s.on) "${s.target}°" else "Off"
        acTemp.setTextColor(activity.getColor(if (s.on) corForte() else corFraca()))
        acSub.text = when (link) {
            AirConditioner.Link.NOT_CONFIGURED -> "Não configurado"
            AirConditioner.Link.SENDING -> "Enviando…"
            AirConditioner.Link.OFFLINE -> "Sem resposta do ar"
            AirConditioner.Link.UNKNOWN -> "Conectando…"
            AirConditioner.Link.OK ->
                if (s.on) "${s.modeLabel()} · ventilação ${s.fanLabel().lowercase()}" else "Desligado"
        }

        renderTimer()
        renderAlarmes()
    }

    /** O botão de liga/desliga: círculo vermelho quando está ligado, contorno quando não. */
    private fun pintarPower(botao: ImageButton, ligado: Boolean) {
        botao.setBackgroundResource(
            when {
                ligado && escuro() -> R.drawable.e4_circle_red_dark
                ligado -> R.drawable.e4_circle_red
                escuro() -> R.drawable.e4_circle_outline_dark
                else -> R.drawable.e4_circle_outline
            }
        )
        botao.imageTintList = ColorStateList.valueOf(
            activity.getColor(
                when {
                    ligado && escuro() -> R.color.e4_on_accent_dark // ícone escuro sobre o amarelo
                    ligado -> R.color.e4_night
                    else -> corForte()
                }
            )
        )
    }

    private fun renderTimer() {
        val falta = TimerStore.remaining(activity)
        val pausado = TimerStore.isPaused(activity)
        val ativo = falta > 0

        tParado.visibility = if (ativo) View.GONE else View.VISIBLE
        tRodando.visibility = if (ativo) View.VISIBLE else View.GONE
        tPresets.visibility = if (ativo) View.GONE else View.VISIBLE
        tBotoes.visibility = if (ativo) View.VISIBLE else View.GONE
        if (!ativo) return

        tTempo.text = formatar(falta)
        tTempo.setTextColor(activity.getColor(if (pausado) corFraca() else corForte()))
        tSub.text = if (pausado) "pausado" else "termina às " + relogio.format(Date(TimerStore.endAt(activity)))
        tPausar.text = if (pausado) "Continuar" else "Pausar"

        val total = TimerStore.total(activity).coerceAtLeast(falta)
        tBarra.progress = if (total > 0) ((falta * 1000L) / total).toInt() else 0
    }

    private fun renderAlarmes() {
        val proximo = AlarmStore.next(activity)
        aHora.text = proximo?.first?.timeText() ?: "—"
        aHora.alpha = if (proximo != null) 1f else 0.55f
        aQuando.text = proximo?.let { (_, quando) -> quandoTexto(quando) } ?: "Sem alarme"

        // Até três alarmes na lista: tocar num deles liga ou desliga
        aLista.removeAllViews()
        val todos = AlarmStore.all(activity).sortedWith(compareBy({ it.hour }, { it.minute }))
        if (todos.isEmpty()) {
            aLista.addView(linhaSimples("Nenhum alarme guardado", corFraca()))
            return
        }
        // Cabem duas linhas de 26dp no espaço que sobra: com mais de dois alarmes,
        // a segunda linha vira o "e mais N" em vez de um alarme cortado pela metade.
        val mostrar = if (todos.size > 2) 1 else todos.size
        todos.take(mostrar).forEach { alarme -> aLista.addView(linhaAlarme(alarme)) }
        if (todos.size > mostrar) {
            val resto = todos.size - mostrar
            aLista.addView(linhaSimples("e mais $resto " + if (resto == 1) "alarme" else "alarmes", corFraca()))
        }
    }

    private fun linhaAlarme(alarme: Alarm): View {
        val linha = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (26 * density).toInt()
            )
            isClickable = true
            setOnClickListener {
                alarme.enabled = !alarme.enabled
                AlarmStore.upsert(activity, alarme)
                AlarmScheduler.rescheduleAll(activity)
                renderAlarmes()
                mudou()
            }
        }
        val cor = activity.getColor(if (alarme.enabled) corForte() else corFraca())
        linha.addView(TextView(activity).apply {
            text = alarme.timeText()
            setTextColor(cor)
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        linha.addView(TextView(activity).apply {
            text = alarme.daysText()
            setTextColor(activity.getColor(corFraca()))
            textSize = 11f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = (8 * density).toInt() }
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        linha.addView(View(activity).apply {
            layoutParams = LinearLayout.LayoutParams((8 * density).toInt(), (8 * density).toInt())
            setBackgroundResource(if (alarme.enabled) R.drawable.e4_dot_green else R.drawable.e4_dot_gray)
        })
        return linha
    }

    private fun linhaSimples(texto: String, cor: Int) = TextView(activity).apply {
        text = texto
        setTextColor(activity.getColor(cor))
        textSize = 12f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, (20 * density).toInt()
        )
        gravity = Gravity.CENTER_VERTICAL
    }

    /** Mesma escala de cor do resto do launcher (4.4.2). */
    private fun corForte() = if (escuro()) R.color.e4_ink_dark else R.color.e4_ink
    private fun corFraca() = if (escuro()) R.color.e4_muted_dark else R.color.e4_muted
    private fun corAcao() = if (escuro()) R.color.e4_red_dark else R.color.e4_red_text

    private fun formatar(ms: Long): String {
        val s = (ms + 999) / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val seg = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, seg) else "%02d:%02d".format(m, seg)
    }

    private fun sizeIcon(view: TextView, dp: Int) {
        val px = (dp * density).toInt()
        val d = view.compoundDrawablesRelative
        d[0]?.setBounds(0, 0, px, px)
        view.setCompoundDrawablesRelative(d[0], d[1], d[2], d[3])
    }
}
