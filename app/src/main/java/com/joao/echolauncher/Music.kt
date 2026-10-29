package com.joao.echolauncher

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

/**
 * Serviço vazio: só existe para o Android liberar o acesso às sessões de mídia
 * (quem está tocando, título, capa e controles). Precisa da permissão
 * "acesso a notificações".
 */
class MediaListener : NotificationListenerService()

/** Acompanha o player que está tocando (Metrolist ou qualquer outro). */
class MusicWatcher(private val ctx: Context, private val onChange: () -> Unit) {

    private val msm = ctx.getSystemService(MediaSessionManager::class.java)
    private val listenerComponent = ComponentName(ctx, MediaListener::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var started = false

    var controller: MediaController? = null
        private set

    // ---------------------------------------------------------------- música do PC (3.5)
    /** Música tocando no PC com o som saindo aqui (Snapcast). A ilha do PC manda os dados. */
    class PcMusic(
        val title: String, val artist: String, val artUrl: String,
        val pos: Long, val dur: Long, val playing: Boolean,
        val host: String, val port: Int, val at: Long,
    )

    var pc: PcMusic? = null
        private set
    private var pcArt: Bitmap? = null
    private var pcArtUrl: String = ""

    /** Recebe o estado do PC (chamado pelo /pc do receptor da Casa). */
    fun setPc(p: Map<String, String>, host: String) {
        if (p["stop"] != null) {
            clearPc()
            return
        }
        val port = p["port"]?.toIntOrNull() ?: 8766
        // 3.5.1: a capa vem do próprio PC (/capa?v=código); "art" com link fica de reserva
        val artv = p["artv"].orEmpty()
        val art = if (artv.isNotEmpty()) "http://$host:$port/capa?v=$artv" else p["art"].orEmpty()
        pc = PcMusic(
            title = p["title"].orEmpty(), artist = p["artist"].orEmpty(), artUrl = art,
            pos = p["pos"]?.toLongOrNull() ?: 0L, dur = p["dur"]?.toLongOrNull() ?: 0L,
            playing = p["playing"] == "1", host = host, port = port,
            at = SystemClock.elapsedRealtime(),
        )
        if (art != pcArtUrl) {
            pcArtUrl = art
            pcArt = null
            if (art.startsWith("http")) loadPcArt(art)
        }
        // Se o PC parar de mandar notícias, o cartão some sozinho depois de 20 s
        main.removeCallbacks(pcExpire)
        main.postDelayed(pcExpire, 21_000)
        onChange()
    }

    private val pcExpire = Runnable { if (!pcFresh) onChange() }

    fun clearPc() {
        if (pc == null) return
        pc = null
        pcArt = null
        pcArtUrl = ""
        onChange()
    }

    private fun loadPcArt(url: String) {
        thread(isDaemon = true) {
            val bmp = runCatching {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 3000
                c.readTimeout = 5000
                c.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
            if (bmp == null) main.postDelayed({ if (url == pcArtUrl) pcArtUrl = "" }, 4000) // tenta de novo no próximo aviso
            main.post {
                if (url == pcArtUrl) {
                    pcArt = bmp
                    onChange()
                }
            }
        }
    }

    /** Manda um botão para o PC: toggle, next, prev ou voltar (o som volta para o PC). */
    fun pcCommand(acao: String) {
        val p = pc ?: return
        thread(isDaemon = true) {
            runCatching {
                val c = URL("http://${p.host}:${p.port}/cmd?acao=${URLEncoder.encode(acao, "UTF-8")}")
                    .openConnection() as HttpURLConnection
                c.connectTimeout = 2000
                c.readTimeout = 3000
                c.inputStream.use { it.readBytes() }
                c.disconnect()
            }
        }
        if (acao == "voltar") clearPc()
    }

    /** O PC conta como fonte enquanto mandou notícias há pouco (a ilha manda a cada 5 s). */
    private val pcFresh: Boolean
        get() = pc?.let { SystemClock.elapsedRealtime() - it.at < 20_000 } == true

    /** Mostrar a música do PC? (se o PC está tocando, ou se nada toca aqui) */
    val fromPc: Boolean
        get() {
            val p = pc ?: return false
            if (!pcFresh) return false
            return p.playing || !localPlaying
        }

    /** Há música para mostrar (deste aparelho ou do PC). */
    val active: Boolean get() = fromPc || controller != null

    private val localPlaying: Boolean
        get() {
            val s = controller?.playbackState?.state
            return s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING
        }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = onChange()
        override fun onMetadataChanged(metadata: MediaMetadata?) = onChange()
        override fun onSessionDestroyed() = pick(null)
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list) }

