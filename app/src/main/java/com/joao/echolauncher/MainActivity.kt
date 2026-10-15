package com.joao.echolauncher

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.transition.TransitionManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private val ptBR = Locale("pt", "BR")
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var music: MusicWatcher

    // Raízes
    private lateinit var dayRoot: ViewGroup
    private lateinit var nightRoot: View

    // Relógio grande / pequeno
    private lateinit var clockBig: View
    private lateinit var clockBigDate: TextView
    private lateinit var alarmChipText: TextView
    private lateinit var alarmSwitch: Switch
    private lateinit var timerChipText: TextView
    private lateinit var clockSmall: View
    private lateinit var clockSmallDate: TextView
    private lateinit var clockSmallAlarm: TextView

    // Música
    private lateinit var musicBig: View
    private lateinit var musicSmall: View
    private lateinit var musicBigArt: ImageView
    private lateinit var musicBigTitle: TextView
    private lateinit var musicBigArtist: TextView
    private lateinit var musicBigProgress: ProgressBar
    private lateinit var musicBigPos: TextView
    private lateinit var musicBigDur: TextView
    private lateinit var musicBigPlay: ImageButton
    private lateinit var musicSmallArt: ImageView
    private lateinit var musicSmallTitle: TextView
    private lateinit var musicSmallArtist: TextView
    private lateinit var musicSmallPlay: ImageButton

    // Clima e calendário
    private lateinit var weatherIcon: ImageView
    private lateinit var weatherTemp: TextView
    private lateinit var weatherSummary: TextView
    private lateinit var weatherDays: LinearLayout
    private lateinit var calMonth: TextView
    private lateinit var calWeekday: TextView
    private lateinit var calDay: TextView
    private lateinit var calGrid: LinearLayout

    // Noite
    private lateinit var nightDate: TextView
    private lateinit var nightAlarm: TextView
    private lateinit var nightPlayer: View
    private lateinit var nightArt: ImageView
    private lateinit var nightTitle: TextView
    private lateinit var nightArtist: TextView
    private lateinit var nightPlay: ImageButton

    // Estado
    private var calendarDay = -1
    private var lastWeatherFetch = 0L
    private var peekUntil = 0L
    private var lastLayout = ""
    private var bindingSwitch = false
    private var homeAlarm: Alarm? = null
    private var resumed = false

    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onMinuteTick()
    }

    /** Atualiza a barra de progresso a cada segundo enquanto toca. */
    private val progressTick = object : Runnable {
        override fun run() {
            updateProgress()
            if (resumed && music.isPlaying) handler.postDelayed(this, 1000)
        }
    }

    private val endPeek = Runnable { applyMode() }

    /** Contagem regressiva do timer, atualizada a cada segundo. */
    private val timerTick = object : Runnable {
        override fun run() {
            val left = TimerStore.remaining(this@MainActivity)
            timerChipText.text = if (left > 0) formatTime(left + 999) else "Timer"
            if (resumed && left > 0) handler.postDelayed(this, 1000)
        }
    }

    // ------------------------------------------------------------------ ciclo de vida

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        bindViews()
        music = MusicWatcher(this) { onMusicChanged() }

        findViewById<View>(R.id.btnAssistant).setOnClickListener {
            Toast.makeText(this, "O assistente chega na próxima versão", Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.btnApps).setOnClickListener {
            startActivity(Intent(this, AppsActivity::class.java))
        }
        findViewById<View>(R.id.alarmChip).setOnClickListener { openAlarms() }
        clockSmall.setOnClickListener { openAlarms() }
        findViewById<View>(R.id.timerChip).setOnClickListener { showTimerOptions() }
        alarmSwitch.setOnCheckedChangeListener { _, checked ->
            if (bindingSwitch) return@setOnCheckedChangeListener
            homeAlarm?.let {
                it.enabled = checked
                AlarmStore.upsert(this, it)
                updateAlarmTexts()
            }
        }

        // Controles de música (grande, pequeno e noturno)
        listOf(R.id.musicBigPlay, R.id.musicSmallPlay, R.id.nightPlay).forEach { id ->
            findViewById<View>(id).setOnClickListener { onPlayPressed() }
        }
        listOf(R.id.musicBigPrev, R.id.musicSmallPrev, R.id.nightPrev).forEach { id ->
            findViewById<View>(id).setOnClickListener { music.previous() }
        }
        listOf(R.id.musicBigNext, R.id.musicSmallNext, R.id.nightNext).forEach { id ->
            findViewById<View>(id).setOnClickListener { music.next() }
        }
        musicSmall.setOnClickListener { onMusicCardPressed() }
        musicBig.setOnClickListener { openMusicApp() }

        // Toque na tela à noite: mostra a tela do dia por 10 segundos
        nightRoot.setOnClickListener {
            peekUntil = System.currentTimeMillis() + PEEK_MS
            applyMode()
            handler.removeCallbacks(endPeek)
            handler.postDelayed(endPeek, PEEK_MS + 100)
        }

        loadCachedWeather()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        hideSystemUi()
        registerReceiver(timeReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        })
        music.start()
        onMinuteTick()
        onMusicChanged()
        handler.removeCallbacks(timerTick)
        handler.post(timerTick)
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        unregisterReceiver(timeReceiver)
        music.stop()
        handler.removeCallbacks(progressTick)
        handler.removeCallbacks(timerTick)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    /** Sendo a tela inicial, o "voltar" não faz nada. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
    }

    // ------------------------------------------------------------------ views

    private fun bindViews() {
        dayRoot = findViewById(R.id.dayRoot)
        nightRoot = findViewById(R.id.nightRoot)

        clockBig = findViewById(R.id.clockBig)
        clockBigDate = findViewById(R.id.clockBigDate)
        alarmChipText = findViewById(R.id.alarmChipText)
        alarmSwitch = findViewById(R.id.alarmSwitch)
        timerChipText = findViewById(R.id.timerChipText)
        clockSmall = findViewById(R.id.clockSmall)
        clockSmallDate = findViewById(R.id.clockSmallDate)
        clockSmallAlarm = findViewById(R.id.clockSmallAlarm)

        musicBig = findViewById(R.id.musicBig)
        musicSmall = findViewById(R.id.musicSmall)
        musicBigArt = findViewById(R.id.musicBigArt)
        musicBigTitle = findViewById(R.id.musicBigTitle)
        musicBigArtist = findViewById(R.id.musicBigArtist)
        musicBigProgress = findViewById(R.id.musicBigProgress)
        musicBigPos = findViewById(R.id.musicBigPos)
        musicBigDur = findViewById(R.id.musicBigDur)
        musicBigPlay = findViewById(R.id.musicBigPlay)
        musicSmallArt = findViewById(R.id.musicSmallArt)
        musicSmallTitle = findViewById(R.id.musicSmallTitle)
        musicSmallArtist = findViewById(R.id.musicSmallArtist)
        musicSmallPlay = findViewById(R.id.musicSmallPlay)

        weatherIcon = findViewById(R.id.weatherIcon)
        weatherTemp = findViewById(R.id.weatherTemp)
        weatherSummary = findViewById(R.id.weatherSummary)
        weatherDays = findViewById(R.id.weatherDays)
        calMonth = findViewById(R.id.calMonth)
        calWeekday = findViewById(R.id.calWeekday)
        calDay = findViewById(R.id.calDay)
        calGrid = findViewById(R.id.calGrid)

        nightDate = findViewById(R.id.nightDate)
        nightAlarm = findViewById(R.id.nightAlarm)
        nightPlayer = findViewById(R.id.nightPlayer)
        nightArt = findViewById(R.id.nightArt)
        nightTitle = findViewById(R.id.nightTitle)
        nightArtist = findViewById(R.id.nightArtist)
        nightPlay = findViewById(R.id.nightPlay)
    }

    // ------------------------------------------------------------------ a cada minuto

    private fun onMinuteTick() {
        val now = Date()
        val dateText = SimpleDateFormat("EEEE, d 'de' MMMM", ptBR).format(now).capitalizeFirst()
        clockBigDate.text = dateText
        clockSmallDate.text = dateText
        nightDate.text = dateText

        val today = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
        if (today != calendarDay) {
            calendarDay = today
            buildCalendar()
        }

        updateAlarmTexts()
        updateNightBrightness()
        applyMode()

        if (System.currentTimeMillis() - lastWeatherFetch > WEATHER_INTERVAL_MS) fetchWeather()
    }

    private fun isNightHours(): Boolean =
        Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < NIGHT_END_HOUR

    // ------------------------------------------------------------------ modo dia / noite / música

    /** Decide o que aparece na tela: dia ou noite, relógio ou música no espaço grande. */
    private fun applyMode() {
        val nightHours = isNightHours()
        val peeking = System.currentTimeMillis() < peekUntil
        val night = nightHours && !peeking
        val playing = music.isPlaying

        val layout = "$night/$playing"
        if (layout != lastLayout && lastLayout.isNotEmpty() && !night) {
            TransitionManager.beginDelayedTransition(dayRoot)
        }
        lastLayout = layout

        nightRoot.visibility = if (night) View.VISIBLE else View.GONE
        dayRoot.visibility = if (night) View.GONE else View.VISIBLE
        nightPlayer.visibility = if (night && playing) View.VISIBLE else View.GONE

        // Troca de posição: música vai para o espaço grande e o relógio para o pequeno
        clockBig.visibility = if (playing) View.GONE else View.VISIBLE
        musicBig.visibility = if (playing) View.VISIBLE else View.GONE
        musicSmall.visibility = if (playing) View.GONE else View.VISIBLE
        clockSmall.visibility = if (playing) View.VISIBLE else View.GONE

        // Brilho da janela: mínimo à noite, baixo durante a "espiada"
        val lp = window.attributes
        lp.screenBrightness = when {
            night -> 0.04f
            nightHours -> 0.15f
            else -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        window.attributes = lp
    }

    /**
     * Brilho do sistema (vale também fora do launcher). Só funciona com a
     * permissão "modificar configurações do sistema", liberada pelo adb.
     */
    private fun updateNightBrightness() {
        if (!Settings.System.canWrite(this)) return
        val prefs = getSharedPreferences("night", MODE_PRIVATE)
        val saved = prefs.contains("brightness")
        try {
            if (isNightHours() && !saved) {
                prefs.edit()
                    .putInt("brightness", Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128))
                    .putInt("mode", Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0))
                    .apply()
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, NIGHT_SYSTEM_BRIGHTNESS)
            } else if (!isNightHours() && saved) {
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, prefs.getInt("mode", 0))
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, prefs.getInt("brightness", 128))
                prefs.edit().clear().apply()
            }
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------------ música

    private fun onMusicChanged() {
        val hasPermission = music.hasPermission()
        val controller = music.controller
        val playing = music.isPlaying

        val title: String
        val artist: String
        when {
            !hasPermission -> {
                title = "Ativar widget de música"
                artist = "Toque para permitir o acesso"
            }
            controller == null -> {
                title = "Nada tocando"
                artist = "Toque para abrir o YouTube Music"
            }
            else -> {
                title = music.title ?: "Sem título"
                artist = music.artist ?: ""
            }
        }
        musicSmallTitle.text = title
        musicSmallArtist.text = artist
        musicBigTitle.text = title
        musicBigArtist.text = artist
        nightTitle.text = title
        nightArtist.text = artist

        val art = music.art
        listOf(musicSmallArt, musicBigArt, nightArt).forEach { iv ->
            if (art != null) {
                iv.setImageBitmap(art)
                iv.scaleType = ImageView.ScaleType.CENTER_CROP
                iv.clipToOutline = true
            } else {
                iv.setImageResource(R.drawable.ic_music)
                iv.scaleType = ImageView.ScaleType.CENTER_INSIDE
            }
        }
        // Ícone de música no lugar da capa: rosa de dia, vermelho à noite
        musicSmallArt.imageTintList = if (art == null) ColorStateList.valueOf(getColor(R.color.music_sec)) else null
        musicBigArt.imageTintList = if (art == null) ColorStateList.valueOf(getColor(R.color.music_sec)) else null
        nightArt.imageTintList = if (art == null) ColorStateList.valueOf(getColor(R.color.night_sec)) else null

        val icon = if (playing) R.drawable.ic_pause else R.drawable.ic_play
        musicSmallPlay.setImageResource(icon)
        musicBigPlay.setImageResource(icon)
        nightPlay.setImageResource(icon)

        applyMode()
        handler.removeCallbacks(progressTick)
        if (playing && resumed) handler.post(progressTick) else updateProgress()
    }

    private fun updateProgress() {
        val dur = music.duration
        val pos = music.position
        musicBigProgress.progress = if (dur > 0) ((pos * 1000) / dur).toInt() else 0
        musicBigPos.text = formatTime(pos)
        musicBigDur.text = if (dur > 0) formatTime(dur) else ""
    }

    private fun onPlayPressed() {
        if (music.controller == null) openMusicApp() else music.playPause()
    }

    private fun onMusicCardPressed() {
        if (!music.hasPermission()) {
            startSafely(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), "Configurações")
        } else {
            openMusicApp()
        }
    }

    /** Abre o app que está tocando ou, se não houver, o Metrolist. */
    private fun openMusicApp() {
        val pkg = music.controller?.packageName ?: findMusicPackage()
        val intent = pkg?.let { packageManager.getLaunchIntentForPackage(it) }
        if (intent != null) startSafely(intent, "o player")
        else startActivity(Intent(this, AppsActivity::class.java))
    }

    private fun findMusicPackage(): String? {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
        return apps.firstOrNull { it.activityInfo.packageName.contains("metrolist", ignoreCase = true) }
            ?.activityInfo?.packageName
            ?: apps.firstOrNull { it.loadLabel(packageManager).toString().contains("music", ignoreCase = true) }
                ?.activityInfo?.packageName
    }

    // ------------------------------------------------------------------ alarmes

    private fun openAlarms() = startActivity(Intent(this, AlarmsActivity::class.java))

    private fun showTimerOptions() {
        val minutes = intArrayOf(5, 10, 15, 30, 60)
        val running = TimerStore.remaining(this) > 0
        val options = minutes.map { TimerStore.label(it) }.toMutableList()
        if (running) options.add("Cancelar timer")

        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(if (running) "Timer em andamento" else "Timer")
            .setItems(options.toTypedArray()) { _, which ->
                if (which < minutes.size) {
                    TimerStore.start(this, minutes[which])
                    Toast.makeText(this, "Timer de ${TimerStore.label(minutes[which])} iniciado", Toast.LENGTH_SHORT).show()
                } else {
                    TimerStore.cancel(this)
                }
                handler.removeCallbacks(timerTick)
                handler.post(timerTick)
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun updateAlarmTexts() {
        val next = AlarmStore.next(this)
        val all = AlarmStore.all(this)
        homeAlarm = next?.first ?: all.firstOrNull()

        val nextText = next?.let { (alarm, at) -> "Alarme ${alarm.timeText()} · ${whenText(at)}" }
        alarmChipText.text = when {
            nextText != null -> nextText
            homeAlarm != null -> "Alarme ${homeAlarm!!.timeText()} · desativado"
            else -> "Criar um alarme"
        }
        clockSmallAlarm.text = nextText ?: "Nenhum alarme ativo"
        nightAlarm.text = next?.first?.timeText() ?: ""
        nightAlarm.visibility = if (next != null) View.VISIBLE else View.GONE

        bindingSwitch = true
        alarmSwitch.visibility = if (homeAlarm != null) View.VISIBLE else View.GONE
        alarmSwitch.isChecked = homeAlarm?.enabled == true
        bindingSwitch = false
    }

    /** "hoje", "amanhã" ou o dia da semana. */
    private fun whenText(at: Long): String {
        val target = Calendar.getInstance().apply { timeInMillis = at }
        val now = Calendar.getInstance()
        val diffDays = daysBetween(now, target)
        return when (diffDays) {
            0 -> "hoje"
            1 -> "amanhã"
            else -> SimpleDateFormat("EEEE", ptBR).format(Date(at)).substringBefore("-")
        }
    }

    private fun daysBetween(a: Calendar, b: Calendar): Int {
        val x = (a.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }
        val y = (b.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }
        return Math.round((y.timeInMillis - x.timeInMillis) / 86_400_000.0).toInt()
    }

    // ------------------------------------------------------------------ calendário

    private fun buildCalendar() {
        val now = Calendar.getInstance()
        val today = now.get(Calendar.DAY_OF_MONTH)
        calMonth.text = SimpleDateFormat("MMMM", ptBR).format(now.time).capitalizeFirst()
        calWeekday.text = SimpleDateFormat("EEEE", ptBR).format(now.time).substringBefore("-").capitalizeFirst()
        calDay.text = today.toString()

        val first = (now.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
        val offset = first.get(Calendar.DAY_OF_WEEK) - 1 // 0 = domingo
        val daysInMonth = now.getActualMaximum(Calendar.DAY_OF_MONTH)
        val weeks = (offset + daysInMonth + 6) / 7

        val textColor = getColor(R.color.text_primary)
        val mutedColor = getColor(R.color.text_muted)

        calGrid.removeAllViews()
        // Cabeçalho
        calGrid.addView(calendarRow(listOf("D", "S", "T", "Q", "Q", "S", "S").map { label ->
            calendarCell(label, mutedColor, bold = true)
        }))
        // Semanas
        for (w in 0 until weeks) {
            val cells = (0 until 7).map { col ->
                val day = w * 7 + col - offset + 1
                if (day < 1 || day > daysInMonth) {
                    calendarCell("", textColor)
                } else if (day == today) {
                    calendarCell(day.toString(), 0xFFFFFFFF.toInt(), bold = true).apply {
                        setBackgroundResource(R.drawable.bg_today)
                    }
                } else {
                    val weekend = col == 0 || col == 6
                    calendarCell(day.toString(), if (weekend) mutedColor else textColor)
                }
            }
            calGrid.addView(calendarRow(cells))
        }
    }

    private fun calendarRow(cells: List<View>): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        cells.forEach { addView(it) }
    }

    private fun calendarCell(text: String, color: Int, bold: Boolean = false): TextView = TextView(this).apply {
        this.text = text
        setTextColor(color)
        textSize = 10f
        gravity = Gravity.CENTER
        includeFontPadding = false
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            setMargins(1, 1, 1, 1)
        }
    }

    // ------------------------------------------------------------------ clima

    private fun loadCachedWeather() {
        val json = getSharedPreferences("weather", MODE_PRIVATE).getString("json", null) ?: return
        try {
            showWeather(WeatherRepo.parse(json))
        } catch (_: Exception) {
        }
    }

    private fun fetchWeather() {
        lastWeatherFetch = System.currentTimeMillis()
        Thread {
            try {
                val json = WeatherRepo.download()
                val data = WeatherRepo.parse(json)
                getSharedPreferences("weather", MODE_PRIVATE).edit().putString("json", json).apply()
                runOnUiThread { showWeather(data) }
            } catch (e: Exception) {
                // Sem internet: tenta de novo em 5 minutos
                lastWeatherFetch = System.currentTimeMillis() - WEATHER_INTERVAL_MS + 5 * 60_000L
            }
        }.start()
    }

    private fun showWeather(data: WeatherData) {
        weatherTemp.text = "${data.temp}°"
        weatherIcon.setImageResource(WeatherRepo.icon(data.code))
        weatherSummary.text = data.summary

        weatherDays.removeAllViews()
        val dp = resources.displayMetrics.density
        data.days.forEach { day ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }
            row.addView(TextView(this).apply {
                text = day.label
                setTextColor(getColor(R.color.weather_text))
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams((32 * dp).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            row.addView(ImageView(this).apply {
                setImageResource(WeatherRepo.icon(day.code))
                layoutParams = LinearLayout.LayoutParams((16 * dp).toInt(), (16 * dp).toInt())
            })
            row.addView(TextView(this).apply {
                text = "${day.max}°"
                setTextColor(getColor(R.color.text_primary))
                textSize = 12f
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(this).apply {
                text = "${day.min}°"
                setTextColor(getColor(R.color.weather_sec))
                textSize = 12f
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams((30 * dp).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            weatherDays.addView(row)
        }
    }

    // ------------------------------------------------------------------ utilidades

    private fun startSafely(intent: Intent, label: String) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.cannot_open, label), Toast.LENGTH_SHORT).show()
        }
    }

    private fun formatTime(ms: Long): String {
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }

    private fun String.capitalizeFirst(): String = replaceFirstChar { it.uppercase() }

    @Suppress("DEPRECATION")
    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
    }

    companion object {
        /** O modo noturno vale das 00h até esta hora. */
        private const val NIGHT_END_HOUR = 8
        private const val PEEK_MS = 10_000L
        private const val WEATHER_INTERVAL_MS = 30 * 60_000L
        private const val NIGHT_SYSTEM_BRIGHTNESS = 10
    }
}
