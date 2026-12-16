package com.example.maglevrush

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.min

/**
 * Otak AI pengendali parameter kapsul.
 *
 * Ada dua lapis:
 * 1. Autopilot lokal (selalu tersedia, gratis, tanpa API key): menghitung
 *    parameter aman tercepat langsung dari fisika simulasi.
 * 2. AI eksternal lewat API key pemain (Gemini / Groq / OpenRouter, semuanya
 *    punya free tier dan endpoint kompatibel OpenAI): setiap beberapa detik
 *    AI menerima keadaan kapsul dan mengembalikan parameter baru sebagai JSON.
 *
 * Hasil AI eksternal tetap melewati pagar pengaman lokal di GameView, jadi
 * jawaban AI yang buruk tidak bisa membuat kapsul hancur atau melambat jauh.
 */
enum class AiProvider(val label: String, val baseUrl: String, val defaultModel: String) {
    GEMINI(
        "Gemini (gratis)",
        "https://generativelanguage.googleapis.com/v1beta/openai",
        "gemini-3.8-flash"
    ),
    GROQ(
        "Groq (gratis)",
        "https://api.groq.com/openai/v1",
        "openai/gpt-oss-120b"
    ),
    OPENROUTER(
        "OpenRouter (gratis)",
        "https://openrouter.ai/api/v1",
        "openrouter/free"
    );

    companion object {
        fun fromName(name: String?): AiProvider =
            values().firstOrNull { it.name == name } ?: GEMINI
    }
}

/** Target lima parameter slider (masing-masing 0..1) plus alasan singkat AI. */
data class AiTargets(
    val current: Double,
    val phase: Double,
    val cooling: Double,
    val vacuum: Double,
    val nose: Double,
    val reason: String
)

object AiPilot {

    /**
     * Autopilot lokal berbasis batas rekayasa nyata:
     * target jelajah ±330 m/s (1.188 km/jam), akselerasi dibatasi ±4,5 m/s²,
     * suhu koil dijaga di bawah batas magnet, tekanan tabung sekitar
     * 50-400 Pa, dan risiko kegagalan dijaga rendah. AI tidak memakai arus
     * penuh hanya karena bisa: arus berlebih berarti panas I²R, beban
     * lateral, dan peluang fault yang naik eksponensial.
     */
    fun localTargets(sim: Sim): AiTargets {
        val targetSpeed = when {
            sim.tempCoil > 110.0 || sim.tempSkin > 110.0 || sim.gapMm < 3.5 -> 220.0
            sim.activeFault.isNotEmpty() -> 260.0
            else -> 330.0
        }
        val desiredAccel = ((targetSpeed - sim.speed) / 14.0).coerceIn(-1.5, 4.5)
        val neededThrust = max(0.0, Sim.M0 * desiredAccel + sim.drag + 80.0)
        var current = (neededThrust / Sim.F_RATED).coerceIn(0.0, 0.72)
        if (sim.tempCoil > 120.0) current = min(current, 0.15)
        else if (sim.tempCoil > 95.0) current = min(current, 0.35)
        if (sim.lateralAccel > 9.0) current = min(current, 0.20)
        if (sim.riskPerHour > 0.02) current = min(current, 0.25)

        // tekanan sasaran turun bersama kecepatan; slider vakum logaritmik
        // 0 = 101.325 Pa, 1 = ±10 Pa, jadi slider = log10(p_atm/p) / 4
        val pDesired = (7.5e6 / max(sim.speed, 80.0).pow(2)).coerceIn(50.0, 150.0)
        val vacuum = (log10(Sim.P_ATM / pDesired) / 4.0).coerceIn(0.70, 0.95)

        val cooling = max(
            (0.05 + (sim.tempCoil - 35.0) / 60.0),
            (sim.tempBatt - 30.0) / 40.0
        ).coerceIn(0.05, 1.0)
        val nose = when {
            sim.tempSkin > 90.0 -> 0.25
            sim.speed > 280.0 -> 0.50
            sim.speed > 180.0 -> 0.70
            else -> 0.85
        }
        return AiTargets(
            current = current,
            phase = sim.optimalPhase,
            cooling = cooling,
            vacuum = vacuum,
            nose = nose,
            reason = "autopilot lokal: jelajah aman ±330 m/s, risiko dijaga rendah"
        )
    }

    /**
     * Pagar pengaman: paksa target AI eksternal tetap di dalam selubung
     * operasi nyata, apa pun jawaban modelnya.
     */
    fun guard(sim: Sim, t: AiTargets): AiTargets {
        val local = localTargets(sim)
        return AiTargets(
            current = min(t.current, max(local.current, 0.45)).coerceIn(0.0, 1.0),
            phase = t.phase.coerceIn(
                max(0.0, sim.optimalPhase - 0.08),
                min(1.0, sim.optimalPhase + 0.08)
            ),
            cooling = if (sim.tempCoil > 80.0) max(t.cooling, 0.65)
            else t.cooling.coerceIn(0.15, 1.0),
            vacuum = max(t.vacuum, local.vacuum - 0.05).coerceIn(0.0, 1.0),
            nose = if (sim.tempSkin > 90.0) min(t.nose, 0.35)
            else t.nose.coerceIn(0.0, 1.0),
            reason = t.reason
        )
    }

