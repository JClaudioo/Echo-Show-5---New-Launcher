package com.joao.echolauncher

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10

/**
 * Tela inicial do Echo (4.0, modelo 4): relógio, clima e música à esquerda; Casa e PC à direita;
 * barra de vidro embaixo. Deslizar para o lado abre o Deck do PC; o foco do estudo aparece sozinho.
 */
class MainActivity : Activity() {

    private val ptBR = Locale("pt", "BR")
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var music: MusicWatcher

    /** Spotify no próprio Echo (4.3): saber se está de pé, acordar e segurar vivo. */
    private lateinit var spotify: Spotify

    // Raízes e painéis
    private lateinit var dayRoot: ViewGroup
    private lateinit var homePage: View
    private lateinit var nightRoot: View
    private lateinit var acUi: AcUi
    private lateinit var musicUi: MusicUi
    private lateinit var casaUi: CasaUi
    private lateinit var timerUi: TimerUi
    private lateinit var deckUi: DeckUi
    private lateinit var pc: PcDeck
    private lateinit var casaServer: CasaServer
    private lateinit var peekPill: TextView
    private lateinit var swipeHint: View

    // Relógio e clima
    private lateinit var clockTime: TextView
    private lateinit var clockDate: TextView
    private lateinit var weatherScene: WeatherSceneView
    private lateinit var weatherMinMax: TextView
    private lateinit var weatherTemp: TextView
    private lateinit var weatherSummary: TextView
    private lateinit var weatherDrop: ImageView

    // Música
    private lateinit var musicBig: View
    private lateinit var musicBigArt: ImageView
    private lateinit var musicBigTitle: TextView
    private lateinit var musicBigArtist: TextView
    private lateinit var musicBigProgress: ProgressBar
    private lateinit var musicBigPos: TextView
    private lateinit var musicBigDur: TextView
    private lateinit var casaAlarmHome: TextView
    private lateinit var casaAlarmSub: TextView
    private lateinit var casaTimerHome: TextView
    private lateinit var musicBigOpen: TextView

    // 4.3.1: cartão da música com a capa de fundo
    private lateinit var musicScrim: View
    private lateinit var musicNote: ImageView
    private lateinit var musicBlur: ImageView
    private var capaDesfocadaDe: Bitmap? = null
    private var capaDesfocada: Bitmap? = null
    private lateinit var musicBigTag: TextView
    private lateinit var musicBigBar: View
    private lateinit var spotifyLine: TextView

    // Cartão PC e barra de baixo
    private lateinit var pcDot: View
    private lateinit var pcStatus: TextView
    private lateinit var pcIcon: ImageView
    private lateinit var pcLine1: TextView
    private lateinit var pcLine2: TextView
    /** 4.4: a tela inicial não tem mais barra; a lua mora no cartão do relógio. */
    private var temaEscuro: Boolean? = null
    private var climaAtual: WeatherData? = null
    private lateinit var climaUi: ClimaUi

    // Noite
    private lateinit var nightClock: TextView
    private lateinit var nightDate: TextView
    private lateinit var nightAlarm: TextView
    private lateinit var nightPlayer: View
    private lateinit var nightArt: ImageView
    private lateinit var nightTitle: TextView
    private lateinit var nightArtist: TextView
    private lateinit var nightPlay: ImageButton

    // Estado
    private var lastWeatherFetch = 0L
    private var peekUntil = 0L
    /** Tela apagada pelo botão da lua: fica no modo noturno até um toque. */
    private var manualNight = false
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

    // Gestos: deslizar para cima (apps) e para o lado (Deck do PC)
    private var swipeStartX = 0f
    private var swipeStartY = -1f
    private var swipeUpAllowed = false
    private var swiping = false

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

    /** Contagem regressiva do timer no botão da barra, a cada segundo. */
    private val timerTick = object : Runnable {
        override fun run() {
            val left = TimerStore.remaining(this@MainActivity)
            val paused = TimerStore.isPaused(this@MainActivity)
            val active = left > 0
            casaTimerHome.text = when {
                !active -> "Nenhum timer"
                paused -> "⏸ " + formatTime(left + 999)
                else -> formatTime(left + 999)
            }
            casaTimerHome.setTextColor(getColor(if (active) corAcao() else corTexto(3)))
            if (resumed && active && !paused) handler.postDelayed(this, 1000)
        }
    }

    /**
     * PC: pergunta o estado ao PC Deck. Com o Deck ou o foco na tela, a cada 3 s;
     * só com a tela inicial, a cada 15 s. Parado de noite e com a tela fora do launcher.
     */
    private val pcTick = object : Runnable {
        override fun run() {
            if (!resumed) return
            if (dayRoot.visibility == View.VISIBLE) pc.atualizar()
            handler.postDelayed(this, if (deckUi.isOpen || deckUi.focoAberto) PC_FAST_MS else PC_SLOW_MS)
        }
    }