    fun hasPermission(): Boolean {
        val enabled = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
            ?: return false
        return enabled.contains(ctx.packageName)
    }

    fun start() {
        if (started) return
        if (!hasPermission()) {
            onChange()
            return
        }
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent, main)
            started = true
            pick(null)
        } catch (e: SecurityException) {
            onChange()
        }
    }

    fun stop() {
        if (started) {
            try {
                msm.removeOnActiveSessionsChangedListener(sessionsListener)
            } catch (_: Exception) {
            }
        }
        started = false
        controller?.unregisterCallback(callback)
        controller = null
    }

    /** Sessão ativa de um app específico (ex.: o player do Metrolist), mesmo que não seja a mostrada. */
    fun sessionFor(pkg: String): MediaController? {
        if (controller?.packageName == pkg) return controller
        return try {
            msm.getActiveSessions(listenerComponent).firstOrNull { it.packageName == pkg }
        } catch (e: SecurityException) {
            null
        }
    }

    /** Reavalia qual sessão mostrar (prefere a que está tocando). */
    fun refresh() = pick(null)

    private fun pick(list: List<MediaController>?) {
        val sessions = list ?: try {
            msm.getActiveSessions(listenerComponent)
        } catch (e: SecurityException) {
            emptyList()
        }
        val best = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: sessions.firstOrNull()
        if (best?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = best
            best?.registerCallback(callback, main)
        }
        onChange()
    }

    val isPlaying: Boolean
        get() = if (fromPc) pc!!.playing else localPlaying

    val title: String?
        get() = if (fromPc) pc!!.title else controller?.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)

    val artist: String?
        get() {
            if (fromPc) return pc!!.artist
            val m = controller?.metadata ?: return null
            return m.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: m.getString(MediaMetadata.METADATA_KEY_ALBUM)
        }

    /** Código da música no app (no Metrolist é o código do vídeo no YouTube). */
    val mediaId: String?
        get() = controller?.metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)

    val art: Bitmap?
        get() {
            if (fromPc) return pcArt
            val m = controller?.metadata ?: return null
            return m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        }

    /** Duração em ms (0 se desconhecida). */
    val duration: Long
        get() = if (fromPc) pc!!.dur else controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L

    /** Posição atual estimada em ms. */
    val position: Long
        get() {
            if (fromPc) {
                val p = pc!!
                var pos = p.pos + if (p.playing) SystemClock.elapsedRealtime() - p.at else 0L
                if (p.dur > 0) pos = pos.coerceIn(0L, p.dur)
                return pos
            }
            val s = controller?.playbackState ?: return 0L
            var pos = s.position
            if (s.state == PlaybackState.STATE_PLAYING && s.lastPositionUpdateTime > 0) {
                pos += ((SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong()
            }
            val d = duration
            return if (d > 0) pos.coerceIn(0L, d) else pos.coerceAtLeast(0L)
        }

    fun playPause() {
        if (fromPc) {
            pcCommand("toggle")
            return
        }
        val c = controller?.transportControls ?: return
        if (isPlaying) c.pause() else c.play()
    }

    fun seekTo(ms: Long) {
        if (!fromPc) controller?.transportControls?.seekTo(ms)
    }

    fun previous() {
        if (fromPc) pcCommand("prev") else controller?.transportControls?.skipToPrevious()
    }

    fun next() {
        if (fromPc) pcCommand("next") else controller?.transportControls?.skipToNext()
    }
}
