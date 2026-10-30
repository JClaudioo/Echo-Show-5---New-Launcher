package com.joao.echolauncher

import android.app.Activity
import android.content.Intent
import android.media.AudioManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * O que o S24 pode pedir ao Echo pela rede (via [CasaServer]). Roda na thread principal.
 *
 *   /status                         estado do ar, da música e do volume
 *   /ac?power=on|off|toggle         liga/desliga o ar
 *   /ac?temp=23  /ac?delta=1        temperatura (valor ou +1/-1)
 *   /ac?mode=next                   próximo modo
 *   /ac?sleep=toggle  /ac?turbo=toggle
 *   /music?cmd=play|pause|toggle|next|prev
 *   /music?vol=40                   volume da música (0 a 100)
 *   /music?play_url=LINK            música: toca a versão exata e inicia o rádio dela
 *                                   playlist/álbum: toca a lista (&shuffle=1|0; padrão: álbum em ordem, playlist aleatória)
 *                                   (opcionais: &title=...&artist=...; o andamento sai em music.request)
 *   /music?play_song=1&id=CÓDIGO&title=...&artist=...&album=...&pos=MS
 *                                   passa a música do celular para o Echo (código opcional; continua do ponto pos)
 *   /ac?off=next|none|60|04:00      desligar o ar sozinho (3.2)
 *   /timer?start=10 | add=1 | cmd=pause|resume|toggle|cancel   timer do Echo (3.2)
 *   /scene?name=sleep|off|night|wake|night_toggle   cenas Dormir, Desligar tudo, apagar/acender a tela
 *
 *   /alarm?add=HH:MM&days=M | id=N&time=HH:MM&days=M | id=N&enabled=1|0 | id=N&delete=1   despertadores (3.3)
 *   /pair?cmd=forget_all            esquece todos os celulares permitidos (cada um pergunta de novo)
 *
 * Todo pedido leva &dev=CÓDIGO-DO-CELULAR&devname=NOME (3.2). Celular novo: o Echo pergunta na tela.
 *
 * Toda resposta traz o estado atualizado (mesmo formato do /status).
 */
