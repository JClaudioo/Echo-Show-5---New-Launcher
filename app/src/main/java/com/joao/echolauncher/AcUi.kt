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
class AcUi(private val activity: Activity) {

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

    private val cyan = activity.getColor(R.color.ac)
    private val muted = activity.getColor(R.color.text_muted)
    private val primary = activity.getColor(R.color.text_primary)
    private val dark = activity.getColor(R.color.bg)

    /** Última velocidade antes do turbo, para voltar a ela ao desligar o turbo. */
    private var fanBeforeTurbo = "auto"
    private var userDragging = false
    private var seekOn: Boolean? = null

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
        title.text = if (s.room != null) "Quarto  ${s.room} °C" else "Quarto"
        power.setBackgroundResource(if (s.on) R.drawable.bg_power_on else R.drawable.bg_power_off)
        power.imageTintList = ColorStateList.valueOf(if (s.on) dark else muted)
        acView.on = s.on
        acView.temp = s.target
        if (!userDragging) {
            temp.text = "${s.target}°"
            seek.progress = s.target - AirConditioner.MIN_TEMP
        }
        temp.setTextColor(if (s.on) primary else muted)
        if (seekOn != s.on) {
            seekOn = s.on
            val p = seek.progress
            seek.progressDrawable = activity.getDrawable(if (s.on) R.drawable.ac_seek else R.drawable.ac_seek_off)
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
        status.setTextColor(if (link == AirConditioner.Link.OK) cyan else muted)
        onChange?.invoke()
    }

    private fun tile(id: Int, value: String, active: Boolean) {
        activity.findViewById<View>(id).setBackgroundResource(if (active) R.drawable.bg_tile_on else R.drawable.bg_tile)
        activity.findViewById<TextView>(idOf(id, "Value")).text = value
        activity.findViewById<ImageView>(idOf(id, "Icon")).imageTintList =
            ColorStateList.valueOf(if (active) cyan else muted)
    }

    private fun idOf(base: Int, suffix: String): Int =
        activity.resources.getIdentifier(activity.resources.getResourceEntryName(base) + suffix, "id", activity.packageName)
}
