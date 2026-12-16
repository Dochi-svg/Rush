package com.example.maglevrush

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Simulasi kapsul maglev tabung vakum dengan parameter rekayasa nyata.
 *
 * Bukan lagi kapsul relativistik: semua batas berasal dari fisika dan
 * material yang dikenal — gaya motor linear, daya F·v, rugi tembaga I²R,
 * hambatan udara ½ρv²CdA, gas ideal ρ=p/(R·T), pemanasan aerodinamis,
 * derating magnet NdFeB terhadap suhu, batas tegangan inverter (back-EMF),
 * akselerasi lateral v²/R di jalur melingkar, celah levitasi, kelelahan
 * material, dan kapasitas baterai Li-ion nyata (50 kWh untuk 200 kg sel
 * pada 250 Wh/kg).
 *
 * Kegagalan dimodelkan sebagai laju bahaya (hazard rate) λ per detik untuk
 * tiap mode kegagalan, seperti analisis keandalan: peluang kejadian dalam
 * selang dt adalah 1-exp(-λ·dt), dan peluang gagal misi terakumulasi
 * 1-exp(-∫λ dt). Laju dasar adalah orde besaran rekayasa (MTBF komponen),
 * lalu dikalikan faktor tegangan (suhu Arrhenius, beban lateral, celah,
 * fase, tekanan). Ini estimasi model, bukan data sertifikasi keselamatan.
 */
class Sim {

    // ---------- parameter perintah pemain / AI (0..1) ----------
    var current = 0.22   // arus kumparan motor linear
    var phase = 0.44     // sudut beban yang diperintahkan (0..180 derajat listrik)
    var cooling = 0.45   // pompa + chiller pendingin cair
    var vacuum = 0.78    // setpoint vakum tabung: 0 = 1 atm, 1 = ±10 Pa
    var nose = 0.75      // 0 = hidung tumpul, 1 = runcing

    // ---------- keadaan fisik ----------
    var speed = 0.0
        private set
    var distance = 0.0
        private set
    var labTime = 0.0
        private set
    var energy = E_CAP * E_START_FRAC
        private set
    var tempCoil = 35.0
        private set
    var tempSkin = 25.0
        private set
    var tempBatt = 28.0
        private set
    var pressure = 100.0        // tekanan tabung aktual (Pa), berubah lambat
        private set
    var integrity = 1.0
        private set
    var crashed = false         // run berakhir (hancur atau berhenti darurat)
        private set
    var destroyed = false
        private set
    var failureCause = ""
        private set
    var activeFault = ""        // degradasi yang sedang aktif, untuk UI
        private set
    var lastEvent = ""
        private set
    var bestSpeed = 0.0
        private set
    var warp = 1.0
        private set

    // nilai aktual yang mengejar perintah dengan laju fisik terbatas
    var currentActual = 0.22
        private set
    var coolingActual = 0.45
        private set
    var noseActual = 0.75
        private set

    // kesehatan subsistem (1 = sempurna, turun karena fault / kerusakan)
    var magnetHealth = 1.0
        private set
    var coolingHealth = 1.0
        private set
    var inverterHealth = 1.0
        private set
    var batteryHealth = 1.0
        private set
    var leakFactor = 1.0
        private set
    var sensorOffsetDeg = 0.0
        private set
    var fatigue = 0.0
        private set

