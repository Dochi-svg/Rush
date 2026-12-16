package com.example.maglevrush

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** Pemformat angka: awalan SI otomatis, skala kecepatan, durasi, jarak. */
object Fmt {
    private const val C = Sim.C
    private const val LY = 9.4607e15
    private const val YEAR = 31_557_600.0
    private val PREFIX = arrayOf("y", "z", "a", "f", "p", "n", "µ", "m", "", "k", "M", "G", "T", "P", "E", "Z", "Y")

    class SpeedInfo(val scale: String, val main: String, val alt: String)

    fun f(fmt: String, vararg a: Any): String = String.format(Locale.US, fmt, *a)

    /** Nilai dengan awalan SI (k, M, G, ...) dan satuannya. */
    fun si(value: Double, unit: String): String {
        if (value.isNaN()) return "-- $unit"
        val a = abs(value)
        if (a < 1e-24) return "0 $unit"
        val e3 = floor(log10(a) / 3.0).toInt()
        if (e3 > 8) return f("%.2e %s", value, unit)
        val k = max(e3, -8)
        val s = value / 10.0.pow(k * 3)
        val dec = when {
            abs(s) >= 100 -> 0
            abs(s) >= 10 -> 1
            else -> 2
        }
        return f("%.${dec}f %s%s", s, PREFIX[k + 8], unit)
    }

    /** Bilangan besar dengan kata ribu / juta / miliar / triliun. */
    fun big(x: Double): String = when {
        x < 1e3 -> f("%.1f", x)
        x < 1e6 -> f("%.1f ribu", x / 1e3)
        x < 1e9 -> f("%.1f juta", x / 1e6)
        x < 1e12 -> f("%.1f miliar", x / 1e9)
        x < 1e15 -> f("%.1f triliun", x / 1e12)
        else -> f("%.2e", x)
    }

    fun duration(s: Double): String = when {
        s < 1.0 -> f("%.0f ms", s * 1000.0)
        s < 60.0 -> f("%.1f dtk", s)
        s < 3600.0 -> f("%.1f mnt", s / 60.0)
        s < 86400.0 -> f("%.1f jam", s / 3600.0)
        s < YEAR -> f("%.1f hari", s / 86400.0)
        else -> big(s / YEAR) + " thn"
    }

    fun distance(m: Double): String =
        if (m < LY * 0.5) si(m, "m") else big(m / LY) + " th cahaya"

    fun warp(w: Double): String = when {
        w < 10.0 -> f("x%.2f", w)
        w < 1e5 -> f("x%,.0f", w)
        else -> f("x%.1e", w)
    }

    fun pressure(p: Double): String = when {
        p >= 1000.0 -> f("%,.0f Pa", p)
        p >= 0.01 -> f("%.2f Pa", p)
        else -> f("%.1e Pa", p)
    }

    fun gammaText(g: Double): String {
        if (g < 1000.0) return f("%,.1f", g)
        val e = floor(log10(g)).toInt()
        return f("%.2f×10^%d", g / 10.0.pow(e), e)
    }

    /** Tangga skala kecepatan: km/jam, km/s, % c, lalu faktor Lorentz tanpa batas. */
    fun speed(u: Double): SpeedInfo {
        val g = sqrt(1.0 + u * u)
        val v = C * u / g
        val kmh = v * 3.6
        val oneMinus = 1.0 / (g * (g + u))
        val alt = (if (g < 50.0) si(v, "m/s") else "c − " + si(oneMinus * C, "m/s")) +
            "   |   γ " + gammaText(g)
        return when {
            kmh < 100_000.0 -> SpeedInfo("km/jam", f("%,.0f km/jam", kmh), alt)
            v < 3.0e6 -> SpeedInfo("km/s", f("%,.1f km/s", v / 1000.0), alt)
            g < 30.0 -> {
                val nines = -log10(oneMinus)
                val dec = (ceil(nines).toInt() + 2).coerceIn(4, 12)
                SpeedInfo("% c", f("%.${dec}f%% c", (1.0 - oneMinus) * 100.0), alt)
            }
            else -> SpeedInfo("faktor Lorentz γ", "γ = " + gammaText(g), alt)
        }
    }
}
