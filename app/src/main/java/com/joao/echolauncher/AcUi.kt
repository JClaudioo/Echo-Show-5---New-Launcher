package com.joao.echolauncher

import android.app.Activity
import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/**
 * Painel do ar. Desde a 3.1 o atalho fica no cartão Casa ([CasaUi]), que é avisado por [onChange].
 */
class AcUi(private val activity: Activity, private val noite: () -> Boolean = { false }) {

    val ac = AirConditioner(activity) { render() }

    /** Chamado a cada mudança de estado do ar (o cartão Casa e o atalho se atualizam). */
    var onChange: (() -> Unit)? = null

    /** Se definido, o "X" do painel volta para quem abriu (o cartão Casa). */
    var onBack: (() -> Unit)? = null

    private val panel: View = activity.findViewById(R.id.acPanel)
    private val title: TextView = activity.findViewById(R.id.acTitle)
    private val power: ImageButton = activity.findViewById(R.id.acPower)
    private val acView: AcView = activity.findViewById(R.id.acView)
    private val temp: TextView = activity.findViewById(R.id.acTemp)
    private val seek: SeekBar = activity.findViewById(R.id.acSeek)
    private val status: TextView = activity.findViewById(R.id.acStatus)

    // Cores do tema (dia/noite). No escuro: acento amarelo, texto claro, ícone escuro sobre o amarelo.
    private fun cyan() = activity.getColor(if (noite()) R.color.e4_red_dark else R.color.ac)
    private fun muted() = activity.getColor(if (noite()) R.color.e4_muted_dark else R.color.text_muted)
    private fun primary() = activity.getColor(if (noite()) R.color.e4_ink_dark else R.color.text_primary)
    private fun onPower() = activity.getColor(if (noite()) R.color.e4_on_accent_dark else R.color.bg)

    /** Última velocidade antes do turbo, para voltar a ela ao desligar o turbo. */
    private var fanBeforeTurbo = "auto"
    private var userDragging = false
    private var seekOn: Boolean? = null
    private var seekNoite: Boolean? = null

    val isOpen: Boolean get() = panel.visibility == View.VISIBLE

