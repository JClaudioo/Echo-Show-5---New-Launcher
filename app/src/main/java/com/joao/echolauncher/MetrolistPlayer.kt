package com.joao.echolauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * "Tocar no Echo" (3.1.3): toca no Metrolist, em segundo plano, a música exata de um link
 * do YouTube Music e depois inicia o rádio dela para a fila continuar.
 *
 * O caminho que funcionou nos testes:
 *   1. pede ao player do Metrolist  playFromMediaId("search/<título artista>/<código>")
 *      (ele busca pelo nome e escolhe o resultado com aquele código exato);
 *   2. quando o código que está tocando bate, manda o comando "TOGGLE_START_RADIO",
 *      que mantém a música e coloca o rádio dela logo depois.
 *
 * Playlists e álbuns (links com list=) tocam inteiros: youtube_playlist/<lista>/<início>.
 *
 * Importante: no Metrolist, "Fila de rádio automática" precisa ficar DESLIGADA.
 */
class MetrolistPlayer(
    private val ctx: Context,
    private val music: MusicWatcher,
    private val backHome: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var browser: MediaBrowser? = null
    private var job = 0 // cada pedido novo cancela o anterior
    private var seekMs = 0L // "passar do celular": continuar do ponto em que estava

    /**
     * Mantém o player do Metrolist ligado em segundo plano desde que o Echo liga (3.1.5):
     * o launcher fica conectado ao serviço de música dele, sem abrir tela. Assim, quando um
     * pedido chega, o player já está pronto. Se a conexão cair, tenta de novo sozinho.
     */
    private var keeper: MediaBrowser? = null

    init {
        main.postDelayed({ warmUp() }, 5000) // dá um tempo para o Echo terminar de ligar
    }

    fun warmUp() {
        if (keeper?.isConnected == true) return
        keeper?.let { runCatching { it.disconnect() } }
        if (ctx.packageManager.getLaunchIntentForPackage(PKG) == null) return // sem Metrolist
        val b = MediaBrowser(ctx, ComponentName(PKG, SERVICE), object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() { music.refresh() }
            override fun onConnectionSuspended() { main.postDelayed({ warmUp() }, 30_000) }
            override fun onConnectionFailed() { main.postDelayed({ warmUp() }, 60_000) }
        }, null)
        keeper = b
        runCatching { b.connect() }.onFailure { main.postDelayed({ warmUp() }, 60_000) }
    }

    /** Controle do player pela conexão que fica sempre ligada (null se ela não estiver de pé). */
    private fun keptController(): MediaController? =
        keeper?.takeIf { it.isConnected }?.let { runCatching { MediaController(ctx, it.sessionToken) }.getOrNull() }

    /** Situação do último pedido, mostrada no /status para o celular acompanhar. */
    var request: JSONObject = JSONObject().put("state", "idle")
        private set

    /**
     * Começa a tocar o link. Volta na hora; o resto acontece em segundo plano.
     *  - música: toca a versão exata e inicia o rádio dela;
     *  - playlist ou álbum (link com list=): toca a lista inteira. [shuffle] null = padrão
     *    (álbum em ordem, playlist aleatória). Se o link também tem a música (v=), começa por ela.
     */
    fun playLink(link: String, titleHint: String?, artistHint: String?, shuffle: Boolean? = null): String? {
        seekMs = 0L
        val list = listId(link)
        val id = videoId(link)
        if (list != null) return playList(list, id, shuffle)
        if (id == null) return "link sem código de música"
        val my = ++job
        setRequest(my, "buscando", id, titleHint.orEmpty(), artistHint.orEmpty())
        Thread {
            // Título e artista pelo próprio link (oEmbed do YouTube), se o celular não mandou
            var title = titleHint.orEmpty()
            var artist = artistHint.orEmpty()
            if (title.isBlank()) {
                oEmbed("https://www.youtube.com/watch?v=$id")?.let { (t, a) ->
                    title = t
                    if (artist.isBlank()) artist = a
                }
            }
            main.post {
                if (my != job) return@post
                setRequest(my, "iniciando", id, title, artist)
                withController(my) { c, openedApp -> attempt(my, c, id, title, artist, 1, openedApp) }
            }
        }.start()
        return null
    }

    /**
     * "Passar do celular para o Echo" (3.1.4): a música que estava tocando no celular.
     * Com o código do YouTube ([id]) toca a versão exata; sem ele, busca por título, artista e álbum.
     * Nos dois casos continua do ponto [posMs] e inicia o rádio.
     */
    fun playSong(id: String?, title: String, artist: String, album: String, posMs: Long): String? {
        val code = id?.trim()?.takeIf { Regex("[A-Za-z0-9_-]{11}").matches(it) }
        if (code == null && title.isBlank()) return "sem música para tocar"
        val my = ++job
        seekMs = posMs.coerceAtLeast(0L)
        setRequest(my, "iniciando", code.orEmpty(), title, artist)
        request.put("via", if (code != null) "codigo" else "nome")
        withController(my) { c, openedApp ->
            if (code != null) attempt(my, c, code, title, artist, 1, openedApp)
            else {
                val query = clean(listOf(title, artist, album).filter { it.isNotBlank() }.distinct().joinToString(" "))
                fallback(my, c, "", query, title, artist, openedApp)
            }
        }
        return null
    }

    /** Playlist ou álbum inteiro: youtube_playlist/<lista>/<música inicial | __shuffle__>. */
    private fun playList(list: String, startId: String?, shuffle: Boolean?): String? {
        val album = list.startsWith("OLAK5uy")
        val random = startId == null && (shuffle ?: !album)
        val start = startId ?: if (random) SHUFFLE else "x"
        val kind = if (album) "álbum" else "playlist"
        val my = ++job
        setRequest(my, "buscando", list, "", kind)
        Thread {
            val name = oEmbed("https://www.youtube.com/playlist?list=$list")?.first.orEmpty()
            main.post {
                if (my != job) return@post
                setRequest(my, "iniciando", list, name, kind)
                withController(my) { c, openedApp -> attemptList(my, c, list, start, name, kind, random, 1, openedApp) }
            }
        }.start()
        return null
    }

    private fun attemptList(
        my: Int, c: MediaController, list: String, start: String, name: String, kind: String,
        random: Boolean, n: Int, openedApp: Boolean,
    ) {
        val before = mediaId(c)
        val wasPlaying = playing(c)
        runCatching { c.transportControls.playFromMediaId("youtube_playlist/$list/$start", null) }
        // Deu certo quando a música mudou (ou, se já estava nela, quando voltou a tocar do começo)
        waitFor(my, c, 15_000, {
            val now = mediaId(c)
            now != null && playing(c) && (now != before || !wasPlaying || (start != SHUFFLE && start == now))
        }) { ok ->
            when {
                ok -> {
                    val label = if (random) "$kind aleatória" else kind
                    setRequest(my, "tocando_lista", list, name.ifBlank { nowTitle(c).orEmpty() }, label)
                    if (openedApp) main.postDelayed({ backHome() }, 2000)
                    music.refresh()
                }
                n == 1 -> attemptList(my, c, list, start, name, kind, random, 2, openedApp)
                else -> {
                    setRequest(my, "falhou", list, name, kind)
                    if (openedApp) backHome()
                }
            }
        }
    }

    // ---------- passo a passo ----------

    private fun attempt(
        my: Int, c: MediaController, id: String, title: String, artist: String,
        n: Int, openedApp: Boolean,
    ) {
        val query = clean(listOf(title, artist).filter { it.isNotBlank() }.joinToString(" "))
            .ifBlank { id }
        runCatching { c.transportControls.playFromMediaId("search/$query/$id", null) }
        waitFor(my, c, 15_000, { mediaId(c) == id }) { ok ->
            when {
                ok -> started(my, c, id, title, artist, exact = true, openedApp = openedApp)
                n == 1 -> attempt(my, c, id, title, artist, 2, openedApp)
                else -> fallback(my, c, id, query, title, artist, openedApp)
            }
        }
    }

    /** Não achou a versão exata (ex.: link de vídeo, que a busca de músicas não traz): toca a mais parecida. */
    private fun fallback(
        my: Int, c: MediaController, id: String, query: String,
        title: String, artist: String, openedApp: Boolean,
    ) {
        if (title.isBlank()) {
            setRequest(my, "falhou", id, title, artist)
            if (openedApp) backHome()
            return
        }
        val before = mediaId(c)
        runCatching { c.transportControls.playFromMediaId("search/$query/", null) }
        waitFor(my, c, 15_000, {
            mediaId(c).let { it != null && it != before } && playing(c) && similar(nowTitle(c), title) && sameArtist(nowArtist(c), artist)
        }) { ok ->
            if (ok) started(my, c, mediaId(c) ?: id, title, artist, exact = false, openedApp = openedApp)
            else {
                setRequest(my, "falhou", id, title, artist)
                if (openedApp) backHome()
            }
        }
    }

    private fun started(
        my: Int, c: MediaController, id: String, title: String, artist: String,
        exact: Boolean, openedApp: Boolean,
    ) {
        if (!playing(c)) runCatching { c.transportControls.play() }
        // Veio do celular: continua do mesmo ponto (se a versão for outra e mais curta, fica no começo)
        val seek = seekMs
        seekMs = 0L
        if (seek > 3000) seekWhenReady(my, c, seek, 0)
        val via = request.optString("via")
        setRequest(my, if (exact) "tocando" else "outra_versao", id, nowTitle(c) ?: title, nowArtist(c) ?: artist)
        if (via.isNotEmpty()) request.put("via", via)
        // Rádio: a fila continua depois dessa música
        main.postDelayed({
            if (my == job) runCatching { c.transportControls.sendCustomAction(RADIO, null) }
        }, 1500)
        if (openedApp) main.postDelayed({ backHome() }, 2000)
        music.refresh()
    }

    /**
     * Pula para [target] só quando a música já está tocando de verdade (logo que ela carrega o
     * player ignora o pulo e volta ao começo). Confere depois e tenta de novo, até 5 vezes.
     */
    private fun seekWhenReady(my: Int, c: MediaController, target: Long, tries: Int, seeks: Int = 0) {
        if (my != job || tries > 15 || seeks >= 2) return
        val dur = c.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        if (dur > 0 && target >= dur - 5000) return // versão mais curta: fica do começo
        if (c.playbackState?.state != PlaybackState.STATE_PLAYING || dur <= 0) {
            main.postDelayed({ seekWhenReady(my, c, target, tries + 1, seeks) }, 700)
            return
        }
        runCatching { c.transportControls.seekTo(target) }
        // Confere uma vez, pela posição de agora (não a do último aviso do player); no máximo 2 pulos
        main.postDelayed({
            if (my != job) return@postDelayed
            val now = livePosition(c)
            if (now in 0 until target - 8000) seekWhenReady(my, c, target, tries + 1, seeks + 1)
        }, 2500)
    }

    /** Posição atual da música, contando o tempo desde o último aviso do player. */
    private fun livePosition(c: MediaController): Long {
        val ps = c.playbackState ?: return -1
        var pos = ps.position
        if (ps.state == PlaybackState.STATE_PLAYING && ps.lastPositionUpdateTime > 0) {
            pos += ((android.os.SystemClock.elapsedRealtime() - ps.lastPositionUpdateTime) * ps.playbackSpeed).toLong()
        }
        return pos
    }

    /** Player recém-ligado: espera ele ficar pronto antes do primeiro pedido (senão ele ignora ou toca a fila antiga). */
    private fun whenReady(my: Int, c: MediaController, fresh: Boolean, then: () -> Unit) {
        val start = System.currentTimeMillis()
        val check = object : Runnable {
            override fun run() {
                if (my != job) return
                val st = c.playbackState?.state
                val ready = st != null && st != PlaybackState.STATE_NONE
                val waited = System.currentTimeMillis() - start
                if ((ready && (!fresh || waited >= 2500)) || waited > 8000) then()
                else main.postDelayed(this, 500)
            }
        }
        check.run()
    }

    // ---------- achar o player do Metrolist ----------

    /**
     * Entrega o controle do player do Metrolist:
     *  1. a sessão que já está ativa; 2. senão liga o player pelo MediaBrowser (sem abrir tela);
     *  3. se nem assim, abre o app e espera a sessão aparecer (depois volta para a tela inicial).
     */
    private fun withController(my: Int, use: (MediaController, Boolean) -> Unit) {
        (music.sessionFor(PKG) ?: keptController())?.let { c -> whenReady(my, c, fresh = false) { use(c, false) }; return }
        warmUp() // a conexão fixa tinha caído: liga de novo para os próximos pedidos

        browser?.let { runCatching { it.disconnect() } }
        var done = false
        val timeout = Runnable {
            if (done || my != job) return@Runnable
            done = true
            openAppAndWait(my, use)
        }
        val b = MediaBrowser(ctx, ComponentName(PKG, SERVICE), object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() {
                if (done || my != job) return
                done = true
                main.removeCallbacks(timeout)
                val token = browser?.sessionToken ?: return openAppAndWait(my, use)
                val c = MediaController(ctx, token)
                whenReady(my, c, fresh = true) { use(c, false) }
            }
            override fun onConnectionFailed() {
                if (done || my != job) return
                done = true
                main.removeCallbacks(timeout)
                openAppAndWait(my, use)
            }
        }, null)
        browser = b
        runCatching { b.connect() }.onFailure { main.post(timeout) }
        main.postDelayed(timeout, 8000)
    }

    private fun openAppAndWait(my: Int, use: (MediaController, Boolean) -> Unit) {
        val launch = ctx.packageManager.getLaunchIntentForPackage(PKG)
        if (launch == null) {
            request.put("state", "sem_metrolist")
            return
        }
        runCatching { ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        val started = System.currentTimeMillis()
        val poll = object : Runnable {
            override fun run() {
                if (my != job) return
                val c = music.sessionFor(PKG)
                when {
                    c != null -> whenReady(my, c, fresh = true) { use(c, true) }
                    System.currentTimeMillis() - started < 15_000 -> main.postDelayed(this, 1000)
                    else -> {
                        request.put("state", "falhou")
                        backHome()
                    }
                }
            }
        }
        main.postDelayed(poll, 1500)
    }

    // ---------- utilidades ----------

    private fun waitFor(my: Int, c: MediaController, ms: Long, cond: () -> Boolean, then: (Boolean) -> Unit) {
        val start = System.currentTimeMillis()
        val check = object : Runnable {
            override fun run() {
                if (my != job) return
                when {
                    cond() -> then(true)
                    System.currentTimeMillis() - start > ms -> then(false)
                    else -> main.postDelayed(this, 700)
                }
            }
        }
        main.postDelayed(check, 1500)
    }

    private fun mediaId(c: MediaController) = c.metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
    private fun nowTitle(c: MediaController) = c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
    private fun nowArtist(c: MediaController) = c.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
    private fun playing(c: MediaController): Boolean {
        val s = c.playbackState?.state
        return s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING
    }

    private fun setRequest(my: Int, state: String, id: String, title: String, artist: String) {
        if (my != job) return
        request = JSONObject()
            .put("state", state)
            .put("id", id)
            .put("title", title)
            .put("artist", artist)
            .put("n", my)
    }

    /** O título tocando parece o pedido? (ignora acentos, maiúsculas e o que vem entre parênteses) */
    private fun similar(now: String?, wanted: String): Boolean {
        fun norm(x: String) = java.text.Normalizer.normalize(x, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").lowercase()
            .replace(Regex("[(\\[].*?[)\\]]"), " ")
            .replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
        val a = norm(now ?: return false)
        val b = norm(wanted)
        if (a.isEmpty() || b.isEmpty()) return false
        return a.contains(b) || b.contains(a)
    }

    /** O artista tocando bate com o pedido? (basta uma palavra em comum; sem artista no pedido, aceita) */
    private fun sameArtist(now: String?, wanted: String): Boolean {
        fun words(x: String) = java.text.Normalizer.normalize(x, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").lowercase()
            .split(Regex("[^a-z0-9]+")).filter { it.length > 2 && it !in setOf("the", "and", "feat", "com") }.toSet()
        val w = words(wanted)
        if (w.isEmpty()) return true
        return words(now ?: return false).any { it in w }
    }

    /** Tira "/" (separador do pedido) e excesso de espaços. */
    private fun clean(s: String) = s.replace('/', ' ').replace(Regex("\\s+"), " ").trim()

    /** Título e artista de um vídeo pelo oEmbed do YouTube (sem chave). Roda fora da thread principal. */
    private fun oEmbed(url: String): Pair<String, String>? = runCatching {
        val target = URLEncoder.encode(url, "UTF-8")
        val conn = URL("https://www.youtube.com/oembed?format=json&url=$target").openConnection() as HttpURLConnection
        conn.connectTimeout = 4000
        conn.readTimeout = 4000
        try {
            val j = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val title = j.optString("title")
            val author = j.optString("author_name")
                .removeSuffix(" - Topic")
                .removeSuffix("VEVO")
                .removeSuffix(" Official")
                .trim()
            // Vídeos costumam vir "Artista - Música": aí o artista já está no título
            if (title.contains(author, ignoreCase = true)) title to "" else title to author
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    companion object {
        const val PKG = "com.metrolist.music"
        const val SERVICE = "com.metrolist.music.playback.MusicService"
        const val RADIO = "TOGGLE_START_RADIO"
        const val SHUFFLE = "__shuffle__"

        /** Código da playlist/álbum (list=...). Mixes automáticos (RD...) não abrem no Metrolist: ficam de fora. */
        fun listId(url: String): String? =
            Regex("[?&]list=([A-Za-z0-9_-]+)").find(url)?.groupValues?.get(1)?.takeUnless { it.startsWith("RD") }

        /** Tira o código do vídeo de links como music.youtube.com/watch?v=X, youtu.be/X ou youtube.com/shorts/X. */
        fun videoId(url: String): String? {
            val patterns = listOf(
                Regex("[?&]v=([A-Za-z0-9_-]{11})"),
                Regex("youtu\\.be/([A-Za-z0-9_-]{11})"),
                Regex("/(?:shorts|embed|live)/([A-Za-z0-9_-]{11})"),
            )
            return patterns.firstNotNullOfOrNull { it.find(url)?.groupValues?.get(1) }
                ?: url.trim().takeIf { Regex("[A-Za-z0-9_-]{11}").matches(it) }
        }
    }
}
