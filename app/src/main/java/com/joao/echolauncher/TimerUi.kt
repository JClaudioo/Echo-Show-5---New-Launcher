package com.joao.echolauncher

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cartão do timer: escolher o tempo (ou personalizado), acompanhar com o anel,
 * pausar, continuar, somar tempo e cancelar. Fechar o cartão não para o timer.
 */
class TimerUi(private val activity: Activity, private val onTimerChanged: () -> Unit) {

    private val panel: View = activity.findViewById(R.id.timerPanel)
    private val main: View = activity.findViewById(R.id.tpMain)
    private val setup: View = activity.findViewById(R.id.tpSetup)
    private val run: View = activity.findViewById(R.id.tpRun)
    private val custom: View = activity.findViewById(R.id.tpCustom)
    private val ring: TimerRingView = activity.findViewById(R.id.tpRing)
    private val time: TextView = activity.findViewById(R.id.tpTime)
    private val sub: TextView = activity.findViewById(R.id.tpSub)
    private val runInfo: TextView = activity.findViewById(R.id.tpRunInfo)
    private val pause: Button = activity.findViewById(R.id.tpPause)
    private val hVal: TextView = activity.findViewById(R.id.tpHVal)
    private val mVal: TextView = activity.findViewById(R.id.tpMVal)
    private val customInfo: TextView = activity.findViewById(R.id.tpCustomInfo)

    private val handler = Handler(Looper.getMainLooper())
    private val clock = SimpleDateFormat("HH:mm", Locale("pt", "BR"))

    private val blue = activity.getColor(R.color.today)
    private val amber = 0xFFFFB45E.toInt()

    /** Tempo escolhido na tela de escolha, em minutos. */
    private var chosen = 10
    private var customH = 0
    private var customM = 10
    private var showingCustom = false

    private val quick = mapOf(
        R.id.tpQ5 to 5, R.id.tpQ10 to 10, R.id.tpQ15 to 15, R.id.tpQ30 to 30, R.id.tpQ60 to 60,
    )

    private val tick = object : Runnable {
        override fun run() {
            render()
            if (isOpen) handler.postDelayed(this, 500)
        }
    }

    val isOpen: Boolean get() = panel.visibility == View.VISIBLE

    init {
        panel.setOnClickListener { close() }
        activity.findViewById<View>(R.id.tpClose).setOnClickListener { close() }

        // Escolher
        mapOf(R.id.tpMinus5 to -5, R.id.tpMinus1 to -1, R.id.tpPlus1 to 1, R.id.tpPlus5 to 5).forEach { (id, d) ->
            activity.findViewById<View>(id).setOnClickListener {
                chosen = (chosen + d).coerceIn(1, 23 * 60 + 59)
                render()
            }
        }
        quick.forEach { (id, min) ->
            activity.findViewById<View>(id).setOnClickListener {
                chosen = min
                render()
            }
        }
        activity.findViewById<View>(R.id.tpQCustom).setOnClickListener {
            customH = chosen / 60
            customM = chosen % 60
            showingCustom = true
            render()
        }
        activity.findViewById<View>(R.id.tpStart).setOnClickListener { start(chosen) }

        // Personalizado
        activity.findViewById<View>(R.id.tpHUp).setOnClickListener { customH = (customH + 1) % 24; render() }
        activity.findViewById<View>(R.id.tpHDown).setOnClickListener { customH = (customH + 23) % 24; render() }
        activity.findViewById<View>(R.id.tpMUp).setOnClickListener { customM = (customM + 1) % 60; render() }
        activity.findViewById<View>(R.id.tpMDown).setOnClickListener { customM = (customM + 59) % 60; render() }
        activity.findViewById<View>(R.id.tpCustomBack).setOnClickListener { showingCustom = false; render() }
        activity.findViewById<View>(R.id.tpCustomStart).setOnClickListener {
            val total = customH * 60 + customM
            if (total == 0) {
                Toast.makeText(activity, "Escolha pelo menos 1 minuto", Toast.LENGTH_SHORT).show()
            } else {
                chosen = total
                showingCustom = false
                start(total)
            }
        }

        // Rodando / pausado
        activity.findViewById<View>(R.id.tpAdd1).setOnClickListener { TimerStore.add(activity, 60_000L); changed() }
        activity.findViewById<View>(R.id.tpAdd5).setOnClickListener { TimerStore.add(activity, 5 * 60_000L); changed() }
        pause.setOnClickListener {
            if (TimerStore.isPaused(activity)) TimerStore.resume(activity) else TimerStore.pause(activity)
            changed()
        }
        activity.findViewById<View>(R.id.tpCancel).setOnClickListener {
            TimerStore.cancel(activity)
            changed()
        }
    }

