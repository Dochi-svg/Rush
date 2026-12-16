package com.example.maglevrush

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Simulasi fisika murni (tanpa Android), satuan SI, relativistik.
 *
 * Kapsul 1 ton didorong motor linear sinkron (maglev) di dalam tabung yang tekanannya bisa
 * diatur dari 1 atm sampai kerapatan ruang antarbintang. Tidak ada batas kecepatan buatan:
 * yang membatasi hanya panas, tekanan dinamis, daya, dan hukum relativitas.
 *
 * Keadaan utama adalah u = gamma * beta = p / (m c), sehingga v = c * u / sqrt(1 + u^2)
 * dan tidak pernah melewati c, tetapi u (dan gamma) bisa terus membesar tanpa batas.
 */
class Sim {
    // ---------- parameter pemain (0..1) ----------
    var current = 0.5   // arus kumparan
    var phase = 0.15    // fase / posisi magnet terhadap kapsul
    var cooling = 0.3   // pompa pendingin kriogenik
    var vacuum = 0.0    // 0 = 1 atm, 1 = ruang antarbintang (skala logaritmik)
    var nose = 0.5      // 0 = hidung tumpul, 1 = runcing

    // ---------- keadaan ----------
    var u = 0.0
        private set
    var tempC = T_AMB
        private set
    var energy = E_CAP * E_START_FRAC
        private set
    var integrity = 1.0
        private set
    var labTime = 0.0       // waktu di stasiun (s)
        private set
    var properTime = 0.0    // waktu di dalam kapsul (s)
        private set
    var distance = 0.0      // jarak (m)
        private set
    var crashed = false
        private set
    var bestU = 0.0
        private set
    var warp = 1.0          // kompresi waktu yang sedang dipakai
        private set
    var lapPos = 0.0        // hanya untuk peta mini
        private set

    // ---------- hasil hitung terakhir (untuk UI) ----------
    var rho = RHO0
        private set
    var pressure = P0
        private set
    var dynQ = 0.0
        private set
    var drag = 0.0
        private set
    var thrust = 0.0
        private set
    var efficiency = 1.0
        private set
    var rCoil = R0
        private set
    var qJoule = 0.0
        private set
    var qAero = 0.0
        private set
    var qCool = 0.0
        private set
    var pElec = 0.0
        private set
    var pBatt = 0.0   // + = baterai terpakai, - = baterai diisi
        private set
    var pRegen = 0.0  // daya pengisian induktif dari stasiun jalur saat kapsul bergerak (W)
        private set
    var cd = 0.55
        private set

    val gamma: Double get() = sqrt(1.0 + u * u)
    val beta: Double get() = u / gamma
    val speed: Double get() = C * beta
    /** 1 - beta, dihitung stabil walau sangat kecil. */
    val oneMinusBeta: Double get() = 1.0 / (gamma * (gamma + u))
    val optimalPhase: Double get() = 0.15 + 0.8 * beta.pow(1.5)

    private class Deriv {
        var dudt = 0.0
        var dEdt = 0.0
        var dmg = 0.0
        var qIn = 0.0
        var gp = 0.0
        var ga = 0.0
        var dTdt = 0.0
    }

    private val d = Deriv()

    fun reset() {
        u = 0.0
        tempC = T_AMB
        energy = E_CAP * E_START_FRAC
        integrity = 1.0
        labTime = 0.0
        properTime = 0.0
        distance = 0.0
        crashed = false
        warp = 1.0
        refresh()
    }

    fun setBest(value: Double) {
        bestU = max(value, 0.0)
    }

    /** Hitung ulang nilai turunan tanpa memajukan waktu (dipakai saat belum diluncurkan). */
    fun refresh() = evaluate(d)