    // ---------- hasil hitung terakhir (untuk UI) ----------
    var rho = 0.0012
        private set
    var dynQ = 0.0
        private set
    var drag = 0.0
        private set
    var thrust = 0.0
        private set
    var efficiency = 1.0        // efektivitas sudut beban motor
        private set
    var loadAngleDeg = 80.0
        private set
    var rCoil = R_COIL_20
        private set
    var qJoule = 0.0
        private set
    var qAero = 0.0
        private set
    var qCool = 0.0
        private set
    var pElec = 0.0             // daya total sistem (propulsi + pickup + pompa vakum)
        private set
    var pBatt = 0.0             // + = baterai terkuras, - = baterai terisi
        private set
    var pRegen = 0.0            // daya pickup induktif yang benar-benar diterima (W)
        private set
    var cd = 0.3
        private set
    var accel = 0.0
        private set
    var lateralAccel = 0.0
        private set
    var mach = 0.0
        private set
    var gapMm = GAP_NOMINAL_MM
        private set
    var stressRatio = 0.0
        private set
    var hazardFault = 0.0       // laju fault non-kritis (1/detik)
        private set
    var hazardCritical = 0.0    // laju kegagalan kritis (1/detik)
        private set
    var missionFailureProb = 0.0
        private set
    var missionFaultProb = 0.0
        private set

    val tempC: Double get() = max(tempCoil, max(tempSkin, tempBatt))
    val soc: Double get() = (energy / E_CAP).coerceIn(0.0, 1.0)
    val lapPos: Double get() = (distance / TRACK_CIRCUMFERENCE) % 1.0
    val riskPerHour: Double get() = 1.0 - exp(-hazardCritical * 3600.0)
    val faultRiskPerHour: Double get() = 1.0 - exp(-hazardFault * 3600.0)

    /** Fase perintah optimum: sudut beban 80° ditambah kompensasi tunda kontrol. */
    val optimalPhase: Double
        get() {
            val freq = speed / (2.0 * POLE_PITCH)
            val lagDeg = 360.0 * freq * CONTROL_DELAY_S
            return ((80.0 + lagDeg) / 180.0).coerceIn(0.0, 1.0)
        }

    private val rng = Random.Default
    private var cumHazardCritical = 0.0
    private var cumHazardFault = 0.0
    private var insulationDamage = 0.0
    private var contactDamage = 0.0

    // laju tiap mode, diisi evaluate(), dipakai memilih kejadian acak
    private val faultRates = DoubleArray(6)
    private val criticalRates = DoubleArray(6)

    fun reset() {
        speed = 0.0
        distance = 0.0
        labTime = 0.0
        energy = E_CAP * E_START_FRAC
        tempCoil = 35.0
        tempSkin = 25.0
        tempBatt = 28.0
        pressure = P_ATM * 10.0.pow(-4.0 * vacuum)
        integrity = 1.0
        crashed = false
        destroyed = false
        failureCause = ""
        activeFault = ""
        lastEvent = ""
        warp = 1.0
        currentActual = current
        coolingActual = cooling
        noseActual = nose
        magnetHealth = 1.0
        coolingHealth = 1.0
        inverterHealth = 1.0
        batteryHealth = 1.0
        leakFactor = 1.0
        sensorOffsetDeg = 0.0
        fatigue = 0.0
        insulationDamage = 0.0
        contactDamage = 0.0
        cumHazardCritical = 0.0
        cumHazardFault = 0.0
        missionFailureProb = 0.0
        missionFaultProb = 0.0
        refresh()
    }

    fun setBest(value: Double) {
        bestSpeed = max(value, 0.0)
    }

    fun refresh() = evaluate()

