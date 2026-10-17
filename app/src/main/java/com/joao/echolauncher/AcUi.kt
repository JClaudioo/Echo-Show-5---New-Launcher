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
 * Liga a tela ao ar-condicionado: atalho da barra de cima e painel do ar.
 */
class AcUi(private val activity: Activity) {

    private val ac = AirConditioner(activity) { render() }

    private val chip: View = activity.findViewById(R.id.acChip)
    private val chipIcon: ImageView = activity.findViewById(R.id.acChipIcon)
    private val chipText: TextView = activity.findViewById(R.id.acChipText)
    private val chipPower: ImageButton = activity.findViewById(R.id.acChipPower)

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
        chip.setOnClickListener { open() }
        chipPower.setOnClickListener { togglePower() }
        activity.findViewById<View>(R.id.lightChip).setOnClickListener {
            Toast.makeText(activity, "A luz entra quando a lâmpada chegar", Toast.LENGTH_SHORT).show()
        }

        panel.setOnClickListener { close() } // toque fora do cartão fecha
        activity.findViewById<View>(R.id.acClose).setOnClickListener { close() }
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

        activity.findViewById<View>(R.id.tileMode).setOnClickListener {
            val list = AcState.MODES
            val next = list[(list.indexOf(ac.state.mode) + 1) % list.size]
            ac.setMode(next)
        }
        activity.findViewById<View>(R.id.tileFan).setOnClickListener {
            val list = AcState.FANS
            val current = if (ac.state.turbo) fanBeforeTurbo else ac.state.fan
            ac.setFan(list[(list.indexOf(current) + 1) % list.size])
        }
        activity.findViewById<View>(R.id.tileTurbo).setOnClickListener {
            if (ac.state.turbo) ac.setFan(fanBeforeTurbo) else {
                fanBeforeTurbo = ac.state.fan
                ac.setFan(AcState.FAN_TURBO)
            }
        }
        activity.findViewById<View>(R.id.tileSleep).setOnClickListener { ac.setSleep(!ac.state.sleep) }
        activity.findViewById<View>(R.id.tileSwing).setOnClickListener { ac.setSwing(!ac.state.swing) }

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

    private fun togglePower() {
        if (!ac.configured) {
            open()
            return
        }
        ac.setPower(!ac.state.on)
    }

    private fun render() {
        val s = ac.state
        val link = ac.link

        // Atalho da barra de cima
        chipText.text = when {
            link == AirConditioner.Link.NOT_CONFIGURED -> "Ar · configurar"
            link == AirConditioner.Link.OFFLINE && ac.lastUpdate == 0L -> "Ar · sem conexão"
            link == AirConditioner.Link.UNKNOWN -> "Ar"
            s.on -> "Ar ${s.target}° · ${s.modeLabel()}"
            else -> "Ar desligado"
        }
        chip.setBackgroundResource(if (s.on) R.drawable.bg_ac_chip else R.drawable.bg_ac_chip_off)
        chipIcon.imageTintList = ColorStateList.valueOf(if (s.on) cyan else muted)
        chipPower.setBackgroundResource(if (s.on) R.drawable.bg_power_on else R.drawable.bg_power_off)
        chipPower.imageTintList = ColorStateList.valueOf(if (s.on) dark else muted)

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
        tile(R.id.tileFan, s.fanLabel(), false)
        tile(R.id.tileSleep, if (s.sleep) "Ligado" else "Desligado", s.sleep)
        tile(R.id.tileTurbo, if (s.turbo) "Ligado" else "Desligado", s.turbo)
        tile(R.id.tileSwing, if (s.swing) "Ligado" else "Desligado", s.swing)

        status.text = when (link) {
            AirConditioner.Link.SENDING -> "Enviando…"
            AirConditioner.Link.OK -> "✓ Atualizado agora · Elgin Eco Inverter II · rede local"
            AirConditioner.Link.OFFLINE -> "Sem resposta do ar. Confira se ele está na tomada e no Wi-Fi."
            AirConditioner.Link.NOT_CONFIGURED -> "Ar não configurado"
            AirConditioner.Link.UNKNOWN -> "Conectando…"
        }
        status.setTextColor(if (link == AirConditioner.Link.OK) cyan else muted)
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
