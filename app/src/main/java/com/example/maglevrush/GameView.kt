package com.example.maglevrush

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Tampilan berupa panel instrumen: angka dan pengaturan, bukan grafis.
 * Seluruhnya digambar lewat kode (Canvas), tanpa asset.
 */
class GameView(context: Context) : View(context) {

    private val sim = Sim()
    private val sound = Sound()
    private val prefs = context.getSharedPreferences("maglev2", Context.MODE_PRIVATE)
    private val d = resources.displayMetrics.density

    private var running = true
    private var launched = false
    private var muted = false
    private var lastNanos = 0L
    private var crashNanos = 0L
    private var crashCause = ""

    private var w = 0f
    private var h = 0f
    private var mx = 0f

    // tata letak
    private var gaugeTop = 0f
    private var gridTop = 0f
    private var rowH = 0f
    private var slLeft = 0f
    private var slRight = 0f
    private var slTop = 0f
    private var slBand = 0f
    private val launchRect = RectF()
    private val muteRect = RectF()
    private val aiRect = RectF()
    private val keyRect = RectF()
    private val pointerSlider = HashMap<Int, Int>()

    // ---------- AI pengendali parameter ----------
    private var aiEnabled = false
    @Volatile private var aiStatus = "AI mati: atur slider sendiri, atau hidupkan AI"
    @Volatile private var aiTargets: AiTargets? = null
    @Volatile private var aiBusy = false
    @Volatile private var nextAiCallMs = 0L
    @Volatile private var aiTargetsAtMs = 0L

    // peta mini
    private var mcx = 0f
    private var mcy = 0f
    private var mr = 0f
    private var msl = 0f

    private val cBg = Color.rgb(5, 7, 13)
    private val cPanel = Color.rgb(13, 18, 31)
    private val cDim = Color.rgb(140, 160, 205)
    private val cAccent = Color.rgb(61, 123, 255)
    private val cOk = Color.rgb(80, 230, 140)
    private val cWarn = Color.rgb(255, 190, 60)
    private val cBad = Color.rgb(255, 80, 80)
    private val cGold = Color.rgb(255, 205, 90)

    private val sans = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    private val sansBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    private val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tmp = RectF()
    private val pt = FloatArray(2)

    private class Cell(val label: String, val value: String, val color: Int)

    private val sliderLabels = arrayOf(
        "ARUS KUMPARAN", "FASE MAGNET", "PENDINGIN KRIOGENIK", "VAKUM TABUNG", "BENTUK HIDUNG  (tumpul ke runcing)"
    )

    init {
        sim.setBest(loadBest())
        sim.reset()
    }

    // ---------- siklus hidup ----------

    fun pauseGame() {
        running = false
        saveBest()
        sound.stop()
    }

    fun resumeGame() {
        running = true
        lastNanos = 0L
        if (!muted) sound.start()
        postInvalidateOnAnimation()
    }

    fun release() {
        sound.stop()
    }

    private fun loadBest(): Double =
        java.lang.Double.longBitsToDouble(prefs.getLong("bestU", java.lang.Double.doubleToRawLongBits(0.0)))

    private fun saveBest() {
        if (sim.bestU > loadBest()) {
            prefs.edit().putLong("bestU", java.lang.Double.doubleToRawLongBits(sim.bestU)).apply()
        }
    }

    // ---------- ukuran ----------

    override fun onSizeChanged(nw: Int, nh: Int, ow: Int, oh: Int) {
        w = nw.toFloat()
        h = nh.toFloat()
        mx = w * 0.05f

        gaugeTop = h * 0.318f
        gridTop = h * 0.362f
        rowH = (h * 0.638f - gridTop) / 7f
        slLeft = w * 0.07f
        slRight = w * 0.93f
        slTop = h * 0.652f
        slBand = (h * 0.985f - slTop) / 5f

        launchRect.set(w * 0.2f, h * 0.250f, w * 0.8f, h * 0.250f + 44f * d)
        muteRect.set(0f, 0f, w * 0.45f, h * 0.052f)
        aiRect.set(mx, h * 0.056f, w * 0.38f, h * 0.056f + 36f * d)
        keyRect.set(w * 0.40f, h * 0.056f, w * 0.70f, h * 0.056f + 36f * d)

        // peta jalur jauh lebih besar dari sebelumnya (dulu lebarnya cuma
        // 10% layar): sekarang sekitar 21% lebar x 12% tinggi layar
        val mapW = w * 0.21f
        val mapH = h * 0.118f
        mr = min(mapW / 2f, mapH * 0.42f)
        msl = max(12f * d, mapH - 2f * mr)
        mcx = w - mx - mr
        mcy = h * 0.004f + mapH / 2f
    }

