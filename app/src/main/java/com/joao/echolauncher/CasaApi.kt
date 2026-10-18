package com.joao.echolauncher

import android.app.Activity
import android.app.SearchManager
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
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
 *   /music?play_query=TÍTULO&artist=ARTISTA   tocar no Echo o que estava no celular
 *   /music?play_url=LINK            tocar no Echo um link do YouTube Music (3.1.2)
 *   /music?play_id=CÓDIGO&via=auto|session|link   o mesmo, pelo código do vídeo
 *   /scene?name=sleep|off           cenas Dormir e Desligar tudo
 *
 * Toda resposta traz o estado atualizado (mesmo formato do /status).
 */
class CasaApi(
    private val activity: Activity,
    private val acUi: AcUi,
    private val casaUi: CasaUi,
    private val music: MusicWatcher,
) {
    private val ac get() = acUi.ac
    private val audio = activity.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val version: String = runCatching {
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName
    }.getOrNull() ?: ""

    fun handle(path: String, p: Map<String, String>): JSONObject {
        var error: String? = null
        when (path.trimEnd('/')) {
            "", "/status" -> {
                music.refresh()
                if (p["refresh"] == "1") ac.refresh()
            }
            "/ac" -> error = handleAc(p)
            "/music" -> error = handleMusic(p)
            "/scene" -> when (p["name"]) {
                "sleep" -> casaUi.sceneSleep()
                "off" -> casaUi.sceneAllOff()
                else -> error = "cena desconhecida"
            }
            else -> error = "caminho desconhecido"
        }
        return status().put("ok", error == null).apply { if (error != null) put("error", error) }
    }

    private fun handleAc(p: Map<String, String>): String? {
        if (!ac.configured) return "ar não configurado"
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
        p["play_query"]?.let { title -> return playHere(title, p["artist"].orEmpty()) }
        // Testes da 3.1.2: outros jeitos de pedir ao player do Metrolist (sem abrir tela)
        p["play_search"]?.let { q ->
            val c = music.controller ?: return "o player do Metrolist não está ativo"
            runCatching { c.transportControls.playFromSearch(q, android.os.Bundle()) }
            return null
        }
        p["play_uri"]?.let { u ->
            val c = music.controller ?: return "o player do Metrolist não está ativo"
            runCatching { c.transportControls.playFromUri(Uri.parse(u), android.os.Bundle()) }
            return null
        }
        val id = p["play_id"] ?: p["play_url"]?.let { videoId(it) }
        if (p.containsKey("play_id") || p.containsKey("play_url")) {
            if (id == null) return "link sem código de música"
            return playId(id, p["via"] ?: "auto")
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

    /**
     * Passa a música do celular para o Echo: se o Echo já está nessa música, só continua;
     * senão pede ao app de música do Echo para procurar e tocar (pode não funcionar em todo app).
     */
    private fun playHere(title: String, artist: String): String? {
        val current = music.title.orEmpty()
        if (music.controller != null && current.isNotBlank() && current.equals(title, ignoreCase = true)) {
            if (!music.isPlaying) music.playPause()
            return null
        }
        val query = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
        val pkg = musicPackage()
        val search = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(SearchManager.QUERY, query)
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            if (pkg != null) setPackage(pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = search.resolveActivity(activity.packageManager) != null &&
            runCatching { activity.startActivity(search) }.isSuccess
        if (ok) return null
        // O app não aceita busca: abre o app de música para escolher na mão
        pkg?.let { activity.packageManager.getLaunchIntentForPackage(it) }
            ?.let { runCatching { activity.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        return "o app de música do Echo não aceitou a busca"
    }

    /** Tira o código do vídeo de links como music.youtube.com/watch?v=X, youtu.be/X ou youtube.com/shorts/X. */
    private fun videoId(url: String): String? {
        val patterns = listOf(
            Regex("[?&]v=([A-Za-z0-9_-]{11})"),
            Regex("youtu\\.be/([A-Za-z0-9_-]{11})"),
            Regex("/(?:shorts|embed|live)/([A-Za-z0-9_-]{11})"),
        )
        return patterns.firstNotNullOfOrNull { it.find(url)?.groupValues?.get(1) }
            ?: url.trim().takeIf { Regex("[A-Za-z0-9_-]{11}").matches(it) }
    }

    /**
     * Toca uma música pelo código do YouTube.
     * "session": pede ao player do Metrolist (sem abrir tela); "link": abre o link no Metrolist
     * e aperta o play quando a música carregar; "auto": tenta pelo player e, se em 4 s não trocar, vai pelo link.
     */
    private fun playId(id: String, via: String): String? {
        val pkg = musicPackage() ?: return "app de música não encontrado"
        val controller = music.controller?.takeIf { it.packageName == pkg }
        if (via != "link" && controller != null) {
            runCatching { controller.transportControls.playFromMediaId(id, null) }
            main.postDelayed({
                music.refresh()
                if (music.mediaId == id) {
                    // Trocou pelo player, sem abrir tela: só garante o play
                    if (!music.isPlaying) music.controller?.transportControls?.play()
                } else if (via == "auto") {
                    openLinkAndPlay(id, pkg)
                }
            }, 4000)
            return null
        }
        if (via == "session") return "o player do Metrolist não está ativo"
        openLinkAndPlay(id, pkg)
        return null
    }

    /**
     * Abre o link no app de música e, quando a música certa carregar, aperta o play e volta
     * para a tela inicial (a música segue em segundo plano). Se em 7 s não trocou (app abrindo
     * do zero perde o pedido), manda o link de novo. Desiste em 25 s.
     */
    private fun openLinkAndPlay(id: String, pkg: String) {
        fun send() {
            val view = Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com/watch?v=$id"))
                .setPackage(pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { activity.startActivity(view) }
        }
        send()
        val started = System.currentTimeMillis()
        var resent = false
        val check = object : Runnable {
            override fun run() {
                music.refresh()
                val c = music.controller
                val elapsed = System.currentTimeMillis() - started
                when {
                    c != null && music.mediaId == id -> {
                        if (!music.isPlaying) c.transportControls.play()
                        main.postDelayed({ backHome() }, 1500)
                    }
                    !resent && elapsed > 7000 -> {
                        resent = true
                        send()
                        main.postDelayed(this, 1000)
                    }
                    elapsed < 25_000 -> main.postDelayed(this, 1000)
                    else -> backHome()
                }
            }
        }
        main.postDelayed(check, 1500)
    }

    /** Traz a tela inicial de volta (precisa da permissão SYSTEM_ALERT_WINDOW liberada pelo adb). */
    private fun backHome() {
        val home = Intent(activity, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        runCatching { activity.startActivity(home) }
    }

    private fun musicPackage(): String? {
        music.controller?.packageName?.let { return it }
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return activity.packageManager.queryIntentActivities(launcher, 0)
            .firstOrNull { it.activityInfo.packageName.contains("metrolist", ignoreCase = true) }
            ?.activityInfo?.packageName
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

        val controller = music.controller
        val musicJson = JSONObject()
            .put("active", controller != null)
            .put("playing", music.isPlaying)
            .put("title", music.title ?: "")
            .put("artist", music.artist ?: "")
            .put("app", controller?.packageName ?: "")
            .put("id", music.mediaId ?: "")
            .put("position", music.position)
            .put("duration", music.duration)

        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val vol = audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max

        return JSONObject()
            .put("device", "Echo Show")
            .put("version", version)
            .put("ac", acJson)
            .put("music", musicJson)
            .put("volume", vol)
            .put("light", JSONObject().put("available", false))
    }
}
