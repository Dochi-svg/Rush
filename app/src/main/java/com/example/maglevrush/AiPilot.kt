package com.example.maglevrush

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.log10
import kotlin.math.max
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
     * Parameter aman tercepat menurut fisika simulasi:
     * arus penuh, fase tepat di titik optimum, pendingin penuh (koil dingin =
     * hambatan kecil), vakum cukup tinggi agar tekanan dinamis dan panas
     * aerodinamis jauh di bawah batas, bentuk hidung menyesuaikan kecepatan.
     */
    fun localTargets(sim: Sim): AiTargets {
        // hidung runcing enak di awal, tapi pada kecepatan ekstrem panas
        // aerodinamis yang membatasi, dan hidung tumpul membuang panas jauh
        // lebih sedikit sementara gaya hambatnya tetap jauh di bawah gaya
        // dorong di vakum tinggi
        val nose = if (sim.u > 0.5 || sim.qAero > 1e6 || sim.tempC > 250.0) 0.12 else 0.85

        // vakum minimum dari dua syarat sekaligus:
        // 1) tekanan dinamis <= 45% batas struktur
        // 2) panas aerodinamis <= 3 MW, jauh di bawah kemampuan pendingin
        // Syarat panas biasanya yang menentukan, dan harus dihitung dari
        // keadaan 1 atm lalu diskalakan logaritmik seperti slider vakum.
        val dynAtm = 0.5 * Sim.RHO0 * Sim.C * Sim.C * sim.u * sim.u
        val needDyn = if (dynAtm <= 0.45 * Sim.Q_MAX) 0.0
        else log10(dynAtm / (0.45 * Sim.Q_MAX)) / 21.0
        val heatFactor = 0.02 + 0.5 * nose * nose
        val cd = 1.0 - 0.9 * nose
        val qAeroAtm = heatFactor * dynAtm * cd * Sim.A_FRONT * sim.speed
        val needHeat = if (qAeroAtm <= 3e6) 0.0 else log10(qAeroAtm / 3e6) / 21.0
        // beri margin, dan naikkan lebih awal sebelum kecepatan membesar
        val vacuum = max(needDyn, needHeat).plus(0.03).coerceIn(0.35, 1.0)

        // kalau suhu sudah tinggi, turunkan arus sebentar sampai dingin lagi
        val current = when {
            sim.tempC > 430.0 -> 0.35
            sim.tempC > 360.0 -> 0.65
            else -> 1.0
        }
        return AiTargets(
            current = current,
            phase = sim.optimalPhase.coerceIn(0.0, 1.0),
            cooling = 1.0,
            vacuum = vacuum,
            nose = nose,
            reason = "autopilot lokal: parameter aman tercepat"
        )
    }

    /**
     * Pagar pengaman: paksa target AI eksternal tetap di dalam wilayah aman
     * dan cepat, apa pun jawaban modelnya.
     */
    fun guard(sim: Sim, t: AiTargets): AiTargets {
        val local = localTargets(sim)
        return AiTargets(
            // arus boleh diatur AI, tapi tidak di atas batas aman suhu
            current = min(t.current, local.current).coerceIn(0.0, 1.0),
            // fase harus dekat titik optimum, kalau tidak dorongan runtuh
            phase = t.phase.coerceIn(
                max(0.0, sim.optimalPhase - 0.10),
                min(1.0, sim.optimalPhase + 0.10)
            ),
            // pendingin minimal 70% supaya koil tidak kepanasan
            cooling = max(t.cooling, 0.7).coerceIn(0.0, 1.0),
            // vakum tidak boleh di bawah kebutuhan tekanan dinamis
            vacuum = max(t.vacuum, local.vacuum).coerceIn(0.0, 1.0),
            // saat panas aerodinamis besar, hidung dipaksa tumpul
            nose = if (sim.tempC > 300.0 || sim.qAero > 5e6) min(t.nose, 0.3)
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
            .put("beta_fraction_of_light_speed", sim.beta)
            .put("gamma_lorentz_factor", sim.gamma)
            .put("speed_m_per_s", sim.speed)
            .put("temperature_c", sim.tempC)
            .put("integrity_0_to_1", sim.integrity)
            .put("battery_percent", sim.energy / Sim.E_CAP * 100.0)
            .put("battery_net_watts_positive_means_draining", sim.pBatt)
            .put("track_charging_watts_while_moving", sim.pRegen)
            .put("dynamic_pressure_fraction_of_structural_limit", sim.dynQ / Sim.Q_MAX)
            .put("phase_efficiency_0_to_1", sim.efficiency)
            .put("optimal_phase_0_to_1", sim.optimalPhase)
            .put(
                "current_parameters_0_to_1", JSONObject()
                    .put("current", sim.current)
                    .put("phase", sim.phase)
                    .put("cooling", sim.cooling)
                    .put("vacuum", sim.vacuum)
                    .put("nose", sim.nose)
            )

        val system = "You control a relativistic maglev capsule in a physics game. " +
            "Goal: reach the highest possible gamma as fast as possible without destroying the capsule. " +
            "Keep temperature below 400 C and dynamic pressure below 0.8 of the structural limit. " +
            "The battery charges from the track while the capsule moves, faster at higher speed, " +
            "so power is not a reason to slow down. " +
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
