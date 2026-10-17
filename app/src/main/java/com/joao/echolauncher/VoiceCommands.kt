package com.joao.echolauncher

import java.text.Normalizer

/** O que o assistente sabe fazer. A tela inicial implementa cada ação. */
interface VoiceActions {
    fun timeNow(): Reply
    fun alarmEnable(on: Boolean): Reply
    fun alarmAt(hour: Int, minute: Int): Reply
    fun timerStart(minutes: Int): Reply
    fun timerCancel(): Reply
    fun timerPause(): Reply
    fun timerResume(): Reply
    fun timerLeft(): Reply
    fun musicPlay(): Reply
    fun musicPause(): Reply
    fun musicNext(): Reply
    fun musicPrevious(): Reply
    fun volume(up: Boolean): Reply
    fun acPower(on: Boolean, temp: Int?): Reply
    fun acTemp(temp: Int): Reply
    fun acStep(delta: Int): Reply
    fun acSleep(on: Boolean): Reply
    fun acTurbo(on: Boolean): Reply
}

/** Resposta: [screen] aparece na tela, [speech] é falada (por extenso, para soar natural). */
data class Reply(val screen: String, val speech: String = screen, val ok: Boolean = true)

/**
 * Entende frases curtas em português e chama a ação certa.
 * Funciona com palavras soltas: "liga o ar em vinte e dois", "timer de dez minutos",
 * "alarme para as seis e meia", "que horas são", "próxima música".
 */
object VoiceCommands {

    /** Palavras que o reconhecedor pode ouvir no modo comando (limitar melhora muito o acerto). */
    val VOCABULARY: List<String> = listOf(
        "que", "horas", "hora", "são", "é",
        "liga", "ligar", "desliga", "desligar", "ativa", "ativar", "desativa", "desativar",
        "o", "a", "as", "às", "os", "para", "pra", "de", "do", "da", "em", "no", "na", "e", "um", "uma",
        "ar", "condicionado", "alarme", "despertador", "me", "acorda", "acordar", "desperta",
        "timer", "temporizador", "cronômetro", "minuto", "minutos",
        "cancela", "cancelar", "pausa", "pausar", "continua", "continuar", "quanto", "falta", "tempo",
        "música", "toca", "tocar", "play", "para", "parar", "próxima", "próximo", "pula", "pular",
        "volta", "voltar", "anterior", "volume", "aumenta", "aumentar", "abaixa", "abaixar", "diminui", "diminuir", "sobe",
        "temperatura", "graus", "grau", "coloca", "põe", "modo", "dormir", "turbo",
        "zero", "dois", "duas", "três", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez",
        "onze", "doze", "treze", "quatorze", "catorze", "quinze", "dezesseis", "dezessete", "dezoito", "dezenove",
        "vinte", "trinta", "quarenta", "cinquenta", "meia", "meio", "dia", "noite", "tarde",
    )

    private val UNITS = mapOf(
        "zero" to 0, "um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "tres" to 3, "quatro" to 4,
        "cinco" to 5, "seis" to 6, "sete" to 7, "oito" to 8, "nove" to 9, "dez" to 10, "onze" to 11,
        "doze" to 12, "treze" to 13, "quatorze" to 14, "catorze" to 14, "quinze" to 15, "dezesseis" to 16,
        "dezessete" to 17, "dezoito" to 18, "dezenove" to 19,
    )
    private val TENS = mapOf("vinte" to 20, "trinta" to 30, "quarenta" to 40, "cinquenta" to 50)

