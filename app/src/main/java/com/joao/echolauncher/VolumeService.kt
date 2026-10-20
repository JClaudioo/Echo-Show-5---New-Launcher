package com.joao.echolauncher

import android.accessibilityservice.AccessibilityService
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import java.util.Calendar

/**
 * Captura os botões de volume do Echo em qualquer app e mostra o painel
 * do launcher no lugar do painel branco do sistema.
 *
 * Ativar (uma vez, pelo adb):
 *   adb shell settings put secure enabled_accessibility_services com.joao.echolauncher/com.joao.echolauncher.VolumeService
 *   adb shell settings put secure accessibility_enabled 1
 */
class VolumeService : AccessibilityService() {

    private lateinit var audio: AudioManager
    private lateinit var wm: WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val hideRunnable = Runnable { hidePanel() }

    private var root: View? = null
    private lateinit var panel: View
    private lateinit var mute: ImageButton
    private lateinit var mediaPct: TextView
    private lateinit var media: SeekBar
    private lateinit var alarmPct: TextView
    private lateinit var alarm: SeekBar
    private var updating = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        audio = getSystemService(AudioManager::class.java)
        wm = getSystemService(WindowManager::class.java)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onDestroy() {
        hidePanel()
        super.onDestroy()
    }

    /** Recebe as teclas antes de qualquer app: os botões de volume vêm para cá. */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> AudioManager.ADJUST_RAISE
            KeyEvent.KEYCODE_VOLUME_DOWN -> AudioManager.ADJUST_LOWER
            KeyEvent.KEYCODE_VOLUME_MUTE -> AudioManager.ADJUST_TOGGLE_MUTE
            else -> return false
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            // Flag 0 = muda o volume sem mostrar o painel do sistema
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
            showPanel()
        }
        return true
    }

    // ------------------------------------------------------------------ painel

    private fun showPanel() {
        if (root == null) createPanel()
        refresh()
        scheduleHide()
    }

    private fun createPanel() {
        val themed = ContextThemeWrapper(this, R.style.LauncherTheme)
        val view = LayoutInflater.from(themed).inflate(R.layout.volume_panel, FrameLayout(themed), false)
        panel = view.findViewById(R.id.volPanel)
        mute = view.findViewById(R.id.volMute)
        mediaPct = view.findViewById(R.id.volMediaPct)
        media = view.findViewById(R.id.volMedia)
        alarmPct = view.findViewById(R.id.volAlarmPct)
        alarm = view.findViewById(R.id.volAlarm)

        // Largura: no máximo 58% da tela
        val maxWidth = (resources.displayMetrics.widthPixels * 0.58f).toInt()
        val lp = panel.layoutParams as FrameLayout.LayoutParams
        if (lp.width > maxWidth) {
            lp.width = maxWidth
            panel.layoutParams = lp
        }

        // Toque fora do painel fecha
        view.setOnClickListener { hidePanel() }

        mute.setOnClickListener {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0)
            refresh()
            scheduleHide()
        }
        media.max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        alarm.max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        media.setOnSeekBarChangeListener(listener(AudioManager.STREAM_MUSIC))
        alarm.setOnSeekBarChangeListener(listener(AudioManager.STREAM_ALARM))

        applyColors(view, isNight())

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        try {
            wm.addView(view, params)
            root = view
        } catch (_: Exception) {
            root = null
        }
    }

    private fun listener(stream: Int) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
            if (!fromUser || updating) return
            if (stream == AudioManager.STREAM_MUSIC && audio.isStreamMute(stream) && value > 0) {
                audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0)
            }
            audio.setStreamVolume(stream, value, 0)
            refresh()
        }

        override fun onStartTrackingTouch(bar: SeekBar) = handler.removeCallbacks(hideRunnable)
        override fun onStopTrackingTouch(bar: SeekBar) = scheduleHide()
    }

    private fun refresh() {
        if (root == null) return
        updating = true
        val mMax = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val mVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val muted = audio.isStreamMute(AudioManager.STREAM_MUSIC) || mVol == 0
        media.progress = if (muted) 0 else mVol
        mediaPct.text = if (muted) "Mudo" else "${mVol * 100 / mMax}%"
        mute.setImageResource(if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume)

        val aMax = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)
        val aVol = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        alarm.progress = aVol
        alarmPct.text = "${aVol * 100 / aMax}%"
        updating = false
    }

    private fun scheduleHide() {
        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, HIDE_AFTER_MS)
    }

    private fun hidePanel() {
        handler.removeCallbacks(hideRunnable)
        root?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        root = null
    }

    // ------------------------------------------------------------------ cores

    private fun isNight(): Boolean = Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < 8

    private fun applyColors(view: View, night: Boolean) {
        val dp = resources.displayMetrics.density
        val c = if (night) NIGHT else DAY

        view.setBackgroundColor(c.dim)
        panel.background = GradientDrawable().apply {
            setColor(c.panel)
            setStroke((1 * dp).toInt(), c.border)
            cornerRadius = 26 * dp
        }
        mute.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(c.muteBg)
            if (night) setStroke((1 * dp).toInt(), c.border)
        }
        mute.imageTintList = ColorStateList.valueOf(c.accent)

        view.findViewById<TextView>(R.id.volMediaLabel).setTextColor(c.text)
        mediaPct.setTextColor(c.accent)
        view.findViewById<View>(R.id.volDivider).setBackgroundColor(c.track)
        view.findViewById<ImageView>(R.id.volAlarmIcon).imageTintList = ColorStateList.valueOf(c.muted)
        view.findViewById<TextView>(R.id.volAlarmLabel).setTextColor(c.secondary)
        alarmPct.setTextColor(c.muted)

        media.progressTintList = ColorStateList.valueOf(c.fill)
        media.progressBackgroundTintList = ColorStateList.valueOf(c.track)
        media.thumbTintList = ColorStateList.valueOf(c.thumb)
        alarm.progressTintList = ColorStateList.valueOf(c.fillAlarm)
        alarm.progressBackgroundTintList = ColorStateList.valueOf(c.track)
        alarm.thumbTintList = ColorStateList.valueOf(c.thumbAlarm)
    }

    private class Palette(
        val dim: Int, val panel: Int, val border: Int, val muteBg: Int,
        val accent: Int, val text: Int, val secondary: Int, val muted: Int,
        val track: Int, val fill: Int, val thumb: Int, val fillAlarm: Int, val thumbAlarm: Int
    )

    companion object {
        private const val HIDE_AFTER_MS = 3000L

        private val DAY = Palette(
            dim = 0x59111214, panel = 0xFFFFFFFF.toInt(), border = 0xFFD9D7D2.toInt(), muteBg = 0xFFF1F0ED.toInt(),
            accent = 0xFFC8281F.toInt(), text = 0xFF111214.toInt(), secondary = 0xFF33373D.toInt(), muted = 0xFF4E535B.toInt(),
            track = 0xFFD9D7D2.toInt(), fill = 0xFFC8281F.toInt(), thumb = 0xFFC8281F.toInt(),
            fillAlarm = 0xFF4E535B.toInt(), thumbAlarm = 0xFF33373D.toInt()
        )

        private val NIGHT = Palette(
            dim = 0x00000000, panel = 0xFF1A0403.toInt(), border = 0xFF5E1711.toInt(), muteBg = 0x00000000,
            accent = 0xFFFF3B30.toInt(), text = 0xFFFF3B30.toInt(), secondary = 0xFFE0564B.toInt(), muted = 0xFFE0564B.toInt(),
            track = 0xFF3A0D09.toInt(), fill = 0xFFFF3B30.toInt(), thumb = 0xFFFF8A80.toInt(),
            fillAlarm = 0xFFB3261E.toInt(), thumbAlarm = 0xFFE0564B.toInt()
        )
    }
}