    /**
     * Minta parameter baru ke AI eksternal. Dipanggil dari thread latar.
     * Melempar Exception dengan pesan singkat bila gagal (key salah, kuota
     * habis, tidak ada internet, jawaban tidak bisa dibaca).
     */
    fun requestExternal(
        provider: AiProvider,
        apiKey: String,
        model: String,
        sim: Sim
    ): AiTargets {
        val state = JSONObject()
            .put("speed_m_per_s", sim.speed)
            .put("speed_km_per_h", sim.speed * 3.6)
            .put("mach", sim.mach)
            .put("longitudinal_accel_m_per_s2", sim.accel)
            .put("lateral_accel_m_per_s2", sim.lateralAccel)
            .put("tube_pressure_pa", sim.pressure)
            .put("dynamic_pressure_pa", sim.dynQ)
            .put("coil_temperature_c_limit_150", sim.tempCoil)
            .put("skin_temperature_c", sim.tempSkin)
            .put("battery_temperature_c", sim.tempBatt)
            .put("battery_percent_50kwh_pack", sim.soc * 100.0)
            .put("battery_net_watts_positive_means_draining", sim.pBatt)
            .put("inductive_pickup_watts", sim.pRegen)
            .put("levitation_gap_mm_nominal_10", sim.gapMm)
            .put("stress_ratio_design_1", sim.stressRatio)
            .put("critical_failure_risk_percent_per_hour", sim.riskPerHour * 100.0)
            .put("mission_failure_probability_percent", sim.missionFailureProb * 100.0)
            .put("active_fault", sim.activeFault)
            .put("phase_efficiency", sim.efficiency)
            .put("optimal_phase_0_to_1", sim.optimalPhase)
            .put(
                "current_parameters_0_to_1", JSONObject()
                    .put("current", sim.current)
                    .put("phase", sim.phase)
                    .put("cooling", sim.cooling)
                    .put("vacuum", sim.vacuum)
                    .put("nose", sim.nose)
            )

        val system = "You control a real-physics maglev capsule in a vacuum tube test ring. " +
            "Goal: cruise near 330 m/s as safely as possible. Hard limits: coil below 120 C " +
            "(NdFeB magnets demagnetize irreversibly above about 150 C), battery below 55 C, " +
            "lateral acceleration below 9 m/s2, levitation gap above 3.5 mm, tube pressure " +
            "roughly 50-400 Pa. Failure probability rises exponentially when limits are pushed, " +
            "so do not use full current unless it is needed. The battery only charges from " +
            "surplus inductive pickup power, at most 50 kW. " +
            "Reply with ONLY a JSON object, no markdown, with numeric fields current, phase, cooling, " +
            "vacuum, nose (each 0 to 1) and a short reason string in Indonesian."

        val body = JSONObject()
            .put("model", model)
            .put("temperature", 0.2)
            .put("max_tokens", 220)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(
                        JSONObject().put("role", "user")
                            .put("content", "Capsule state:\n$state\nSet the parameters now.")
                    )
            )

        val url = URL(provider.baseUrl.trimEnd('/') + "/chat/completions")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 25_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $apiKey")
            if (provider == AiProvider.OPENROUTER) {
                setRequestProperty("X-Title", "Maglev Rush")
            }
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() }
            } ?: ""
            if (code !in 200..299) {
                throw IllegalStateException("API menjawab HTTP $code")
            }
            val content = JSONObject(text)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
            return parseTargets(content, sim)
        } finally {
            conn.disconnect()
        }
    }

    /** Ambil objek JSON pertama dari jawaban model, toleran terhadap teks tambahan. */
    private fun parseTargets(content: String, sim: Sim): AiTargets {
        val start = content.indexOf('{')
        val end = content.lastIndexOf('}')
        if (start < 0 || end <= start) throw IllegalStateException("jawaban AI bukan JSON")
        val o = JSONObject(content.substring(start, end + 1))
        fun num(key: String, fallback: Double): Double {
            val v = o.optDouble(key, fallback)
            return if (v.isNaN()) fallback else v.coerceIn(0.0, 1.0)
        }
        return AiTargets(
            current = num("current", sim.current),
            phase = num("phase", sim.optimalPhase),
            cooling = num("cooling", 1.0),
            vacuum = num("vacuum", 1.0),
            nose = num("nose", 0.92),
            reason = o.optString("reason", "AI eksternal").take(90)
        )
    }
}