class CasaApi(
    private val activity: Activity,
    private val acUi: AcUi,
    private val casaUi: CasaUi,
    private val music: MusicWatcher,
    /** Tela apagada (modo noturno) agora? E acordar a tela (3.2.1). */
    private val isNight: () -> Boolean = { false },
    private val wake: () -> Unit = {},
    /** Avisa a tela quando um despertador muda pelo celular (3.3). */
    private val onAlarmsChanged: () -> Unit = {},
    /** Avisa a tela quando o timer muda pelo celular. */
    private val onTimerChanged: () -> Unit = {},
) {
    private val pairing = CasaPairing(activity)
    private val ac get() = acUi.ac
    private val audio = activity.getSystemService(AudioManager::class.java)
    private val player = MetrolistPlayer(activity, music, ::backHome)
    private val version: String = runCatching {
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName
    }.getOrNull() ?: ""

    fun handle(path: String, p: Map<String, String>): JSONObject {
        // Senha do receptor (3.2): só celulares permitidos no Echo
        val dev = p["dev"]
        if (!pairing.isAllowed(dev)) {
            if (!dev.isNullOrBlank()) pairing.ask(dev, p["devname"].orEmpty())
            return JSONObject()
                .put("device", "Echo Show")
                .put("version", version)
                .put("ok", false)
                .put("pairing", true)
                .put("error", if (dev.isNullOrBlank()) "celular sem identificação" else "permita este celular na tela do Echo")
        }
        var error: String? = null
        when (path.trimEnd('/')) {
            "", "/status" -> {
                music.refresh()
                if (p["refresh"] == "1") ac.refresh()
            }
            "/ac" -> error = handleAc(p)
            "/music" -> error = handleMusic(p)
            // Música do PC com o som saindo aqui (3.5): capa, nomes, andamento; stop=1 encerra
            "/pc" -> music.setPc(p)
            "/timer" -> error = handleTimer(p)
            "/alarm" -> error = handleAlarm(p)
            "/pair" -> if (p["cmd"] == "forget_all") pairing.forgetAll() else error = "comando desconhecido"
            "/scene" -> when (p["name"]) {
                "night" -> casaUi.nightNow()
                "wake" -> wake()
                // Toque longo no widget do celular: apaga se está acesa, acende se está apagada
                "night_toggle" -> if (isNight()) wake() else casaUi.nightNow()
                "sleep" -> casaUi.sceneSleep()
                "off" -> casaUi.sceneAllOff()
                else -> error = "cena desconhecida"
            }
            else -> error = "caminho desconhecido"
        }
        return status().put("ok", error == null).apply { if (error != null) put("error", error) }
    }

    /**
     * Despertadores pelo celular (3.3):
     *   add=HH:MM&days=MÁSCARA      cria (days: bit 0 = domingo ... bit 6 = sábado; 0 = só uma vez)
     *   id=N&time=HH:MM&days=M      muda hora e dias
     *   id=N&enabled=1|0            liga ou desliga
     *   id=N&delete=1               apaga
     */
    private fun handleAlarm(p: Map<String, String>): String? {
        fun parseTime(v: String): Pair<Int, Int>? {
            val parts = v.split(":").mapNotNull { it.trim().toIntOrNull() }
            if (parts.size != 2 || parts[0] !in 0..23 || parts[1] !in 0..59) return null
            return parts[0] to parts[1]
        }
        val days = p["days"]?.toIntOrNull()?.coerceIn(0, 0b1111111)
        p["add"]?.let { v ->
            val (h, m) = parseTime(v) ?: return "hora inválida"
            AlarmStore.upsert(activity, Alarm(AlarmStore.newId(activity), h, m, days ?: 0, "", true))
            onAlarmsChanged()
            return null
        }
        val id = p["id"]?.toIntOrNull() ?: return "falta o despertador (id)"
        val alarm = AlarmStore.all(activity).firstOrNull { it.id == id } ?: return "despertador não encontrado"
        if (p["delete"] == "1") {
            AlarmStore.delete(activity, alarm)
            onAlarmsChanged()
            return null
        }
        p["time"]?.let { v ->
            val (h, m) = parseTime(v) ?: return "hora inválida"
            alarm.hour = h
            alarm.minute = m
            alarm.enabled = true
        }
        if (days != null) alarm.days = days
        p["enabled"]?.let { alarm.enabled = it == "1" || it == "true" }
        AlarmStore.upsert(activity, alarm)
        onAlarmsChanged()
        return null
    }

    /** "hoje", "amanhã (ter)" ou o dia da semana, para o próximo despertador. */
    private fun whenText(at: Long): String {
        val cal = java.util.Calendar.getInstance()
        val today = cal.get(java.util.Calendar.DAY_OF_YEAR) to cal.get(java.util.Calendar.YEAR)
        cal.timeInMillis = at
        val names = listOf("dom", "seg", "ter", "qua", "qui", "sex", "sáb")
        val dow = names[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1]
        val day = cal.get(java.util.Calendar.DAY_OF_YEAR) to cal.get(java.util.Calendar.YEAR)
        val tomorrow = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, 1) }
            .let { it.get(java.util.Calendar.DAY_OF_YEAR) to it.get(java.util.Calendar.YEAR) }
        return when (day) {
            today -> "hoje ($dow)"
            tomorrow -> "amanhã ($dow)"
            else -> dow
        }
    }

    /** Timer do Echo pelo celular (3.2): start=MIN, add=MIN, pause, resume, toggle, cancel. */
    private fun handleTimer(p: Map<String, String>): String? {
        p["start"]?.toIntOrNull()?.let { if (it in 1..(24 * 60)) TimerStore.start(activity, it) else return "tempo inválido" }
        p["add"]?.toIntOrNull()?.let { TimerStore.add(activity, it * 60_000L) }
        when (p["cmd"]) {
            null -> {}
            "pause" -> TimerStore.pause(activity)
            "resume" -> TimerStore.resume(activity)
            "toggle" -> if (TimerStore.isPaused(activity)) TimerStore.resume(activity) else TimerStore.pause(activity)
            "cancel" -> TimerStore.cancel(activity)
            else -> return "comando desconhecido"
        }
        onTimerChanged()
        return null
    }

    private fun handleAc(p: Map<String, String>): String? {
        if (!ac.configured) return "ar não configurado"
        // Desligar sozinho (3.2): off=next|none|60|04:00
        p["off"]?.let { v ->
            if (!ac.state.on && v != "none") return "ligue o ar para escolher a hora de desligar"
            AcOffTimer.setFromText(activity, v)
            acUi.checkOffTimer()
        }
        val s = ac.state
        p["power"]?.let {
            when (it) {
                "on" -> if (!s.on) ac.setPower(true)
                "off" -> if (s.on) ac.setPower(false)
                else -> acUi.togglePower()
            }
        }
        p["temp"]?.toIntOrNull()?.let { ac.setTarget(it) }
        p["delta"]?.toIntOrNull()?.let { ac.setTarget(ac.state.target + it) }
        p["mode"]?.let { if (it == "next") acUi.nextMode() else if (it in AcState.MODES) ac.setMode(it) }
        p["sleep"]?.let {
            val want = when (it) { "on" -> true; "off" -> false; else -> !s.sleep }
            ac.setSleep(want)
        }
        p["turbo"]?.let {
            val want = when (it) { "on" -> true; "off" -> false; else -> !s.turbo }
            if (want != s.turbo) acUi.toggleTurbo()
        }
        return null
    }

    private fun handleMusic(p: Map<String, String>): String? {
        p["vol"]?.toIntOrNull()?.let { pct ->
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (pct.coerceIn(0, 100) * max + 50) / 100, 0)
        }
        // Passar do celular para o Echo (3.1.4): a música que tocava no celular, do mesmo ponto
        if (p["play_song"] != null) {
            return player.playSong(
                p["id"], p["title"].orEmpty(), p["artist"].orEmpty(), p["album"].orEmpty(),
                p["pos"]?.toLongOrNull() ?: 0L,
            )
        }
        // Tocar no Echo (3.1.3): link do YouTube Music compartilhado no celular
        (p["play_url"] ?: p["play_id"])?.let { link ->
            val shuffle = when (p["shuffle"]) { "1", "on", "true" -> true; "0", "off", "false" -> false; else -> null }
            return player.playLink(link, p["title"], p["artist"], shuffle)
        }
        when (p["cmd"]) {
            null -> {}
            "play" -> if (!music.isPlaying) music.playPause()
            "pause" -> if (music.isPlaying) music.playPause()
            "toggle" -> music.playPause()
            "next" -> music.next()
            "prev" -> music.previous()
            else -> return "comando desconhecido"
        }
        return null
    }

    /** Traz a tela inicial de volta (precisa da permissão SYSTEM_ALERT_WINDOW liberada pelo adb). */
    private fun backHome() {
        val home = Intent(activity, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        runCatching { activity.startActivity(home) }
    }

    private fun status(): JSONObject {
        val s = ac.state
        val acJson = JSONObject()
            .put("configured", ac.configured)
            .put("link", ac.link.name.lowercase())
            .put("on", s.on)
            .put("target", s.target)
            .put("room", s.room ?: JSONObject.NULL)
            .put("mode", s.mode)
            .put("modeLabel", s.modeLabel())
            .put("fanLabel", s.fanLabel())
            .put("sleep", s.sleep)
            .put("turbo", s.turbo)
            .put("offAt", if (s.on) AcOffTimer.label(activity) else "")

        val controller = music.controller
        val musicJson = JSONObject()
            .put("active", controller != null)
            .put("fromPc", music.fromPc)
            // 3.8.1: nome do celular que toca pelo Bluetooth (a ilha do PC mostra "do S24+ de João")
            .put("source", if (music.fromPhone) music.phoneName.orEmpty() else "")
            .put("playing", music.isPlaying)
            .put("title", music.title ?: "")
            .put("artist", music.artist ?: "")
            .put("app", controller?.packageName ?: "")
            .put("id", music.mediaId ?: "")
            .put("position", music.position)
            .put("duration", music.duration)
            .put("request", player.request)

        val left = TimerStore.remaining(activity)
        val timerJson = JSONObject()
            .put("state", when {
                left <= 0 -> "idle"
                TimerStore.isPaused(activity) -> "paused"
                else -> "running"
            })
            .put("left", left.coerceAtLeast(0))
            .put("total", TimerStore.total(activity))

        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val vol = audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max

        return JSONObject()
            .put("device", "Echo Show")
            .put("version", version)
            .put("ac", acJson)
            .put("music", musicJson)
            .put("timer", timerJson)
            .put("night", isNight())
            .put("alarms", JSONArray().apply {
                AlarmStore.all(activity).forEach { a ->
                    put(JSONObject()
                        .put("id", a.id)
                        .put("hour", a.hour)
                        .put("minute", a.minute)
                        .put("days", a.days)
                        .put("daysText", a.daysText())
                        .put("enabled", a.enabled))
                }
            })
            .put("nextAlarm", AlarmStore.next(activity)?.let { (a, at) ->
                JSONObject().put("id", a.id).put("time", a.timeText()).put("when", whenText(at))
            } ?: JSONObject.NULL)
            .put("volume", vol)
            .put("light", JSONObject().put("available", false))
    }
}
