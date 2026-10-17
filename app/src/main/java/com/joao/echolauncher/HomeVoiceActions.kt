package com.joao.echolauncher

import android.app.Activity
import android.media.AudioManager
import java.util.Calendar

/** Liga os comandos de voz às funções do launcher (alarme, timer, música, volume e ar). */
class HomeVoiceActions(
    private val activity: Activity,
    private val music: MusicWatcher,
    private val ac: AirConditioner,
    private val onAlarmsChanged: () -> Unit,
    private val onTimerChanged: () -> Unit,
) : VoiceActions {

    private val audio = activity.getSystemService(AudioManager::class.java)
    private fun n(x: Int) = VoiceCommands.spoken(x)

    override fun timeNow(): Reply {
        val c = Calendar.getInstance()
        val h = c.get(Calendar.HOUR_OF_DAY)
        val m = c.get(Calendar.MINUTE)
        val speech = when {
            m == 0 -> "São ${hourWords(h)} em ponto"
            else -> "São ${hourWords(h)} e ${n(m)}"
        }
        return Reply("São %02d:%02d".format(h, m), speech)
    }

    private fun hourWords(h: Int) = if (h == 1) "uma hora" else if (h == 2) "duas horas" else "${n(h)} horas"

    // ------------------------------------------------------------------ alarme

    override fun alarmEnable(on: Boolean): Reply {
        val next = AlarmStore.next(activity)?.first ?: AlarmStore.all(activity).firstOrNull()
            ?: return Reply("Nenhum alarme criado", "Você ainda não tem alarme", ok = false)
        AlarmStore.upsert(activity, next.copy(enabled = on))
        onAlarmsChanged()
        val t = next.timeText()
        return if (on) Reply("Alarme das $t ativado", "Alarme das ${spokenTime(next.hour, next.minute)} ativado")
        else Reply("Alarme das $t desativado", "Alarme desativado")
    }

    override fun alarmAt(hour: Int, minute: Int): Reply {
        val existing = AlarmStore.all(activity).firstOrNull { it.hour == hour && it.minute == minute }
        val alarm = existing?.copy(enabled = true)
            ?: Alarm(AlarmStore.newId(activity), hour, minute, 0, "", true)
        AlarmStore.upsert(activity, alarm)
        onAlarmsChanged()
        return Reply("Alarme para as %02d:%02d".format(hour, minute), "Alarme para as ${spokenTime(hour, minute)}")
    }

    private fun spokenTime(h: Int, m: Int) = when (m) {
        0 -> hourWords(h).removeSuffix(" horas").removeSuffix(" hora")
        30 -> hourWords(h).removeSuffix(" horas").removeSuffix(" hora") + " e meia"
        else -> hourWords(h).removeSuffix(" horas").removeSuffix(" hora") + " e " + n(m)
    }

    // ------------------------------------------------------------------ timer

    override fun timerStart(minutes: Int): Reply {
        TimerStore.start(activity, minutes)
        onTimerChanged()
        val label = TimerStore.label(minutes)
        val speech = if (minutes < 60) "Timer de ${n(minutes)} ${if (minutes == 1) "minuto" else "minutos"}" else "Timer de $label"
        return Reply("Timer de $label iniciado", speech)
    }

    override fun timerCancel(): Reply {
        if (TimerStore.remaining(activity) <= 0) return Reply("Nenhum timer rodando", ok = false)
        TimerStore.cancel(activity)
        onTimerChanged()
        return Reply("Timer cancelado")
    }

    override fun timerPause(): Reply {
        if (TimerStore.remaining(activity) <= 0) return Reply("Nenhum timer rodando", ok = false)
        TimerStore.pause(activity)
        onTimerChanged()
        return Reply("Timer pausado")
    }

    override fun timerResume(): Reply {
        if (!TimerStore.isPaused(activity)) return Reply("O timer não está pausado", ok = false)
        TimerStore.resume(activity)
        onTimerChanged()
        return Reply("Timer continuando")
    }

    override fun timerLeft(): Reply {
        val left = TimerStore.remaining(activity)
        if (left <= 0) return Reply("Nenhum timer rodando", ok = false)
        val s = (left + 999) / 1000
        val m = (s / 60).toInt()
        val sec = (s % 60).toInt()
        val speech = if (m > 0) "Faltam ${n(minOf(m, 59))} ${if (m == 1) "minuto" else "minutos"}" else "Faltam ${n(sec)} segundos"
        return Reply("Faltam %d:%02d".format(m, sec), speech)
    }

    // ------------------------------------------------------------------ música e volume

    override fun musicPlay(): Reply {
        val c = music.controller ?: return Reply("Abra o app de música primeiro", ok = false)
        c.transportControls.play()
        return Reply("Tocando", "Tocando")
    }

    override fun musicPause(): Reply {
        val c = music.controller ?: return Reply("Nada tocando", ok = false)
        c.transportControls.pause()
        return Reply("Música pausada")
    }

    override fun musicNext(): Reply {
        music.controller ?: return Reply("Nada tocando", ok = false)
        music.next()
        return Reply("Próxima música")
    }

    override fun musicPrevious(): Reply {
        music.controller ?: return Reply("Nada tocando", ok = false)
        music.previous()
        return Reply("Música anterior")
    }

    override fun volume(up: Boolean): Reply {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val step = maxOf(1, max / 8)
        val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val v = (now + if (up) step else -step).coerceIn(0, max)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
        val pct = v * 100 / maxOf(1, max)
        return Reply("Volume $pct%", if (up) "Volume aumentado" else "Volume diminuído")
    }

    // ------------------------------------------------------------------ ar-condicionado

    private fun acMissing(): Reply? =
        if (!ac.configured) Reply("Ar não configurado", ok = false) else null

    override fun acPower(on: Boolean, temp: Int?): Reply {
        acMissing()?.let { return it }
        ac.setPower(on)
        if (on && temp != null) ac.setTarget(temp)
        return when {
            !on -> Reply("Ar desligado")
            temp != null -> Reply("Ar ligado · $temp°", "Ar ligado em ${n(temp)} graus")
            else -> Reply("Ar ligado · ${ac.state.target}°", "Ar ligado")
        }
    }

    override fun acTemp(temp: Int): Reply {
        acMissing()?.let { return it }
        if (!ac.state.on) ac.setPower(true)
        ac.setTarget(temp)
        return Reply("Ar em $temp°", "Ar em ${n(temp)} graus")
    }

    override fun acStep(delta: Int): Reply {
        acMissing()?.let { return it }
        val t = (ac.state.target + delta).coerceIn(AirConditioner.MIN_TEMP, AirConditioner.MAX_TEMP)
        ac.setTarget(t)
        return Reply("Ar em $t°", "Ar em ${n(t)} graus")
    }

    override fun acSleep(on: Boolean): Reply {
        acMissing()?.let { return it }
        ac.setSleep(on)
        return Reply(if (on) "Modo dormir ligado" else "Modo dormir desligado")
    }

    override fun acTurbo(on: Boolean): Reply {
        acMissing()?.let { return it }
        ac.setFan(if (on) AcState.FAN_TURBO else "auto")
        return Reply(if (on) "Turbo ligado" else "Turbo desligado")
    }
}
