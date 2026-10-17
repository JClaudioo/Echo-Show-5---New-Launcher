package com.joao.echolauncher

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.util.Locale

/**
 * Assistente de voz offline (Vosk).
 * - De dia (08h–00h), com a tela inicial aberta, fica ouvindo só "ei eco".
 * - Ao ouvir, a tela ganha a borda vermelha e ele espera o comando (até 7 s).
 * - A resposta aparece por 3 s e, de dia, também é falada.
 * O modelo fica em /sdcard/Android/data/com.joao.echolauncher/files/vosk-model-small-pt-0.3
 */
class VoiceAssistant(
    private val activity: Activity,
    private val actions: VoiceActions,
    private val isNight: () -> Boolean,
) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = activity.getSystemService(AudioManager::class.java)

    private val overlay: View = activity.findViewById(R.id.voiceOverlay)
    private val border: View = activity.findViewById(R.id.voiceBorder)
    private val listenBox: View = activity.findViewById(R.id.voiceListen)
    private val partial: TextView = activity.findViewById(R.id.voicePartial)
    private val replyBox: View = activity.findViewById(R.id.voiceReply)
    private val replyText: TextView = activity.findViewById(R.id.voiceReplyText)
    private val heard: TextView = activity.findViewById(R.id.voiceHeard)
    private val replyIcon: ImageView = activity.findViewById(R.id.voiceReplyIcon)
    private val bars = listOf(R.id.voiceBar0, R.id.voiceBar1, R.id.voiceBar2, R.id.voiceBar3).map { activity.findViewById<View>(it) }
    private val animators = mutableListOf<ValueAnimator>()

    private var model: Model? = null
    private var loading = false
    private var service: SpeechService? = null
    private var active = false          // a tela inicial está aberta
    private var inCommand = false
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var focus: AudioFocusRequest? = null

    /** Situação para mostrar ao tocar no microfone quando algo falta. */
    val problem: String?
        get() = when {
            !hasMic() -> "Falta liberar o microfone (veja o README)"
            modelDir() == null -> "Falta copiar o modelo de voz para o Echo (veja o README)"
            model == null -> "Carregando o modelo de voz…"
            else -> null
        }

    init {
        tts = TextToSpeech(activity) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val r = tts?.setLanguage(Locale("pt", "BR")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
        loadModel()
    }

    // ------------------------------------------------------------------ ciclo de vida

    fun resume() {
        active = true
        if (model == null) loadModel() else listenForWakeWord()
    }

    fun pause() {
        active = false
        stopService()
        inCommand = false
        hideAll()
        releaseFocus()
    }

    fun destroy() {
        pause()
        tts?.shutdown()
        model?.close()
    }

    /** Botão do microfone: ouve um comando direto (funciona também à noite, sem falar). */
    fun listenNow() {
        if (model == null) return
        startCommand()
    }

    /** Chamado a cada minuto: liga/desliga a escuta da palavra-chave conforme o horário. */
    fun onMinute() {
        if (!active || inCommand) return
        if (isNight()) stopService() else if (service == null) listenForWakeWord()
    }

    // ------------------------------------------------------------------ modelo

    private fun modelDir(): File? {
        val base = activity.getExternalFilesDir(null) ?: return null
        val dirs = base.listFiles { f -> f.isDirectory && f.name.startsWith("vosk-model") } ?: return null
        // Modelos novos têm am/ e conf/; os antigos (como o small-pt-0.3) têm final.mdl na raiz
        return dirs.firstOrNull {
            File(it, "am").exists() || File(it, "conf").exists() || File(it, "final.mdl").exists()
        }
    }

    private fun hasMic() = activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun loadModel() {
        if (loading || model != null) return
        val dir = modelDir() ?: return
        loading = true
        Thread {
            val m = runCatching { Model(dir.absolutePath) }.getOrNull()
            main.post {
                loading = false
                model = m
                if (active) listenForWakeWord()
            }
        }.start()
    }

    // ------------------------------------------------------------------ escuta

    private fun listenForWakeWord() {
        val m = model ?: return
        if (!active || inCommand || isNight() || !hasMic()) return
        stopService()
        val grammar = JSONArray(listOf("ei eco", "[unk]")).toString()
        service = runCatching { SpeechService(Recognizer(m, 16000f, grammar), 16000f) }.getOrNull()
        service?.startListening(object : RecognitionListener {
            override fun onPartialResult(hypothesis: String?) = check(hypothesis, "partial")
            override fun onResult(hypothesis: String?) = check(hypothesis, "text")
            override fun onFinalResult(hypothesis: String?) {}
            override fun onError(exception: Exception?) { restartWakeLater() }
            override fun onTimeout() {}
            private fun check(json: String?, key: String) {
                val text = runCatching { JSONObject(json ?: "").optString(key) }.getOrDefault("")
                if (text.contains("ei eco")) startCommand()
            }
        })
    }

    private fun startCommand() {
        val m = model ?: return
        if (!hasMic()) return
        stopService()
        inCommand = true
        requestFocus()
        showListening()
        val grammar = JSONArray(VoiceCommands.VOCABULARY + "[unk]").toString()
        service = runCatching { SpeechService(Recognizer(m, 16000f, grammar), 16000f) }.getOrNull()
        if (service == null) {
            finish(Reply("Não consegui usar o microfone", ok = false), "")
            return
        }
        var done = false
        service?.startListening(object : RecognitionListener {
            override fun onPartialResult(hypothesis: String?) {
                val t = runCatching { JSONObject(hypothesis ?: "").optString("partial") }.getOrDefault("")
                partial.text = t.replace("[unk]", "").trim()
            }
            override fun onResult(hypothesis: String?) {
                if (done) return
                val t = runCatching { JSONObject(hypothesis ?: "").optString("text") }.getOrDefault("")
                    .replace("[unk]", "").trim()
                if (t.isBlank()) return // ainda não falou nada: continua ouvindo
                done = true
                stopService()
                finish(VoiceCommands.handle(t, actions), t)
            }
            override fun onFinalResult(hypothesis: String?) {}
            override fun onError(exception: Exception?) {
                if (done) return
                done = true
                stopService()
                finish(Reply("Não consegui ouvir", ok = false), "")
            }
            override fun onTimeout() {
                if (done) return
                done = true
                stopService()
                finish(Reply("Não ouvi nenhum comando", "Não ouvi nenhum comando", ok = false), "")
            }
        }, 7000)
    }

    private fun finish(reply: Reply, heardText: String) {
        showReply(reply, heardText)
        val speak = !isNight() && ttsReady
        if (speak) {
            tts?.speak(reply.speech, TextToSpeech.QUEUE_FLUSH, null, "eco")
        }
        main.postDelayed({
            hideAll()
            releaseFocus()
            inCommand = false
            listenForWakeWord()
        }, 3000)
    }

    private fun restartWakeLater() {
        stopService()
        main.postDelayed({ listenForWakeWord() }, 2000)
    }

    private fun stopService() {
        service?.let {
            runCatching { it.stop() }
            runCatching { it.shutdown() }
        }
        service = null
    }

    // ------------------------------------------------------------------ áudio: abaixa a música enquanto ouve

    private fun requestFocus() {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            ).build()
        focus = req
        audio.requestAudioFocus(req)
    }

    private fun releaseFocus() {
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }

    // ------------------------------------------------------------------ tela

    private fun showListening() {
        overlay.visibility = View.VISIBLE
        border.visibility = View.VISIBLE
        listenBox.visibility = View.VISIBLE
        replyBox.visibility = View.GONE
        partial.text = ""
        animators.forEach { it.cancel() }
        animators.clear()
        animators += ObjectAnimator.ofFloat(border, View.ALPHA, 0.55f, 1f).apply {
            duration = 700; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; start()
        }
        bars.forEachIndexed { i, bar ->
            animators += ObjectAnimator.ofFloat(bar, View.SCALE_Y, 0.35f, 1f).apply {
                duration = 450; startDelay = i * 120L
                repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; start()
            }
        }
    }

    private fun showReply(reply: Reply, heardText: String) {
        animators.forEach { it.cancel() }
        animators.clear()
        overlay.visibility = View.VISIBLE
        border.visibility = View.GONE
        listenBox.visibility = View.GONE
        replyBox.visibility = View.VISIBLE
        replyText.text = reply.screen
        heard.text = if (heardText.isNotBlank()) "você disse: “$heardText”" else ""
        heard.visibility = if (heardText.isNotBlank()) View.VISIBLE else View.GONE
        replyIcon.setImageResource(if (reply.ok) R.drawable.ic_check else R.drawable.ic_close)
        replyIcon.setBackgroundResource(if (reply.ok) R.drawable.bg_power_on else R.drawable.bg_power_off)
    }

    private fun hideAll() {
        animators.forEach { it.cancel() }
        animators.clear()
        overlay.visibility = View.GONE
    }
}
