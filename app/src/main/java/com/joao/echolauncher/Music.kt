package com.joao.echolauncher

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService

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
    /** Música tocando no PC com o som saindo aqui (Snapcast). A ilha do PC só informa nome, artista e tempo. */
    class PcMusic(
        val title: String, val artist: String,
        val pos: Long, val dur: Long, val playing: Boolean, val at: Long,
    )

    var pc: PcMusic? = null
        private set

    /** Recebe o estado do PC (chamado pelo /pc do receptor da Casa). */
    fun setPc(p: Map<String, String>) {
        if (p["stop"] != null) {
            clearPc()
            return
        }
        pc = PcMusic(
            title = p["title"].orEmpty(), artist = p["artist"].orEmpty(),
            pos = p["pos"]?.toLongOrNull() ?: 0L, dur = p["dur"]?.toLongOrNull() ?: 0L,
            playing = p["playing"] == "1",
            at = SystemClock.elapsedRealtime(),
        )
        // Se o PC parar de mandar notícias, o cartão some sozinho depois de 20 s
        main.removeCallbacks(pcExpire)
        main.postDelayed(pcExpire, 21_000)
        onChange()
    }

    private val pcExpire = Runnable { if (!pcFresh) onChange() }

    fun clearPc() {
        if (pc == null) return
        pc = null
        onChange()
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

    /** 3.7: música tocando aqui pelo Bluetooth (a sessão é do app do Bluetooth). */
    private val fromBt: Boolean
        get() = !fromPc && controller?.packageName == "com.android.bluetooth"

    /** Aparelho conectado pelo Bluetooth (o celular ou o PC). */
    private val btSource: android.bluetooth.BluetoothDevice?
        get() = runCatching {
            val adapter = android.bluetooth.BluetoothAdapter.getDefaultAdapter() ?: return null
            val isConn = android.bluetooth.BluetoothDevice::class.java.getMethod("isConnected")
            adapter.bondedDevices.firstOrNull { isConn.invoke(it) == true }
        }.getOrNull()

    /** 3.8: o PC também toca pelo Bluetooth; é reconhecido pelo tipo do aparelho (computador). */
    private val btIsPc: Boolean
        get() = btSource?.bluetoothClass?.majorDeviceClass == android.bluetooth.BluetoothClass.Device.Major.COMPUTER

    /** Música do celular pelo Bluetooth. */
    val fromPhone: Boolean get() = fromBt && !btIsPc

    /** Música do PC pelo Bluetooth (com botões). */
    val fromBtPc: Boolean get() = fromBt && btIsPc

    /** Nome do celular conectado ("S24+ de João"), ou null se não der para saber. */
    val phoneName: String?
        get() = btSource?.name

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
            if (fromPc) return null // 3.6: sem capa do PC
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
        if (fromPc) return // 3.6: a música do PC se controla no PC
        val c = controller?.transportControls ?: return
        if (isPlaying) c.pause() else c.play()
    }

    fun seekTo(ms: Long) {
        if (!fromPc) controller?.transportControls?.seekTo(ms)
    }

    fun previous() {
        if (!fromPc) controller?.transportControls?.skipToPrevious()
    }

    fun next() {
        if (!fromPc) controller?.transportControls?.skipToNext()
    }
}
