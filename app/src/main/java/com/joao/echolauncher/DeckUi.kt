package com.joao.echolauncher

import android.app.Activity
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * 4.0 · Deck do PC (página ao lado da tela inicial) e tela de foco do estudo.
 * Os dados vêm do [PcDeck]; os toques viram ações no PC.
 */
class DeckUi(
    private val activity: Activity,
    private val pc: PcDeck,
    private val music: MusicWatcher,
    private val onClose: () -> Unit,
) {
    private val density = activity.resources.displayMetrics.density

    private fun dp(v: Int) = (v * density).toInt()

    val page: View = activity.findViewById(R.id.deckPage)
    private val dot: View = activity.findViewById(R.id.deckDot)
    private val statusText: TextView = activity.findViewById(R.id.deckStatus)
    private val tabs: LinearLayout = activity.findViewById(R.id.deckTabs)
    private val grid: LinearLayout = activity.findViewById(R.id.deckGrid)
    private val pair: View = activity.findViewById(R.id.deckPair)
    private val pairCode: TextView = activity.findViewById(R.id.deckPairCode)
    private val pairMsg: TextView = activity.findViewById(R.id.deckPairMsg)
    private val keypad: LinearLayout = activity.findViewById(R.id.deckKeypad)
    private val msgBox: View = activity.findViewById(R.id.deckMsgBox)
    private val msgTitle: TextView = activity.findViewById(R.id.deckMsgTitle)
    private val msgText: TextView = activity.findViewById(R.id.deckMsgText)
    private val cpu: TextView = activity.findViewById(R.id.deckCpu)
    private val ram: TextView = activity.findViewById(R.id.deckRam)
    private val musicText: TextView = activity.findViewById(R.id.deckMusic)
    private val musicPlay: ImageButton = activity.findViewById(R.id.deckPlay)

    // foco
    val focoPage: View = activity.findViewById(R.id.focoPage)
    private val focoRing: TimerRingView = activity.findViewById(R.id.focoRing)
    private val focoRingLabel: TextView = activity.findViewById(R.id.focoRingLabel)
    private val focoTime: TextView = activity.findViewById(R.id.focoTime)
    private val focoOf: TextView = activity.findViewById(R.id.focoOf)
    private val focoLabel: TextView = activity.findViewById(R.id.focoLabel)
    private val focoTitle: TextView = activity.findViewById(R.id.focoTitle)
    private val focoSub: TextView = activity.findViewById(R.id.focoSub)
    private val focoPause: TextView = activity.findViewById(R.id.focoPause)
    private val focoMore: TextView = activity.findViewById(R.id.focoMore)
    private val focoDone: TextView = activity.findViewById(R.id.focoDone)
    private val focoDnd: TextView = activity.findViewById(R.id.focoDnd)
    private val focoMusic: TextView = activity.findViewById(R.id.focoMusic)

    private var aba = "estudo"
    private var codigo = ""

    // 4.1 · cena rodando (cartão por cima do Deck)
    private val cenaBox: View
    private val cenaIconBg: View
    private val cenaIcon: ImageView
    private val cenaLabel: TextView
    private val cenaTitle: TextView
    private val cenaSteps: LinearLayout
    private val cenaUndo: TextView
    private val cenaGo: TextView
    private val cenaNote: TextView

    /** A cena que o usuário tocou (mostra o cartão logo, antes do PC responder). */
    private var cenaTocada: PcAcao? = null
    private var cenaTocadaEm = 0L

    /** Rodada de cena que o usuário fechou; a que está no cartão; a que existia antes do toque. */
    private var cenaFechada = ""
    private var cenaRunAtivo = ""
    private var cenaRunAntes = ""
    private var cenaIgnorarNova = false
    private var cenaFechando = ""
    private val fecharCena = Runnable { fecharCartaoCena() }
    var onIrParaFoco: () -> Unit = {}

    /** Início do foco que o usuário fechou na tela (não reabre sozinho até outro foco começar). */
    private var focoFechado = -1L
    private var ultimoFoco: PcFoco? = null

    val isOpen get() = page.visibility == View.VISIBLE
    val focoAberto get() = focoPage.visibility == View.VISIBLE

    init {
        activity.findViewById<View>(R.id.deckBack).setOnClickListener { onClose() }
        activity.findViewById<View>(R.id.deckDots).setOnClickListener { onClose() }
        activity.findViewById<View>(R.id.deckMsgRetry).setOnClickListener { pc.procurarDeNovo() }
        musicPlay.setOnClickListener { music.playPause() }
        montarTeclado()

        activity.findViewById<View>(R.id.focoClose).setOnClickListener {
            focoFechado = ultimoFoco?.inicio ?: 0L
            focoPage.visibility = View.GONE
        }
        focoPause.setOnClickListener { pedirFoco("pausar") }
        focoMore.setOnClickListener { pedirFoco("mais5") }
        focoDone.setOnClickListener { pedirFoco("concluir") }
        listOf(focoPause, focoMore, focoDone).forEach { tamanhoIcone(it, 24) }
        listOf(focoDnd, focoMusic, cpu, ram, musicText).forEach { tamanhoIcone(it, 18) }

        // cartão da cena (montado aqui; fica por cima do Deck)
        cenaIconBg = View(activity)
        cenaIcon = ImageView(activity)
        cenaLabel = texto(12f, R.color.e4_red_text).apply { letterSpacing = 0.12f }
        cenaTitle = texto(23f, R.color.e4_ink)
        cenaSteps = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        cenaUndo = botao("Desfazer", R.drawable.e4_undo, false)
        cenaGo = botao("Fechar", 0, true)
        cenaNote = texto(13f, R.color.e4_muted).apply { setTypeface(typeface, android.graphics.Typeface.BOLD) }
        cenaBox = montarCartaoCena()
        (page as ViewGroup).addView(
            cenaBox,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    // ------------------------------------------------------------------ Deck

    fun render() {
        val e = pc.estado
        val st = pc.status
        dot.setBackgroundResource(if (st == PcDeck.Status.OK) R.drawable.e4_dot_green else R.drawable.e4_dot_gray)
        statusText.text =
            when (st) {
                PcDeck.Status.OK -> "ligado"
                PcDeck.Status.BUSCANDO -> "procurando…"
                PcDeck.Status.NAO_ACHOU -> "não encontrado"
                PcDeck.Status.PAREAR -> "falta parear"
                PcDeck.Status.DESLIGADO -> "desligado"
            }
        statusText.setTextColor(activity.getColor(if (st == PcDeck.Status.OK) R.color.e4_green else R.color.e4_muted))

        grid.visibility = if (st == PcDeck.Status.OK && e != null) View.VISIBLE else View.GONE
        pair.visibility = if (st == PcDeck.Status.PAREAR) View.VISIBLE else View.GONE
        msgBox.visibility =
            if (st == PcDeck.Status.BUSCANDO ||
                st == PcDeck.Status.NAO_ACHOU ||
                st == PcDeck.Status.DESLIGADO ||
                (st == PcDeck.Status.OK && e == null)
            ) {
                View.VISIBLE
            } else {
                View.GONE
            }
        when (st) {
            PcDeck.Status.BUSCANDO -> mensagem("Procurando o PC…", "Procurando na rede de casa o PC com o PC Deck ligado.", false)
            PcDeck.Status.NAO_ACHOU ->
                mensagem(
                    "Não achei o PC",
                    "O PC precisa estar ligado, no mesmo Wi-Fi e com o PC Deck instalado.",
                    true,
                )
            PcDeck.Status.DESLIGADO -> mensagem("PC desligado", "Quando o PC ligar, o Deck volta sozinho.", true)
            PcDeck.Status.OK -> if (e == null) mensagem("Conectando…", "", false)
            PcDeck.Status.PAREAR -> {}
        }

        cpu.text = "CPU ${e?.temp?.let { "$it°" } ?: "—"}"
        ram.text = "RAM ${e?.ram?.let { "$it%" } ?: "—"}"
        renderMusic()
        if (st == PcDeck.Status.OK && e != null) {
            montarAbas(e)
            when (aba) {
                "cenas" -> gradeCenas(e)
                "janelas" -> gradeJanelas(e)
                else -> montarGrade(e)
            }
        }
        renderCena()
    }

    fun renderMusic() {
        musicText.text = if (music.active) (music.title ?: "Sem título") else "Nada tocando"
        musicPlay.setImageResource(if (music.isPlaying) R.drawable.e4_pause else R.drawable.e4_playt)
    }

    private fun mensagem(
        titulo: String,
        texto: String,
        botao: Boolean,
    ) {
        msgTitle.text = titulo
        msgText.text = texto
        msgText.visibility = if (texto.isEmpty()) View.GONE else View.VISIBLE
        activity.findViewById<View>(R.id.deckMsgRetry).visibility = if (botao) View.VISIBLE else View.GONE
    }

    private fun montarAbas(e: PcEstado) {
        val abas = e.acoes.map { it.aba }.distinct()
        if (aba !in abas && abas.isNotEmpty()) aba = abas.first()
        tabs.removeAllViews()
        abas.forEach { a ->
            val on = a == aba
            tabs.addView(
                TextView(activity).apply {
                    text = NOMES_ABAS[a] ?: a.replaceFirstChar { it.uppercase() }
                    textSize = 15f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(dp(15), 0, dp(15), 0)
                    setTextColor(activity.getColor(if (on) R.color.e4_night else R.color.e4_ink))
                    if (on) setBackgroundResource(R.drawable.e4_pill_dark)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setOnClickListener {
                        aba = a
                        render()
                    }
                },
            )
        }
    }

    private fun montarGrade(e: PcEstado) {
        val itens = e.acoes.filter { it.aba == aba }.take(8)
        grid.removeAllViews()
        for (linha in 0 until 2) {
            val row =
                LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams =
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                            if (linha == 1) topMargin = dp(12)
                        }
                }
            for (col in 0 until 4) {
                val a = itens.getOrNull(linha * 4 + col)
                val lp =
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (col > 0) marginStart = dp(12)
                    }
                row.addView(if (a != null) bloco(a) else View(activity), lp)
            }
            grid.addView(row)
        }
    }

    /** Um bloco: ícone em cima, título e texto pequeno embaixo. Vermelho = começar foco ou microfone mutado; escuro = ligado. */
    private fun bloco(a: PcAcao): View {
        val vermelho = a.id == "foco" || (a.id == "microfone" && a.ligado == true)
        val escuro = !vermelho && a.tipo == "alternar" && a.ligado == true
        val sub =
            when {
                a.id == "microfone" -> if (a.ligado == true) "mutado" else "funcionando"
                a.tipo == "alternar" -> if (a.ligado == true) "ligado" else "desligado"
                a.id == "foco" && pc.estado?.foco?.ativo == true -> "foco em andamento"
                else -> a.sub
            }
        val corTexto =
            activity.getColor(
                if (vermelho) {
                    android.R.color.white
                } else if (escuro) {
                    R.color.e4_night
                } else {
                    R.color.e4_ink
                },
            )
        val corSub =
            when {
                vermelho -> 0xFFFFE3DF.toInt()
                escuro -> 0xFFC9CCD1.toInt()
                else -> activity.getColor(R.color.e4_muted)
            }
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(
                if (vermelho) {
                    R.drawable.e4_tile_red
                } else if (escuro) {
                    R.drawable.e4_tile_dark
                } else {
                    R.drawable.e4_tile
                },
            )
            setPadding(dp(16), dp(16), dp(14), dp(14))
            isClickable = true
            isFocusable = true
            contentDescription = a.titulo
            addView(
                ImageView(activity).apply {
                    setImageResource(ICONES[a.icone] ?: R.drawable.e4_grid)
                    if (vermelho || escuro) imageTintList = ColorStateList.valueOf(corTexto)
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                },
            )
            addView(View(activity), LinearLayout.LayoutParams(1, 0, 1f))
            addView(
                TextView(activity).apply {
                    text = a.titulo
                    textSize = 17f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(corTexto)
                },
            )
            addView(
                TextView(activity).apply {
                    text = sub
                    textSize = 13f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(corSub)
                },
            )
            setOnClickListener {
                alpha = 0.6f
                pc.acao(a.id) { ok, erro ->
                    alpha = 1f
                    if (!ok) Toast.makeText(activity, erro ?: "Não deu certo", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** "Ir para o foco" no cartão da cena: mostra o foco mesmo se antes foi fechado. */
    fun abrirFoco() {
        focoFechado = -1L
    }

    // ------------------------------------------------------------------ 4.1 · Cenas

    private fun gradeCenas(e: PcEstado) {
        val cenas = e.acoes.filter { it.aba == "cenas" }.take(5)
        grid.removeAllViews()
        for (linha in 0 until 2) {
            val row =
                LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams =
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                            if (linha == 1) topMargin = dp(12)
                        }
                }
            for (col in 0 until 3) {
                val i = linha * 3 + col
                val lp =
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (col > 0) marginStart = dp(12)
                    }
                val a = cenas.getOrNull(i)
                row.addView(
                    when {
                        a != null -> blocoCena(a, i == 0)
                        i == cenas.size -> blocoNovaCena()
                        else -> View(activity)
                    },
                    lp,
                )
            }
            grid.addView(row)
        }
    }

    /** Cena: ícone e nome em cima, o que ela faz em chips embaixo. A primeira (Modo estudo) é vermelha. */
    private fun blocoCena(
        a: PcAcao,
        vermelho: Boolean,
    ): View {
        val corTexto = activity.getColor(if (vermelho) android.R.color.white else R.color.e4_ink)
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(if (vermelho) R.drawable.e4_tile_red else R.drawable.e4_tile)
            setPadding(dp(16), dp(14), dp(14), dp(14))
            isClickable = true
            isFocusable = true
            contentDescription = a.titulo
            addView(
                LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(
                        ImageView(activity).apply {
                            setImageResource(ICONES[a.icone] ?: R.drawable.e4_cena)
                            if (vermelho) imageTintList = ColorStateList.valueOf(corTexto)
                            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
                        },
                    )
                    addView(
                        TextView(activity).apply {
                            text = a.titulo
                            textSize = 18f
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setTypeface(typeface, android.graphics.Typeface.BOLD)
                            setTextColor(corTexto)
                            setPadding(dp(10), 0, 0, 0)
                        },
                    )
                },
            )
            addView(View(activity), LinearLayout.LayoutParams(1, 0, 1f))
            val chips = FlowRow(activity, dp(5))
            a.passos.take(5).forEach { p ->
                chips.addView(
                    TextView(activity).apply {
                        text = p
                        textSize = 12f
                        maxLines = 1
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setTextColor(if (vermelho) 0xFFFFFFFF.toInt() else activity.getColor(R.color.e4_soft))
                        setBackgroundResource(if (vermelho) R.drawable.e4_chip_on else R.drawable.e4_chipbg)
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(9), 0, dp(9), 0)
                        setHeight(dp(24))
                    },
                )
            }
            addView(chips, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setOnClickListener { tocarCena(a) }
        }
    }

    private fun blocoNovaCena(): View =
        LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.e4_tile_dashed)
            isClickable = true
            addView(
                ImageView(activity).apply {
                    setImageResource(R.drawable.e4_plus)
                    layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
                },
            )
            addView(
                texto(16f, R.color.e4_muted).apply {
                    text = "Nova cena"
                    gravity = Gravity.CENTER
                    setPadding(0, dp(6), 0, 0)
                },
            )
            addView(
                texto(12f, R.color.e4_muted).apply {
                    text = "montada no PC (lista de ações)"
                    gravity = Gravity.CENTER
                },
            )
            setOnClickListener {
                Toast.makeText(activity, "No PC: acrescente a cena em ~/.config/pc-deck/acoes.json", Toast.LENGTH_LONG).show()
            }
        }

    private fun tocarCena(a: PcAcao) {
        // a música toca no Echo (vinda do celular): o próprio Echo pausa
        if (a.musica == "pausar" && music.isPlaying) music.playPause()
        cenaTocada = a
        cenaTocadaEm = System.currentTimeMillis()
        cenaRunAntes = pc.estado?.cena?.run ?: ""
        cenaIgnorarNova = false
        page.removeCallbacks(fecharCena)
        renderCena()
        pc.acao(a.id) { ok, erro ->
            if (!ok) {
                cenaTocada = null
                renderCena()
                Toast.makeText(activity, erro ?: "Não deu certo", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun montarCartaoCena(): View {
        val fundo =
            FrameLayout(activity).apply {
                setBackgroundColor(0x47121417)
                isClickable = true
                visibility = View.GONE
            }
        val cartao =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.e4_sheet)
                setPadding(dp(24), dp(20), dp(24), dp(18))
                elevation = dp(8).toFloat()
            }
        val topo =
            LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
        val bola = FrameLayout(activity)
        cenaIconBg.setBackgroundResource(R.drawable.e4_circle_red)
        bola.addView(cenaIconBg, FrameLayout.LayoutParams(dp(48), dp(48)))
        cenaIcon.imageTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
        bola.addView(cenaIcon, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
        topo.addView(bola, LinearLayout.LayoutParams(dp(48), dp(48)))
        val txt =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
                addView(cenaLabel)
                addView(cenaTitle)
            }
        topo.addView(txt)
        cartao.addView(topo)
        cartao.addView(
            cenaSteps,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            },
        )
        val botoes = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        botoes.addView(cenaUndo, LinearLayout.LayoutParams(0, dp(52), 1f))
        botoes.addView(cenaGo, LinearLayout.LayoutParams(0, dp(52), 1.4f).apply { marginStart = dp(10) })
        cartao.addView(
            botoes,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
            },
        )
        cartao.addView(
            cenaNote,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            },
        )
        fundo.addView(cartao, FrameLayout.LayoutParams(dp(540), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        cenaUndo.setOnClickListener {
            cenaUndo.alpha = 0.5f
            pc.desfazerCena { ok, erro ->
                cenaUndo.alpha = 1f
                if (!ok) Toast.makeText(activity, erro ?: "Não deu certo", Toast.LENGTH_SHORT).show()
            }
        }
        cenaGo.setOnClickListener {
            val focoAtivo = pc.estado?.foco?.ativo == true
            fecharCartaoCena()
            if (focoAtivo) onIrParaFoco()
        }
        return fundo
    }

    private fun fecharCartaoCena() {
        page.removeCallbacks(fecharCena)
        if (cenaTocada != null && cenaRunAtivo == cenaRunAntes) cenaIgnorarNova = true
        cenaFechada = cenaRunAtivo
        cenaTocada = null
        cenaBox.visibility = View.GONE
    }

    /** Cartão da cena: aparece ao tocar e acompanha o PC passo a passo. */
    private fun renderCena() {
        var c = pc.estado?.cena?.takeIf { it.run != cenaFechada }
        // chegou a rodada que o toque começou
        if (c != null && cenaTocada != null && c.run != cenaRunAntes) {
            cenaTocada = null
            if (cenaIgnorarNova) {
                cenaFechada = c.run
                cenaIgnorarNova = false
                c = null
            } else {
                cenaRunAtivo = c.run
            }
        }
        // uma cena rodando que começou antes de abrir o Deck
        if (c != null && !c.terminou && cenaTocada == null) cenaRunAtivo = c.run
        val atual = c?.takeIf { it.run == cenaRunAtivo }
        val tocada = cenaTocada?.takeIf { System.currentTimeMillis() - cenaTocadaEm < 10_000 }
        if (!isOpen || (atual == null && tocada == null)) {
            cenaBox.visibility = View.GONE
            return
        }
        cenaBox.visibility = View.VISIBLE
        val passos = atual?.passos ?: tocada?.passos?.map { Triple(it, "espera", "") } ?: emptyList()
        val titulo = atual?.titulo ?: tocada?.titulo ?: ""
        val icone = atual?.icone ?: tocada?.icone ?: "cena"
        val terminou = atual?.terminou == true
        val desfeita = atual?.desfeita == true

        cenaIcon.setImageResource(ICONES[icone] ?: R.drawable.e4_cena)
        cenaTitle.text = titulo
        val feitos = passos.count { it.second == "ok" || it.second == "erro" }
        val erros = passos.count { it.second == "erro" }
        cenaLabel.text =
            when {
                desfeita -> "CENA DESFEITA"
                terminou && erros > 0 -> "CENA · $erros PASSO${if (erros > 1) "S" else ""} NÃO DEU"
                terminou -> "CENA PRONTA"
                else -> "CENA · $feitos DE ${passos.size}"
            }
        cenaSteps.removeAllViews()
        passos.forEach { (t, est, obs) ->
            val linha =
                LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                }
            linha.addView(
                ImageView(activity).apply {
                    when (est) {
                        "ok" -> setImageResource(R.drawable.e4_check)
                        "erro" -> setImageResource(R.drawable.e4_xc)
                        "agora" -> setBackgroundResource(R.drawable.e4_step_now)
                        else -> setBackgroundResource(R.drawable.e4_step_wait)
                    }
                },
                LinearLayout.LayoutParams(dp(24), dp(24)),
            )
            linha.addView(
                texto(16f, if (est == "espera") R.color.e4_muted else R.color.e4_ink).apply {
                    text = t
                    setPadding(dp(12), 0, 0, 0)
                },
            )
            val nota =
                when {
                    est == "agora" -> "agora"
                    obs.isNotBlank() -> obs
                    else -> ""
                }
            if (nota.isNotEmpty()) {
                linha.addView(
                    texto(13f, if (est == "erro" || est == "agora") R.color.e4_red_text else R.color.e4_muted).apply {
                        text = nota
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setPadding(dp(10), 0, 0, 0)
                    },
                )
            }
            cenaSteps.addView(linha)
        }
        cenaUndo.isEnabled = terminou && !desfeita
        cenaUndo.alpha = if (cenaUndo.isEnabled) 1f else 0.45f
        val focoAtivo = pc.estado?.foco?.ativo == true
        cenaGo.text = if (terminou && focoAtivo) "Ir para o foco" else "Fechar"
        cenaNote.text =
            if (terminou) {
                "Desfazer volta o Não perturbe e as janelas como estavam."
            } else {
                "Rodando no PC… dá para fechar este cartão, a cena continua."
            }
        // terminou sem erro: fecha sozinho depois de uns segundos
        if (terminou && erros == 0 && !desfeita && cenaFechando != cenaRunAtivo) {
            cenaFechando = cenaRunAtivo
            page.postDelayed(fecharCena, 6000)
        }
    }

    // ------------------------------------------------------------------ 4.1 · Janelas

    private fun gradeJanelas(e: PcEstado) {
        val itens = e.acoes.filter { it.aba == "janelas" }.take(6)
        grid.removeAllViews()
        val linhaToda =
            LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
        val painel =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.e4_tile)
                setPadding(dp(16), dp(14), dp(16), dp(12))
            }
        painel.addView(
            texto(12f, R.color.e4_muted).apply {
                text = "NA TELA AGORA"
                letterSpacing = 0.12f
            },
        )
        val desenho = MonitoresView(activity).apply { dados = e.janelas }
        painel.addView(desenho, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(6) })
        painel.addView(
            texto(13f, R.color.e4_soft).apply {
                text = if (e.janelas == null) "A ilha do PC ainda não mandou as janelas." else "Vale para a janela da frente (a vermelha)."
            },
        )
        linhaToda.addView(painel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.9f))

        val botoes = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        for (linha in 0 until 3) {
            val row =
                LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams =
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                            if (linha > 0) topMargin = dp(10)
                        }
                }
            for (col in 0 until 2) {
                val a = itens.getOrNull(linha * 2 + col)
                row.addView(
                    if (a != null) blocoJanela(a, linha == 0 && col == 0) else View(activity),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (col > 0) marginStart = dp(10) },
                )
            }
            botoes.addView(row)
        }
        linhaToda.addView(botoes, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.1f).apply { marginStart = dp(12) })
        grid.addView(linhaToda)
    }

    private fun blocoJanela(
        a: PcAcao,
        escuro: Boolean,
    ): View {
        val cor = activity.getColor(if (escuro) R.color.e4_night else R.color.e4_ink)
        return LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(if (escuro) R.drawable.e4_tile_dark else R.drawable.e4_tile)
            setPadding(dp(14), dp(8), dp(12), dp(8))
            isClickable = true
            contentDescription = a.titulo
            addView(
                ImageView(activity).apply {
                    setImageResource(ICONES[a.icone] ?: R.drawable.e4_split)
                    if (escuro) imageTintList = ColorStateList.valueOf(cor)
                    layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
                },
            )
            addView(
                LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), 0, 0, 0)
                    addView(
                        TextView(activity).apply {
                            text = a.titulo
                            textSize = 16f
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setTypeface(typeface, android.graphics.Typeface.BOLD)
                            setTextColor(cor)
                        },
                    )
                    addView(
                        TextView(activity).apply {
                            text = a.sub
                            textSize = 12f
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setTypeface(typeface, android.graphics.Typeface.BOLD)
                            setTextColor(if (escuro) 0xFFC9CCD1.toInt() else activity.getColor(R.color.e4_muted))
                        },
                    )
                },
            )
            setOnClickListener {
                alpha = 0.6f
                pc.acao(a.id) { ok, erro ->
                    alpha = 1f
                    if (!ok) Toast.makeText(activity, erro ?: "Não deu certo", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun texto(
        tam: Float,
        cor: Int,
    ) = TextView(activity).apply {
        textSize = tam
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(activity.getColor(cor))
    }

    private fun botao(
        t: String,
        icone: Int,
        escuro: Boolean,
    ) = TextView(activity).apply {
        text = t
        textSize = 16f
        gravity = Gravity.CENTER
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(activity.getColor(if (escuro) R.color.e4_night else R.color.e4_ink))
        setBackgroundResource(if (escuro) R.drawable.e4_pill_dark else R.drawable.e4_glass)
        if (icone != 0) {
            setCompoundDrawablesRelativeWithIntrinsicBounds(icone, 0, 0, 0)
            compoundDrawablePadding = dp(8)
            setPadding(dp(18), 0, dp(18), 0)
            tamanhoIcone(this, 22)
        }
        isClickable = true
    }

    // ------------------------------------------------------------------ pareamento

    private fun montarTeclado() {
        val teclas = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "OK"))
        keypad.removeAllViews()
        teclas.forEachIndexed { i, linha ->
            val row =
                LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams =
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                            if (i > 0) topMargin = dp(8)
                        }
                }
            linha.forEachIndexed { j, t ->
                row.addView(
                    TextView(activity).apply {
                        text = t
                        textSize = 22f
                        gravity = Gravity.CENTER
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        val ok = t == "OK"
                        setTextColor(activity.getColor(if (ok) R.color.e4_night else R.color.e4_ink))
                        setBackgroundResource(if (ok) R.drawable.e4_tile_dark else R.drawable.e4_tile)
                        isClickable = true
                        setOnClickListener { tecla(t) }
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (j > 0) marginStart = dp(8)
                    },
                )
            }
            keypad.addView(row)
        }
        mostrarCodigo()
    }

    private fun tecla(t: String) {
        when (t) {
            "⌫" -> codigo = codigo.dropLast(1)
            "OK" -> {
                if (codigo.length != 6) {
                    pairMsg.text = "Digite os 6 números"
                    return
                }
                pairMsg.text = "Pareando…"
                pc.parear(codigo) { ok, msg ->
                    pairMsg.text = msg
                    if (ok) codigo = ""
                    mostrarCodigo()
                }
                return
            }
            else -> if (codigo.length < 6) codigo += t
        }
        pairMsg.text = ""
        mostrarCodigo()
    }

    private fun mostrarCodigo() {
        pairCode.text = (0 until 6).joinToString(" ") { i -> codigo.getOrNull(i)?.toString() ?: "_" }
    }

    // ------------------------------------------------------------------ foco

    /** Mostra a tela de foco sozinha quando um bloco começa; esconde quando para. */
    fun renderFoco(noite: Boolean) {
        val f = pc.estado?.foco?.takeIf { pc.status == PcDeck.Status.OK }
        ultimoFoco = f
        val mostrar = f != null && f.ativo && f.inicio != focoFechado && !noite
        if (f == null || !f.ativo) focoFechado = -1L
        focoPage.visibility = if (mostrar) View.VISIBLE else View.GONE
        if (!mostrar || f == null) return

        val pausa = f.estado == "pausa"
        val pausado = f.estado == "pausado"
        val livre = f.minutosModo == 0
        focoLabel.text =
            when {
                pausa -> "INTERVALO"
                pausado -> "PAUSADO"
                f.trilha == "dev" && f.titulo.contains("Git", true) && livre -> "LENDO AGORA"
                else -> "ESTUDANDO AGORA"
            }
        focoTitle.text = f.titulo.ifBlank { if (livre) "Foco livre" else "Bloco de estudo" }
        focoSub.text = listOfNotNull(TRILHAS[f.trilha], if (livre) "cronômetro" else "modo ${f.modo}").joinToString(" · ")
        focoRingLabel.text = if (livre && !pausa) "PASSARAM" else "FALTAM"
        focoOf.text =
            when {
                pausa -> "intervalo de ${f.minutosModo} min"
                livre -> "sem limite de tempo"
                else -> "de ${f.minutosModo} min"
            }
        focoPause.text = if (pausado) "Continuar" else "Pausar"
        focoPause.setCompoundDrawablesRelativeWithIntrinsicBounds(if (pausado) R.drawable.e4_playt else R.drawable.e4_pause, 0, 0, 0)
        tamanhoIcone(focoPause, 24)
        focoMore.visibility = if (livre || pausa) View.GONE else View.VISIBLE
        focoDone.text = if (pausa) "Pular intervalo" else "Concluir"
        val dnd =
            pc.estado
                ?.acoes
                ?.firstOrNull { it.id == "nao-perturbe" }
                ?.ligado == true
        focoDnd.visibility = if (dnd) View.VISIBLE else View.GONE
        focoMusic.visibility = if (music.isPlaying) View.VISIBLE else View.GONE
        focoMusic.text = music.title ?: ""
        tickFoco()
    }

    /** A cada segundo, com a tela de foco aberta. */
    fun tickFoco() {
        val f = ultimoFoco ?: return
        if (!focoAberto) return
        val ms = f.mostrador()
        val s = (ms + 999) / 1000
        focoTime.text = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
        val total = f.minutosModo * 60_000L
        focoRing.strokeDp = 12f
        focoRing.color =
            when (f.estado) {
                "pausado" -> 0xFFD9822B.toInt()
                "pausa" -> activity.getColor(R.color.e4_green)
                else -> activity.getColor(R.color.e4_red)
            }
        focoRing.fraction = if (total > 0) ms.toFloat() / total else 1f
    }

    private fun pedirFoco(cmd: String) {
        pc.foco(cmd) { ok, erro ->
            if (!ok) Toast.makeText(activity, erro ?: "Não deu certo", Toast.LENGTH_SHORT).show()
        }
    }

    private fun tamanhoIcone(
        v: TextView,
        tam: Int,
    ) {
        val px = dp(tam)
        val d = v.compoundDrawablesRelative
        d[0]?.setBounds(0, 0, px, px)
        v.setCompoundDrawablesRelative(d[0], d[1], d[2], d[3])
    }

    companion object {
        private val NOMES_ABAS =
            mapOf(
                "estudo" to "Estudo",
                "dev" to "Dev",
                "sistema" to "Sistema",
                "janelas" to "Janelas",
                "cenas" to "Cenas",
            )
        private val TRILHAS = mapOf("dev" to "Desenvolvimento", "ingles" to "Inglês", "concurso" to "Concurso")
        private val ICONES =
            mapOf(
                "focus" to R.drawable.e4_focus,
                "calendar" to R.drawable.e4_calendar,
                "playc" to R.drawable.e4_playc,
                "book" to R.drawable.e4_book,
                "code" to R.drawable.e4_code,
                "split" to R.drawable.e4_split,
                "moon" to R.drawable.e4_moon,
                "micoff" to R.drawable.e4_micoff,
                "terminal" to R.drawable.e4_terminal,
                "folder" to R.drawable.e4_folder,
                "branch" to R.drawable.e4_branch,
                "grid" to R.drawable.e4_grid,
                "lockpc" to R.drawable.e4_lockpc,
                "power" to R.drawable.e4_power,
                "headphone" to R.drawable.e4_headphone,
                "music" to R.drawable.e4_music,
                "cena" to R.drawable.e4_cena,
                "pc" to R.drawable.e4_pc,
                "vertical" to R.drawable.e4_vertical,
                "shot" to R.drawable.e4_shot,
                "pause" to R.drawable.e4_pause,
                "swap" to R.drawable.e4_swap,
                "toarz" to R.drawable.e4_toarz,
                "max" to R.drawable.e4_max,
                "undo" to R.drawable.e4_undo,
                "plus" to R.drawable.e4_plus,
            )
    }
}