    private fun evaluate() {
        val v = speed
        mach = v / SPEED_OF_SOUND
        rho = pressure / (R_GAS * T_GAS_K)
        cd = 0.65 - 0.47 * noseActual
        dynQ = 0.5 * rho * v * v

        // hambatan: ½ρv²CdA, ditambah pengali transonik / penyumbatan tabung
        // (Kantrowitz): aliran di celah kapsul-tabung tersedak dekat Mach 1
        val choke = 1.0 + 1.9 / (1.0 + exp(-(mach - 0.86) / 0.055))
        drag = dynQ * cd * A_FRONT * choke
        val magDrag = if (v > 1.0) M0 * G / (45.0 + 0.35 * v) else 0.0

        // motor linear sinkron: gaya ∝ arus × fluks magnet × sin(sudut beban)
        val freq = v / (2.0 * POLE_PITCH)
        val lagDeg = 360.0 * freq * CONTROL_DELAY_S
        loadAngleDeg = phase * 180.0 - lagDeg + sensorOffsetDeg
        efficiency = (sin(Math.toRadians(loadAngleDeg)) / sin(Math.toRadians(80.0)))
            .coerceIn(-0.25, 1.05)
        val flux = magnetHealth *
            (1.0 - 0.0011 * (tempCoil - 20.0)).coerceIn(0.55, 1.05)
        // batas tegangan inverter: back-EMF naik bersama kecepatan
        val emf = KE * v
        val voltageFactor = ((V_BUS - emf) / (0.25 * V_BUS)).coerceIn(0.12, 1.0)
        val iFrac = currentActual * inverterHealth
        var thrustCmd = F_RATED * iFrac * efficiency * flux * voltageFactor

        val iAmp = iFrac * I_RATED
        rCoil = R_COIL_20 * max(0.2, 1.0 + ALPHA_CU * (tempCoil - 20.0))
        qJoule = iAmp * iAmp * rCoil
        val qIron = if (freq > 0.0) 2600.0 * (freq / 100.0).pow(1.6) * iFrac * iFrac else 0.0

        // daya propulsi dan batas gardu jalur
        var pMech = thrustCmd * v
        val convLoss = abs(pMech) * (1.0 - ETA_CONV) / ETA_CONV + 900.0 * iFrac * (1.0 + freq / 250.0)
        var pProp = pMech + convLoss + qJoule + qIron
        if (pProp > P_TRACK_MAX && pMech > 1.0) {
            val scale = max(0.0, (P_TRACK_MAX - qJoule - qIron - convLoss) / pMech)
            thrustCmd *= scale
            pMech = thrustCmd * v
            pProp = pMech + convLoss + qJoule + qIron
        }
        thrust = thrustCmd
        accel = (thrust - drag - magDrag) / M0
        if (v <= 0.0 && accel < 0.0) accel = 0.0
        lateralAccel = v * v / TRACK_RADIUS

        // celah levitasi: nominal dikurangi defleksi lateral dan getaran
        // akibat ketidakrataan jalur (naik bersama kecepatan)
        val vibrationMm = 0.25 + 0.0045 * v + 0.35 * abs(loadAngleDeg - 80.0) / 45.0
        val deflectionMm = 0.22 * lateralAccel
        gapMm = GAP_NOMINAL_MM - deflectionMm - 2.5 * vibrationMm

        // pendinginan cair: Q = UA·ΔT, listrik pompa ∝ putaran³ + chiller Q/COP
        val uaCoil = coolingActual * coolingHealth * UA_COIL_MAX
        qCool = uaCoil * max(0.0, tempCoil - T_COOLANT)
        val pCoolElec = 7000.0 * coolingActual.pow(3) + qCool / COP_CHILLER

        // beban bantu di kapsul: levitasi, pemandu, kontrol, pendingin, termal baterai
        val pAux = 14_000.0 + 18_000.0 * (v / 340.0).pow(2) + 2_000.0 + pCoolElec + 3_000.0

        // pickup induktif dari jalur: terbatas, berefisiensi < 1, dan hanya
        // mengambil surplus setelah beban bantu + batas laju isi baterai (1C)
        val socNow = soc
        val chargeTaper = when {
            socNow > 0.95 -> 0.15
            socNow > 0.80 -> 0.45
            else -> 1.0
        }
        val chargeTempFactor = when {
            tempBatt < 0.0 -> 0.0
            tempBatt < 15.0 -> 0.4
            tempBatt > 50.0 -> 0.2
            tempBatt > 42.0 -> 0.6
            else -> 1.0
        }
        val pChargeMax = P_CHARGE_MAX * chargeTaper * chargeTempFactor * batteryHealth
        val pickupAvail = (if (v > 2.0) P_PICKUP_MAX else P_STATION_CHARGE) * ETA_PICKUP *
            (0.55 + 0.45 * gapMm / GAP_NOMINAL_MM).coerceIn(0.4, 1.0)
        val substationLeft = max(0.0, P_TRACK_MAX - max(0.0, pProp))
        pRegen = min(pickupAvail, min(substationLeft, pAux + pChargeMax))
        pBatt = pAux - pRegen
        if (energy >= E_CAP && pBatt < 0.0) pBatt = 0.0
        if (energy <= 0.0 && pBatt > 0.0) pBatt = 0.0

        // pompa vakum di sisi jalur: makin dalam vakum, makin besar daya jaga
        val decades = log10(P_ATM / max(pressure, 1.0))
        val pVacuumPump = 4_000.0 + 26_000.0 * decades * decades
        pElec = max(0.0, pProp) + pRegen + pVacuumPump

        // panas aerodinamis: fraksi daya hambat yang masuk kulit, dibatasi
        // suhu stagnasi T0 = T(1 + 0,2·M²) untuk udara
        val tStagC = T_GAS_K * (1.0 + 0.2 * mach * mach) - 273.15
        val heatFrac = 0.16 - 0.09 * noseActual
        val stagFactor = if (tStagC > T_AMB)
            ((tStagC - tempSkin) / (tStagC - T_AMB)).coerceIn(0.0, 1.0) else 0.0
        qAero = heatFrac * drag * v * stagFactor

        stressRatio = sqrt(
            (lateralAccel / A_LAT_DESIGN).pow(2) +
                (dynQ / Q_DESIGN).pow(2) +
                (abs(accel) / A_LONG_DESIGN).pow(2)
        )

        computeHazards(freq)
    }