    private fun evaluate(o: Deriv) {
        val g = sqrt(1.0 + u * u)
        val b = u / g
        val v = C * b

        rho = RHO0 * 10.0.pow(-21.0 * vacuum)
        pressure = P0 * 10.0.pow(-21.0 * vacuum)
        cd = 1.0 - 0.9 * nose
        dynQ = 0.5 * rho * C * C * u * u
        drag = dynQ * cd * A_FRONT

        // efisiensi fase: posisi optimum bergeser dan jendelanya menyempit saat makin cepat
        val opt = 0.15 + 0.8 * b.pow(1.5)
        val width = 0.30 / (1.0 + 0.35 * ln(g))
        val dd = (phase - opt) / width
        efficiency = max(0.02, exp(-dd * dd))

        // panas: hambatan koil naik bersama suhu (umpan balik positif)
        rCoil = R0 * max(0.05, 1.0 + ALPHA * (tempC - 20.0))
        val iAct = current * I_RATED
        qJoule = iAct * iAct * rCoil
        qAero = (0.02 + 0.5 * nose * nose) * drag * v
        val tk = tempC + 273.15
        val qRad = RAD_K * (tk.pow(4) - TAMB_K.pow(4))
        o.gp = 40.0 + 600.0 * sqrt(rho / RHO0)
        o.ga = cooling * GA_MAX
        qCool = o.ga * max(0.0, tempC - T_COOLANT)

        // daya listrik
        val pAux = qCool * COOL_W_PER_W + 2e6 * vacuum.pow(3) + 5e4
        val thrustCmd = F_MAX * current * efficiency
        val pMech = thrustCmd * v
        val pCmd = pMech / ETA_CONV + qJoule + pAux

        // Pengisian saat bergerak: kumparan pickup di kapsul melewati stasiun
        // pengisi induktif di sepanjang jalur. Energinya berasal dari stasiun
        // jalur (bukan dari kapsul), dan laju pengisiannya naik bersama
        // kecepatan karena kapsul melewati kumparan pengisi makin sering.
        // REGEN_FORCE dipilih sedikit di atas gaya dorong maksimum, sehingga
        // selama kapsul bergerak baterai bersihnya terisi, bukan terkuras,
        // bahkan saat arus kumparan penuh. Makin cepat, makin besar daya isinya.
        pRegen = REGEN_FORCE * v

        val battAvail = P_BATT_MAX * min(1.0, energy / (0.02 * E_CAP))
        val supply = P_GRID + battAvail + pRegen
        val scale = if (pCmd <= supply) 1.0
        else max(0.0, min(1.0, (supply - qJoule - pAux) * ETA_CONV / max(pMech, 1e-9)))
        thrust = thrustCmd * scale
        pElec = pMech * scale / ETA_CONV + qJoule + pAux
        pBatt = pElec - P_GRID - pRegen

        var de = -pBatt
        if (energy >= E_CAP && de > 0.0) de = 0.0
        if (energy <= 0.0 && de < 0.0) de = 0.0
        o.dEdt = de

        o.qIn = qJoule + qAero - qRad
        o.dTdt = (o.qIn - o.gp * (tempC - T_AMB) - qCool) / C_TH

        var dm = 0.0
        val over = (tempC - T_LIM) / 100.0
        if (over > 0.0) dm += 0.02 * over * over
        if (dynQ > Q_MAX) dm += min(5.0, 0.05 * (dynQ / Q_MAX - 1.0))
        if (tempC > T_MELT) dm += 0.5
        o.dmg = dm

        o.dudt = (thrust - drag) / (M0 * C)
        if (u <= 0.0 && o.dudt < 0.0) o.dudt = 0.0
    }

    /** Batas kompresi waktu otomatis supaya pemain masih sempat bereaksi. */
    private fun targetWarp(): Double {
        val rU = abs(d.dudt) / max(u, U_FLOOR)
        val w1 = if (abs(d.dudt) > 1e-300) max(0.30 / rU, 1.0) else 1.0

        var w2 = WARP_MAX
        if (d.dTdt > 1e-300) {
            w2 = 150.0 / d.dTdt
            if (tempC > T_LIM - 120.0) w2 = min(w2, max(T_LIM - tempC, 1.0) / (1.5 * d.dTdt))
        }

        var w3 = WARP_MAX
        if (d.dEdt < -1e-300 && energy > 0.02 * E_CAP) {
            w3 = max(30.0, (energy - 0.02 * E_CAP) / (3.0 * -d.dEdt))
        }

        val w4 = if (d.dmg > 1e-300) 0.25 / d.dmg else WARP_MAX
        return min(max(min(min(w1, w2), min(w3, w4)), WARP_MIN), WARP_MAX)
    }

