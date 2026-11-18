package com.joao.echolauncher

import android.app.Activity
import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast

/**
 * Modo Casa (3.1): o atalho "Casa" da barra de cima e o cartão com ar e música.
 * 4.3: a lâmpada saiu do projeto.
 * Botões dentro de um bloco agem na hora; tocar no resto do bloco abre o cartão completo,
 * e o "X" desse cartão volta para cá.
 */
class CasaUi(
    private val activity: Activity,
    private val acUi: AcUi,
    private val musicUi: MusicUi,
    private val music: MusicWatcher,
    private val openMusicApp: () -> Unit,
    private val screenOff: () -> Unit,
) {
    private val ac get() = acUi.ac

    // Atalho da barra de cima
    private val chip: View = activity.findViewById(R.id.casaChip)
    private val pillAc: TextView = activity.findViewById(R.id.casaPillAc)
    private val pillMusic: TextView = activity.findViewById(R.id.casaPillMusic)

    // 4.3.1: o cartão da tela inicial ficou largo e ganhou os botões do ar
    private val roomHome: TextView = activity.findViewById(R.id.casaRoomHome)
    private val acSubHome: TextView = activity.findViewById(R.id.casaAcSubHome)
    private val powerHome: ImageButton = activity.findViewById(R.id.casaHomePower)

    // Cartão
    private val panel: View = activity.findViewById(R.id.casaPanel)
    private val title: TextView = activity.findViewById(R.id.casaTitle)
    private val acBlock: View = activity.findViewById(R.id.casaAc)
    private val acIcon: ImageView = activity.findViewById(R.id.casaAcIcon)
    private val acPower: ImageButton = activity.findViewById(R.id.casaAcPower)
    private val acTemp: TextView = activity.findViewById(R.id.casaAcTemp)
    private val acSub: TextView = activity.findViewById(R.id.casaAcSub)
    private val musicArt: ImageView = activity.findViewById(R.id.casaMusicArt)
    private val musicTitle: TextView = activity.findViewById(R.id.casaMusicTitle)
    private val musicArtist: TextView = activity.findViewById(R.id.casaMusicArtist)
    private val musicPlay: ImageButton = activity.findViewById(R.id.casaMusicPlay)

    private val cyan = activity.getColor(R.color.ac)
    private val muted = activity.getColor(R.color.text_muted)
    private val primary = activity.getColor(R.color.text_primary)
    private val dark = activity.getColor(R.color.bg)
    private val density = activity.resources.displayMetrics.density

    val isOpen: Boolean get() = panel.visibility == View.VISIBLE

    init {
        chip.setOnClickListener { open() }

        // 4.3.1: −, + e liga/desliga direto na tela inicial, sem abrir o painel
        powerHome.setOnClickListener { if (ac.configured) acUi.togglePower() else notConfigured() }
        activity.findViewById<View>(R.id.casaHomeMinus).setOnClickListener {
            if (ac.configured) ac.setTarget(ac.state.target - 1) else notConfigured()
        }
        activity.findViewById<View>(R.id.casaHomePlus).setOnClickListener {
            if (ac.configured) ac.setTarget(ac.state.target + 1) else notConfigured()
        }

        panel.setOnClickListener { close() }
        activity.findViewById<View>(R.id.casaClose).setOnClickListener { close() }

        // Ar: botões agem na hora; o resto do bloco abre o painel completo
        acBlock.setOnClickListener { openAcPanel() }
        acPower.setOnClickListener { if (ac.configured) acUi.togglePower() else notConfigured() }
        activity.findViewById<View>(R.id.casaAcMinus).setOnClickListener {
            if (ac.configured) ac.setTarget(ac.state.target - 1) else notConfigured()
        }
        activity.findViewById<View>(R.id.casaAcPlus).setOnClickListener {
            if (ac.configured) ac.setTarget(ac.state.target + 1) else notConfigured()
        }

        // Música
        activity.findViewById<View>(R.id.casaMusic).setOnClickListener { openMusicPanel() }
        musicPlay.setOnClickListener { if (!music.active) openMusicApp() else music.playPause() }
        activity.findViewById<View>(R.id.casaMusicPrev).setOnClickListener { music.previous() }
        activity.findViewById<View>(R.id.casaMusicNext).setOnClickListener { music.next() }
        activity.findViewById<View>(R.id.casaPlayEcho).setOnClickListener { }
        activity.findViewById<View>(R.id.casaPlayPhone).setOnClickListener {
            Toast.makeText(activity, "Tocar no celular chega com o app do S24", Toast.LENGTH_SHORT).show()
        }

        // Cenas
        activity.findViewById<View>(R.id.casaSceneSleep).setOnClickListener { sceneSleep() }
        activity.findViewById<View>(R.id.casaSceneOff).setOnClickListener { sceneAllOff() }

        // Ícones dos textos no tamanho certo (o XML usa o tamanho cheio do desenho)
        sizeIcon(pillAc, 14)
        sizeIcon(pillMusic, 14)
        sizeIcon(activity.findViewById(R.id.casaSceneSleep), 18)
        sizeIcon(activity.findViewById(R.id.casaSceneOff), 18)

        render()
    }

    fun open() {
        panel.visibility = View.VISIBLE
        ac.refresh()
        render()
    }

    fun close() {
        panel.visibility = View.GONE
    }

    private fun openAcPanel() {
        if (!ac.configured) {
            notConfigured()
            return
        }
        close()
        acUi.onBack = { open() }
        acUi.open()
    }

    private fun openMusicPanel() {
        if (!music.active) {
            openMusicApp()
            return
        }
        close()
        musicUi.onBack = { open() }
        musicUi.open()
    }

    /** Dormir: ar no modo dormir (se estiver ligado), pausa a música e apaga a tela. */
    fun sceneSleep() {
        if (ac.configured && ac.state.on && !ac.state.sleep) ac.setSleep(true)
        if (music.isPlaying) music.playPause()
        close()
        screenOff()
    }

    /** Modo noturno pelo celular (toque longo no widget Casa): só apaga a tela. */
    fun nightNow() {
        close()
        screenOff()
    }

    /** Desligar tudo: desliga o ar e pausa a música. */
    fun sceneAllOff() {
        if (ac.configured && ac.state.on) ac.setPower(false)
        if (music.isPlaying) music.playPause()
        Toast.makeText(activity, "Ar desligado e música pausada", Toast.LENGTH_SHORT).show()
    }

    private fun notConfigured() {
        Toast.makeText(activity, "Ar não configurado: falta o devices.json (veja o README)", Toast.LENGTH_LONG).show()
    }

    /** Atualiza o atalho e o cartão. Chamado quando muda o ar ou a música. */
    fun render() {
        val s = ac.state
        val link = ac.link

        // 4.3.1: o cartão largo mostra a temperatura em letra grande e o resto numa linha ao lado
        val acText = when {
            link == AirConditioner.Link.NOT_CONFIGURED -> "—"
            link == AirConditioner.Link.OFFLINE && ac.lastUpdate == 0L -> "—"
            link == AirConditioner.Link.UNKNOWN -> "Ar"
            s.on -> "${s.target}°"
            else -> "Off"
        }
        pillAc.text = acText
        pillAc.setTextColor(activity.getColor(if (s.on) R.color.e4_ink else R.color.e4_muted))

        val desligaAs = if (s.on) AcOffTimer.label(activity) else ""
        acSubHome.text = when {
            link == AirConditioner.Link.NOT_CONFIGURED -> "Toque para configurar o ar"
            link == AirConditioner.Link.OFFLINE && ac.lastUpdate == 0L -> "Sem conexão com o ar"
            !s.on -> "Ar desligado"
            desligaAs.isNotBlank() -> "${s.modeLabel()} · ${s.fanLabel()}\nDesliga sozinho às $desligaAs"
            else -> "${s.modeLabel()} · ventilador ${s.fanLabel().lowercase()}"
        }

        roomHome.text = if (s.room != null) "${s.room} °C no quarto" else "no quarto"
        powerHome.setBackgroundResource(if (s.on) R.drawable.e4_circle_red else R.drawable.e4_circle_dark)
        powerHome.alpha = if (ac.configured) 1f else 0.45f

        // Música: tocando (em vermelho) ou parada
        pillMusic.text = when {
            music.isPlaying && music.fromPhone -> "do celular"
            music.isPlaying -> "tocando"
            else -> "parada"
        }
        pillMusic.setTextColor(activity.getColor(if (music.isPlaying) R.color.e4_red_text else R.color.e4_muted))

        // Cartão: título com a temperatura do quarto
        title.text = if (s.room != null) "Casa  ·  Quarto ${s.room} °C" else "Casa"

        // Cartão: bloco do ar
        acBlock.setBackgroundResource(if (s.on) R.drawable.bg_casa_ac_on else R.drawable.bg_casa_ac)
        acIcon.imageTintList = ColorStateList.valueOf(if (s.on) cyan else muted)
        acPower.setBackgroundResource(if (s.on) R.drawable.bg_power_on else R.drawable.bg_power_off)
        acPower.imageTintList = ColorStateList.valueOf(if (s.on) dark else muted)
        acTemp.text = "${s.target}°"
        acTemp.setTextColor(if (s.on) primary else 0xFF8A8E95.toInt())
        acSub.text = when (link) {
            AirConditioner.Link.NOT_CONFIGURED -> "Não configurado"
            AirConditioner.Link.SENDING -> "Enviando…"
            AirConditioner.Link.OFFLINE -> "Sem resposta do ar"
            AirConditioner.Link.UNKNOWN -> "Conectando…"
            AirConditioner.Link.OK -> if (s.on) "${s.modeLabel()} · ventilação ${s.fanLabel().lowercase()}" else "Desligado"
        }

        renderMusic()
    }

    private fun renderMusic() {
        val active = music.active
        musicTitle.text = if (!active) "Nada tocando" else music.title ?: "Sem título"
        musicArtist.text = if (!active) "Conecte o celular pelo Bluetooth" else if (music.fromPhone) "${music.artist ?: ""} · do celular" else music.artist ?: ""
        val art = music.art
        if (art != null) {
            musicArt.setImageBitmap(art)
            musicArt.imageTintList = null
            musicArt.scaleType = ImageView.ScaleType.CENTER_CROP
            musicArt.clipToOutline = true
        } else {
            musicArt.setImageResource(R.drawable.ic_music)
            musicArt.imageTintList = ColorStateList.valueOf(activity.getColor(R.color.music_sec))
            musicArt.scaleType = ImageView.ScaleType.CENTER
        }
        musicPlay.setImageResource(if (music.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        if (music.fromPhone) {
            musicArt.setImageResource(R.drawable.ic_music_tile)
            musicArt.imageTintList = null
        }
    }

    private fun sizeIcon(view: TextView, dp: Int) {
        val px = (dp * density).toInt()
        val d = view.compoundDrawablesRelative
        d[0]?.setBounds(0, 0, px, px)
        view.setCompoundDrawablesRelative(d[0], d[1], d[2], d[3])
    }
}