    /**
     * Laju bahaya per mode kegagalan (1/detik).
     * faultRates:    elektronik, sensor, pompa pendingin, kebocoran vakum,
     *                sel baterai, inverter
     * criticalRates: kontak celah, struktur, thermal runaway, puing,
     *                pull-out motor, kebakaran isolasi
     */
    private fun computeHazards(freq: Double) {
        val phaseErr = abs(loadAngleDeg - 80.0)
        faultRates[0] = 2e-7 * 2.0.pow((tempCoil - 80.0) / 10.0).coerceIn(0.2, 400.0)
        faultRates[1] = 8e-8 * (1.0 + (phaseErr / 25.0).pow(2)) * (1.0 + speed / 200.0)
        faultRates[2] = 1e-7 * (0.5 + coolingActual * coolingActual)
        faultRates[3] = 6e-8 * (1.0 + log10(P_ATM / max(pressure, 1.0))) * (1.0 + 5.0 * fatigue)
        faultRates[4] = 2e-8 * exp(max(0.0, tempBatt - 45.0) / 8.0) * (0.5 + soc)
        faultRates[5] = 1.5e-7 * (0.3 + currentActual * currentActual) *
            (0.5 + freq / 200.0) * 2.0.pow((tempCoil - 90.0) / 15.0).coerceIn(0.2, 200.0)

        criticalRates[0] = if (speed > 20.0)
            1e-8 * exp(max(0.0, 4.0 - gapMm) / 1.1) * (speed / 150.0).pow(2) else 0.0
        criticalRates[1] = 1e-9 * exp(6.0 * max(0.0, stressRatio - 0.8)) * (1.0 + 20.0 * fatigue)
        criticalRates[2] = 5e-10 * exp(max(0.0, tempBatt - 60.0) / 7.0) * (0.4 + soc)
        criticalRates[3] = 2e-10 * speed * (speed / 200.0).pow(2)
        criticalRates[4] = if (loadAngleDeg > 105.0 || loadAngleDeg < 30.0)
            3e-7 * currentActual * (1.0 + phaseErr / 20.0) else 1e-9
        criticalRates[5] = 1e-9 * 2.0.pow((tempCoil - 155.0) / 8.0).coerceIn(0.01, 5000.0)

        hazardFault = min(0.05, faultRates.sum())
        hazardCritical = min(0.05, criticalRates.sum())
    }

