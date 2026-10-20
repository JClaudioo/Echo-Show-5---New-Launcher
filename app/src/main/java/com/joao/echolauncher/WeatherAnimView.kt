package com.joao.echolauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Ícone animado do clima, desenhado à mão (leve, sem bibliotecas).
 * Coordenadas pensadas numa grade de 48x48 e escaladas para o tamanho da view.
 * Atualiza ~30 vezes por segundo só enquanto [running] estiver ligado.
 */
class WeatherAnimView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var scene: WeatherScene = WeatherScene.CLOUD
        set(value) {
            field = value
            invalidate()
        }

    /** Chamado a cada quadro: [flash] 0..1 (clarão do raio), [pulse] 0..1 (borda do alerta). */
    var onFrame: ((flash: Float, pulse: Float) -> Unit)? = null

    private var running = false
    private val start = SystemClock.uptimeMillis()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val cloudPath = Path()
    private val moonPath = Path()
    private val boltPath = Path()

    init {
        buildPaths()
    }

    fun setRunning(value: Boolean) {
        if (running == value) return
        running = value
        if (value) postInvalidateOnAnimation() else {
            onFrame?.invoke(0f, 1f)
            invalidate()
        }
    }

    private fun buildPaths() {
        // Nuvem: três círculos + base arredondada, unidos num só contorno
        val c1 = Path().apply { addCircle(17f, 25f, 7f, Path.Direction.CW) }
        val c2 = Path().apply { addCircle(25f, 20f, 9f, Path.Direction.CW) }
        val c3 = Path().apply { addCircle(33f, 25f, 7f, Path.Direction.CW) }
        val base = Path().apply { addRoundRect(RectF(12f, 22f, 38f, 32f), 5f, 5f, Path.Direction.CW) }
        cloudPath.reset()
        cloudPath.op(c1, Path.Op.UNION)
        cloudPath.op(c2, Path.Op.UNION)
        cloudPath.op(c3, Path.Op.UNION)
        cloudPath.op(base, Path.Op.UNION)

        // Lua crescente
        val full = Path().apply { addCircle(24f, 24f, 13f, Path.Direction.CW) }
        val cut = Path().apply { addCircle(30f, 19f, 11f, Path.Direction.CW) }
        moonPath.reset()
        moonPath.op(full, cut, Path.Op.DIFFERENCE)

        // Raio
        boltPath.reset()
        boltPath.moveTo(25f, 32f)
        boltPath.lineTo(21f, 39f)
        boltPath.lineTo(25f, 39f)
        boltPath.lineTo(23f, 45f)
        boltPath.lineTo(29f, 37f)
        boltPath.lineTo(25f, 37f)
        boltPath.lineTo(27f, 32f)
        boltPath.close()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val t = if (running) (SystemClock.uptimeMillis() - start) / 1000f else 0f
        val s = min(width, height) / 48f
        canvas.save()
        canvas.translate((width - 48 * s) / 2f, (height - 48 * s) / 2f)
        canvas.scale(s, s)

        var flash = 0f
        when (scene) {
            WeatherScene.SUN -> drawSun(canvas, t)
            WeatherScene.NIGHT -> drawMoon(canvas, t)
            WeatherScene.CLOUD -> drawCloud(canvas, t, CLOUD_LIGHT)
            WeatherScene.LIGHT_RAIN -> {
                drawCloud(canvas, t, CLOUD_LIGHT)
                drawDrops(canvas, t, floatArrayOf(17f, 25f, 33f), 1.4f, slant = 0f)
            }
            WeatherScene.STORM -> {
                drawCloud(canvas, t, CLOUD_DARK)
                drawDrops(canvas, t, floatArrayOf(14f, 20f, 30f, 36f), 0.7f, slant = -1f)
                flash = boltFlash(t)
                if (flash > 0f) {
                    fill.color = YELLOW
                    fill.alpha = (255 * flash).toInt()
                    canvas.drawPath(boltPath, fill)
                    fill.alpha = 255
                }
            }
        }
        canvas.restore()

        if (running) {
            // Pulso da borda do alerta: ciclo de 2,4 s
            val pulse = (0.5f + 0.5f * cos(2f * PI.toFloat() * t / 2.4f))
            onFrame?.invoke(flash, pulse)
            postInvalidateDelayed(FRAME_MS)
        }
    }

    private fun drawSun(canvas: Canvas, t: Float) {
        stroke.color = YELLOW
        stroke.strokeWidth = 2.5f
        canvas.save()
        canvas.rotate((t * 20f) % 360f, 24f, 24f)
        for (i in 0 until 8) {
            val a = i * PI.toFloat() / 4f
            canvas.drawLine(24f + 12f * cos(a), 24f + 12f * sin(a), 24f + 17f * cos(a), 24f + 17f * sin(a), stroke)
        }
        canvas.restore()
        fill.color = YELLOW
        canvas.drawCircle(24f, 24f, 8f, fill)
    }

    private fun drawMoon(canvas: Canvas, t: Float) {
        fill.color = MOON
        canvas.drawPath(moonPath, fill)
        twinkle(canvas, 9f, 12f, 1.5f, t, 0f)
        twinkle(canvas, 40f, 10f, 1.2f, t, 1.2f)
        twinkle(canvas, 41f, 30f, 1f, t, 2.1f)
    }

    private fun twinkle(canvas: Canvas, x: Float, y: Float, r: Float, t: Float, delay: Float) {
        val a = 0.2f + 0.8f * (0.5f + 0.5f * sin(2f * PI.toFloat() * (t + delay) / 3f))
        fill.color = MOON
        fill.alpha = (255 * a).toInt()
        canvas.drawCircle(x, y, r, fill)
        fill.alpha = 255
    }

    private fun drawCloud(canvas: Canvas, t: Float, color: Int) {
        val dx = 2.5f * sin(2f * PI.toFloat() * t / 12f)
        canvas.save()
        canvas.translate(dx, 0f)
        fill.color = color
        canvas.drawPath(cloudPath, fill)
        stroke.color = WHITE
        stroke.strokeWidth = 2.2f
        canvas.drawPath(cloudPath, stroke)
        canvas.restore()
    }

    private fun drawDrops(canvas: Canvas, t: Float, xs: FloatArray, period: Float, slant: Float) {
        stroke.color = RAIN
        stroke.strokeWidth = 2.3f
        xs.forEachIndexed { i, x ->
            val phase = ((t + i * period / xs.size) / period) % 1f
            val alpha = if (phase < 0.25f) phase / 0.25f else 1f - (phase - 0.25f) / 0.75f
            val y = 35f + phase * 8f
            stroke.alpha = (255 * alpha).toInt()
            canvas.drawLine(x, y, x + slant, y + 4f, stroke)
        }
        stroke.alpha = 255
    }

    /** Clarão do raio: ciclo de 5 s, aceso entre 88% e 93% (com uma piscada no meio). */
    private fun boltFlash(t: Float): Float {
        val p = (t % 5f) / 5f
        return when {
            p < 0.88f || p > 0.93f -> 0f
            p in 0.895f..0.905f -> 0.2f
            else -> 1f
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        running = false
    }

    companion object {
        private const val FRAME_MS = 33L
        private val WHITE = 0xFF33373D.toInt() // traço das nuvens (escuro no cartão branco)
        private val YELLOW = 0xFFFFD27A.toInt()
        private val MOON = 0xFFB5B2AC.toInt()
        private val RAIN = 0xFF5F8DB8.toInt()
        private const val CLOUD_LIGHT = 0x14111214
        private val CLOUD_DARK = 0xFFE6E4E0.toInt()
    }
}
