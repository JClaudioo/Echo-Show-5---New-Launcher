package com.joao.echolauncher

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.transition.TransitionManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10

class MainActivity : Activity() {

    private val ptBR = Locale("pt", "BR")
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var music: MusicWatcher

    // Raízes
    private lateinit var dayRoot: ViewGroup
    private lateinit var nightRoot: View
    private lateinit var acUi: AcUi
    private lateinit var musicUi: MusicUi
    private lateinit var casaUi: CasaUi
    private lateinit var casaServer: CasaServer
    private lateinit var peekPill: TextView
    private lateinit var swipeHint: View
    private lateinit var smallAlarmBtn: View
    private lateinit var smallTimerBtn: View
    private lateinit var smallTimerIcon: View
    private lateinit var smallTimerRing: TimerRingView

    // Relógio grande / pequeno
    private lateinit var clockBig: View
    private lateinit var alarmChipText: TextView
    private lateinit var alarmChip: View
    private lateinit var alarmChipIcon: ImageView
    private lateinit var timerChipText: TextView
    private lateinit var timerChip: View
    private lateinit var timerChipIcon: View
    private lateinit var timerChipRing: TimerRingView
    private lateinit var timerUi: TimerUi
    private lateinit var clockSmall: View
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
    private lateinit var weatherCard: View
    private lateinit var weatherFlash: View
    private lateinit var weatherAnim: WeatherAnimView
    private lateinit var weatherTemp: TextView
    private lateinit var weatherSummary: TextView
    private lateinit var weatherHours: LinearLayout
    private lateinit var weatherDaysLeft: LinearLayout
    private lateinit var weatherDaysRight: LinearLayout
    private val weatherBg = GradientDrawable()
    private var weatherAlert = false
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
    /** Tela apagada pelo botão da lua: fica no modo noturno até um toque. */
    private var manualNight = false
    private var lastLayout = ""
    private var homeAlarm: Alarm? = null
    private var resumed = false

    // Brilho automático pelo sensor de luz (fora do modo noturno)
    private lateinit var sensorManager: SensorManager
    private var lightSensor: Sensor? = null
    private var smoothedLux = -1f
    private var autoBrightness = -1f
    private var lastBrightnessChange = 0L

    private val lightListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val lux = event.values[0].coerceAtLeast(0f)
            // Média suave para não ficar piscando com sombras rápidas
            smoothedLux = if (smoothedLux < 0f) lux else smoothedLux * 0.8f + lux * 0.2f
            onLightChanged()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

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

    /** Durante a "espiada" noturna: conta os segundos até voltar ao modo noturno. */
    private val peekTick = object : Runnable {
        override fun run() {
            val left = peekUntil - System.currentTimeMillis()
            if (left <= 0) {
                applyMode()
                return
            }
            peekPill.text = "Volta ao modo noturno em ${(left + 999) / 1000} s"
            handler.postDelayed(this, 500)
        }
    }

    // Gesto de deslizar para cima (abre os apps)
    private var swipeStartX = 0f
    private var swipeStartY = -1f
    private var swiping = false

    /** Contagem regressiva do timer, atualizada a cada segundo. */
    /**
     * Estado do ar a cada 15 s, de dia e de noite, mesmo com outro app aberto:
     * o que for feito pelo controle remoto aparece logo aqui e no celular.
     */
    private val acTick = object : Runnable {
        override fun run() {
            acUi.refresh()
            acUi.checkOffTimer() // desligar sozinho (3.2)
            handler.postDelayed(this, AC_REFRESH_MS)
        }
    }