    init {
        panel.setOnClickListener { close(); onBack = null } // toque fora do cartão: volta à tela inicial
        activity.findViewById<View>(R.id.acClose).setOnClickListener { back() }
        power.setOnClickListener { togglePower() }
        activity.findViewById<View>(R.id.acMinus).setOnClickListener { ac.setTarget(ac.state.target - 1) }
        activity.findViewById<View>(R.id.acPlus).setOnClickListener { ac.setTarget(ac.state.target + 1) }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) temp.text = "${AirConditioner.MIN_TEMP + progress}°"
            }
            override fun onStartTrackingTouch(sb: SeekBar) { userDragging = true }
            override fun onStopTrackingTouch(sb: SeekBar) {
                userDragging = false
                ac.setTarget(AirConditioner.MIN_TEMP + sb.progress)
            }
        })

        activity.findViewById<View>(R.id.tileMode).setOnClickListener { nextMode() }
        activity.findViewById<View>(R.id.tileTurbo).setOnClickListener { toggleTurbo() }
        activity.findViewById<View>(R.id.tileSleep).setOnClickListener { ac.setSleep(!ac.state.sleep) }
        activity.findViewById<View>(R.id.tileOff).setOnClickListener { nextOffTimer() }

        render()
    }

    fun refresh() = ac.refresh()

    /** Repinta o painel conforme o tema atual (dia/noite). */
    fun repintar() = render()

    fun open() {
        if (!ac.configured) {
            Toast.makeText(activity, "Ar não configurado: falta o devices.json (veja o README)", Toast.LENGTH_LONG).show()
            return
        }
        panel.visibility = View.VISIBLE
        acView.setRunning(true)
        ac.refresh()
        render()
    }

    fun close() {
        panel.visibility = View.GONE
        acView.setRunning(false)
    }

    /** Fecha pelo "X" ou pelo voltar: retorna ao cartão Casa se veio de lá. */
    fun back() {
        close()
        val b = onBack
        onBack = null
        b?.invoke()
    }

    /** Próximo modo na ordem do painel (Frio, Ventilar, Secar, Auto). */
    fun nextMode() {
        val list = AcState.MODES
        ac.setMode(list[(list.indexOf(ac.state.mode) + 1) % list.size])
    }

    /** Liga/desliga o turbo, voltando à velocidade anterior ao desligar. */
    fun toggleTurbo() {
        if (ac.state.turbo) ac.setFan(fanBeforeTurbo) else {
            fanBeforeTurbo = ac.state.fan
            ac.setFan(AcState.FAN_TURBO)
        }
    }

    /** Desligar sozinho: troca a opção (não, 1 h, 2 h, 04:00, 06:00). Só com o ar ligado. */
    fun nextOffTimer() {
        if (!ac.state.on) {
            Toast.makeText(activity, "Ligue o ar para escolher a hora de desligar", Toast.LENGTH_SHORT).show()
            return
        }
        AcOffTimer.next(activity)
        render()
    }

    /** Chamado a cada consulta do ar (15 s): desliga quando chega a hora. */
    fun checkOffTimer() {
        AcOffTimer.check(activity, ac)
        render()
    }

    fun togglePower() {
        if (!ac.configured) {
            open()
            return
        }
        ac.setPower(!ac.state.on)
    }

    private fun render() {
        val s = ac.state
        val link = ac.link

        // Painel
        val n = noite()
        title.text = if (s.room != null) "Quarto  ${s.room} °C" else "Quarto"
        power.setBackgroundResource(
            if (s.on) (if (n) R.drawable.bg_power_on_dark else R.drawable.bg_power_on)
            else (if (n) R.drawable.bg_power_off_dark else R.drawable.bg_power_off),
        )
        power.imageTintList = ColorStateList.valueOf(if (s.on) onPower() else muted())
        acView.on = s.on
        acView.temp = s.target
        if (!userDragging) {
            temp.text = "${s.target}°"
            seek.progress = s.target - AirConditioner.MIN_TEMP
        }
        temp.setTextColor(if (s.on) primary() else muted())
        if (seekOn != s.on || seekNoite != n) {
            seekOn = s.on
            seekNoite = n
            val p = seek.progress
            seek.progressDrawable = activity.getDrawable(
                if (s.on) (if (n) R.drawable.ac_seek_dark else R.drawable.ac_seek)
                else (if (n) R.drawable.ac_seek_off_dark else R.drawable.ac_seek_off),
            )
            seek.progress = 0
            seek.progress = p
        }

        tile(R.id.tileMode, s.modeLabel(), false)
        tile(R.id.tileSleep, if (s.sleep) "Ligado" else "Desligado", s.sleep)
        tile(R.id.tileTurbo, if (s.turbo) "Ligado" else "Desligado", s.turbo)
        val offLabel = AcOffTimer.label(activity)
        tile(R.id.tileOff, if (offLabel.isNotEmpty() && s.on) offLabel else "Não", offLabel.isNotEmpty() && s.on)

        status.text = when (link) {
            AirConditioner.Link.SENDING -> "Enviando…"
            AirConditioner.Link.OK -> if (offLabel.isNotEmpty() && s.on) "✓ Atualizado agora · desliga sozinho às $offLabel"
                else "✓ Atualizado agora · Elgin Eco Inverter II · rede local"
            AirConditioner.Link.OFFLINE -> "Sem resposta do ar. Confira se ele está na tomada e no Wi-Fi."
            AirConditioner.Link.NOT_CONFIGURED -> "Ar não configurado"
            AirConditioner.Link.UNKNOWN -> "Conectando…"
        }
        status.setTextColor(if (link == AirConditioner.Link.OK) cyan() else muted())
        onChange?.invoke()
    }

    private fun tile(id: Int, value: String, active: Boolean) {
        val n = noite()
        activity.findViewById<View>(id).setBackgroundResource(
            if (active) (if (n) R.drawable.bg_tile_on_dark else R.drawable.bg_tile_on)
            else (if (n) R.drawable.bg_tile_dark else R.drawable.bg_tile),
        )
        activity.findViewById<TextView>(idOf(id, "Value")).text = value
        activity.findViewById<ImageView>(idOf(id, "Icon")).imageTintList =
            ColorStateList.valueOf(if (active) cyan() else muted())
    }

    private fun idOf(base: Int, suffix: String): Int =
        activity.resources.getIdentifier(activity.resources.getResourceEntryName(base) + suffix, "id", activity.packageName)
}