    /** Relógio da tela de foco, a cada segundo. */
    private val focoTick = object : Runnable {
        override fun run() {
            deckUi.tickFoco()
            if (resumed && deckUi.focoAberto) handler.postDelayed(this, 1000)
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
        spotify = Spotify(this, music)

        acUi = AcUi(this) { temaEscuro == true }
        musicUi = MusicUi(this, music) { openMusicApp() }
        timerUi = TimerUi(this) {
            handler.removeCallbacks(timerTick)
            handler.post(timerTick)
        }

        climaUi = ClimaUi(
            this,
            escuro = { temaEscuro == true },
            atualizar = {
                // ao abrir, se a previsão já estiver velha, busca uma nova em segundo plano
                if (System.currentTimeMillis() - lastWeatherFetch > WEATHER_INTERVAL_MS) fetchWeather()
            },
        )

        casaUi = CasaUi(
            this, acUi, music,
            escuro = { temaEscuro == true },
            quandoTexto = { quando -> quandoTexto(quando) },
            abrirAlarmes = { openAlarms() },
            mudou = {
                handler.removeCallbacks(timerTick)
                handler.post(timerTick)
                updateAlarmTexts()
            },
            screenOff = { screenOff() },
        )
        acUi.onChange = { casaUi.render() }

        // PC Deck: Deck do PC e foco do estudo
        pc = PcDeck(this)
        deckUi = DeckUi(this, pc, music, { temaEscuro == true }) { closeDeck() }
        deckUi.onIrParaFoco = {
            deckUi.abrirFoco()
            onPcChanged()
        }
        pc.onChange = { onPcChanged() }
        // 4.1 · aviso do GitHub (APK compilado): baixar no PC, abrir o erro ou deixar para depois
        findViewById<View>(R.id.apkMain).setOnClickListener {
            val av = pc.estado?.aviso ?: return@setOnClickListener
            if (av.estado == "baixando" || av.estado == "baixado") return@setOnClickListener
            pc.aviso(av.id, if (av.ok) "baixar" else "abrir") { ok, erro ->
                if (!ok) Toast.makeText(this, erro ?: "Não deu certo", Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<View>(R.id.apkLater).setOnClickListener {
            val av = pc.estado?.aviso ?: return@setOnClickListener
            avisoFechado = av.id
            renderPcCard()
            pc.aviso(av.id, "depois")
        }

        // Receptor do Modo Casa: o launcher do S24 controla o ar e a música pela rede de casa
        val casaApi = CasaApi(
            this, acUi, casaUi, music,
            isNight = { manualNight || (isNightHours() && System.currentTimeMillis() >= peekUntil) },
            wake = { wake() },
            spotify = { spotify },
            wakeSpotify = { acordarSpotify() },
            onAlarmsChanged = { updateAlarmTexts() },
        ) {
            // O timer mudou pelo celular: atualiza o botão e o cartão do timer
            handler.removeCallbacks(timerTick)
            handler.post(timerTick)
        }
        casaServer = CasaServer(applicationContext) { path, params -> casaApi.handle(path, params) }
        casaServer.start()
        handler.postDelayed(acTick, AC_REFRESH_MS)

        // 4.4: sem barra de baixo. Cada função ficou no cartão a que pertence.
        findViewById<View>(R.id.btnScreen).setOnClickListener { screenOff() }
        findViewById<View>(R.id.pcCard).setOnClickListener { openDeck() }
        findViewById<View>(R.id.weatherCard).setOnClickListener { climaUi.open() }
        findViewById<View>(R.id.weatherCard).setOnLongClickListener { fetchWeather(); true }
        // Timer e despertador agora abrem o painel Casa (Ar + Timer + Despertador juntos, já no escuro)
        casaTimerHome.setOnClickListener { casaUi.open() }
        casaAlarmHome.setOnClickListener { casaUi.open() }
        casaAlarmSub.setOnClickListener { casaUi.open() }
        // Toque longo no alarme: liga/desliga o que está marcado
        casaAlarmHome.setOnLongClickListener {
            homeAlarm?.let {
                it.enabled = !it.enabled
                AlarmStore.upsert(this, it)
                updateAlarmTexts()
                val msg = if (it.enabled) "Alarme das ${it.timeText()} ativado" else "Alarme das ${it.timeText()} desativado"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
            true
        }
        // 4.4.6: os controles ficaram só na tela da noite e no painel da música.
        // No cartão da tela inicial um toque abre o painel, que tem tudo com folga.
        findViewById<View>(R.id.nightPlay).setOnClickListener { onPlayPressed() }
        findViewById<View>(R.id.nightPrev).setOnClickListener { music.previous() }
        findViewById<View>(R.id.nightNext).setOnClickListener { music.next() }
        musicBig.setOnClickListener { onMusicCardPressed() }
        musicBigOpen.setOnClickListener { acordarSpotify() }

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
        handler.removeCallbacks(pcTick)
        handler.post(pcTick)
        lightSensor?.let { sensorManager.registerListener(lightListener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        acUi.refresh()
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        weatherScene.setRunning(false)
        unregisterReceiver(timeReceiver)
        music.stop()
        sensorManager.unregisterListener(lightListener)
        handler.removeCallbacks(progressTick)
        handler.removeCallbacks(timerTick)
        handler.removeCallbacks(pcTick)
        handler.removeCallbacks(focoTick)
        if (acUi.isOpen) acUi.close()
        if (musicUi.isOpen) musicUi.close()
        if (timerUi.isOpen) timerUi.close()
        if (casaUi.isOpen) casaUi.close()
        // na volta, sempre a tela inicial
        if (deckUi.isOpen) closeDeck(animar = false)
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

    /** Sendo a tela inicial, o "voltar" só fecha o que estiver aberto. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            acUi.isOpen -> acUi.back()
            musicUi.isOpen -> musicUi.back()
            timerUi.isOpen -> timerUi.close()
            climaUi.isOpen -> climaUi.close()
            casaUi.isOpen -> casaUi.close()
            deckUi.isOpen -> closeDeck()
        }
    }

    /**
     * Antes de entregar o toque à tela:
     * - durante a espiada noturna, qualquer toque renova os 20 segundos;
     * - deslizar de baixo para cima (começando na metade de baixo) abre os apps;
     * - deslizar para a esquerda abre o Deck do PC; para a direita, volta à tela inicial.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (isPeeking()) peekUntil = System.currentTimeMillis() + PEEK_MS

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swiping = false
                val canSwipe = dayRoot.visibility == View.VISIBLE && !anyPanelOpen() && !deckUi.focoAberto
                swipeStartY = if (canSwipe) ev.y else -1f
                swipeUpAllowed = canSwipe && !deckUi.isOpen && ev.y > window.decorView.height * 0.5f
                swipeStartX = ev.x
            }
            MotionEvent.ACTION_MOVE -> if (swipeStartY >= 0f && !swiping) {
                val dy = swipeStartY - ev.y
                val dx = ev.x - swipeStartX
                val acao: (() -> Unit)? = when {
                    swipeUpAllowed && dy > SWIPE_DP * dp() && dy > abs(dx) * 1.5f -> { { openApps() } }
                    !deckUi.isOpen && -dx > SIDE_SWIPE_DP * dp() && abs(dx) > abs(dy) * 1.5f -> { { openDeck() } }
                    deckUi.isOpen && dx > SIDE_SWIPE_DP * dp() && abs(dx) > abs(dy) * 1.5f -> { { closeDeck() } }
                    else -> null
                }
                if (acao != null) {
                    swiping = true
                    // Cancela o toque nos botões embaixo do dedo e faz o gesto
                    val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    acao()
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

    // ------------------------------------------------------------------ Deck do PC e foco

    private fun openDeck() {
        if (deckUi.isOpen) return
        val page = deckUi.page
        deckUi.render()
        page.visibility = View.VISIBLE
        page.translationX = dayRoot.width.toFloat()
        page.animate().translationX(0f).setDuration(220).start()
        homePage.animate().translationX(-dayRoot.width * 0.25f).alpha(0f).setDuration(220).start()
        // pergunta logo ao PC (e passa a perguntar a cada 3 s)
        handler.removeCallbacks(pcTick)
        handler.post(pcTick)
    }

    private fun closeDeck(animar: Boolean = true) {
        val page = deckUi.page
        if (!animar) {
            page.animate().cancel()
            homePage.animate().cancel()
            page.visibility = View.GONE
            homePage.translationX = 0f
            homePage.alpha = 1f
            return
        }
        page.animate().translationX(dayRoot.width.toFloat()).setDuration(200).withEndAction { page.visibility = View.GONE }.start()
        homePage.animate().translationX(0f).alpha(1f).setDuration(200).start()
    }

    /** O PC respondeu (ou não): Deck, foco e o cartão PC da tela inicial. */
    private fun onPcChanged() {
        if (deckUi.isOpen) deckUi.render()
        val estavaAberto = deckUi.focoAberto
        deckUi.renderFoco(noite = dayRoot.visibility != View.VISIBLE)
        if (deckUi.focoAberto && !estavaAberto) {
            handler.removeCallbacks(focoTick)
            handler.post(focoTick)
            // foco aberto: passa a perguntar ao PC a cada 3 s
            handler.removeCallbacks(pcTick)
            handler.postDelayed(pcTick, PC_FAST_MS)
        }
        renderPcCard()
    }

    /** Aviso que o usuário fechou ("Depois"): some na hora, sem esperar o PC. */
    private var avisoFechado = ""

    /** 4.1 · o aviso do GitHub fica no lugar do cartão PC enquanto valer. */
    /** Quando cada aviso apareceu no Echo: some sozinho depois de 3 minutos (4.2). */
    private val avisoVisto = mutableMapOf<String, Long>()

    private fun renderApkCard(): Boolean {
        val agora = System.currentTimeMillis()
        val av =
            pc.estado?.aviso?.takeIf { pc.status == PcDeck.Status.OK && it.id != avisoFechado }?.takeIf {
                val visto = avisoVisto.getOrPut(it.id) { agora }
                // enquanto baixa no PC, continua na tela
                it.estado == "baixando" || agora - visto < AVISO_MS
            }
        val card = findViewById<View>(R.id.apkCard)
        card.visibility = if (av != null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.pcCard).visibility = if (av != null) View.GONE else View.VISIBLE
        if (av == null) return false
        val label = findViewById<TextView>(R.id.apkLabel)
        label.text = if (av.ok) "GITHUB · COMPILOU" else "GITHUB · FALHOU"
        label.setTextColor(getColor(if (av.ok) corVerde() else corAcao()))
        val min = ((System.currentTimeMillis() - av.quando) / 60_000).coerceAtLeast(0)
        findViewById<TextView>(R.id.apkWhen).text = when {
            min < 1 -> "agora"
            min < 60 -> "há $min min"
            else -> "há ${min / 60} h"
        }
        findViewById<ImageView>(R.id.apkIcon).setImageResource(if (av.ok) R.drawable.e4_apk else R.drawable.e4_xc)
        findViewById<TextView>(R.id.apkName).text = av.nome
        findViewById<TextView>(R.id.apkSub).text = when {
            av.estado == "baixando" -> "Baixando no PC…"
            av.estado == "baixado" -> "Salvo em ${av.caminho}"
            av.estado == "erro" -> "Não baixou: ${av.passo}"
            av.ok -> listOf("APK novo pronto", av.tamanho).filter { it.isNotBlank() }.joinToString(" · ")
            av.passo.isNotBlank() -> "erro no passo \"${av.passo}\""
            else -> "a compilação falhou"
        }
        val main = findViewById<TextView>(R.id.apkMain)
        // 4.4.4: o aviso ficou do tamanho do cartão do PC, então a ação virou um texto curto
        main.text = when {
            av.estado == "baixando" -> "Baixando…"
            av.estado == "baixado" -> "Pronto"
            av.ok -> "Baixar"
            else -> "Ver erro"
        }
        main.alpha = if (av.estado == "baixando" || av.estado == "baixado") 0.6f else 1f
        main.setCompoundDrawablesRelativeWithIntrinsicBounds(if (av.ok && av.estado == "novo") R.drawable.e4_dl else 0, 0, 0, 0)
        return true
    }

    private fun renderPcCard() {
        if (renderApkCard()) return
        val st = pc.status
        val f = pc.estado?.foco
        pcDot.setBackgroundResource(if (st == PcDeck.Status.OK) R.drawable.e4_dot_green else R.drawable.e4_dot_gray)
        pcStatus.text = when (st) {
            PcDeck.Status.OK -> "ligado"
            PcDeck.Status.BUSCANDO -> "procurando…"
            PcDeck.Status.NAO_ACHOU -> "não encontrado"
            PcDeck.Status.PAREAR -> "falta parear"
            PcDeck.Status.DESLIGADO -> "desligado"
        }
        when {
            st == PcDeck.Status.OK && f != null && f.ativo -> {
                pcIcon.setImageResource(R.drawable.e4_focus)
                pcLine1.text = if (f.estado == "pausado") "Foco pausado" else if (f.estado == "pausa") "Intervalo" else "Estudando agora"
                val s = (f.mostrador() + 999) / 1000
                pcLine2.text = "${f.titulo.ifBlank { "Foco" }} · %d:%02d".format(s / 60, s % 60)
            }
            st == PcDeck.Status.OK -> {
                pcIcon.setImageResource(R.drawable.e4_grid)
                pcLine1.text = "Deck do PC"
                pcLine2.text = "Atalhos, foco e status"
            }
            st == PcDeck.Status.PAREAR -> {
                pcIcon.setImageResource(R.drawable.e4_pc)
                pcLine1.text = "Deck do PC"
                pcLine2.text = "Toque para parear"
            }
            else -> {
                pcIcon.setImageResource(R.drawable.e4_pc)
                pcLine1.text = "Deck do PC"
                pcLine2.text = if (st == PcDeck.Status.DESLIGADO) "Ligue o PC para usar" else "Toque para abrir"
            }
        }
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
        homePage = findViewById(R.id.homePage)
        nightRoot = findViewById(R.id.nightRoot)

        clockTime = findViewById(R.id.clockTime)
        clockDate = findViewById(R.id.clockDate)
        weatherScene = findViewById(R.id.weatherScene)
        weatherMinMax = findViewById(R.id.weatherMinMax)
        weatherTemp = findViewById(R.id.weatherTemp)
        weatherSummary = findViewById(R.id.weatherSummary)
        weatherDrop = findViewById(R.id.weatherDrop)

        musicBig = findViewById(R.id.musicBig)
        musicBigArt = findViewById(R.id.musicBigArt)
        musicBigTitle = findViewById(R.id.musicBigTitle)
        musicBigArtist = findViewById(R.id.musicBigArtist)
        musicBigProgress = findViewById(R.id.musicBigProgress)
        musicBigPos = findViewById(R.id.musicBigPos)
        musicBigDur = findViewById(R.id.musicBigDur)
        casaAlarmHome = findViewById(R.id.casaAlarmHome)
        casaAlarmSub = findViewById(R.id.casaAlarmSub)
        casaTimerHome = findViewById(R.id.casaTimerHome)
        musicBigOpen = findViewById(R.id.musicBigOpen)
        musicScrim = findViewById(R.id.musicScrim)
        musicNote = findViewById(R.id.musicNote)
        musicBlur = findViewById(R.id.musicBlur)
        musicBigTag = findViewById(R.id.musicBigTag)
        musicBigBar = findViewById(R.id.musicBigBar)
        spotifyLine = findViewById(R.id.spotifyLine)
        // A capa preenche o cartão: recorta nos cantos arredondados do fundo
        musicBig.clipToOutline = true

        pcDot = findViewById(R.id.pcDot)
        pcStatus = findViewById(R.id.pcStatus)
        pcIcon = findViewById(R.id.pcIcon)
        pcLine1 = findViewById(R.id.pcLine1)
        pcLine2 = findViewById(R.id.pcLine2)


        nightClock = findViewById(R.id.nightClock)
        nightDate = findViewById(R.id.nightDate)
        nightAlarm = findViewById(R.id.nightAlarm)
        nightPlayer = findViewById(R.id.nightPlayer)
        nightArt = findViewById(R.id.nightArt)
        nightTitle = findViewById(R.id.nightTitle)
        nightArtist = findViewById(R.id.nightArtist)
        nightPlay = findViewById(R.id.nightPlay)

        peekPill = findViewById(R.id.peekPill)
        swipeHint = findViewById(R.id.swipeHint)
        // Ícone da lua no aviso, no tamanho do texto
        val moon = peekPill.compoundDrawablesRelative[0]
        moon?.setBounds(0, 0, (16 * dp()).toInt(), (16 * dp()).toInt())
        peekPill.setCompoundDrawablesRelative(moon, null, null, null)
    }

    // ------------------------------------------------------------------ a cada minuto

    private fun onMinuteTick() {
        val now = Date()
        val dateText = SimpleDateFormat("EEEE, d 'de' MMMM", ptBR).format(now).capitalizeFirst()
        clockTime.text = SimpleDateFormat("HH:mm", ptBR).format(now)
        clockDate.text = dateText
        nightDate.text = dateText

        updateAlarmTexts()
        updateNightBrightness()
        applyMode()
        renderPcCard()
        // 4.3: de dia, segura vivo o Spotify que você abriu; de madrugada solta os 300 MB dele.
        // 4.4.7: só segura se ele JÁ estiver de pé — nunca reabre sozinho. Abrir é sempre manual
        // (botão "Abrir Spotify" na tela ou "Acordar" pelo celular).
        spotify.keepAlive(spotify.alive && !isSpotifyRestHours())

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

    // ------------------------------------------------------------------ modo dia / noite

    /** Decide o que aparece na tela: dia (modelo 4) ou noite (preta e vermelha). */
    private fun applyMode() {
        val nightHours = isNightHours()
        val peeking = nightHours && System.currentTimeMillis() < peekUntil
        val night = manualNight || (nightHours && !peeking)
        val playing = music.isPlaying

        if (night && acUi.isOpen) acUi.close()
        if (night && musicUi.isOpen) musicUi.close()
        if (night && timerUi.isOpen) timerUi.close()
        if (night && casaUi.isOpen) casaUi.close()
        if (night && deckUi.isOpen) closeDeck(animar = false)
        swipeHint.visibility = if (night) View.GONE else View.VISIBLE
        peekPill.visibility = if (!night && peeking) View.VISIBLE else View.GONE
        if (!peeking) handler.removeCallbacks(peekTick)
        nightRoot.visibility = if (night) View.VISIBLE else View.GONE
        dayRoot.visibility = if (night) View.GONE else View.VISIBLE
        nightPlayer.visibility = if (night && playing) View.VISIBLE else View.GONE
        // De noite a tela de foco fica escondida (volta quando o dia acordar)
        if (night && deckUi.focoAberto) deckUi.focoPage.visibility = View.GONE

        aplicarTema(isDarkHours())
        // A cena do clima só anda com a tela inicial à vista: no Echo, CPU é dinheiro
        weatherScene.setRunning(resumed && !night && homePage.visibility == View.VISIBLE)
        if (::climaUi.isInitialized) climaUi.setRunning(resumed && !night)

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
                title = "Ativar a música"
                artist = "Toque para permitir o acesso"
            }
            // 4.3: Spotify instalado mas fechado (o Android mata ele com o Echo parado)
            !active && spotify.installed -> {
                title = if (spotify.opening) "Abrindo o Spotify…" else "Spotify fechado"
                artist = if (spotify.opening) "Já volto para esta tela" else
                    "O Android fecha ele sozinho quando fica parado"
            }
            !active -> {
                title = "Nada tocando"
                artist = "Conecte o celular pelo Bluetooth"
            }
            else -> {
                title = music.title ?: "Sem título"
                artist = when {
                    music.fromPhone -> "${music.artist ?: ""} · do celular"
                    else -> music.artist ?: ""
                }
            }
        }
        musicBigTitle.text = title
        musicBigArtist.text = artist
        nightTitle.text = title
        nightArtist.text = artist

        // 4.3.1: a capa do álbum preenche o cartão inteiro. O Spotify rodando no Echo manda a
        // capa junto com o título; o celular pelo Bluetooth não manda, e aí o cartão fica branco
        // como os outros, com a nota bem apagada no canto.
        val art = music.art
        if (art != null) {
            musicBigArt.setImageBitmap(art)
            musicBigArt.visibility = View.VISIBLE
            musicBlur.setImageBitmap(desfocar(art))
            musicBlur.visibility = View.VISIBLE
            musicNote.visibility = View.GONE
            nightArt.setImageBitmap(art)
            nightArt.scaleType = ImageView.ScaleType.CENTER_CROP
            nightArt.imageTintList = null
            nightArt.clipToOutline = true
        } else {
            // Sem capa não há o que desfocar: o cartão volta a ser areia, com a nota no canto
            musicBigArt.visibility = View.GONE
            musicBlur.visibility = View.GONE
            musicNote.visibility = View.VISIBLE
            nightArt.setImageResource(R.drawable.ic_music_tile)
            nightArt.imageTintList = null
            nightArt.scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        aplicarPeleDaMusica(art != null)

        nightPlay.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)

        // 4.3: sem música e com o Spotify fechado, o cartão vira o botão "Abrir Spotify"
        val fechado = hasPermission && !active && spotify.installed
        musicBigOpen.visibility = if (fechado) View.VISIBLE else View.GONE
        musicBigOpen.text = if (spotify.opening) "Abrindo…" else "Abrir Spotify"
        musicBigOpen.isEnabled = !spotify.opening
        musicBigOpen.alpha = if (spotify.opening) 0.6f else 1f
        // 4.4.4: com o Spotify fechado o cartão mostra título, explicação e botão. A barra
        // de progresso saía de cena mas continuava ocupando o lugar dela, e o botão acabava
        // passando da borda de baixo. Fechado: ela sai inteira e a explicação ganha duas linhas.
        musicBigBar.visibility = when {
            active -> View.VISIBLE
            fechado -> View.GONE
            else -> View.INVISIBLE
        }
        musicBigArtist.maxLines = if (fechado) 2 else 1
        musicBigTag.visibility = if (fechado) View.GONE else View.VISIBLE

        // Linha abaixo do cartão Casa: o Echo está servindo de caixa de som?
        spotifyLine.visibility = if (spotify.installed) View.VISIBLE else View.GONE
        spotifyLine.text = when {
            spotify.opening -> "Abrindo o Spotify no Echo…"
            spotify.alive -> "Spotify de pé · o Echo aparece como caixa de som no celular"
            else -> "Spotify fechado · toque no cartão da música para acordar"
        }
        spotifyLine.setTextColor(getColor(if (spotify.alive) R.color.e4_green else R.color.e4_muted))

        applyMode()
        handler.removeCallbacks(progressTick)
        if (playing && resumed) handler.post(progressTick) else updateProgress()
        musicUi.render()
        casaUi.render()
        deckUi.renderMusic()
    }

    /**
     * 4.3.1: o cartão da música tem duas peles.
     *
     * Com capa, a imagem preenche o cartão e o texto passa a ser branco por cima de um véu
     * escuro. Sem capa, ele volta a ser um cartão branco igual aos do PC e do Casa, com a nota
     * em marca-d'água — nada de quadrado vazio no meio da tela.
     */
    /**
     * Desfoque barato da capa (4.4.2): encolhe para 16x16 e estica de volta com filtro.
     * O resultado é indistinguível de um desfoque de verdade neste tamanho, e custa quase
     * nada — o Echo não tem CPU para um desfoque gaussiano a cada troca de música.
     * Guarda o resultado até a capa mudar.
     */
    private fun desfocar(capa: Bitmap): Bitmap {
        capaDesfocada?.let { if (capaDesfocadaDe === capa) return it }
        val mini = Bitmap.createScaledBitmap(capa, 16, 16, true)
        val borrada = Bitmap.createScaledBitmap(mini, 160, 160, true)
        if (mini !== borrada) mini.recycle()
        capaDesfocadaDe = capa
        capaDesfocada = borrada
        return borrada
    }

    private fun aplicarPeleDaMusica(comCapa: Boolean) {
        musicScrim.visibility = if (comCapa) View.VISIBLE else View.GONE

        val forte = getColor(if (comCapa) R.color.e4_night else R.color.e4_ink)
        val fraco = getColor(if (comCapa) R.color.e4_night else R.color.e4_soft)
        val apagado = getColor(if (comCapa) R.color.e4_night else R.color.e4_muted)

        musicBigTitle.setTextColor(forte)
        musicBigArtist.setTextColor(fraco)
        musicBigArtist.alpha = if (comCapa) 0.85f else 1f
        musicBigPos.setTextColor(fraco)
        musicBigDur.setTextColor(fraco)
        musicBigPos.alpha = if (comCapa) 0.8f else 1f
        musicBigDur.alpha = if (comCapa) 0.8f else 1f
        musicBigTag.setTextColor(apagado)
        musicBigTag.alpha = if (comCapa) 0.9f else 1f

    }

    private fun updateProgress() {
        val dur = music.duration
        val pos = music.position
        musicBigProgress.progress = if (dur > 0) ((pos * 1000) / dur).toInt() else 0
        musicBigPos.text = if (music.active) formatTime(pos) else ""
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
            spotify.installed && !spotify.alive -> acordarSpotify()
            else -> openMusicApp()
        }
    }

    /**
     * Acorda o Spotify (4.3): abre o app, espera ele subir e volta sozinho para esta tela.
     * O cartão mostra "Abrindo…" enquanto isso.
     */
    private fun acordarSpotify() {
        if (spotify.alive) {
            musicUi.open()
            return
        }
        onMusicChanged()
        spotify.wake { subiu ->
            music.refresh()
            onMusicChanged()
            if (!subiu) Toast.makeText(this, "O Spotify não abriu. Tente pela gaveta de apps.", Toast.LENGTH_SHORT).show()
        }
    }


    /**
     * 3.9: sem música, abre o Bluetooth (para conectar o celular); com outro app tocando, abre esse app.
     */
    private fun openMusicApp() {
        val pkg = music.controller?.packageName?.takeIf { it != "com.android.bluetooth" }
        val intent = pkg?.let { packageManager.getLaunchIntentForPackage(it) }
        if (intent != null) startSafely(intent, "o player")
        else startSafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "o Bluetooth")
    }

    // ------------------------------------------------------------------ alarmes

    private fun openAlarms() = startActivity(Intent(this, AlarmsActivity::class.java))

    private fun updateAlarmTexts() {
        val next = AlarmStore.next(this)
        val all = AlarmStore.all(this)
        homeAlarm = next?.first ?: all.firstOrNull()

        // Cartão Casa: "06:30  amanhã (qui)" ou um traço quando não há alarme
        casaAlarmHome.text = next?.first?.timeText() ?: "—"
        casaAlarmSub.text = next?.let { (_, quando) -> quandoTexto(quando) } ?: "Sem alarme"
        casaAlarmHome.alpha = if (next != null) 1f else 0.6f
        nightAlarm.text = next?.first?.timeText() ?: ""
        nightAlarm.visibility = if (next != null) View.VISIBLE else View.GONE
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
        // Chuva chegando: resumo em vermelho e negrito (sem som)
        weatherSummary.setTextColor(getColor(if (data.alert) corAcao() else corTexto(2)))
        weatherSummary.setTypeface(null, android.graphics.Typeface.BOLD)
        // 4.4.5: no lugar dos três dias, a máxima e a mínima de hoje
        val hoje = data.days.firstOrNull()
        weatherMinMax.text = if (hoje != null) "máx ${hoje.max}°\nmín ${hoje.min}°" else ""
        // 4.2.1: o texto saiu da tela; a chuva chegando (até 2 h) vira uma gotinha vermelha ao lado da temperatura
        weatherDrop.visibility = if (data.alert) View.VISIBLE else View.GONE
        weatherScene.scene = data.scene
        climaAtual = data
        val idade = (System.currentTimeMillis() - lastWeatherFetch) / 60_000L
        if (::climaUi.isInitialized) climaUi.setDados(data, idade.coerceAtLeast(0))
    }

    // ------------------------------------------------------------------ tema dia / escuro (4.4)

    /**
     * Das 18h às 08h a tela inicial inteira escurece. É diferente da **tela noturna**
     * (só o relógio, à meia-noite): aqui é a mesma tela, com o claro e o escuro trocados.
     */
    private fun isDarkHours(): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return h >= DARK_START_HOUR || h < NIGHT_END_HOUR
    }

    /**
     * Janela em que o Spotify pode dormir: 02h às 09h. Não anda junto com o tema escuro de
     * propósito — às 18h ou à meia-noite ele ainda é usado, e largá-lo ali seria o pior
     * momento possível.
     */
    private fun isSpotifyRestHours(): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return h >= SPOTIFY_REST_START && h < SPOTIFY_REST_END
    }

    private fun corTexto(nivel: Int): Int {
        val escuro = temaEscuro == true
        return when (nivel) {
            1 -> if (escuro) R.color.e4_ink_dark else R.color.e4_ink
            2 -> if (escuro) R.color.e4_soft_dark else R.color.e4_soft
            else -> if (escuro) R.color.e4_muted_dark else R.color.e4_muted
        }
    }

    /** Texto sobre a cena do clima: sempre claro na cena escura, tinta na clara. */

    /**
     * Pinta a tela inicial de claro ou de escuro. Em vez de uma lista de views, cada peça
     * do XML carrega uma etiqueta dizendo o seu papel ("cartao", "t1".."t3", "ic", "linha",
     * "circ"), e aqui a árvore é percorrida uma vez só aplicando a cor de cada papel.
     * Assim mexer no layout não obriga a mexer aqui.
     */
    private fun aplicarTema(escuro: Boolean) {
        if (temaEscuro == escuro) return
        temaEscuro = escuro

        dayRoot.setBackgroundColor(getColor(if (escuro) R.color.e4_paper_dark else R.color.e4_paper))
        val forte = getColor(corTexto(1))
        val media = getColor(corTexto(2))
        val fraca = getColor(corTexto(3))
        val acao = getColor(corAcao())
        val tintaIcone = android.content.res.ColorStateList.valueOf(forte)
        val tintaIcone2 = android.content.res.ColorStateList.valueOf(fraca)

        fun percorrer(v: View) {
            when (v.tag) {
                "cartao" -> v.setBackgroundResource(if (escuro) R.drawable.e4_card_dark else R.drawable.e4_card)
                "circ" -> v.setBackgroundResource(if (escuro) R.drawable.e4_circle_outline_dark else R.drawable.e4_circle_outline)
                "linha" -> v.setBackgroundResource(if (escuro) R.drawable.e4_rule_dark else R.drawable.e4_rule)
                "folha" -> v.setBackgroundResource(if (escuro) R.drawable.e4_sheet_dark else R.drawable.e4_sheet)
                "alerta" -> v.setBackgroundResource(if (escuro) R.drawable.e4_card_alerta_dark else R.drawable.e4_card_alerta)
                "veu" -> v.setBackgroundColor(getColor(if (escuro) R.color.scrim_dark else R.color.scrim))
                "fundo" -> v.setBackgroundColor(getColor(if (escuro) R.color.e4_paper_dark else R.color.e4_paper))
                "vidro" -> v.setBackgroundResource(if (escuro) R.drawable.e4_glass_dark else R.drawable.e4_glass)
                "vidroredondo" -> v.setBackgroundResource(if (escuro) R.drawable.e4_glass_round_dark else R.drawable.e4_glass_round)
                "cartaopanel" -> v.setBackgroundResource(if (escuro) R.drawable.bg_panel_dark else R.drawable.bg_panel)
                "btnround" -> {
                    v.setBackgroundResource(if (escuro) R.drawable.bg_round_btn_dark else R.drawable.bg_round_btn)
                    if (v is ImageView) v.imageTintList = tintaIcone
                }
                "preset", "preset_vermelho" ->
                    v.setBackgroundResource(if (escuro) R.drawable.e4_pill_outline_dark else R.drawable.e4_pill_outline)
                "barra" -> if (v is ProgressBar) {
                    v.progressDrawable = getDrawable(if (escuro) R.drawable.e4_progress_dark else R.drawable.e4_progress)
                    v.max = 1000
                }
            }
            when {
                v is TextView && v.tag == "t1" -> v.setTextColor(forte)
                v is TextView && v.tag == "t2" -> v.setTextColor(media)
                v is TextView && v.tag == "t3" -> v.setTextColor(fraca)
                v is ImageView && v.tag == "ic" -> v.imageTintList = tintaIcone
                v is TextView && v.tag == "ti" -> {
                    v.setTextColor(forte)
                    v.compoundDrawableTintList = tintaIcone
                }
                v is TextView && v.tag == "preset" -> {
                    v.setTextColor(forte)
                    v.compoundDrawableTintList = tintaIcone
                }
                v is TextView && v.tag == "preset_vermelho" -> v.setTextColor(acao)
                v is TextView && v.tag == "vermelho" -> v.setTextColor(acao)
                v is ImageView && v.tag == "ic" -> v.imageTintList = tintaIcone
                v is ImageView && v.tag == "ic2" -> v.imageTintList = tintaIcone2
                v is ImageView && v.tag == "circ" -> v.imageTintList = tintaIcone
            }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) percorrer(v.getChildAt(i))
        }
        // 4.4.2: a escala vale para a tela inicial e para os painéis (Casa, Deck, foco),
        // que antes ficavam com a paleta antiga e por isso tinham outra cor de fonte.
        percorrer(findViewById(R.id.root))

        // Card da hora fiel à arte: verde com texto creme no dia; cartão escuro normal à noite.
        findViewById<View>(R.id.clockCard)?.let { card ->
            val btnLua = findViewById<android.widget.ImageButton>(R.id.btnScreen)
            if (escuro) {
                card.setBackgroundResource(R.drawable.e4_card_dark)
                clockTime.setTextColor(forte)
                clockDate.setTextColor(fraca)
                spotifyLine.setTextColor(media)
                spotifyLine.compoundDrawableTintList = tintaIcone
                btnLua.setBackgroundResource(R.drawable.e4_circle_outline_dark)
                btnLua.imageTintList = tintaIcone
            } else {
                card.setBackgroundResource(R.drawable.e4_card_hero)
                val cremeForte = getColor(R.color.e4_hero_ink)
                val cremeFraco = getColor(R.color.e4_hero_sub)
                val tintaCreme = android.content.res.ColorStateList.valueOf(cremeForte)
                clockTime.setTextColor(cremeForte)
                clockDate.setTextColor(cremeFraco)
                spotifyLine.setTextColor(cremeFraco)
                spotifyLine.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(cremeFraco)
                btnLua.setBackgroundResource(R.drawable.e4_circle_outline_cream)
                btnLua.imageTintList = tintaCreme
            }
        }

        weatherScene.dark = escuro
        climaAtual?.let { showWeather(it) }
        onMusicChanged()
        // os botões que mudam de cor por estado (ar ligado, alarme ativo) se repintam aqui
        if (::casaUi.isInitialized) casaUi.render()
        // Deck: repinta os blocos dinâmicos na troca de tema (o estático já foi pelo percorrer)
        if (::deckUi.isInitialized && deckUi.isOpen) deckUi.render()
        // Ar: repinta botões/slider/tiles conforme o tema
        if (::acUi.isInitialized && acUi.isOpen) acUi.repintar()
    }

    /** O vermelho da ação e do alerta. No escuro ele clareia para aguentar o fundo preto. */
    private fun corAcao() = if (temaEscuro == true) R.color.e4_red_dark else R.color.e4_red_text

    private fun corVerde() = if (temaEscuro == true) R.color.e4_green_dark else R.color.e4_green

    /** As três linhas de previsão ao lado da temperatura. */

    /** "hoje", "amanhã (qui)" ou o dia da semana, a partir do horário do alarme. */
    private fun quandoTexto(quando: Long): String {
        val agora = Calendar.getInstance()
        val alvo = Calendar.getInstance().apply { timeInMillis = quando }
        val dias = alvo.get(Calendar.DAY_OF_YEAR) - agora.get(Calendar.DAY_OF_YEAR)
        val semana = java.text.SimpleDateFormat("EEE", java.util.Locale("pt", "BR")).format(alvo.time)
        return when {
            dias == 0 -> "hoje"
            dias == 1 || dias == -364 -> "amanhã ($semana)"
            else -> semana
        }
    }

    private fun dp(): Float = resources.displayMetrics.density

    // ------------------------------------------------------------------ utilidades

    private fun sizeIcon(view: TextView, sizeDp: Int) {
        val px = (sizeDp * dp()).toInt()
        val d = view.compoundDrawablesRelative
        d[0]?.setBounds(0, 0, px, px)
        view.setCompoundDrawablesRelative(d[0], d[1], d[2], d[3])
    }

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

        /** 4.4: a tela escurece às 18h e clareia junto com o fim da tela noturna, às 08h. */
        private const val DARK_START_HOUR = 18

        /** O Spotify pode dormir das 02h às 09h — fora disso ele fica de pé. */
        private const val SPOTIFY_REST_START = 2
        private const val SPOTIFY_REST_END = 9

        /** O aviso do GitHub some do início depois disto (4.2). */
        private const val AVISO_MS = 3 * 60_000L
        /** De madrugada, a tela acordada volta ao modo noturno depois disto sem toques. */
        private const val PEEK_MS = 20_000L
        /** De quanto em quanto tempo o Echo pergunta o estado ao ar. */
        private const val AC_REFRESH_MS = 15_000L
        /** PC Deck: com o Deck/foco na tela e só com a tela inicial. */
        private const val PC_FAST_MS = 3_000L
        private const val PC_SLOW_MS = 15_000L
        /** Distância do deslize para cima que abre os apps. */
        private const val SWIPE_DP = 60
        /** Distância do deslize para o lado que abre/fecha o Deck do PC. */
        private const val SIDE_SWIPE_DP = 80
        private const val WEATHER_INTERVAL_MS = 30 * 60_000L
        private const val NIGHT_SYSTEM_BRIGHTNESS = 10
        /** Brilho mínimo do automático (quarto escuro, fora do modo noturno). */
        private const val MIN_AUTO_BRIGHTNESS = 0.08f
    }
}