    private fun applyFault(index: Int) {
        lastEvent = when (index) {
            0 -> { inverterHealth = max(0.45, inverterHealth * 0.8); "Fault elektronik: inverter ter-derate" }
            1 -> { sensorOffsetDeg += if (rng.nextBoolean()) 14.0 else -14.0; "Fault sensor: fase bergeser ${sensorOffsetDeg.toInt()}°" }
            2 -> { coolingHealth = max(0.3, coolingHealth * 0.65); "Pompa pendingin melemah" }
            3 -> { leakFactor = min(30.0, leakFactor * 4.0); "Kebocoran vakum: tekanan tabung naik" }
            4 -> { batteryHealth = max(0.5, batteryHealth * 0.85); "Sel baterai fault: kapasitas turun" }
            else -> { inverterHealth = max(0.4, inverterHealth * 0.7); "Inverter panas: arus dibatasi" }
        }
        updateActiveFault()
    }

    private fun applyCritical(index: Int) {
        val cause = when (index) {
            0 -> "Kontak celah levitasi dengan jalur pada ${Fmt.f("%.0f", speed * 3.6)} km/jam"
            1 -> "Kegagalan struktur / pemandu lateral"
            2 -> "Thermal runaway baterai Li-ion"
            3 -> "Tabrakan puing di dalam tabung"
            4 -> "Motor kehilangan sinkronisasi (pull-out) dan osilasi keras"
            else -> "Isolasi kumparan terbakar"
        }
        endRun(cause, destroyed = speed > 60.0 || index == 2 || index == 5)
    }

    private fun endRun(cause: String, destroyed: Boolean) {
        crashed = true
        this.destroyed = destroyed
        failureCause = cause
        lastEvent = cause
        if (destroyed) integrity = min(integrity, 0.15)
    }

    private fun updateActiveFault() {
        val parts = mutableListOf<String>()
        if (leakFactor > 1.5) parts += "bocor vakum"
        if (coolingHealth < 0.9) parts += "pendingin lemah"
        if (inverterHealth < 0.9) parts += "inverter derate"
        if (batteryHealth < 0.95) parts += "baterai derate"
        if (abs(sensorOffsetDeg) > 3.0) parts += "sensor fase geser"
        if (magnetHealth < 0.97) parts += "magnet melemah"
        activeFault = parts.joinToString(", ")
    }

    /** Kompresi waktu terbatas: nyata, bukan warp relativistik. */
    private fun targetWarp(): Double = when {
        hazardCritical > 1e-5 || tempCoil > 130.0 || gapMm < 3.0 -> 0.5
        speed > 180.0 && abs(accel) < 1.5 -> 2.0
        else -> 1.0
    }

    fun step(dtReal: Double) {
        if (crashed) return
        evaluate()
        val tg = targetWarp()
        warp += (tg - warp).coerceIn(-2.0 * dtReal, 0.8 * dtReal)

        var remaining = dtReal * warp
        var iter = 0
        while (remaining > 0.0 && iter < 240 && !crashed) {
            val h = min(remaining, 0.02)
            substep(h)
            remaining -= h
            iter++
        }
        if (speed > bestSpeed) bestSpeed = speed
        evaluate()
    }

