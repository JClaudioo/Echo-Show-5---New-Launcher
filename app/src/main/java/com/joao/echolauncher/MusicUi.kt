package com.joao.echolauncher

import android.app.Activity
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView

/**
 * Cartão de música: capa, título, barra de progresso (arrastável), controles e volume.
 * O app de música só abre pelo botão "Abrir app".
 */
class MusicUi(
    private val activity: Activity,
    private val music: MusicWatcher,
    private val openApp: () -> Unit,
) {
    private val panel: View = activity.findViewById(R.id.musicPanel)
    private val art: ImageView = activity.findViewById(R.id.mpArt)
    private val title: TextView = activity.findViewById(R.id.mpTitle)
    private val artist: TextView = activity.findViewById(R.id.mpArtist)
    private val seek: SeekBar = activity.findViewById(R.id.mpSeek)
    private val pos: TextView = activity.findViewById(R.id.mpPos)
    private val dur: TextView = activity.findViewById(R.id.mpDur)
    private val play: ImageButton = activity.findViewById(R.id.mpPlay)
    private val volume: SeekBar = activity.findViewById(R.id.mpVolume)
    private val volumeText: TextView = activity.findViewById(R.id.mpVolumeText)
    private val openAppBtn: TextView = activity.findViewById(R.id.mpOpenApp)
    private val fromPcTag: TextView = activity.findViewById(R.id.mpFromPc)
    private val controls: View = activity.findViewById(R.id.mpControls)
    private val volumeRow: View = activity.findViewById(R.id.mpVolumeRow)
    private val pcHint: View = activity.findViewById(R.id.mpPcHint)
    private val artBg = art.background

    private val audio = activity.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var dragging = false

    /** Se definido, o "X" do cartão volta para quem abriu (o cartão Casa). */
    var onBack: (() -> Unit)? = null

    private val tick = object : Runnable {
        override fun run() {
            updateProgress()
            if (isOpen) handler.postDelayed(this, 1000)
        }
    }

    val isOpen: Boolean get() = panel.visibility == View.VISIBLE

    init {
        panel.setOnClickListener { close(); onBack = null } // toque fora do cartão: tela inicial
        activity.findViewById<View>(R.id.mpClose).setOnClickListener { back() }
        openAppBtn.setOnClickListener {
            close()
            onBack = null
            openApp()
        }
        play.setOnClickListener { music.playPause() }
        activity.findViewById<View>(R.id.mpPrev).setOnClickListener { music.previous() }
        activity.findViewById<View>(R.id.mpNext).setOnClickListener { music.next() }

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) pos.text = formatTime(music.duration * progress / 1000)
            }
            override fun onStartTrackingTouch(sb: SeekBar) { dragging = true }
            override fun onStopTrackingTouch(sb: SeekBar) {
                dragging = false
                val d = music.duration
                if (d > 0) music.seekTo(d * sb.progress / 1000)
            }
        })

        volume.max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        volume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) audio.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
                volumeText.text = "${progress * 100 / sb.max.coerceAtLeast(1)}%"
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
    }

    fun open() {
        panel.visibility = View.VISIBLE
        volume.progress = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        render()
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    fun close() {
        panel.visibility = View.GONE
        handler.removeCallbacks(tick)
    }

    /** Fecha pelo "X" ou pelo voltar: retorna ao cartão Casa se veio de lá. */
    fun back() {
        close()
        val b = onBack
        onBack = null
        b?.invoke()
    }

    /** Chamado quando muda a música ou o estado (tocando/pausado). */
    fun render() {
        if (!isOpen) return
        if (!music.active) {
            close()
            onBack = null
            return
        }
        // 3.6: música do PC = só nome, artista e tempo (sem capa, botões e volume)
        val pc = music.fromPc
        fromPcTag.visibility = if (pc) View.VISIBLE else View.INVISIBLE
        openAppBtn.visibility = if (pc) View.GONE else View.VISIBLE
        controls.visibility = if (pc) View.GONE else View.VISIBLE
        volumeRow.visibility = if (pc) View.GONE else View.VISIBLE
        pcHint.visibility = if (pc) View.VISIBLE else View.GONE
        seek.isEnabled = !pc
        seek.thumb?.alpha = if (pc) 0 else 255
        title.text = music.title ?: ""
        artist.text = music.artist ?: ""
        val bmp = music.art
        when {
            pc -> {
                art.background = activity.getDrawable(R.drawable.bg_pc_art)
                art.setImageResource(R.drawable.ic_pc)
                art.scaleType = ImageView.ScaleType.CENTER_INSIDE
                art.setPadding(60, 60, 60, 60)
            }
            else -> {
                art.background = artBg
                art.setPadding(0, 0, 0, 0)
                if (bmp != null) art.setImageBitmap(bmp) else art.setImageResource(R.drawable.ic_music)
                art.scaleType = if (bmp != null) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.CENTER
            }
        }
        play.setImageResource(if (music.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        updateProgress()
    }

    private fun updateProgress() {
        if (dragging) return
        val d = music.duration
        val p = music.position
        seek.progress = if (d > 0) ((p * 1000) / d).toInt() else 0
        pos.text = formatTime(p)
        dur.text = if (d > 0) formatTime(d) else ""
    }

    private fun formatTime(ms: Long): String {
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }
}
