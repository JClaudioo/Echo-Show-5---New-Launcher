package com.joao.echolauncher

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * Um alarme.
 * days = máscara de bits dos dias da semana (bit 0 = domingo ... bit 6 = sábado).
 * days = 0 significa "só uma vez".
 */
data class Alarm(
    val id: Int,
    var hour: Int,
    var minute: Int,
    var days: Int,
    var label: String,
    var enabled: Boolean
) {
    fun timeText(): String = "%02d:%02d".format(hour, minute)

    fun daysText(): String {
        if (days == 0) return "Uma vez"
        if (days == 0b1111111) return "Todos os dias"
        if (days == 0b0111110) return "Seg a sex"
        if (days == 0b1000001) return "Sáb e dom"
        val names = listOf("Dom", "Seg", "Ter", "Qua", "Qui", "Sex", "Sáb")
        return names.filterIndexed { i, _ -> days and (1 shl i) != 0 }.joinToString(", ")
    }

    /** Próximo horário (em ms) em que este alarme deve tocar, a partir de [now]. */
    fun nextTrigger(now: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
        if (days != 0) {
            // Avança até cair num dia marcado (no máximo 7 voltas)
            repeat(7) {
                val dow = cal.get(Calendar.DAY_OF_WEEK) - 1 // 0 = domingo
                if (days and (1 shl dow) != 0) return cal.timeInMillis
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return cal.timeInMillis
    }
}

/** Guarda os alarmes nas preferências do app (JSON). */
object AlarmStore {
    private const val PREFS = "alarms"
    private const val KEY = "list"

    fun all(ctx: Context): MutableList<Alarm> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                Alarm(
                    id = o.getInt("id"),
                    hour = o.getInt("hour"),
                    minute = o.getInt("minute"),
                    days = o.optInt("days", 0),
                    label = o.optString("label", ""),
                    enabled = o.optBoolean("enabled", true)
                )
            }.sortedWith(compareBy({ it.hour }, { it.minute })).toMutableList()
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun saveAll(ctx: Context, list: List<Alarm>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().apply {
                put("id", it.id)
                put("hour", it.hour)
                put("minute", it.minute)
                put("days", it.days)
                put("label", it.label)
                put("enabled", it.enabled)
            })
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun upsert(ctx: Context, alarm: Alarm) {
        val list = all(ctx)
        val idx = list.indexOfFirst { it.id == alarm.id }
        if (idx >= 0) list[idx] = alarm else list.add(alarm)
        saveAll(ctx, list)
        AlarmScheduler.update(ctx, alarm)
    }

    fun delete(ctx: Context, alarm: Alarm) {
        AlarmScheduler.cancel(ctx, alarm.id)
        saveAll(ctx, all(ctx).filter { it.id != alarm.id })
    }

    fun newId(ctx: Context): Int = (all(ctx).maxOfOrNull { it.id } ?: 0) + 1

    /** Próximo alarme ativo e quando ele toca. */
    fun next(ctx: Context): Pair<Alarm, Long>? =
        all(ctx).filter { it.enabled }
            .map { it to it.nextTrigger() }
            .minByOrNull { it.second }
}

/** Timer rápido: guarda quando ele termina para mostrar a contagem na tela. */
object TimerStore {
    private const val PREFS = "timer"
    private const val KEY = "end_at"
    private const val KEY_TOTAL = "total_ms"
    private const val KEY_PAUSED = "paused_left"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun start(ctx: Context, minutes: Int) = startMs(ctx, minutes * 60_000L)

    fun startMs(ctx: Context, ms: Long) {
        val endAt = System.currentTimeMillis() + ms
        prefs(ctx).edit().putLong(KEY, endAt).putLong(KEY_TOTAL, ms).remove(KEY_PAUSED).apply()
        AlarmScheduler.scheduleAt(ctx, AlarmScheduler.TIMER_ID, endAt, "Timer de ${label((ms / 60_000L).toInt())}")
    }

    /** Pausa: guarda o que falta e desarma o disparo. */
    fun pause(ctx: Context) {
        val left = remaining(ctx)
        if (left <= 0 || isPaused(ctx)) return
        AlarmScheduler.cancel(ctx, AlarmScheduler.TIMER_ID)
        prefs(ctx).edit().remove(KEY).putLong(KEY_PAUSED, left).apply()
    }

    fun resume(ctx: Context) {
        val left = prefs(ctx).getLong(KEY_PAUSED, 0L)
        if (left <= 0) return
        val endAt = System.currentTimeMillis() + left
        prefs(ctx).edit().putLong(KEY, endAt).remove(KEY_PAUSED).apply()
        AlarmScheduler.scheduleAt(ctx, AlarmScheduler.TIMER_ID, endAt, "Timer")
    }

    /** Soma tempo ao timer (rodando ou pausado). */
    fun add(ctx: Context, ms: Long) {
        val p = prefs(ctx)
        val total = p.getLong(KEY_TOTAL, 0L) + ms
        if (isPaused(ctx)) {
            p.edit().putLong(KEY_PAUSED, p.getLong(KEY_PAUSED, 0L) + ms).putLong(KEY_TOTAL, total).apply()
        } else if (remaining(ctx) > 0) {
            val endAt = p.getLong(KEY, 0L) + ms
            p.edit().putLong(KEY, endAt).putLong(KEY_TOTAL, total).apply()
            AlarmScheduler.scheduleAt(ctx, AlarmScheduler.TIMER_ID, endAt, "Timer")
        }
    }

    fun cancel(ctx: Context) {
        AlarmScheduler.cancel(ctx, AlarmScheduler.TIMER_ID)
        clear(ctx)
    }

    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY).remove(KEY_TOTAL).remove(KEY_PAUSED).apply()
    }

    fun isPaused(ctx: Context) = prefs(ctx).getLong(KEY_PAUSED, 0L) > 0L

    /** Hora (ms) em que o timer termina, ou 0 se pausado/parado. */
    fun endAt(ctx: Context): Long = if (isPaused(ctx)) 0L else prefs(ctx).getLong(KEY, 0L)

    /** Duração total do timer (para o anel de progresso). */
    fun total(ctx: Context): Long = prefs(ctx).getLong(KEY_TOTAL, 0L)

    /** Milissegundos restantes (0 se não houver timer). Pausado: o tempo que ficou guardado. */
    fun remaining(ctx: Context): Long {
        val p = prefs(ctx)
        val paused = p.getLong(KEY_PAUSED, 0L)
        if (paused > 0) return paused
        val endAt = p.getLong(KEY, 0L)
        return (endAt - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    fun label(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "$m min"
            m == 0 -> "$h h"
            else -> "$h h $m min"
        }
    }
}

