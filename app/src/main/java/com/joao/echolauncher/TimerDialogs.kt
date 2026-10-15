package com.joao.echolauncher

import android.app.Activity
import android.app.AlertDialog
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import android.widget.Toast

/** Janelas do timer: opções rápidas e tempo personalizado. */
object TimerDialogs {
    private const val THEME = android.R.style.Theme_Material_Dialog_Alert
    private val QUICK = intArrayOf(5, 10, 15, 30, 60)

    /** Menu com tempos prontos, "Personalizar…" e, se houver timer rodando, "Cancelar timer". */
    fun showMenu(activity: Activity, onChange: () -> Unit) {
        val running = TimerStore.remaining(activity) > 0
        val options = QUICK.map { TimerStore.label(it) }.toMutableList()
        options.add("Personalizar…")
        if (running) options.add("Cancelar timer")

        AlertDialog.Builder(activity, THEME)
            .setTitle(if (running) "Timer em andamento" else "Timer")
            .setItems(options.toTypedArray()) { _, which ->
                when {
                    which < QUICK.size -> start(activity, QUICK[which], onChange)
                    which == QUICK.size -> showCustom(activity, onChange)
                    else -> {
                        TimerStore.cancel(activity)
                        Toast.makeText(activity, "Timer cancelado", Toast.LENGTH_SHORT).show()
                        onChange()
                    }
                }
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    /** Escolha livre de horas e minutos. */
    fun showCustom(activity: Activity, onChange: () -> Unit) {
        val hours = NumberPicker(activity).apply {
            minValue = 0
            maxValue = 23
            value = 0
        }
        val minutes = NumberPicker(activity).apply {
            minValue = 0
            maxValue = 59
            value = 10
            setFormatter { "%02d".format(it) }
        }
        val dp = activity.resources.displayMetrics.density
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, (12 * dp).toInt(), 0, 0)
            addView(hours)
            addView(label(activity, "h"))
            addView(minutes)
            addView(label(activity, "min"))
        }

        AlertDialog.Builder(activity, THEME)
            .setTitle("Timer personalizado")
            .setView(row)
            .setPositiveButton("Iniciar") { _, _ ->
                val total = hours.value * 60 + minutes.value
                if (total == 0) {
                    Toast.makeText(activity, "Escolha pelo menos 1 minuto", Toast.LENGTH_SHORT).show()
                } else {
                    start(activity, total, onChange)
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun start(activity: Activity, minutes: Int, onChange: () -> Unit) {
        TimerStore.start(activity, minutes)
        Toast.makeText(activity, "Timer de ${TimerStore.label(minutes)} iniciado", Toast.LENGTH_SHORT).show()
        onChange()
    }

    private fun label(activity: Activity, text: String): TextView = TextView(activity).apply {
        this.text = text
        textSize = 18f
        val dp = activity.resources.displayMetrics.density
        setPadding((8 * dp).toInt(), 0, (20 * dp).toInt(), 0)
    }
}