    private val timerTick = object : Runnable {
        override fun run() {
            val left = TimerStore.remaining(this@MainActivity)
            val paused = TimerStore.isPaused(this@MainActivity)
            val active = left > 0
            timerChipText.text = when {
                !active -> "Timer"
                paused -> "⏸ " + formatTime(left + 999)
                else -> formatTime(left + 999)
            }
            // Com timer: anelzinho de progresso no lugar do ícone e borda azul
            timerChipIcon.visibility = if (active) View.GONE else View.VISIBLE
            timerChipRing.visibility = if (active) View.VISIBLE else View.GONE
            if (active) {
                val total = TimerStore.total(this@MainActivity).coerceAtLeast(left)
                timerChipRing.strokeDp = 3.5f
                timerChipRing.color = if (paused) 0xFFD9822B.toInt() else getColor(R.color.today)
                timerChipRing.fraction = left.toFloat() / total
            }
            timerChip.setBackgroundResource(if (active) R.drawable.bg_chip_active else R.drawable.bg_chip)
            // Botão redondo do relógio pequeno (música tocando): mesmo anel
            smallTimerIcon.visibility = if (active) View.GONE else View.VISIBLE
            smallTimerRing.visibility = if (active) View.VISIBLE else View.GONE
            if (active) {
                val total = TimerStore.total(this@MainActivity).coerceAtLeast(left)
                smallTimerRing.strokeDp = 3.5f
                smallTimerRing.color = if (paused) 0xFFD9822B.toInt() else getColor(R.color.today)
                smallTimerRing.fraction = left.toFloat() / total
            }
            smallTimerBtn.setBackgroundResource(if (active) R.drawable.bg_chip_active else R.drawable.bg_chip)
            if (resumed && active && !paused) handler.postDelayed(this, 1000)
        }
    }

    // ------------------------------------------------------------------ ciclo de vida

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        bindViews()
        sensorManager = getSystemService(SensorManager::class.java)
        lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
        music = MusicWatcher(this) { onMusicChanged() }

        acUi = AcUi(this)
        musicUi = MusicUi(this, music) { openMusicApp() }
        timerUi = TimerUi(this) {
            handler.removeCallbacks(timerTick)
            handler.post(timerTick)
        }

        casaUi = CasaUi(this, acUi, musicUi, music, { openMusicApp() }, { screenOff() })
        acUi.onChange = { casaUi.render() }

        // Receptor do Modo Casa: o launcher do S24 controla o ar e a música pela rede de casa
        val casaApi = CasaApi(
            this, acUi, casaUi, music,
            isNight = { manualNight || (isNightHours() && System.currentTimeMillis() >= peekUntil) },
            wake = { wake() },
            onAlarmsChanged = { updateAlarmTexts() },
        ) {
            // O timer mudou pelo celular: atualiza o relógio e o cartão do timer
            handler.removeCallbacks(timerTick)
            handler.post(timerTick)
        }
        casaServer = CasaServer(applicationContext) { path, params -> casaApi.handle(path, params) }
        casaServer.start()
        handler.postDelayed(acTick, AC_REFRESH_MS)

