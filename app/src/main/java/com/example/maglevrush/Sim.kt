package com.example.maglevrush

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Simulasi fisika murni (tanpa Android) supaya mudah dipindah ke libGDX/SDL2 nanti.
 *
 * Satuan: c = 1. p = momentum (dalam mc), jadi kecepatan v = p / sqrt(1 + p^2).
 * Kecepatan tidak pernah mencapai c, hanya mendekat (relativistik).
 */
class Sim {
    // Input pemain, rentang 0..1
    var magnetLead = 0.5   // posisi magnet di depan kereta
    var power = 0.6        // daya magnet
    var sharp = 0.5        // 0 = tumpul, 1 = runcing aerodinamis

    // State
    var p = START_P
        private set
    var lapPos = 0.0       // posisi di lintasan, 0..1 (satu putaran)
        private set
    var integrity = 1.0
        private set
    var crashed = false
        private set
    var bestP = START_P
        private set

    // Nilai turunan (untuk UI)
    val speed: Double get() = p / sqrt(1.0 + p * p)           // fraksi c
    val gamma: Double get() = sqrt(1.0 + p * p)
    /** 1 - v, dihitung stabil walau v sangat dekat 1. */
    val oneMinusV: Double get() = 1.0 / (gamma * (gamma + p))
    val optimalLead: Double get() = 0.15 + 0.8 * speed.pow(1.5)
    val efficiency: Double
        get() {
            val width = 0.30 / (1.0 + 0.35 * ln(gamma))
            val d = (magnetLead - optimalLead) / width
            return max(0.02, exp(-d * d))
        }
    var heat = 0.0
        private set
    var lateral = 0.0
        private set
    var lateralCap = 1.0
        private set
    val overheating: Boolean get() = heat > HEAT_LIMIT
    val overloaded: Boolean get() = lateral > lateralCap

    /** Laju putaran visual (putaran/detik). Bukan skala fisika asli, hanya agar enak dilihat. */
    val lapsPerSecond: Double get() = 0.05 + 8.0 * speed

    fun reset(best: Double = bestP) {
        p = START_P
        lapPos = 0.0
        integrity = 1.0
        crashed = false
        heat = 0.0
        lateral = 0.0
        bestP = max(best, START_P)
    }

    fun setBest(value: Double) {
        bestP = max(value, START_P)
    }

    fun step(dtTotal: Double) {
        if (crashed) return
        val sub = 4
        val dt = dtTotal / sub
        repeat(sub) { stepOnce(dt) }
    }

    private fun stepOnce(dt: Double) {
        val cd = 1.0 - 0.99 * sharp
        val thrust = A * power * efficiency
        val drag = D * cd * p * p
        p = max(START_P, p + (thrust - drag) * dt)

        heat = 0.00012 * p * p * (0.15 + 3.0 * sharp * sharp)
        lateral = K_LAT * p * speed
        lateralCap = 0.8 + 6.0 * power

        var damage = 0.0
        damage += max(0.0, heat - HEAT_LIMIT) * 0.3
        damage += max(0.0, lateral - lateralCap) * 0.2
        damage += 0.02 * max(0.0, power - 0.8)
        integrity -= damage * dt
        if (integrity <= 0.0) {
            integrity = 0.0
            crashed = true
        }

        if (p > bestP) bestP = p
        lapPos = (lapPos + lapsPerSecond * dt) % 1.0
    }

    companion object {
        const val START_P = 0.002
        const val A = 1.2          // dorongan dasar magnet
        const val D = 0.005        // koefisien hambatan udara
        const val HEAT_LIMIT = 0.25
        const val K_LAT = 0.1      // beban lateral di tikungan
    }
}