    private fun substep(h: Double) {
        evaluate()

        // aktuator mengejar perintah dengan laju terbatas
        currentActual += (current - currentActual).coerceIn(-1.8 * h, 1.8 * h)
        coolingActual += (cooling - coolingActual) * (1.0 - exp(-h / 2.5))
        noseActual += (nose - noseActual) * (1.0 - exp(-h / 12.0))

        // tekanan tabung: pompa mengejar setpoint dengan konstanta waktu
        // puluhan detik, kebocoran menggeser titik setimbangnya
        val pSet = P_ATM * 10.0.pow(-4.0 * vacuum) * leakFactor
        val tauVacuum = 35.0 + 25.0 * vacuum
        pressure += (pSet - pressure) * (1.0 - exp(-h / tauVacuum)) +
            (leakFactor - 1.0) * 1.5 * h
        pressure = pressure.coerceIn(5.0, P_ATM)

        // gerak: hukum Newton, tanpa gaya kontak selama levitasi bekerja
        speed = max(0.0, speed + accel * h)
        distance += speed * h
        labTime += h
        energy = (energy - pBatt * h).coerceIn(0.0, E_CAP)

        // termal tiga massa: kumparan, kulit, baterai
        val qIronApprox = qJoule * 0.35
        val dTcoil = (qJoule + qIronApprox - qCool -
            60.0 * (tempCoil - tempSkin)) / C_TH_COIL
        tempCoil += dTcoil * h

        val qSkinCool = coolingActual * coolingHealth * 350.0 * max(0.0, tempSkin - T_COOLANT)
        val qRad = 0.85 * SIGMA * A_SKIN *
            ((tempSkin + 273.15).pow(4) - (T_AMB + 273.15).pow(4))
        val hConv = (2.5 + 30.0 * (rho / 1.225) * sqrt(max(speed, 0.0) / 100.0)).coerceAtMost(80.0)
        val qConv = hConv * A_SKIN * (tempSkin - T_AMB)
        tempSkin += (qAero - qSkinCool - qRad - qConv -
            60.0 * (tempSkin - tempCoil)) / C_TH_SKIN * h

        val qBattHeat = abs(pBatt) * 0.045 + 400.0
        val qBattCool = (150.0 + 500.0 * coolingActual * coolingHealth) * max(0.0, tempBatt - T_COOLANT)
        tempBatt += (qBattHeat - qBattCool) / C_TH_BATT * h

        // kerusakan deterministik saat melewati batas material
        if (tempCoil > 150.0) {
            // demagnetisasi ireversibel NdFeB kelas SH di atas ±150 °C
            magnetHealth = max(0.5, magnetHealth - h * 0.002 * exp((tempCoil - 150.0) / 25.0))
        }
        if (tempCoil > 155.0) {
            insulationDamage += h * 0.0006 * 2.0.pow((tempCoil - 155.0) / 10.0)
        }
        if (gapMm < 1.0 && speed > 30.0) {
            contactDamage += h * 0.01 * (1.0 - gapMm) * (speed / 200.0)
        }
        // kelelahan: aturan Miner sederhana, siklus segmen jalur 25 m
        if (stressRatio > 0.7) {
            val cycles = speed / 25.0 * h
            fatigue += cycles * ((stressRatio - 0.7) / 0.3).pow(3) / 2.0e6
        }
        integrity = (1.0 - 0.55 * fatigue - insulationDamage - contactDamage -
            0.3 * (1.0 - magnetHealth)).coerceIn(0.0, 1.0)

        // peluang kejadian: integrasi laju bahaya selama selang simulasi
        cumHazardFault += hazardFault * h
        cumHazardCritical += hazardCritical * h
        missionFaultProb = 1.0 - exp(-cumHazardFault)
        missionFailureProb = 1.0 - exp(-cumHazardCritical)

        if (rng.nextDouble() < 1.0 - exp(-hazardFault * h)) {
            applyFault(pickWeighted(faultRates))
        }
        if (!crashed && rng.nextDouble() < 1.0 - exp(-hazardCritical * h)) {
            applyCritical(pickWeighted(criticalRates))
        }

        // batas keras material / struktur
        when {
            tempBatt > 130.0 -> endRun("Thermal runaway baterai Li-ion", true)
            tempCoil > 260.0 -> endRun("Isolasi kumparan terbakar", true)
            tempSkin > 350.0 -> endRun("Kulit kapsul kehilangan kekuatan pada suhu tinggi", true)
            lateralAccel > 35.0 -> endRun("Beban lateral melewati kekuatan pemandu", true)
            gapMm <= 0.0 && speed > 80.0 -> endRun("Kapsul menyentuh jalur pada kecepatan tinggi", true)
            integrity <= 0.05 -> endRun("Kerusakan kumulatif melewati batas struktur", true)
        }
        updateActiveFault()
    }

