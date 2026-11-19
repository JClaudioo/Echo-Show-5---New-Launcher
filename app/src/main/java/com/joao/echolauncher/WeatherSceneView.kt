package com.joao.echolauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Path.Direction
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * O clima como cena, ocupando o cartão inteiro (4.4).
 *
 * Em vez de um ícone dentro de um cartão, o tempo é o próprio fundo: duas camadas de nuvem
 * andando em velocidades diferentes, chuva atravessando a peça, sol girando, lua acesa atrás
 * das nuvens e o clarão do raio. Tudo desenhado à mão, sem biblioteca e sem imagem.
 *
 * O texto fica por cima, em TextViews normais. Para ele não depender da cena, a view termina
 * pintando um véu que desce da esquerda — é o que garante contraste em qualquer tempo.
 *
 * Custo: o Echo tem pouca CPU, então o quadro só é redesenhado quando há movimento que o
 * justifique — chuva pede uns 15 quadros por segundo, sol e nuvem se contentam com 4.
 */
class WeatherSceneView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var scene: WeatherScene = WeatherScene.CLOUD
        set(value) {
            if (field != value) {
                field = value
                shadersProntos = false
                invalidate()
            }
        }

    /** Das 18h às 08h a cena escurece junto com o resto da tela. */
    var dark: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                shadersProntos = false
                invalidate()
            }
        }

    private var running = false
    private val inicio = SystemClock.uptimeMillis()

    private val pint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linha = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val recorte = Path()
    private val nuvemAlta = Path()
    private val nuvemBaixa = Path()
    private val raio = Path()

    private var shadersProntos = false
    private var ceu: LinearGradient? = null
    private var veu: LinearGradient? = null
    private var veuDir: LinearGradient? = null

    /** Com texto por cima da cena, liga os véus que seguram a leitura. */
    var comVeu = false
    private var brilhoLua: RadialGradient? = null

    fun setRunning(value: Boolean) {
        if (running == value) return
        running = value
        if (value) invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        shadersProntos = false
        construirNuvens(w.toFloat(), h.toFloat())
    }

    /** As duas faixas de nuvem, em curvas largas que lembram o céu carregado. */
    private fun construirNuvens(w: Float, h: Float) {
        // 4.4.2: a cena é o cartão, então ela precisa ter o canto do cartão.
        // Sem isso o céu era pintado até a quina e o arredondado sumia.
        recorte.reset()
        recorte.addRoundRect(RectF(0f, 0f, w, h), CANTO, CANTO, Direction.CW)

        nuvemBaixa.reset()
        nuvemBaixa.moveTo(0f, 0f)
        nuvemBaixa.lineTo(w, 0f)
        nuvemBaixa.lineTo(w, h * 0.34f)
        nuvemBaixa.cubicTo(w * 0.76f, h * 0.26f, w * 0.60f, h * 0.44f, w * 0.44f, h * 0.40f)
        nuvemBaixa.cubicTo(w * 0.28f, h * 0.36f, w * 0.16f, h * 0.22f, 0f, h * 0.31f)
        nuvemBaixa.close()

        nuvemAlta.reset()
        nuvemAlta.moveTo(0f, 0f)
        nuvemAlta.lineTo(w, 0f)
        nuvemAlta.lineTo(w, h * 0.22f)
        nuvemAlta.cubicTo(w * 0.72f, h * 0.31f, w * 0.56f, h * 0.15f, w * 0.38f, h * 0.22f)
        nuvemAlta.cubicTo(w * 0.22f, h * 0.28f, w * 0.14f, h * 0.17f, 0f, h * 0.21f)
        nuvemAlta.close()

        raio.reset()
        val rx = w * 0.40f
        val ry = h * 0.26f
        raio.moveTo(rx, ry)
        raio.lineTo(rx - 11f, ry + 21f)
        raio.lineTo(rx, ry + 21f)
        raio.lineTo(rx - 6f, ry + 41f)
        raio.lineTo(rx + 18f, ry + 15f)
        raio.lineTo(rx + 4f, ry + 15f)
        raio.lineTo(rx + 12f, ry)
        raio.close()
    }

    private fun prepararShaders(w: Float, h: Float) {
        val cores = when {
            dark -> intArrayOf(0xFF1B1C22.toInt(), 0xFF24252D.toInt(), 0xFF2C2D36.toInt())
            scene == WeatherScene.SUN -> intArrayOf(0xFFCFE0F0.toInt(), 0xFFE6EDF4.toInt(), 0xFFF7F4EE.toInt())
            scene == WeatherScene.STORM -> intArrayOf(0xFF6E7684.toInt(), 0xFF9AA2AE.toInt(), 0xFFCFCFCD.toInt())
            scene == WeatherScene.LIGHT_RAIN -> intArrayOf(0xFF9AA6B6.toInt(), 0xFFC2CAD6.toInt(), 0xFFE6E5E2.toInt())
            else -> intArrayOf(0xFFB9C2CE.toInt(), 0xFFD5DAE1.toInt(), 0xFFECEAE5.toInt())
        }
        ceu = LinearGradient(0f, 0f, w * 0.18f, h, cores, floatArrayOf(0f, 0.46f, 1f), Shader.TileMode.CLAMP)

        val fundo = if (dark) 0x080A0C else 0xFBF9F6
        veu = LinearGradient(
            0f, h, w * 0.84f, 0f,
            intArrayOf(
                (0xEC shl 24) or fundo,
                (0xBD shl 24) or fundo,
                (0x2E shl 24) or fundo,
                fundo,
            ),
            floatArrayOf(0f, 0.34f, 0.62f, 0.82f),
            Shader.TileMode.CLAMP,
        )

        // 4.4.4: a coluna dos dias (últimos 36% do cartão) ganha um fundo conhecido.
        // Sem isso o brilho da lua passava por trás do texto e o nome do dia sumia:
        // media 1,1:1 de contraste no tema escuro. Com 90% de véu dá 14,2:1 no texto
        // forte e 5,0:1 no fraco — acima do mínimo de 4,5:1.
        veuDir = LinearGradient(
            w * 0.50f, 0f, w * 0.64f, 0f,
            intArrayOf(fundo, (0xE6 shl 24) or fundo),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )

        brilhoLua = RadialGradient(
            w * 0.30f, h * 0.36f, h * 0.42f,
            intArrayOf(0xF2FFFFFF.toInt(), 0x8CFFFFFF.toInt(), 0x00FFFFFF),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP,
        )
        shadersProntos = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (!shadersProntos) prepararShaders(w, h)
        canvas.clipPath(recorte)
        val t = if (running) (SystemClock.uptimeMillis() - inicio) / 1000f else 0f

        // céu
        pint.shader = ceu
        canvas.drawRect(0f, 0f, w, h, pint)
        pint.shader = null

        val noite = dark || scene == WeatherScene.NIGHT
        val chovendo = scene == WeatherScene.LIGHT_RAIN || scene == WeatherScene.STORM
        val tempestade = scene == WeatherScene.STORM

        // sol ou lua, atrás das nuvens
        if (scene == WeatherScene.SUN && !dark) desenharSol(canvas, w, h, t)
        if (noite) {
            pint.shader = brilhoLua
            canvas.drawRect(0f, 0f, w, h, pint)
            pint.shader = null
        }

        // clarão do raio, por trás das nuvens
        var clarao = 0f
        if (tempestade) {
            clarao = clarao(t)
            if (clarao > 0f) {
                pint.color = 0xF0A202 or ((70 * clarao).toInt() shl 24)
                canvas.drawRect(0f, 0f, w, h, pint)
            }
        }

        // nuvens: duas camadas em velocidades diferentes
        val dx1 = 6f * sin(2f * PI.toFloat() * t / 9f)
        val dx2 = -7f * sin(2f * PI.toFloat() * t / 13f)
        desenharNuvem(canvas, nuvemBaixa, dx1, corNuvem(baixa = true, noite = noite))
        desenharNuvem(canvas, nuvemAlta, dx2, corNuvem(baixa = false, noite = noite))

        if (tempestade && clarao > 0f) {
            pint.color = 0xFFF0A202.toInt()
            pint.alpha = (255 * clarao).toInt()
            canvas.drawPath(raio, pint)
            pint.alpha = 255
        }

        // chuva atravessando o cartão
        if (chovendo) desenharChuva(canvas, w, h, t, forte = tempestade, noite = noite)

        // 4.4.5: os véus existiam porque o texto ficava por cima da cena. Agora a cena mora
        // num quadrado só dela e nenhum texto passa por cima, então ela aparece inteira.
        // O código continua aqui porque a mesma view é usada na tela do clima.
        if (comVeu) {
            pint.shader = veu
            canvas.drawRect(0f, 0f, w, h, pint)
            pint.shader = veuDir
            canvas.drawRect(w * 0.50f, 0f, w, h, pint)
            pint.shader = null
        }

        if (running) postInvalidateDelayed(if (chovendo) QUADRO_CHUVA else QUADRO_CALMO)
    }

    private fun corNuvem(baixa: Boolean, noite: Boolean): Int = when {
        noite && baixa -> 0xFF33343D.toInt()
        noite -> 0xFF26272F.toInt()
        scene == WeatherScene.SUN && baixa -> 0xE6FFFFFF.toInt()
        scene == WeatherScene.SUN -> 0x00FFFFFF
        scene == WeatherScene.STORM && baixa -> 0xFF6A7382.toInt()
        scene == WeatherScene.STORM -> 0xFF505968.toInt()
        baixa -> 0xEB7F8B9E.toInt()
        else -> 0xF25E6A7D.toInt()
    }

    private fun desenharNuvem(canvas: Canvas, path: Path, dx: Float, cor: Int) {
        if (cor ushr 24 == 0) return
        canvas.save()
        canvas.translate(dx, 0f)
        pint.color = cor
        canvas.drawPath(path, pint)
        canvas.restore()
    }

    private fun desenharSol(canvas: Canvas, w: Float, h: Float, t: Float) {
        val cx = w * 0.32f
        val cy = h * 0.30f
        val r = h * 0.17f
        linha.color = 0xFFF0A202.toInt()
        linha.strokeWidth = r * 0.30f
        canvas.save()
        canvas.rotate((t * 18f) % 360f, cx, cy)
        for (i in 0 until 8) {
            val a = i * PI.toFloat() / 4f
            canvas.drawLine(
                cx + r * 1.5f * cos(a), cy + r * 1.5f * sin(a),
                cx + r * 2.1f * cos(a), cy + r * 2.1f * sin(a), linha,
            )
        }
        canvas.restore()
        pint.color = 0xFFF0A202.toInt()
        canvas.drawCircle(cx, cy, r, pint)
    }

    private fun desenharChuva(canvas: Canvas, w: Float, h: Float, t: Float, forte: Boolean, noite: Boolean) {
        val fios = if (forte) 11 else 9
        val periodo = if (forte) 0.62f else 1.15f
        val comprimento = if (forte) h * 0.20f else h * 0.15f
        val base = if (noite) 0xFFFFFF else 0x252E3E
        linha.strokeWidth = if (forte) 1.8f else 1.6f
        val passo = w / fios
        for (i in 0 until fios) {
            val x = passo * (i + 0.5f) + ((i * 37) % 19) - 9f
            val fase = ((t + i * periodo / fios * 1.7f) / periodo) % 1f
            val y = -comprimento + fase * (h + comprimento * 2f)
            val alfa = when {
                fase < 0.12f -> fase / 0.12f
                fase > 0.9f -> (1f - fase) / 0.1f
                else -> 1f
            }
            linha.color = base or (((if (noite) 190 else 180) * alfa).toInt() shl 24)
            canvas.drawLine(x, y, x + comprimento * 0.18f, y + comprimento, linha)
        }
    }

    /** Clarão a cada 6 s, com uma piscada no meio. */
    private fun clarao(t: Float): Float {
        val p = (t % 6f) / 6f
        return when {
            p < 0.88f || p > 0.93f -> 0f
            p in 0.902f..0.908f -> 0.25f
            else -> 1f
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        running = false
    }

    companion object {
        /** Mesmo raio do e4_card, para o clima combinar com os outros cartões. */
        private const val CANTO = 24f * 1.22f
        private const val QUADRO_CHUVA = 66L
        private const val QUADRO_CALMO = 250L
    }
}
