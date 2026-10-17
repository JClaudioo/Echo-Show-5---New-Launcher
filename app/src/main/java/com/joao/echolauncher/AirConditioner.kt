package com.joao.echolauncher

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Estado do ar Elgin, lido das funções Tuya:
 * 1 liga/desliga · 2 temperatura (×10) · 3 temperatura do quarto (×10) · 4 modo · 5 ventilação
 * 33 oscilar · 102 dormir · 13 visor. Turbo = ventilação "strength".
 */
data class AcState(
    val on: Boolean = false,
    val target: Int = 23,
    val room: Int? = null,
    val mode: String = "cold",
    val fan: String = "auto",
    val sleep: Boolean = false,
    val swing: Boolean = false,
) {
    val turbo: Boolean get() = fan == FAN_TURBO

    fun modeLabel() = MODE_LABELS[mode] ?: mode
    fun fanLabel() = if (turbo) "Turbo" else FAN_LABELS[fan] ?: fan

    companion object {
        const val FAN_TURBO = "strength"
        /** Modos que o ar (só frio) aceita, na ordem do toque no painel. */
        val MODES = listOf("cold", "wind", "wet", "auto")
        val MODE_LABELS = mapOf("cold" to "Frio", "wind" to "Ventilar", "wet" to "Secar", "auto" to "Auto", "hot" to "Aquecer")
        /** Velocidades confirmadas no aparelho (ordem do botão VELOCIDADE do controle). */
        val FANS = listOf("auto", "low", "mid", "high")
        val FAN_LABELS = mapOf("auto" to "Auto", "mute" to "Silêncio", "low" to "Baixa", "mid" to "Média", "high" to "Alta", "strength" to "Turbo")

        fun from(dps: JSONObject, old: AcState): AcState = old.copy(
            on = if (dps.has("1")) dps.optBoolean("1") else old.on,
            target = if (dps.has("2")) dps.optInt("2") / 10 else old.target,
            room = if (dps.has("3")) dps.optInt("3") / 10 else old.room,
            mode = dps.optString("4", old.mode),
            fan = dps.optString("5", old.fan),
            swing = if (dps.has("33")) dps.optBoolean("33") else old.swing,
            sleep = if (dps.has("102")) dps.optBoolean("102") else old.sleep,
        )
    }
}

/**
 * Cuida da conversa com o ar em segundo plano e avisa a tela a cada mudança.
 * A configuração vem do devices.json gerado pelo TinyTuya, copiado por adb para
 * /sdcard/Android/data/com.joao.echolauncher/files/devices.json
 */
class AirConditioner(context: Context, private val onChange: () -> Unit) {

    enum class Link { NOT_CONFIGURED, UNKNOWN, OK, SENDING, OFFLINE }

    var state = AcState()
        private set
    var link = Link.UNKNOWN
        private set
    var lastUpdate = 0L
        private set

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val device: TuyaDevice? = loadDevice(context)
    private var pendingTemp: Runnable? = null

    init {
        if (device == null) link = Link.NOT_CONFIGURED
    }

    val configured: Boolean get() = device != null

    fun refresh() {
        val dev = device ?: return
        worker.execute {
            val dps = runCatching { dev.status() }.getOrNull()
            main.post {
                if (dps != null) {
                    state = AcState.from(dps, state)
                    link = Link.OK
                    lastUpdate = System.currentTimeMillis()
                } else if (link != Link.SENDING) {
                    link = Link.OFFLINE
                }
                onChange()
            }
        }
    }

    fun setPower(on: Boolean) = send(JSONObject().put("1", on), state.copy(on = on))

    fun setMode(mode: String) = send(JSONObject().put("4", mode), state.copy(mode = mode))

    fun setFan(fan: String) = send(JSONObject().put("5", fan), state.copy(fan = fan))

    fun setSleep(on: Boolean) = send(JSONObject().put("102", on), state.copy(sleep = on))

    fun setSwing(on: Boolean) = send(JSONObject().put("33", on), state.copy(swing = on))

    /** Temperatura: muda na tela na hora e só envia depois de 0,7 s sem novos toques. */
    fun setTarget(temp: Int) {
        val t = temp.coerceIn(MIN_TEMP, MAX_TEMP)
        state = state.copy(target = t)
        onChange()
        pendingTemp?.let { main.removeCallbacks(it) }
        pendingTemp = Runnable { send(JSONObject().put("2", t * 10), state) }.also { main.postDelayed(it, 700) }
    }

    private fun send(dps: JSONObject, optimistic: AcState) {
        val dev = device ?: return
        state = optimistic
        link = Link.SENDING
        onChange()
        worker.execute {
            val ok = runCatching { dev.set(dps) }.getOrNull()
            // Confirma o estado real logo depois
            val now = runCatching { dev.status() }.getOrNull()
            main.post {
                if (ok != null) state = AcState.from(ok, state)
                if (now != null) state = AcState.from(now, state)
                link = if (ok != null || now != null) Link.OK else Link.OFFLINE
                if (link == Link.OK) lastUpdate = System.currentTimeMillis()
                onChange()
            }
        }
    }

    companion object {
        const val MIN_TEMP = 16
        const val MAX_TEMP = 30

        private fun loadDevice(context: Context): TuyaDevice? = try {
            val file = File(context.getExternalFilesDir(null), "devices.json")
            val text = file.readText()
            val arr = if (text.trim().startsWith("[")) JSONArray(text) else JSONArray().put(JSONObject(text))
            // Usa o primeiro aparelho da categoria "kt" (ar-condicionado)
            var found: JSONObject? = null
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (found == null || o.optString("category") == "kt") {
                    found = o
                    if (o.optString("category") == "kt") break
                }
            }
            found?.let { TuyaDevice(it.getString("id"), it.getString("ip"), it.getString("key")) }
        } catch (_: Exception) {
            null
        }
    }
}