    fun handle(raw: String, a: VoiceActions): Reply {
        val w = normalize(raw).split(" ").filter { it.isNotBlank() }
        if (w.isEmpty()) return notUnderstood()
        fun has(vararg k: String) = k.any { it in w }

        val off = has("desliga", "desligar", "desativa", "desativar")
        val on = has("liga", "ligar", "ativa", "ativar")

        // Hora
        if (has("horas") && has("que", "sao") && !has("alarme", "timer", "temporizador")) return a.timeNow()

        // Timer
        if (has("timer", "temporizador", "cronometro")) {
            val n = firstNumber(w)
            return when {
                has("cancela", "cancelar") || off -> a.timerCancel()
                has("quanto", "falta") -> a.timerLeft()
                n != null -> {
                    val minutes = if (has("hora", "horas") && !has("minuto", "minutos")) n * 60 else n
                    if (minutes in 1..(23 * 60 + 59)) a.timerStart(minutes) else notUnderstood()
                }
                has("pausa", "pausar", "para", "parar") -> a.timerPause()
                has("continua", "continuar") -> a.timerResume()
                else -> Reply("Quantos minutos?", "Quantos minutos?", ok = false)
            }
        }

        // Alarme
        if (has("alarme", "despertador", "acorda", "acordar", "desperta")) {
            val time = parseClock(w)
            return when {
                time != null && !off -> a.alarmAt(time.first, time.second)
                off -> a.alarmEnable(false)
                else -> a.alarmEnable(true)
            }
        }

        // Ar-condicionado
        val aboutAc = has("ar", "condicionado", "temperatura", "graus", "grau", "dormir", "turbo")
        if (aboutAc) {
            val n = firstNumber(w)
            return when {
                has("dormir") -> a.acSleep(!off)
                has("turbo") -> a.acTurbo(!off)
                off -> a.acPower(false, null)
                on -> a.acPower(true, n?.takeIf { it in 16..30 })
                n != null && n in 16..30 -> a.acTemp(n)
                has("aumenta", "aumentar", "sobe") -> a.acStep(+1)
                has("abaixa", "abaixar", "diminui", "diminuir") -> a.acStep(-1)
                else -> notUnderstood()
            }
        }

        // Volume
        if (has("volume") || has("aumenta", "aumentar", "sobe", "abaixa", "abaixar", "diminui", "diminuir")) {
            return a.volume(has("aumenta", "aumentar", "sobe"))
        }

        // Música
        if (has("proxima", "proximo", "pula", "pular")) return a.musicNext()
        if (has("anterior", "volta", "voltar")) return a.musicPrevious()
        if (has("pausa", "pausar", "para", "parar")) return a.musicPause()
        if (has("toca", "tocar", "play", "musica", "continua", "continuar")) return a.musicPlay()

        return notUnderstood()
    }

    private fun notUnderstood() = Reply("Não entendi", "Não entendi", ok = false)

    /** Primeiro número da frase ("vinte e dois" → 22, "22" → 22). */
    fun firstNumber(w: List<String>): Int? {
        // "um/uma" costuma ser artigo ("um timer de dez"): só vale se não houver outro número
        var article: Int? = null
        for (i in w.indices) {
            val r = numberAt(w, i) ?: continue
            if (w[i] == "um" || w[i] == "uma") {
                if (article == null) article = r.first
                continue
            }
            return r.first
        }
        return article
    }

    /** Número que começa na posição i; devolve (valor, quantas palavras usou). */
    private fun numberAt(w: List<String>, i: Int): Pair<Int, Int>? {
        w[i].toIntOrNull()?.let { return it to 1 }
        TENS[w[i]]?.let { tens ->
            if (i + 2 < w.size && w[i + 1] == "e") UNITS[w[i + 2]]?.let { u -> if (u in 1..9) return (tens + u) to 3 }
            return tens to 1
        }
        UNITS[w[i]]?.let { return it to 1 }
        return null
    }

    /** Hora do alarme: "seis e meia", "sete e quinze", "6 30", "meio dia", "dezoito horas". */
    private fun parseClock(w: List<String>): Pair<Int, Int>? {
        val joined = w.joinToString(" ")
        if ("meio dia" in joined) return 12 to (if ("meio dia e meia" in joined) 30 else 0)
        if ("meia noite" in joined) return 0 to 0
        for (i in w.indices) {
            // Ignora "um/uma" usados como artigo ("um alarme")
            if (w[i] == "um" || w[i] == "uma") {
                val next = w.getOrNull(i + 1)
                if (next != "e" && next != "hora" && next != "horas") continue
            }
            val h = numberAt(w, i) ?: continue
            if (h.first !in 0..23) continue
            var j = i + h.second
            if (w.getOrNull(j) == "hora" || w.getOrNull(j) == "horas") j++
            var minute = 0
            if (w.getOrNull(j) == "e") {
                if (w.getOrNull(j + 1) == "meia") minute = 30
                else numberAt(w, j + 1)?.let { if (it.first in 0..59) minute = it.first }
            } else {
                numberAt(w, j)?.let { if (it.first in 0..59) minute = it.first }
            }
            var hour = h.first
            // "da noite"/"da tarde": 7 → 19
            if ((w.contains("noite") || w.contains("tarde")) && hour in 1..11) hour += 12
            return hour to minute
        }
        return null
    }

    /** Minúsculas, sem acentos e sem pontuação. */
    fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** Número por extenso para a fala (0–59). */
    fun spoken(n: Int): String {
        val names = listOf(
            "zero", "um", "dois", "três", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez",
            "onze", "doze", "treze", "quatorze", "quinze", "dezesseis", "dezessete", "dezoito", "dezenove",
        )
        if (n < 20) return names[n]
        val tens = listOf("", "", "vinte", "trinta", "quarenta", "cinquenta")[n / 10]
        return if (n % 10 == 0) tens else "$tens e ${names[n % 10]}"
    }
}
