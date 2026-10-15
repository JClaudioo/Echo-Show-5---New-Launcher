package com.joao.echolauncher

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DayForecast(val label: String, val code: Int, val max: Int, val min: Int)

data class WeatherData(
    val temp: Int,
    val code: Int,
    val summary: String,
    val days: List<DayForecast>
)

/**
 * Previsão do tempo de Ceres-GO pelo Open-Meteo (gratuito, sem chave).
 */
object WeatherRepo {
    private const val LAT = "-15.31"
    private const val LON = "-49.60"

    private val URL_FORECAST =
        "https://api.open-meteo.com/v1/forecast?latitude=$LAT&longitude=$LON" +
            "&current=temperature_2m,weather_code" +
            "&hourly=precipitation_probability" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
            "&timezone=America%2FSao_Paulo&forecast_days=5"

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

    fun parse(json: String): WeatherData {
        val root = JSONObject(json)
        val current = root.getJSONObject("current")
        val temp = Math.round(current.getDouble("temperature_2m")).toInt()
        val code = current.getInt("weather_code")

        // Resumo de chuva: primeira hora de hoje (a partir de agora) com chance >= 50%
        val hourly = root.getJSONObject("hourly")
        val times = hourly.getJSONArray("time")
        val probs = hourly.getJSONArray("precipitation_probability")
        val nowKey = SimpleDateFormat("yyyy-MM-dd'T'HH", Locale.US).format(Date())
        val today = nowKey.substring(0, 10)
        var summary = "Sem chuva prevista hoje"
        for (i in 0 until times.length()) {
            val t = times.getString(i) // ex.: 2026-10-15T18:00
            if (!t.startsWith(today) || t.substring(0, 13) < nowKey) continue
            if (!probs.isNull(i) && probs.getInt(i) >= 50) {
                summary = if (t.substring(0, 13) == nowKey) "Chuva provável agora"
                else "Chuva prevista a partir das ${t.substring(11, 13)}h"
                break
            }
        }
        if (code >= 95) summary = "Tempestade na região"

        // Próximos 4 dias (pula hoje)
        val daily = root.getJSONObject("daily")
        val dTimes = daily.getJSONArray("time")
        val dCodes = daily.getJSONArray("weather_code")
        val dMax = daily.getJSONArray("temperature_2m_max")
        val dMin = daily.getJSONArray("temperature_2m_min")
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val dayName = SimpleDateFormat("EEE", Locale("pt", "BR"))
        val days = (1 until dTimes.length()).take(4).map { i ->
            val date = parser.parse(dTimes.getString(i)) ?: Date()
            DayForecast(
                label = dayName.format(date).replace(".", "").lowercase(),
                code = dCodes.getInt(i),
                max = Math.round(dMax.getDouble(i)).toInt(),
                min = Math.round(dMin.getDouble(i)).toInt()
            )
        }
        return WeatherData(temp, code, summary, days)
    }

    /** Ícone para o código de tempo (WMO) do Open-Meteo. */
    fun icon(code: Int): Int = when (code) {
        0, 1 -> R.drawable.ic_w_sun
        in 95..99 -> R.drawable.ic_w_storm
        in 51..67, in 80..82 -> R.drawable.ic_w_rain
        else -> R.drawable.ic_w_cloud
    }
}