    // ---------- input ----------

    private fun sliderAt(y: Float): Int {
        for (i in 0..4) {
            val top = slTop + i * slBand
            if (y >= top && y < top + slBand) return i
        }
        return -1
    }

    private fun setSlider(i: Int, x: Float) {
        val v = ((x - slLeft) / (slRight - slLeft)).coerceIn(0f, 1f).toDouble()
        when (i) {
            0 -> sim.current = v
            1 -> sim.phase = v
            2 -> sim.cooling = v
            3 -> sim.vacuum = v
            4 -> sim.nose = v
        }
    }

    private fun sliderValue(i: Int): Float = when (i) {
        0 -> sim.current.toFloat()
        1 -> sim.phase.toFloat()
        2 -> sim.cooling.toFloat()
        3 -> sim.vacuum.toFloat()
        else -> sim.nose.toFloat()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = e.actionIndex
                val x = e.getX(idx)
                val y = e.getY(idx)
                if (sim.crashed && !aiRect.contains(x, y) && !keyRect.contains(x, y)) {
                    if (System.nanoTime() - crashNanos > 800_000_000L) {
                        saveBest()
                        sim.reset()
                        launched = false
                    }
                } else if (!launched && launchRect.contains(x, y)) {
                    launched = true
                } else if (aiRect.contains(x, y)) {
                    toggleAi()
                } else if (keyRect.contains(x, y)) {
                    showApiKeyDialog()
                } else if (muteRect.contains(x, y)) {
                    muted = !muted
                    if (muted) sound.stop() else if (running) sound.start()
                } else {
                    val s = sliderAt(y)
                    if (s >= 0) {
                        // sentuhan manual mengambil alih dari AI
                        if (aiEnabled) {
                            aiEnabled = false
                            aiStatus = "AI mati: kamu mengambil alih manual"
                        }
                        pointerSlider[e.getPointerId(idx)] = s
                        setSlider(s, x)
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    val s = pointerSlider[e.getPointerId(i)] ?: continue
                    setSlider(s, e.getX(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                pointerSlider.remove(e.getPointerId(e.actionIndex))
            MotionEvent.ACTION_CANCEL -> pointerSlider.clear()
        }
        return true
    }

    // ---------- AI pengendali ----------

    private fun apiKey(): String = prefs.getString("ai_api_key", "") ?: ""
    private fun aiProvider(): AiProvider = AiProvider.fromName(prefs.getString("ai_provider", null))
    private fun aiModel(): String =
        prefs.getString("ai_model", null)?.takeIf { it.isNotBlank() } ?: aiProvider().defaultModel

    private fun toggleAi() {
        aiEnabled = !aiEnabled
        if (aiEnabled) {
            nextAiCallMs = 0L
            aiStatus = if (apiKey().isBlank())
                "AI hidup: autopilot lokal (tanpa API key)"
            else
                "AI hidup: ${aiProvider().label} + pagar pengaman lokal"
        } else {
            aiStatus = "AI mati: atur slider sendiri, atau hidupkan AI"
        }
    }

    /** Gerakkan parameter menuju target AI secara halus, tiap frame. */
    private fun updateAi(dtReal: Double) {
        if (!aiEnabled || sim.crashed) return
        maybeCallExternalAi()

        val now = System.currentTimeMillis()
        val external = aiTargets
        val fresh = external != null && now - aiTargetsAtMs < 25_000L
        val target = if (fresh) AiPilot.guard(sim, external!!) else AiPilot.localTargets(sim)

        fun move(cur: Double, goal: Double, rate: Double): Double {
            val step = rate * dtReal
            return when {
                goal > cur -> min(goal, cur + step)
                goal < cur -> max(goal, cur - step)
                else -> cur
            }
        }
        sim.current = move(sim.current, target.current, 2.0)
        sim.phase = move(sim.phase, target.phase, 3.0)
        sim.cooling = move(sim.cooling, target.cooling, 2.5)
        sim.vacuum = move(sim.vacuum, target.vacuum, 2.5)
        sim.nose = move(sim.nose, target.nose, 2.0)
    }

    /** Minta parameter ke AI eksternal tiap ~10 detik, di thread latar. */
    private fun maybeCallExternalAi() {
        val key = apiKey()
        if (key.isBlank() || !launched || aiBusy) return
        val now = System.currentTimeMillis()
        if (now < nextAiCallMs) return
        aiBusy = true
        nextAiCallMs = now + 10_000L
        val provider = aiProvider()
        val model = aiModel()
        Thread {
            try {
                val t = AiPilot.requestExternal(provider, key, model, sim)
                aiTargets = t
                aiTargetsAtMs = System.currentTimeMillis()
                aiStatus = "AI ${provider.label}: ${t.reason}"
            } catch (e: Exception) {
                // kuota habis / key salah / offline: autopilot lokal tetap jalan
                aiStatus = "AI eksternal gagal (${e.message ?: "error"}), autopilot lokal aktif"
                nextAiCallMs = System.currentTimeMillis() + 30_000L
            } finally {
                aiBusy = false
            }
        }.apply { isDaemon = true; start() }
    }

    /** Dialog isi API key: pilih penyedia gratis, tempel key, simpan di HP ini saja. */
    private fun showApiKeyDialog() {
        val pad = (18f * d).toInt()
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        layout.addView(TextView(context).apply {
            text = "API key disimpan hanya di HP ini dan hanya dikirim ke penyedia " +
                "yang kamu pilih. Kosongkan untuk memakai autopilot lokal gratis tanpa API key. " +
                "Key gratis bisa dibuat di Google AI Studio (Gemini), console.groq.com (Groq), " +
                "atau openrouter.ai (OpenRouter)."
            textSize = 13f
        })

        val providers = AiProvider.values()
        val radio = RadioGroup(context).apply { orientation = RadioGroup.VERTICAL }
        providers.forEachIndexed { i, p ->
            radio.addView(RadioButton(context).apply {
                id = i
                text = p.label
            })
        }
        radio.check(providers.indexOf(aiProvider()))
        layout.addView(radio)

        val keyInput = EditText(context).apply {
            hint = "Tempel API key di sini"
            setText(apiKey())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        layout.addView(keyInput)

        val modelInput = EditText(context).apply {
            hint = "Model"
            setText(aiModel())
            setSingleLine(true)
        }
        layout.addView(modelInput)

        radio.setOnCheckedChangeListener { _, checkedId ->
            modelInput.setText(providers[checkedId].defaultModel)
        }

        AlertDialog.Builder(context)
            .setTitle("API Key AI Pengendali")
            .setView(layout)
            .setPositiveButton("Simpan") { _, _ ->
                val provider = providers[radio.checkedRadioButtonId.coerceIn(0, providers.size - 1)]
                prefs.edit()
                    .putString("ai_provider", provider.name)
                    .putString("ai_api_key", keyInput.text.toString().trim())
                    .putString("ai_model", modelInput.text.toString().trim()
                        .ifBlank { provider.defaultModel })
                    .apply()
                nextAiCallMs = 0L
                aiTargets = null
                aiStatus = if (apiKey().isBlank())
                    "API key kosong: autopilot lokal yang mengendalikan"
                else
                    "API key ${provider.label} tersimpan. Hidupkan AI untuk memakainya"
                Toast.makeText(context, "Pengaturan AI tersimpan", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Hapus key") { _, _ ->
                prefs.edit().remove("ai_api_key").apply()
                aiTargets = null
                aiStatus = "API key dihapus: autopilot lokal yang mengendalikan"
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // ---------- loop ----------

    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        if (running) {
            if (lastNanos != 0L) {
                val dt = min(0.05, (now - lastNanos) / 1e9)
                updateAi(dt)
                if (launched && !sim.crashed) {
                    sim.step(dt)
                    if (sim.crashed) onCrash(now)
                } else {
                    sim.refresh()
                }
            }
            lastNanos = now
        }
        updateSound()

        canvas.drawColor(cBg)
        drawHeader(canvas)
        drawGauges(canvas)
        drawGrid(canvas)
        drawSliders(canvas)
        if (sim.crashed) drawCrash(canvas)

        if (running) postInvalidateOnAnimation()
    }

    private fun onCrash(now: Long) {
        crashNanos = now
        crashCause = when {
            sim.tempC > Sim.T_LIM -> "Panas berlebih: struktur meleleh"
            sim.dynQ > Sim.Q_MAX -> "Tekanan dinamis melewati batas struktur"
            else -> "Kerusakan struktur"
        }
        saveBest()
        if (!muted) sound.boom = 1.0
    }

    private fun updateSound() {
        val active = launched && !sim.crashed && !muted
        if (!active) {
            sound.amp = 0.0
            sound.noise = 0.0
            sound.beepHz = 0.0
            return
        }
        val s = log10(1.0 + sim.speed / 10.0) / log10(1.0 + Sim.C / 10.0)
        sound.freq = 55.0 + 520.0 * s
        sound.amp = 0.04 + 0.30 * sim.current * sim.efficiency
        sound.noise = (sim.dynQ / Sim.Q_MAX).coerceIn(0.0, 1.0) * 0.8
        when {
            sim.tempC > 420.0 || sim.integrity < 0.4 -> { sound.beepHz = 1300.0; sound.beepRate = 8.0 }
            sim.tempC > 350.0 -> { sound.beepHz = 880.0; sound.beepRate = 3.0 }
            else -> sound.beepHz = 0.0
        }
    }

    // ---------- helper gambar ----------

    private fun txt(
        c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int,
        align: Paint.Align = Paint.Align.LEFT, face: Typeface = sansBold, maxW: Float = 0f
    ) {
        tp.typeface = face
        tp.textSize = size
        tp.color = color
        tp.textAlign = align
        if (maxW > 0f) {
            while (tp.measureText(s) > maxW && tp.textSize > size * 0.4f) tp.textSize *= 0.94f
        }
        c.drawText(s, x, y, tp)
    }

    private fun lerpColor(a: Int, b: Int, t: Float): Int {
        val k = max(0f, min(1f, t))
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt()
        )
    }

    private fun tempColor(t: Double): Int = when {
        t < 0.0 -> Color.rgb(90, 170, 255)
        t < 200.0 -> cOk
        t < 400.0 -> cWarn
        else -> cBad
    }

    // ---------- header ----------

    private fun drawHeader(c: Canvas) {
        txt(c, "MAGLEV RUSH", mx, h * 0.030f, 13f * d, cDim)
        txt(c, if (muted) "SUARA: MATI (ketuk)" else "SUARA: HIDUP (ketuk)", mx, h * 0.030f + 15f * d, 9f * d, cDim, face = sans)
        drawMiniTrack(c)
        drawAiControls(c)

        val sp = Fmt.speed(sim.u)
        txt(c, "KECEPATAN  ·  skala " + sp.scale, mx, h * 0.156f, 10.5f * d, cDim)
        txt(c, "WAKTU " + Fmt.warp(sim.warp), w - mx, h * 0.156f, 10.5f * d, cDim, Paint.Align.RIGHT)
        txt(c, sp.main, w / 2f, h * 0.201f, 38f * d, Color.WHITE, Paint.Align.CENTER, mono, w * 0.92f)
        txt(c, sp.alt, w / 2f, h * 0.224f, 11.5f * d, cDim, Paint.Align.CENTER, mono, w * 0.94f)
        txt(c, "REKOR  " + Fmt.speed(sim.bestU).main, w / 2f, h * 0.242f, 12f * d, cGold, Paint.Align.CENTER, mono, w * 0.9f)

        if (!launched && !sim.crashed) {
            fill.color = cAccent
            c.drawRoundRect(launchRect, 12f * d, 12f * d, fill)
            txt(c, "LUNCURKAN", w / 2f, launchRect.centerY() + 6f * d, 17f * d, Color.WHITE, Paint.Align.CENTER)
        } else if (launched && !sim.crashed) {
            val (msg, col) = hint()
            txt(c, msg, w / 2f, h * 0.286f, 12f * d, col, Paint.Align.CENTER, sansBold, w * 0.94f)
        }
    }

    private fun drawAiControls(c: Canvas) {
        fun button(rect: RectF, label: String, active: Boolean) {
            fill.color = if (active) cAccent else cPanel
            c.drawRoundRect(rect, 10f * d, 10f * d, fill)
            stroke.color = if (active) cAccent else Color.rgb(40, 60, 110)
            stroke.strokeWidth = 1.5f * d
            c.drawRoundRect(rect, 10f * d, 10f * d, stroke)
            txt(
                c, label, rect.centerX(), rect.centerY() + 4.5f * d, 11f * d,
                Color.WHITE, Paint.Align.CENTER, sansBold, rect.width() - 12f * d
            )
        }
        button(aiRect, if (aiEnabled) "AI: HIDUP" else "AI: MATI (ketuk)", aiEnabled)
        button(keyRect, if (apiKey().isBlank()) "API KEY: KOSONG" else "API KEY: TERISI", apiKey().isNotBlank())
        txt(
            c, aiStatus, mx, aiRect.bottom + 15f * d, 9f * d,
            if (aiEnabled) cOk else cDim, Paint.Align.LEFT, sans, w * 0.62f
        )
    }

    private fun hint(): Pair<String, Int> {
        val q = sim.dynQ / Sim.Q_MAX
        return when {
            sim.tempC > 450.0 -> "SUHU KRITIS: naikkan PENDINGIN atau kurangi ARUS" to cBad
            q > 1.0 -> "TEKANAN DINAMIS MELEWATI BATAS: naikkan VAKUM" to cBad
            q > 0.75 -> "Tekanan dinamis tinggi: naikkan VAKUM" to cWarn
            sim.tempC > 350.0 -> "Suhu naik: PENDINGIN, VAKUM, atau hidung TUMPUL" to cWarn
            sim.efficiency < 0.5 && sim.current > 0.1 -> "Fase tidak selaras: geser FASE MAGNET" to cWarn
            sim.pBatt < 0.0 && sim.speed > 0.0 ->
                "Baterai mengisi dari jalur ▲ " + Fmt.si(-sim.pBatt, "W") to cOk
            else -> "Kapsul stabil" to cOk
        }
    }

    /** Titik di jalur oval untuk posisi putaran 0..1, ditulis ke [out]. */
    private fun trackPoint(pos: Double, out: FloatArray) {
        val perim = 2f * msl + 2f * PI.toFloat() * mr
        val s = (((pos % 1.0) + 1.0) % 1.0).toFloat() * perim
        val arc = PI.toFloat() * mr
        when {
            s < msl -> { out[0] = mcx + mr; out[1] = mcy + msl / 2f - s }
            s < msl + arc -> {
                val a = -(s - msl) / mr
                out[0] = mcx + mr * cos(a); out[1] = mcy - msl / 2f + mr * sin(a)
            }
            s < 2f * msl + arc -> { out[0] = mcx - mr; out[1] = mcy - msl / 2f + (s - msl - arc) }
            else -> {
                val a = PI.toFloat() - (s - 2f * msl - arc) / mr
                out[0] = mcx + mr * cos(a); out[1] = mcy + msl / 2f + mr * sin(a)
            }
        }
    }

    private fun drawMiniTrack(c: Canvas) {
        val l = mcx - mr
        val r = mcx + mr
        val t = mcy - msl / 2f - mr
        val b = mcy + msl / 2f + mr

        // panel peta
        fill.color = cPanel
        tmp.set(l - 9f * d, t - 4f * d, r + 9f * d, b + 16f * d)
        c.drawRoundRect(tmp, 12f * d, 12f * d, fill)
        txt(c, "PETA JALUR", mcx, b + 12f * d, 8f * d, cDim, Paint.Align.CENTER)

        // jalur: garis tebal berpendar plus rel dalam
        stroke.color = Color.rgb(28, 48, 96)
        stroke.strokeWidth = 10f * d
        c.drawRoundRect(l, t, r, b, mr, mr, stroke)
        stroke.color = Color.rgb(90, 140, 255)
        stroke.strokeWidth = 3.5f * d
        c.drawRoundRect(l, t, r, b, mr, mr, stroke)

        // penanda stasiun pengisi di empat sisi jalur
        fill.color = cGold
        for (p in doubleArrayOf(0.0, 0.25, 0.5, 0.75)) {
            trackPoint(p, pt)
            c.drawCircle(pt[0], pt[1], 3.5f * d, fill)
        }

        // ekor cahaya di belakang kapsul
        val tail = FloatArray(2)
        for (i in 5 downTo 1) {
            trackPoint(sim.lapPos - i * 0.012, tail)
            fill.color = Color.argb(28 + (5 - i) * 22, 90, 220, 255)
            c.drawCircle(tail[0], tail[1], (8f - i) * d, fill)
        }

        // kapsulnya sendiri: besar dan jelas terlihat
        trackPoint(sim.lapPos, pt)
        fill.color = Color.argb(90, 90, 220, 255)
        c.drawCircle(pt[0], pt[1], 14f * d, fill)
        fill.color = if (sim.crashed) cBad else Color.rgb(90, 220, 255)
        c.drawCircle(pt[0], pt[1], 8.5f * d, fill)
        fill.color = Color.WHITE
        c.drawCircle(pt[0], pt[1], 3.5f * d, fill)
    }

    // ---------- indikator ----------

    private fun drawGauges(c: Canvas) {
        val colW = (w - 2f * mx) / 3f
        val items = arrayOf(
            Triple("SUHU", Fmt.f("%.0f °C", sim.tempC), ((sim.tempC + 200.0) / 900.0).toFloat()),
            Triple("UTUH", Fmt.f("%.0f%%", sim.integrity * 100.0), sim.integrity.toFloat()),
            Triple(
                if (launched && sim.pBatt < 0.0) "BATERAI ▲ ISI" else "BATERAI",
                Fmt.f("%.0f%%", sim.energy / Sim.E_CAP * 100.0),
                (sim.energy / Sim.E_CAP).toFloat()
            )
        )
        for (i in 0..2) {
            val x0 = mx + i * colW
            val x1 = x0 + colW - 10f * d
            val (label, value, frac) = items[i]
            txt(c, label, x0, gaugeTop + 10f * d, 9.5f * d, cDim)
            val col = when (i) {
                0 -> tempColor(sim.tempC)
                1 -> lerpColor(cBad, cOk, sim.integrity.toFloat())
                else -> lerpColor(cBad, cAccent, (sim.energy / Sim.E_CAP).toFloat() * 2f)
            }
            txt(c, value, x1, gaugeTop + 10f * d, 11f * d, col, Paint.Align.RIGHT, mono)

            val by = gaugeTop + 17f * d
            fill.color = Color.rgb(25, 32, 50)
            tmp.set(x0, by, x1, by + 6f * d)
            c.drawRoundRect(tmp, 3f * d, 3f * d, fill)
            fill.color = col
            tmp.set(x0, by, x0 + (x1 - x0) * frac.coerceIn(0f, 1f), by + 6f * d)
            c.drawRoundRect(tmp, 3f * d, 3f * d, fill)
            if (i == 0) {
                val tx = x0 + (x1 - x0) * ((Sim.T_LIM + 200.0) / 900.0).toFloat()
                stroke.color = cBad
                stroke.strokeWidth = 1.5f * d
                c.drawLine(tx, by - 3f * d, tx, by + 9f * d, stroke)
            }
        }
    }

    private fun drawGrid(c: Canvas) {
        val q = sim.dynQ / Sim.Q_MAX
        val batt = if (sim.pBatt >= 0.0) "pakai ▼ " + Fmt.si(sim.pBatt, "W") else "isi ▲ " + Fmt.si(-sim.pBatt, "W")
        val qCol = if (q > 1.0) cBad else if (q > 0.75) cWarn else Color.WHITE
        val cells = listOf(
            Cell("HAMBATAN KOIL", Fmt.si(sim.rCoil, "Ω"), Color.WHITE),
            Cell("EFISIENSI FASE", Fmt.f("%.0f%%", sim.efficiency * 100.0),
                lerpColor(cBad, cOk, sim.efficiency.toFloat())),
            Cell("GAYA DORONG", Fmt.si(sim.thrust, "N"), Color.WHITE),
            Cell("GAYA HAMBAT", Fmt.si(sim.drag, "N"), Color.WHITE),
            Cell("DAYA TERPAKAI", Fmt.si(sim.pElec, "W"), Color.WHITE),
            Cell("BATERAI", batt, if (sim.pBatt > 0.0) cWarn else cOk),
            Cell("PENGISIAN JALUR", Fmt.si(sim.pRegen, "W"), cOk),
            Cell("TEKANAN UDARA", Fmt.pressure(sim.pressure), Color.WHITE),
            Cell("TEKANAN DINAMIS", Fmt.f("%.0f%% batas", q * 100.0), qCol),
            Cell("PANAS MASUK", Fmt.si(sim.qAero + sim.qJoule, "W"), Color.WHITE),
            Cell("PENDINGINAN", Fmt.si(sim.qCool, "W"), Color.rgb(90, 170, 255)),
            Cell("WAKTU STASIUN", Fmt.duration(sim.labTime), Color.WHITE),
            Cell("WAKTU KAPSUL", Fmt.duration(sim.properTime), Color.WHITE),
            Cell("JARAK", Fmt.distance(sim.distance), Color.WHITE)
        )
        val colW = (w - 2f * mx) / 2f
        val labelSize = min(9.5f * d, rowH * 0.22f)
        val valueSize = min(15f * d, rowH * 0.36f)
        for (i in cells.indices) {
            val row = i / 2
            val col = i % 2
            val x = mx + col * colW
            val top = gridTop + row * rowH
            fill.color = cPanel
            tmp.set(x, top + 2f * d, x + colW - 6f * d, top + rowH - 2f * d)
            c.drawRoundRect(tmp, 8f * d, 8f * d, fill)
            txt(c, cells[i].label, x + 10f * d, top + rowH * 0.38f, labelSize, cDim)
            txt(
                c, cells[i].value, x + 10f * d, top + rowH * 0.8f, valueSize,
                cells[i].color, Paint.Align.LEFT, mono, colW - 26f * d
            )
        }
    }

    // ---------- slider ----------

    private fun sliderText(i: Int): String = when (i) {
        0 -> Fmt.f("%.0f%%   %,.0f A", sim.current * 100.0, sim.current * Sim.I_RATED)
        1 -> Fmt.f("%.0f%%   efisiensi %.0f%%", sim.phase * 100.0, sim.efficiency * 100.0)
        2 -> Fmt.f("%.0f%%   koolan %.0f °C", sim.cooling * 100.0, Sim.T_COOLANT)
        3 -> Fmt.pressure(sim.pressure)
        else -> Fmt.f("%.0f%%   Cd %.2f", sim.nose * 100.0, sim.cd)
    }

    private fun drawSliders(c: Canvas) {
        for (i in 0..4) {
            val top = slTop + i * slBand
            val labelY = top + slBand * 0.3f
            val trackY = top + slBand * 0.68f

            txt(c, sliderLabels[i], slLeft, labelY, min(10.5f * d, slBand * 0.2f), cDim)
            txt(
                c, sliderText(i), slRight, labelY, min(12f * d, slBand * 0.22f), Color.WHITE,
                Paint.Align.RIGHT, mono, (slRight - slLeft) * 0.62f
            )

            stroke.color = Color.rgb(38, 52, 88)
            stroke.strokeWidth = 5f * d
            c.drawLine(slLeft, trackY, slRight, trackY, stroke)

            val v = sliderValue(i)
            val x = slLeft + (slRight - slLeft) * v
            stroke.color = cAccent
            c.drawLine(slLeft, trackY, x, trackY, stroke)

            fill.color = if (i == 1) lerpColor(cBad, Color.WHITE, sim.efficiency.toFloat()) else Color.WHITE
            c.drawCircle(x, trackY, 11f * d, fill)
        }
    }

    // ---------- kapsul hancur ----------

    private fun drawCrash(c: Canvas) {
        fill.color = Color.argb(205, 0, 0, 0)
        c.drawRect(0f, 0f, w, h, fill)

        txt(c, "KAPSUL HANCUR", w / 2f, h * 0.34f, 26f * d, cBad, Paint.Align.CENTER)
        txt(c, crashCause, w / 2f, h * 0.34f + 28f * d, 13f * d, Color.WHITE, Paint.Align.CENTER, sans, w * 0.9f)
        txt(c, "Puncak  " + Fmt.speed(sim.bestU).main, w / 2f, h * 0.34f + 62f * d, 17f * d, cGold, Paint.Align.CENTER, mono, w * 0.9f)
        txt(c, "Waktu stasiun  " + Fmt.duration(sim.labTime), w / 2f, h * 0.34f + 88f * d, 12f * d, cDim, Paint.Align.CENTER, mono, w * 0.9f)
        if (System.nanoTime() - crashNanos > 800_000_000L) {
            txt(c, "Ketuk untuk mengulang", w / 2f, h * 0.34f + 124f * d, 14f * d, Color.WHITE, Paint.Align.CENTER)
        }
    }
}