    fun open() {
        showingCustom = false
        panel.visibility = View.VISIBLE
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    /** Abre direto na tela de personalizado (usado pelo "Outro…" do cartão de alarmes). */
    fun openCustom() {
        open()
        customH = 0
        customM = 10
        showingCustom = true
        render()
    }

    fun close() {
        panel.visibility = View.GONE
        handler.removeCallbacks(tick)
    }

    private fun start(minutes: Int) {
        TimerStore.start(activity, minutes)
        changed()
    }

    private fun changed() {
        render()
        onTimerChanged()
    }

    private fun render() {
        if (!isOpen) return
        val left = TimerStore.remaining(activity)
        val active = left > 0
        val paused = TimerStore.isPaused(activity)

        custom.visibility = if (showingCustom && !active) View.VISIBLE else View.GONE
        main.visibility = if (showingCustom && !active) View.GONE else View.VISIBLE
        setup.visibility = if (active) View.GONE else View.VISIBLE
        run.visibility = if (active) View.VISIBLE else View.GONE

        if (showingCustom && !active) {
            hVal.text = "%02d".format(customH)
            mVal.text = "%02d".format(customM)
            val total = customH * 60 + customM
            val end = clock.format(Date(System.currentTimeMillis() + total * 60_000L))
            customInfo.text = if (total > 0) "Timer de ${TimerStore.label(total)}\ntermina às $end" else "Escolha o tempo"
            return
        }

        if (!active) {
            ring.color = blue
            ring.fraction = 0f
            time.text = format(chosen * 60_000L)
            sub.text = "pronto para iniciar"
            quick.forEach { (id, min) ->
                activity.findViewById<View>(id).setBackgroundResource(
                    if (min == chosen) R.drawable.bg_pill_btn_on else R.drawable.bg_pill_btn
                )
            }
            return
        }

        val total = TimerStore.total(activity).coerceAtLeast(left)
        ring.fraction = left.toFloat() / total
        ring.color = if (paused) amber else blue
        time.text = format(left)
        time.alpha = if (paused) (0.55f + 0.45f * blinkPhase()) else 1f
        if (paused) {
            sub.text = "pausado"
            sub.setTextColor(amber)
            runInfo.text = "Timer pausado com ${format(left)} restantes. Ele fica parado até você continuar."
            pause.text = "Continuar"
            pause.setBackgroundResource(R.drawable.bg_button_primary)
            pause.setTextColor(0xFFFFFFFF.toInt())
        } else {
            sub.text = "termina às ${clock.format(Date(TimerStore.endAt(activity)))}"
            sub.setTextColor(activity.getColor(R.color.text_muted))
            runInfo.text = "Timer de ${TimerStore.label((total / 60_000L).toInt().coerceAtLeast(1))} rodando. " +
                "Pode fechar o cartão: a contagem continua no relógio."
            pause.text = "Pausar"
            pause.setBackgroundResource(R.drawable.bg_pill_btn)
            pause.setTextColor(activity.getColor(R.color.text_primary))
        }
    }

    /** Piscar suave do tempo quando pausado (0..1). */
    private fun blinkPhase(): Float = if ((System.currentTimeMillis() / 800) % 2 == 0L) 1f else 0f

    private fun format(ms: Long): String {
        val s = (ms + 999) / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }
}