    fun step(dtReal: Double) {
        if (crashed) return
        evaluate(d)
        val tg = targetWarp()
        val lt = ln(tg)
        var lw = ln(warp)
        lw = if (lt > lw) min(lt, lw + 3.0 * dtReal) else max(lt, lw - 10.0 * dtReal)
        warp = exp(lw)
        val w4 = if (d.dmg > 1e-300) 0.25 / d.dmg else WARP_MAX
        if (w4 < warp || (tempC > T_LIM - 20.0 && d.dTdt > 0.0)) warp = min(warp, tg)

        var remaining = dtReal * warp
        var iter = 0
        while (remaining > 0.0 && iter < 80 && !crashed) {
            evaluate(d)
            var h = remaining
            h = min(h, 0.03 * max(u, U_FLOOR) / max(abs(d.dudt), 1e-300))
            h = min(h, 3.0 / max(abs(d.dTdt), 1e-300))
            h = min(h, 0.05 * E_CAP / max(abs(d.dEdt), 1e-300))
            h = min(h, 0.02 / max(d.dmg, 1e-300))
            h = max(h, 1e-9)

            val g0 = sqrt(1.0 + u * u)
            u = max(0.0, u + d.dudt * h)
            tempC = (tempC + h * (d.qIn + d.gp * T_AMB + d.ga * T_COOLANT) / C_TH) /
                (1.0 + h * (d.gp + d.ga) / C_TH)
            energy = (energy + d.dEdt * h).coerceIn(0.0, E_CAP)
            integrity -= d.dmg * h
            labTime += h
            properTime += h / g0
            distance += C * (u / g0) * h
            remaining -= h
            iter++
            if (integrity <= 0.0) {
                integrity = 0.0
                crashed = true
            }
        }
        if (u > bestU) bestU = u

        val s = log10(1.0 + speed / 10.0) / log10(1.0 + C / 10.0)
        // cukup lambat supaya kapsul di peta yang sekarang lebih besar tetap terlihat jelas
        lapPos = (lapPos + (0.02 + 0.55 * s) * dtReal) % 1.0
        evaluate(d)
    }

    companion object {
        const val C = 299_792_458.0
        const val M0 = 1000.0          // massa diam kapsul (kg)
        const val A_FRONT = 4.0        // luas depan (m^2)
        const val RHO0 = 1.225         // kerapatan udara 1 atm (kg/m^3)
        const val P0 = 101_325.0       // tekanan 1 atm (Pa)

        const val F_MAX = 1.5e5        // gaya dorong maksimum motor (N)
        const val I_RATED = 8000.0     // arus nominal (A)
        const val R0 = 0.01            // hambatan koil pada 20 C (ohm)
        const val ALPHA = 0.0039       // koefisien suhu hambatan tembaga (1/K)
        const val ETA_CONV = 0.95      // efisiensi konverter daya

        const val C_TH = 1.2e6         // kapasitas panas badan (J/K)
        const val T_AMB = 20.0
        const val TAMB_K = 293.15
        const val T_COOLANT = -196.0   // nitrogen cair
        const val GA_MAX = 5e4         // konduktansi pendingin maksimum (W/K)
        const val COOL_W_PER_W = 6.0   // listrik per watt panas yang dipindahkan
        const val RAD_K = 5.67e-8 * 12.0 * 0.8   // sigma * luas * emisivitas
        const val T_LIM = 500.0        // di atas ini struktur mulai rusak
        const val T_MELT = 660.0

        const val Q_MAX = 6e4          // batas tekanan dinamis struktur (Pa)

        const val E_CAP = 1e15         // kapasitas baterai (J)
        const val E_START_FRAC = 0.65  // baterai mulai 65% supaya pengisian saat bergerak terlihat
        const val P_GRID = 2e10        // pasokan jalur (W)
        const val P_BATT_MAX = 5e11    // daya puncak baterai (W)
        // gaya ekivalen kumparan pengisi jalur: daya isi = REGEN_FORCE x kecepatan.
        // Sedikit di atas F_MAX / ETA_CONV, jadi baterai bersih terisi saat bergerak.
        const val REGEN_FORCE = 1.85e5

        const val U_FLOOR = 1e-7
        const val WARP_MIN = 0.01
        const val WARP_MAX = 1e14
    }
}
