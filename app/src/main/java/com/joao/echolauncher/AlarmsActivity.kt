package com.joao.echolauncher

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Lista de alarmes + timer rápido. */
class AlarmsActivity : Activity() {

    private lateinit var grid: GridView
    private lateinit var empty: TextView
    private val adapter = AlarmAdapter()

    private val dialogTheme = android.R.style.Theme_Material_Dialog_Alert

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alarms)

        grid = findViewById(R.id.alarmsGrid)
        empty = findViewById(R.id.alarmsEmpty)
        grid.adapter = adapter

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.alarmsScrim).setOnClickListener { finish() } // toque fora do cartão
        findViewById<View>(R.id.btnNewAlarm).setOnClickListener {
            editAlarm(Alarm(AlarmStore.newId(this), 6, 30, 0b0111110, "", true), isNew = true)
        }

        mapOf(R.id.timer5 to 5, R.id.timer10 to 10, R.id.timer15 to 15, R.id.timer30 to 30).forEach { (id, min) ->
            findViewById<View>(id).setOnClickListener {
                TimerStore.start(this, min)
                Toast.makeText(this, "Timer de $min minutos iniciado", Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<View>(R.id.timerCustom).setOnClickListener { TimerDialogs.showCustom(this) {} }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        reload()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun reload() {
        adapter.items = AlarmStore.all(this)
        empty.visibility = if (adapter.items.isEmpty()) View.VISIBLE else View.GONE
    }

    /** Passo 1: escolher a hora. Passo 2: escolher os dias. */
    private fun editAlarm(alarm: Alarm, isNew: Boolean) {
        TimePickerDialog(this, dialogTheme, { _, h, m ->
            alarm.hour = h
            alarm.minute = m
            chooseDays(alarm, isNew)
        }, alarm.hour, alarm.minute, true).show()
    }

    private fun chooseDays(alarm: Alarm, isNew: Boolean) {
        val names = arrayOf("Domingo", "Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado")
        val checked = BooleanArray(7) { alarm.days and (1 shl it) != 0 }
        AlertDialog.Builder(this, dialogTheme)
            .setTitle("Repetir em quais dias?")
            .setMultiChoiceItems(names, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("Salvar") { _, _ ->
                var mask = 0
                checked.forEachIndexed { i, c -> if (c) mask = mask or (1 shl i) }
                save(alarm.copy(days = mask, enabled = true), isNew)
            }
            .setNeutralButton("Só uma vez") { _, _ ->
                save(alarm.copy(days = 0, enabled = true), isNew)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun save(alarm: Alarm, isNew: Boolean) {
        AlarmStore.upsert(this, alarm)
        reload()
        val msg = if (isNew) "Alarme criado para ${alarm.timeText()}" else "Alarme atualizado"
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun confirmDelete(alarm: Alarm) {
        AlertDialog.Builder(this, dialogTheme)
            .setTitle("Excluir o alarme das ${alarm.timeText()}?")
            .setPositiveButton("Excluir") { _, _ ->
                AlarmStore.delete(this, alarm)
                reload()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ------------------------------------------------------------------ adapter

    private inner class AlarmAdapter : BaseAdapter() {
        var items: List<Alarm> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = items[position].id.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView
                ?: LayoutInflater.from(parent.context).inflate(R.layout.item_alarm, parent, false)
            val alarm = items[position]
            val active = alarm.enabled

            view.setBackgroundResource(if (active) R.drawable.bg_alarm_on else R.drawable.bg_alarm_off)
            view.findViewById<TextView>(R.id.alarmTime).apply {
                text = alarm.timeText()
                setTextColor(getColor(if (active) R.color.text_primary else R.color.text_muted))
            }
            view.findViewById<TextView>(R.id.alarmDays).text =
                if (alarm.label.isNotBlank()) "${alarm.daysText()} · ${alarm.label}" else alarm.daysText()

            val sw = view.findViewById<Switch>(R.id.alarmEnabled)
            sw.setOnCheckedChangeListener(null)
            sw.isChecked = active
            sw.setOnCheckedChangeListener { _, isChecked ->
                AlarmStore.upsert(this@AlarmsActivity, alarm.copy(enabled = isChecked))
                reload()
            }

            view.setOnClickListener { editAlarm(alarm.copy(), isNew = false) }
            view.setOnLongClickListener {
                confirmDelete(alarm)
                true
            }
            return view
        }
    }
}
