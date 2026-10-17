package com.joao.echolauncher

import android.app.Activity
import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.view.View
import android.view.WindowManager
import android.widget.TextView

/** Tela do alarme tocando: botões de soneca e parar. */
class AlarmRingActivity : Activity() {

    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var label = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = 0.8f }
        setContentView(R.layout.activity_ring)

        label = intent.getStringExtra(AlarmScheduler.EXTRA_LABEL) ?: ""
        val today = java.text.SimpleDateFormat("EEEE, d 'de' MMMM", java.util.Locale("pt", "BR")).format(java.util.Date())
        findViewById<TextView>(R.id.ringLabel).text = (if (label.isNotBlank()) label else "Alarme") + " · " + today.replaceFirstChar { it.uppercase() }

        findViewById<View>(R.id.ringStop).setOnClickListener { dismiss() }
        findViewById<View>(R.id.ringSnooze).setOnClickListener {
            AlarmScheduler.scheduleAt(this, AlarmScheduler.SNOOZE_ID, System.currentTimeMillis() + 10 * 60_000L, label)
            dismiss()
        }

        // Ícone balançando enquanto toca
        ObjectAnimator.ofFloat(findViewById(R.id.ringIcon), View.ROTATION, -14f, 14f).apply {
            duration = 300
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }

        startSound()
        // Para sozinho depois de 10 minutos
        handler.postDelayed({ dismiss() }, 10 * 60_000L)
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun startSound() {
        val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_NOTIFICATION)
            ?: Settings.System.DEFAULT_ALARM_ALERT_URI
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@AlarmRingActivity, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (_: Exception) {
            player = null
        }
    }

    private fun dismiss() {
        handler.removeCallbacksAndMessages(null)
        player?.let {
            try {
                it.stop()
            } catch (_: Exception) {
            }
            it.release()
        }
        player = null
        getSystemService(NotificationManager::class.java).cancel(AlarmReceiver.NOTIFICATION_ID)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
    }

    /** O "voltar" não desliga o alarme por engano. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
    }
}
