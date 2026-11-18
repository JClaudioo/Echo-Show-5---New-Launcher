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

/** Acompanha o player que está tocando (o celular pelo Bluetooth ou qualquer outro). */
class MusicWatcher(private val ctx: Context, private val onChange: () -> Unit) {

    private val msm = ctx.getSystemService(MediaSessionManager::class.java)
    private val listenerComponent = ComponentName(ctx, MediaListener::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var started = false

    var controller: MediaController? = null
        private set

    /** Música do celular tocando aqui pelo Bluetooth (a sessão é do app do Bluetooth). */
    val fromPhone: Boolean
        get() = controller?.packageName == "com.android.bluetooth"

    /** Nome do celular conectado ("S24+ de João"), ou null se não der para saber. */
    val phoneName: String?
        get() = runCatching {
            val adapter = android.bluetooth.BluetoothAdapter.getDefaultAdapter() ?: return null
            val isConn = android.bluetooth.BluetoothDevice::class.java.getMethod("isConnected")
            adapter.bondedDevices.firstOrNull { isConn.invoke(it) == true }?.name
        }.getOrNull()

    /** Há música para mostrar. */
    val active: Boolean get() = controller != null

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

    /** Reavalia qual sessão mostrar (prefere a que está tocando). */
    fun refresh() = pick(null)

    /**
     * Apps com sessão de mídia registrada agora. Enquanto um app vive ele mantém a sessão;
     * quando o Android o mata por falta de memória, ela some. É assim que o launcher sabe
     * se o Spotify continua de pé (4.3).
     */
    fun activePackages(): Set<String> = try {
        msm.getActiveSessions(listenerComponent).map { it.packageName }.toSet()
    } catch (e: SecurityException) {
        emptySet()
    }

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
        get() = localPlaying

    val title: String?
        get() = controller?.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)

    val artist: String?
        get() {
            val m = controller?.metadata ?: return null
            return m.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: m.getString(MediaMetadata.METADATA_KEY_ALBUM)
        }

    /** Código da música no app. */
    val mediaId: String?
        get() = controller?.metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)

    /**
     * Capa do álbum (4.4.1).
     *
     * Nem todo app manda a imagem pronta: o Spotify costuma mandar só o **endereço** dela,
     * para não empurrar um bitmap pela ponte entre processos a cada música. Por isso aqui
     * tentamos as duas formas — primeiro a imagem, depois o endereço, que é buscado numa
     * thread e guardado até a música mudar.
     */
    val art: Bitmap?
        get() {
            val m = controller?.metadata ?: return null
            val pronta = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            if (pronta != null) return pronta

            val endereco = m.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
                ?: m.getString(MediaMetadata.METADATA_KEY_ART_URI)
                ?: m.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
                ?: return null
            return capaDoEndereco(endereco)
        }

    private var capaEndereco: String? = null
    private var capaBitmap: Bitmap? = null
    private var baixandoCapa = false

    /**
     * Devolve a capa já guardada, ou começa a buscar e devolve null — quando ela chega,
     * [onChange] redesenha o cartão. Guarda inclusive a falha, para não ficar tentando
     * a mesma imagem sem parar.
     */
    private fun capaDoEndereco(endereco: String): Bitmap? {
        if (endereco == capaEndereco) return capaBitmap
        if (baixandoCapa) return null
        baixandoCapa = true
        Thread {
            val bmp = runCatching {
                if (endereco.startsWith("http")) {
                    val conn = java.net.URL(endereco).openConnection() as java.net.HttpURLConnection
                    conn.connectTimeout = 6000
                    conn.readTimeout = 6000
                    conn.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
                } else {
                    ctx.contentResolver.openInputStream(android.net.Uri.parse(endereco))
                        ?.use { android.graphics.BitmapFactory.decodeStream(it) }
                }
            }.getOrNull()
            main.post {
                capaEndereco = endereco
                capaBitmap = bmp
                baixandoCapa = false
                onChange()
            }
        }.start()
        return null
    }

    /** Duração em ms (0 se desconhecida). */
    val duration: Long
        get() = controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L

    /** Posição atual estimada em ms. */
    val position: Long
        get() {
            val s = controller?.playbackState ?: return 0L
            var pos = s.position
            if (s.state == PlaybackState.STATE_PLAYING && s.lastPositionUpdateTime > 0) {
                pos += ((SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong()
            }
            val d = duration
            return if (d > 0) pos.coerceIn(0L, d) else pos.coerceAtLeast(0L)
        }

    fun playPause() {
        val c = controller?.transportControls ?: return
        if (isPlaying) c.pause() else c.play()
    }

    fun seekTo(ms: Long) {
        controller?.transportControls?.seekTo(ms)
    }

    fun previous() {
        controller?.transportControls?.skipToPrevious()
    }

    fun next() {
        controller?.transportControls?.skipToNext()
    }
}