    private fun pickWeighted(rates: DoubleArray): Int {
        val total = rates.sum()
        if (total <= 0.0) return 0
        var x = rng.nextDouble() * total
        for (i in rates.indices) {
            x -= rates[i]
            if (x <= 0.0) return i
        }
        return rates.size - 1
    }

    companion object {
        const val G = 9.80665
        const val M0 = 1000.0              // massa kapsul uji tanpa awak (kg)
        const val A_FRONT = 3.8            // luas depan, diameter ±2,2 m (m²)
        const val A_SKIN = 28.0            // luas kulit untuk radiasi (m²)
        const val TRACK_RADIUS = 15_000.0  // jari-jari jalur uji melingkar (m)
        const val TRACK_CIRCUMFERENCE = 94_247.7796  // 2πR (m)
        const val GAP_NOMINAL_MM = 10.0    // celah levitasi nominal (mm)

        const val P_ATM = 101_325.0
        const val R_GAS = 287.05           // konstanta gas spesifik udara (J/kg·K)
        const val T_GAS_K = 293.15
        const val T_AMB = 20.0
        const val SPEED_OF_SOUND = 343.0   // pada 20 °C (m/s)

        const val F_RATED = 20_000.0       // gaya motor linear nominal (N)
        const val I_RATED = 800.0          // arus nominal (A)
        const val R_COIL_20 = 0.04         // hambatan ekivalen kumparan pada 20 °C (Ω)
        const val ALPHA_CU = 0.00393       // koefisien suhu tembaga (1/K)
        const val POLE_PITCH = 0.6         // jarak kutub motor (m)
        const val CONTROL_DELAY_S = 0.0004 // tunda sensor + inverter (s)
        const val KE = 6.5                 // konstanta back-EMF (V per m/s)
        const val V_BUS = 3_200.0          // tegangan bus inverter (V)
        const val ETA_CONV = 0.94          // efisiensi konverter

        const val P_TRACK_MAX = 7.0e6      // daya gardu jalur maksimum (W)
        const val P_PICKUP_MAX = 130_000.0 // pickup induktif maksimum (W)
        const val P_STATION_CHARGE = 30_000.0
        const val ETA_PICKUP = 0.88
        const val P_CHARGE_MAX = 50_000.0  // 1C untuk baterai 50 kWh

        // baterai Li-ion 200 kg × 250 Wh/kg = 50 kWh
        const val E_CAP = 50_000.0 * 3600.0
        const val E_START_FRAC = 0.65

        const val T_COOLANT = 12.0         // pendingin cair, bukan kriogenik
        const val UA_COIL_MAX = 1_800.0    // konduktansi pendingin koil maks (W/K)
        const val COP_CHILLER = 3.0
        const val C_TH_COIL = 81_000.0     // 180 kg logam, cp ±450 (J/K)
        const val C_TH_SKIN = 225_000.0    // 250 kg aluminium, cp 900 (J/K)
        const val C_TH_BATT = 200_000.0    // 200 kg sel, cp ±1000 (J/K)
        const val SIGMA = 5.670374419e-8   // konstanta Stefan-Boltzmann

        const val T_COIL_LIMIT = 150.0     // batas magnet NdFeB SH / isolasi
        const val Q_DESIGN = 20_000.0      // tekanan dinamis desain (Pa)
        const val A_LAT_DESIGN = 12.0      // akselerasi lateral desain (m/s²)
        const val A_LONG_DESIGN = 20.0     // akselerasi longitudinal desain (m/s²)
    }
}
