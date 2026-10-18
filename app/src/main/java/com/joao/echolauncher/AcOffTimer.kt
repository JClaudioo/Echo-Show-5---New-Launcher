package com.joao.echolauncher

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Desligar o ar sozinho (3.2). Cada toque no quadrado "Desligar" troca a opção:
 * não → em 1 h → em 2 h → às 04:00 → às 06:00 → não.
 * Guarda a hora de desligar; o Echo confere a cada 15 s (junto da consulta do ar).
 */
object AcOffTimer {
    private const val PREFS = "ac_off"
    private const val KEY_AT = "off_at"
    private const val KEY_OPT = "option"
    const val OPTIONS = 5 // 0 = não, 1 = 1 h, 2 = 2 h, 3 = 04:00, 4 = 06:00

    private val clock = SimpleDateFormat("HH:mm", Locale("pt", "BR"))
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Hora marcada para desligar (0 = nenhuma). */
    fun offAt(ctx: Context): Long = prefs(ctx).getLong(KEY_AT, 0L)

    fun option(ctx: Context): Int = if (offAt(ctx) > 0) prefs(ctx).getInt(KEY_OPT, 0) else 0

    /** Próxima opção da lista. */
    fun next(ctx: Context) = set(ctx, (option(ctx) + 1) % OPTIONS)

    fun set(ctx: Context, opt: Int) {
        val at = when (opt) {
            1 -> System.currentTimeMillis() + 60 * 60_000L
            2 -> System.currentTimeMillis() + 120 * 60_000L
            3 -> nextClock(4, 0)
            4 -> nextClock(6, 0)
            else -> 0L
        }
        prefs(ctx).edit().putLong(KEY_AT, at).putInt(KEY_OPT, if (at > 0) opt else 0).apply()
    }

    /** Pelo celular: "none", "next", minutos ("60") ou um horário ("04:00"). */
    fun setFromText(ctx: Context, v: String) {
        when {
            v == "next" -> next(ctx)
            v == "none" || v == "0" -> set(ctx, 0)
            v.contains(":") -> {
                val parts = v.split(":").map { it.trim().toIntOrNull() ?: 0 }
                val h = parts.getOrElse(0) { 0 }.coerceIn(0, 23)
                val m = parts.getOrElse(1) { 0 }.coerceIn(0, 59)
                prefs(ctx).edit().putLong(KEY_AT, nextClock(h, m)).putInt(KEY_OPT, 3).apply()
            }
            v.toIntOrNull() != null -> {
                val at = System.currentTimeMillis() + v.toInt() * 60_000L
                prefs(ctx).edit().putLong(KEY_AT, at).putInt(KEY_OPT, 1).apply()
            }
        }
    }

    fun clear(ctx: Context) = set(ctx, 0)

    /** "04:00" ou "" (sem horário marcado). */
    fun label(ctx: Context): String = offAt(ctx).let { if (it > 0) clock.format(Date(it)) else "" }

    /** Chega a hora: desliga o ar. Se o ar já está desligado, só esquece o horário. */
    fun check(ctx: Context, ac: AirConditioner) {
        val at = offAt(ctx)
        if (at <= 0) return
        if (!ac.state.on && ac.link == AirConditioner.Link.OK) {
            clear(ctx) // desligado por outro jeito (controle, botão): não precisa mais
            return
        }
        if (System.currentTimeMillis() >= at) {
            if (ac.state.on) ac.setPower(false)
            clear(ctx)
        }
    }

    private fun nextClock(h: Int, m: Int): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, h)
        c.set(Calendar.MINUTE, m)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_MONTH, 1)
        return c.timeInMillis
    }
}