        // Botão da lua: apaga a tela (modo noturno) na hora
        findViewById<View>(R.id.btnScreen).setOnClickListener { screenOff() }
        alarmChip.setOnClickListener { openAlarms() }
        // Toque longo: liga/desliga o alarme mostrado
        alarmChip.setOnLongClickListener {
            homeAlarm?.let {
                it.enabled = !it.enabled
                AlarmStore.upsert(this, it)
                updateAlarmTexts()
                val msg = if (it.enabled) "Alarme das ${it.timeText()} ativado" else "Alarme das ${it.timeText()} desativado"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
            true
        }
        clockSmall.setOnClickListener { openAlarms() }
        smallAlarmBtn.setOnClickListener { openAlarms() }
        smallTimerBtn.setOnClickListener { timerUi.open() }
        findViewById<View>(R.id.timerChip).setOnClickListener { timerUi.open() }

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
        musicBig.setOnClickListener { if (music.active) musicUi.open() else openMusicApp() }

        // Toque na tela apagada: acorda (de madrugada, só por 20 s sem toques)
        nightRoot.setOnClickListener { wake() }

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
        lightSensor?.let { sensorManager.registerListener(lightListener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        acUi.refresh()
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        unregisterReceiver(timeReceiver)
        music.stop()
        weatherAnim.setRunning(false)
        sensorManager.unregisterListener(lightListener)
        handler.removeCallbacks(progressTick)
        handler.removeCallbacks(timerTick)
        if (acUi.isOpen) acUi.close()
        if (musicUi.isOpen) musicUi.close()
        if (timerUi.isOpen) timerUi.close()
        if (casaUi.isOpen) casaUi.close()
        acUi.onBack = null
        musicUi.onBack = null
    }

    override fun onDestroy() {
        handler.removeCallbacks(acTick)
        casaServer.stop()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    /** Sendo a tela inicial, o "voltar" não faz nada. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            acUi.isOpen -> acUi.back()
            musicUi.isOpen -> musicUi.back()
            timerUi.isOpen -> timerUi.close()
            casaUi.isOpen -> casaUi.close()
        }
    }

    /**
     * Antes de entregar o toque à tela:
     * - durante a espiada noturna, qualquer toque renova os 20 segundos;
     * - deslizar de baixo para cima (começando na metade de baixo) abre os apps.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (isPeeking()) peekUntil = System.currentTimeMillis() + PEEK_MS

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swiping = false
                val canSwipe = dayRoot.visibility == View.VISIBLE && !anyPanelOpen()
                swipeStartY = if (canSwipe && ev.y > window.decorView.height * 0.5f) ev.y else -1f
                swipeStartX = ev.x
            }
            MotionEvent.ACTION_MOVE -> if (swipeStartY >= 0f && !swiping) {
                val dy = swipeStartY - ev.y
                val dx = abs(ev.x - swipeStartX)
                if (dy > SWIPE_DP * dp() && dy > dx * 1.5f) {
                    swiping = true
                    // Cancela o toque nos botões embaixo do dedo e abre os apps
                    val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    openApps()
                    return true
                }
            }
        }
        if (swiping) {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) swiping = false
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun anyPanelOpen() = acUi.isOpen || musicUi.isOpen || timerUi.isOpen || casaUi.isOpen

    private fun openApps() {
        startActivity(Intent(this, AppsActivity::class.java))
        @Suppress("DEPRECATION")
        overridePendingTransition(R.anim.slide_up_in, R.anim.hold)
    }

    // ------------------------------------------------------------------ tela apagada / acordada

    private fun isPeeking() = isNightHours() && !manualNight && System.currentTimeMillis() < peekUntil

    /** Botão da lua (ou cena Dormir): modo noturno até um toque na tela. */
    private fun screenOff() {
        manualNight = true
        peekUntil = 0L
        handler.removeCallbacks(peekTick)
        applyMode()
    }

    /** Toque na tela apagada. De madrugada mostra o dia por 20 s; fora disso volta ao normal. */
    private fun wake() {
        manualNight = false
        if (isNightHours()) {
            peekUntil = System.currentTimeMillis() + PEEK_MS
            handler.removeCallbacks(peekTick)
            handler.post(peekTick)
        }
        applyMode()
    }

    // ------------------------------------------------------------------ views

    private fun bindViews() {
        dayRoot = findViewById(R.id.dayRoot)
        nightRoot = findViewById(R.id.nightRoot)

        clockBig = findViewById(R.id.clockBig)
        alarmChipText = findViewById(R.id.alarmChipText)
        alarmChip = findViewById(R.id.alarmChip)
        alarmChipIcon = findViewById(R.id.alarmChipIcon)
        timerChipText = findViewById(R.id.timerChipText)
        timerChip = findViewById(R.id.timerChip)
        timerChipIcon = findViewById(R.id.timerChipIcon)
        timerChipRing = findViewById(R.id.timerChipRing)
        clockSmall = findViewById(R.id.clockSmall)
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

        weatherCard = findViewById(R.id.weatherCard)
        weatherFlash = findViewById(R.id.weatherFlash)
        weatherAnim = findViewById(R.id.weatherAnim)
        weatherTemp = findViewById(R.id.weatherTemp)
        weatherSummary = findViewById(R.id.weatherSummary)
        weatherHours = findViewById(R.id.weatherHours)
        weatherDaysLeft = findViewById(R.id.weatherDaysLeft)
        weatherDaysRight = findViewById(R.id.weatherDaysRight)

        // Card do clima: fundo arredondado (cor muda com o tempo) e cantos recortados
        weatherBg.cornerRadius = 18 * dp()
        weatherBg.setColor(WeatherRepo.background(WeatherScene.CLOUD))
        weatherBg.setStroke(dp().toInt().coerceAtLeast(1), getColor(R.color.line))
        weatherCard.background = weatherBg
        weatherCard.clipToOutline = true
        // A cada quadro da animação: clarão do raio e pulso da borda do alerta
        weatherAnim.onFrame = { flash, pulse ->
            weatherFlash.alpha = flash * 0.10f
            if (weatherAlert) {
                val alpha = (0.35f + 0.65f * pulse) * 255
                weatherBg.setStroke((2 * dp()).toInt(), (alpha.toInt() shl 24) or 0xC8281F)
            }
        }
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

        peekPill = findViewById(R.id.peekPill)
        swipeHint = findViewById(R.id.swipeHint)
        smallAlarmBtn = findViewById(R.id.smallAlarmBtn)
        smallTimerBtn = findViewById(R.id.smallTimerBtn)
        smallTimerIcon = findViewById(R.id.smallTimerIcon)
        smallTimerRing = findViewById(R.id.smallTimerRing)
        // Ícone da lua no aviso, no tamanho do texto
        val moon = peekPill.compoundDrawablesRelative[0]
        moon?.setBounds(0, 0, (16 * dp()).toInt(), (16 * dp()).toInt())
        peekPill.setCompoundDrawablesRelative(moon, null, null, null)
    }

    // ------------------------------------------------------------------ a cada minuto

    private fun onMinuteTick() {
        val now = Date()
        val dateText = SimpleDateFormat("EEEE, d 'de' MMMM", ptBR).format(now).capitalizeFirst()
        nightDate.text = dateText

        val today = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
        if (today != calendarDay) {
            calendarDay = today
            buildCalendar()
        }

        updateAlarmTexts()
        updateNightBrightness()
        applyMode()

        // Recalcula "chuva em X min" com a previsão já baixada; baixa de novo a cada 30 min
        loadCachedWeather()
        if (System.currentTimeMillis() - lastWeatherFetch > WEATHER_INTERVAL_MS) fetchWeather()

    }

    /**
     * Brilho automático: converte a luz do ambiente (lux) em brilho de tela.
     * Escala logarítmica, como o olho percebe: quarto escuro ≈ 10%, sala acesa ≈ 70%, sol ≈ 100%.
     * Só vale fora do modo noturno (00h–08h), que tem o brilho próprio.
     */
    private fun onLightChanged() {
        if (isNightHours() || smoothedLux < 0f) return
        val target = (0.10f + 0.30f * log10(smoothedLux + 1f)).coerceIn(MIN_AUTO_BRIGHTNESS, 1f)
        val now = System.currentTimeMillis()
        if (autoBrightness >= 0f) {
            if (abs(target - autoBrightness) < 0.04f) return
            if (now - lastBrightnessChange < 1500) return
        }
        lastBrightnessChange = now
        autoBrightness = target
        applyMode()
        // Com a permissão do adb, também ajusta o brilho do sistema (vale para os outros apps)
        if (Settings.System.canWrite(this)) {
            try {
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (target * 255).toInt().coerceIn(1, 255))
            } catch (_: Exception) {
            }
        }
    }

    private fun isNightHours(): Boolean =
        Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < NIGHT_END_HOUR

    // ------------------------------------------------------------------ modo dia / noite / música

    /** Decide o que aparece na tela: dia ou noite, relógio ou música no espaço grande. */
    private fun applyMode() {
        val nightHours = isNightHours()
        val peeking = nightHours && System.currentTimeMillis() < peekUntil
        val night = manualNight || (nightHours && !peeking)
        val playing = music.isPlaying

        val layout = "$night/$playing"
        if (layout != lastLayout && lastLayout.isNotEmpty() && !night) {
            TransitionManager.beginDelayedTransition(dayRoot)
        }
        lastLayout = layout

        if (night && acUi.isOpen) acUi.close()
        if (night && musicUi.isOpen) musicUi.close()
        if (night && timerUi.isOpen) timerUi.close()
        if (night && casaUi.isOpen) casaUi.close()
        swipeHint.visibility = if (night) View.GONE else View.VISIBLE
        peekPill.visibility = if (!night && peeking) View.VISIBLE else View.GONE
        if (!peeking) handler.removeCallbacks(peekTick)
        nightRoot.visibility = if (night) View.VISIBLE else View.GONE
        dayRoot.visibility = if (night) View.GONE else View.VISIBLE
        nightPlayer.visibility = if (night && playing) View.VISIBLE else View.GONE
        // Animação do clima só roda com a tela do dia visível (para no modo noturno)
        weatherAnim.setRunning(!night && resumed)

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
            autoBrightness >= 0f -> autoBrightness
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
        val active = music.active
        val playing = music.isPlaying

        val title: String
        val artist: String
        when {
            !hasPermission -> {
                title = "Ativar widget de música"
                artist = "Toque para permitir o acesso"
            }
            !active -> {
                title = "Nada tocando"
                artist = "Toque para abrir o YouTube Music"
            }
            else -> {
                title = music.title ?: "Sem título"
                artist = when {
                    music.fromPc || music.fromBtPc -> "${music.artist ?: ""} · do PC"
                    music.fromPhone -> "${music.artist ?: ""} · do celular"
                    else -> music.artist ?: ""
                }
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
        // 3.6.1: música do PC igual ao cartão: bloco preto com o PC, sem botões
        val pc = music.fromPc
        val btnVis = if (pc) View.INVISIBLE else View.VISIBLE
        listOf(R.id.musicSmallPrev, R.id.musicSmallPlay, R.id.musicSmallNext,
            R.id.nightPrev, R.id.nightPlay, R.id.nightNext).forEach { findViewById<View>(it).visibility = btnVis }
        (musicBigPlay.parent as View).visibility = if (pc) View.GONE else View.VISIBLE
        // 3.7: celular pelo Bluetooth: mesmo bloco preto, com o ícone de música (botões continuam)
        val phone = music.fromPhone
        val btPc = music.fromBtPc
        listOf(musicSmallArt, musicBigArt).forEach { iv ->
            if (pc || phone || btPc) {
                iv.background = getDrawable(R.drawable.bg_pc_art)
                iv.setImageResource(if (phone) R.drawable.ic_music_tile else R.drawable.ic_pc)
                iv.imageTintList = null
                iv.scaleType = ImageView.ScaleType.FIT_CENTER
                val pad = (iv.width * 0.28f).toInt().coerceAtLeast(16)
                iv.setPadding(pad, pad, pad, pad)
            } else {
                iv.background = getDrawable(R.drawable.bg_album)
                iv.setPadding(0, 0, 0, 0)
            }
        }
        if (pc || btPc) {
            nightArt.setImageResource(R.drawable.ic_pc) // vermelho da noite
        }
        if (phone) {
            nightArt.setImageResource(R.drawable.ic_music_tile)
            nightArt.imageTintList = null
        }

        applyMode()
        handler.removeCallbacks(progressTick)
        if (playing && resumed) handler.post(progressTick) else updateProgress()
        musicUi.render()
        casaUi.render()
    }

    private fun updateProgress() {
        val dur = music.duration
        val pos = music.position
        musicBigProgress.progress = if (dur > 0) ((pos * 1000) / dur).toInt() else 0
        musicBigPos.text = formatTime(pos)
        musicBigDur.text = if (dur > 0) formatTime(dur) else ""
    }

    private fun onPlayPressed() {
        if (!music.active) openMusicApp() else music.playPause()
    }

    private fun onMusicCardPressed() {
        when {
            !music.hasPermission() ->
                startSafely(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), "Configurações")
            music.active -> musicUi.open()
            else -> openMusicApp()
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
        TimerDialogs.showMenu(this) {
            handler.removeCallbacks(timerTick)
            handler.post(timerTick)
        }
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

        // Alarme ativo: borda azul; desativado ou inexistente: sem borda e texto apagado
        val active = homeAlarm?.enabled == true
        alarmChip.setBackgroundResource(if (active) R.drawable.bg_chip_active else R.drawable.bg_chip)
        alarmChipIcon.imageTintList = ColorStateList.valueOf(getColor(if (active) R.color.accent else R.color.text_muted))
        alarmChipText.setTextColor(if (active) 0xFF111214.toInt() else getColor(R.color.text_muted))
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

    /** Mostra a última previsão baixada. Chamado a cada minuto para atualizar "chuva em X min". */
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
        weatherSummary.text = data.summary
        weatherSummary.setTextColor(if (data.alert) getColor(R.color.accent) else getColor(R.color.weather_text))
        weatherSummary.setTypeface(null, if (data.alert) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)

        // Fundo do card muda conforme o tempo; alerta = borda vermelha pulsando (sem som)
        weatherAlert = data.alert
        weatherBg.setColor(WeatherRepo.background(data.scene))
        weatherBg.setStroke(if (data.alert) (2 * dp()).toInt() else dp().toInt().coerceAtLeast(1), getColor(if (data.alert) R.color.accent else R.color.line))
        if (weatherAnim.scene != data.scene) weatherAnim.scene = data.scene

        // Chance de chuva nas próximas 5 horas
        weatherHours.removeAllViews()
        data.hours.forEach { h ->
            weatherHours.addView(TextView(this).apply {
                gravity = Gravity.CENTER
                textSize = 12f
                includeFontPadding = false
                setLineSpacing(2 * dp(), 1f)
                setTextColor(getColor(R.color.text_secondary))
                // Hora em cima; a chance de chuva embaixo, maior, em negrito e em vermelho
                val pct = "${h.rainChance}%"
                val sb = android.text.SpannableStringBuilder(h.label).append("\n")
                val start = sb.length
                sb.append(pct)
                sb.setSpan(android.text.style.ForegroundColorSpan(getColor(R.color.accent)), start, sb.length, 0)
                sb.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, sb.length, 0)
                sb.setSpan(android.text.style.RelativeSizeSpan(1.3f), start, sb.length, 0)
                text = sb
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
        }

        // Próximos 6 dias: 3 na coluna da esquerda, 3 na da direita
        weatherDaysLeft.removeAllViews()
        weatherDaysRight.removeAllViews()
        data.days.forEachIndexed { i, day ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, (2 * dp()).toInt(), 0, (2 * dp()).toInt())
            }
            row.addView(TextView(this).apply {
                text = day.label
                setTextColor(getColor(R.color.weather_text))
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(this).apply {
                text = "${day.max}°"
                setTextColor(getColor(R.color.text_primary))
                textSize = 12f
            })
            row.addView(TextView(this).apply {
                text = "${day.min}°"
                setTextColor(getColor(R.color.weather_sec))
                textSize = 12f
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams((30 * dp()).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            (if (i < 3) weatherDaysLeft else weatherDaysRight).addView(row)
        }
    }

    private fun dp(): Float = resources.displayMetrics.density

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
        /** De madrugada, a tela acordada volta ao modo noturno depois disto sem toques. */
        private const val PEEK_MS = 20_000L
        /** De quanto em quanto tempo o Echo pergunta o estado ao ar. */
        private const val AC_REFRESH_MS = 15_000L
        /** Distância do deslize para cima que abre os apps. */
        private const val SWIPE_DP = 60
        private const val WEATHER_INTERVAL_MS = 30 * 60_000L
        private const val NIGHT_SYSTEM_BRIGHTNESS = 10
        /** Brilho mínimo do automático (quarto escuro, fora do modo noturno). */
        private const val MIN_AUTO_BRIGHTNESS = 0.08f
    }
}