/** Agenda os alarmes no sistema (AlarmManager). */
object AlarmScheduler {
    const val EXTRA_ID = "alarm_id"
    const val EXTRA_LABEL = "alarm_label"

    /** IDs reservados para timer e soneca (não ficam na lista). */
    const val TIMER_ID = 9001
    const val SNOOZE_ID = 9002

    private fun pending(ctx: Context, id: Int, label: String): PendingIntent {
        val intent = Intent(ctx, AlarmReceiver::class.java)
            .putExtra(EXTRA_ID, id)
            .putExtra(EXTRA_LABEL, label)
        return PendingIntent.getBroadcast(
            ctx, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun scheduleAt(ctx: Context, id: Int, triggerAt: Long, label: String) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val show = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, AlarmsActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, show), pending(ctx, id, label))
        } catch (e: SecurityException) {
            // Android 12+ sem permissão de alarme exato: usa o modo aproximado
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending(ctx, id, label))
        }
    }

    fun cancel(ctx: Context, id: Int) {
        ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx, id, ""))
    }

    fun update(ctx: Context, alarm: Alarm) {
        if (alarm.enabled) scheduleAt(ctx, alarm.id, alarm.nextTrigger(), alarm.label)
        else cancel(ctx, alarm.id)
    }

    fun rescheduleAll(ctx: Context) {
        AlarmStore.all(ctx).forEach { update(ctx, it) }
    }
}
