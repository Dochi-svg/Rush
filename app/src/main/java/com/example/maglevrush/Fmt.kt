package com.example.maglevrush

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/** Pemformat angka: awalan SI otomatis, skala kecepatan, durasi, jarak. */
object Fmt {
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

    /** Kecepatan nyata: km/jam, m/s, dan bilangan Mach terhadap udara 20 °C. */
    fun speed(v: Double): SpeedInfo {
        val kmh = v * 3.6
        val mach = v / Sim.SPEED_OF_SOUND
        val alt = f("%,.1f m/s   |   Mach %.2f", v, mach)
        return SpeedInfo("km/jam", f("%,.0f km/jam", kmh), alt)
    }

    /** Peluang kecil ditampilkan tanpa membulatkannya menjadi nol. */
    fun percent(p: Double): String = when {
        p <= 0.0 -> "0%"
        p < 0.0001 -> f("%.2e%%", p * 100.0)
        p < 0.01 -> f("%.3f%%", p * 100.0)
        p < 0.1 -> f("%.2f%%", p * 100.0)
        else -> f("%.1f%%", p * 100.0)
    }
}
