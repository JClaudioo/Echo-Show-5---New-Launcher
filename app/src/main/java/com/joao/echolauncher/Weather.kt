package com.joao.echolauncher

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Cena animada do card de clima. */
enum class WeatherScene { SUN, NIGHT, CLOUD, LIGHT_RAIN, STORM }

data class HourForecast(val label: String, val rainChance: Int)

/** Um dia da previsão. [rain] é a maior chance de chuva do dia, em %. */
data class DayForecast(val label: String, val code: Int, val max: Int, val min: Int, val rain: Int = 0)

data class WeatherData(
    val temp: Int,
    val scene: WeatherScene,
    val summary: String,
    /** Chuva chegando em até 2 horas: o card pulsa (sem som). */
    val alert: Boolean,
    val hours: List<HourForecast>,
    /** 4.4.5: começa em hoje, para a tela do clima mostrar "hoje" na primeira linha. */
    val days: List<DayForecast>,
    /** Sensação térmica agora, em graus. */
    val feels: Int = 0,
)

/**
 * Previsão do tempo de Ceres-GO pelo Open-Meteo (gratuito, sem chave).
 */
object WeatherRepo {
    private const val LAT = "-15.31"
    private const val LON = "-49.60"

    private val URL_FORECAST =
        "https://api.open-meteo.com/v1/forecast?latitude=$LAT&longitude=$LON" +
            "&current=temperature_2m,apparent_temperature,weather_code,is_day" +
            "&hourly=precipitation_probability,precipitation,weather_code" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=America%2FSao_Paulo&forecast_days=8"

    /** Chance mínima (%) para considerar que vai chover. */
    private const val RAIN_CHANCE = 60

    /** Baixa o JSON (chamar fora da thread principal). */
    fun download(): String {
        val conn = URL(URL_FORECAST).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        try {
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Interpreta o JSON. Usa o horário atual, então pode ser chamado de novo
     * a cada minuto com o mesmo JSON para atualizar "chuva em X min".
     */
    fun parse(json: String, now: Long = System.currentTimeMillis()): WeatherData {
        val root = JSONObject(json)
        val current = root.getJSONObject("current")
        val temp = Math.round(current.getDouble("temperature_2m")).toInt()
        val code = current.getInt("weather_code")
        val isDay = current.optInt("is_day", 1) == 1

        val scene = sceneFor(code, isDay)

        // ---- Próximas horas
        val hourly = root.getJSONObject("hourly")
        val times = hourly.getJSONArray("time")
        val probs = hourly.getJSONArray("precipitation_probability")
        val amounts = hourly.optJSONArray("precipitation")
        val hCodes = hourly.optJSONArray("weather_code")
        val timeFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US)
        val nowKey = SimpleDateFormat("yyyy-MM-dd'T'HH", Locale.US).format(Date(now))

        var currentIndex = -1
        for (i in 0 until times.length()) {
            if (times.getString(i).startsWith(nowKey)) {
                currentIndex = i
                break
            }
        }

        fun chance(i: Int) = if (probs.isNull(i)) 0 else probs.getInt(i)

        val hours = mutableListOf<HourForecast>()
        if (currentIndex >= 0) {
            for (i in currentIndex + 1..currentIndex + 8) {   // 4.4.5: 8 horas para a tela do clima
                if (i >= times.length()) break
                hours.add(HourForecast(times.getString(i).substring(11, 13) + "h", chance(i)))
            }
        }

        // ---- Resumo e alerta
        val rainingNow = scene == WeatherScene.LIGHT_RAIN || scene == WeatherScene.STORM
        var summary: String
        var alert = false
        if (rainingNow) {
            summary = when {
                code >= 95 -> "Tempestade agora"
                scene == WeatherScene.STORM -> "Chuva forte agora"
                else -> "Chuva fraca agora"
            }
        } else {
            summary = when (scene) {
                WeatherScene.SUN -> "Céu limpo, sem chuva prevista"
                WeatherScene.NIGHT -> "Céu limpo esta noite"
                else -> "Nublado, sem chuva prevista"
            }
            if (currentIndex >= 0) {
                for (i in currentIndex..minOf(currentIndex + 6, times.length() - 1)) {
                    if (chance(i) < RAIN_CHANCE) continue
                    val at = timeFmt.parse(times.getString(i))?.time ?: continue
                    val minutes = ((at - now) / 60_000).toInt()
                    val heavy = (hCodes != null && !hCodes.isNull(i) && isHeavy(hCodes.getInt(i))) ||
                        (amounts != null && !amounts.isNull(i) && amounts.getDouble(i) >= 4.0)
                    val what = if (heavy) "Chuva forte" else "Chuva"
                    summary = when {
                        minutes <= 5 -> "$what a qualquer momento"
                        minutes < 60 -> "$what em $minutes min"
                        else -> "$what às ${times.getString(i).substring(11, 13)}h"
                    }
                    alert = minutes <= 120
                    break
                }
            }
        }

        // ---- Hoje e os próximos dias (4.4.5: hoje entrou, para a tela do clima)
        val daily = root.getJSONObject("daily")
        val dTimes = daily.getJSONArray("time")
        val dCodes = daily.getJSONArray("weather_code")
        val dMax = daily.getJSONArray("temperature_2m_max")
        val dMin = daily.getJSONArray("temperature_2m_min")
        val dRain = daily.optJSONArray("precipitation_probability_max")
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val dayName = SimpleDateFormat("EEE", Locale("pt", "BR"))
        val days = (0 until dTimes.length()).take(7).map { i ->
            val date = parser.parse(dTimes.getString(i)) ?: Date()
            DayForecast(
                label = if (i == 0) "hoje" else dayName.format(date).replace(".", "").lowercase(),
                code = dCodes.getInt(i),
                max = Math.round(dMax.getDouble(i)).toInt(),
                min = Math.round(dMin.getDouble(i)).toInt(),
                rain = if (dRain == null || dRain.isNull(i)) 0 else dRain.getInt(i),
            )
        }

        val feels = Math.round(
            current.optDouble("apparent_temperature", temp.toDouble())
        ).toInt()
        return WeatherData(temp, scene, summary, alert, hours, days, feels)
    }

    /** Código de tempo (WMO) → cena animada. */
    fun sceneFor(code: Int, isDay: Boolean): WeatherScene = when {
        code >= 95 || isHeavy(code) -> WeatherScene.STORM
        code in 51..67 || code in 80..82 -> WeatherScene.LIGHT_RAIN
        code <= 1 -> if (isDay) WeatherScene.SUN else WeatherScene.NIGHT
        else -> WeatherScene.CLOUD
    }

    /** Chuva forte: chuva moderada/forte, congelante ou pancadas fortes. */
    private fun isHeavy(code: Int) = code in setOf(63, 65, 66, 67, 81, 82) || code >= 95

    /** Cor de fundo do card para cada cena. */
    fun background(scene: WeatherScene): Int = when (scene) {
        WeatherScene.SUN -> 0xFFFFFFFF.toInt()
        WeatherScene.NIGHT -> 0xFFFFFFFF.toInt()
        WeatherScene.CLOUD -> 0xFFFFFFFF.toInt()
        WeatherScene.LIGHT_RAIN -> 0xFFFFFFFF.toInt()
        WeatherScene.STORM -> 0xFFFFFFFF.toInt()
    }
}
