package com.example.maglevrush

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Seluruh tampilan digambar lewat kode (Canvas), tanpa asset. */
class GameView(context: Context) : View(context) {

    private val sim = Sim()
    private val prefs = context.getSharedPreferences("maglev", Context.MODE_PRIVATE)
    private val d = resources.displayMetrics.density

    private var running = true
    private var lastNanos = 0L
    private var crashNanos = 0L

    // Geometri lintasan (dihitung ulang saat ukuran berubah)
    private var cx = 0f
    private var cy = 0f
    private var r = 0f
    private var sl = 0f
    private var perim = 1f

    // Slider: 0 = magnet, 1 = daya, 2 = bentuk
    private val labels = arrayOf("MAGNET", "DAYA", "BENTUK")
    private var sliderLeft = 0f
    private var sliderRight = 0f
    private var sliderTop = 0f
    private var sliderBand = 0f
    private val pointerSlider = HashMap<Int, Int>()

    private val pt = FloatArray(3)

    private val bg = Paint().apply { color = Color.rgb(5, 7, 13) }
    private val trackGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Color.rgb(20, 36, 74)
    }
    private val trackLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Color.rgb(61, 123, 255)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        color = Color.WHITE
    }
    private val bodyPath = Path()

    init {
        sim.setBest(loadBest())
    }

    // ---------- siklus hidup ----------

    fun pauseGame() {
        running = false
        saveBest()
    }

    fun resumeGame() {
        running = true
        lastNanos = 0L
        postInvalidateOnAnimation()
    }

    private fun loadBest(): Double =
        java.lang.Double.longBitsToDouble(
            prefs.getLong("best", java.lang.Double.doubleToRawLongBits(Sim.START_P))
        )

    private fun saveBest() {
        if (sim.bestP > loadBest()) {
            prefs.edit().putLong("best", java.lang.Double.doubleToRawLongBits(sim.bestP)).apply()
        }
    }

    // ---------- ukuran ----------

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        cx = w / 2f
        cy = h * 0.37f
        r = w * 0.27f
        sl = h * 0.20f
        perim = 2f * sl + 2f * PI.toFloat() * r

        sliderLeft = w * 0.14f
        sliderRight = w * 0.86f
        sliderTop = h * 0.72f
        sliderBand = h * 0.085f

        trackGlow.strokeWidth = 14f * d
        trackLine.strokeWidth = 2.5f * d
    }

    // ---------- posisi di lintasan ----------

    /** Isi pt = [x, y, sudut arah dalam radian] untuk posisi u (0..1) di lintasan stadium. */
    private fun trackPoint(uIn: Float) {
        var u = uIn % 1f
        if (u < 0f) u += 1f
        val s = u * perim
        val arc = PI.toFloat() * r
        when {
            s < sl -> { // sisi kanan, naik
                pt[0] = cx + r; pt[1] = cy + sl / 2f - s
                pt[2] = atan2(-1f, 0f)
            }
            s < sl + arc -> { // setengah lingkaran atas
                val a = -(s - sl) / r
                pt[0] = cx + r * cos(a); pt[1] = cy - sl / 2f + r * sin(a)
                pt[2] = atan2(-cos(a), sin(a))
            }
            s < 2f * sl + arc -> { // sisi kiri, turun
                pt[0] = cx - r; pt[1] = cy - sl / 2f + (s - sl - arc)
                pt[2] = atan2(1f, 0f)
            }
            else -> { // setengah lingkaran bawah
                val a = PI.toFloat() - (s - 2f * sl - arc) / r
                pt[0] = cx + r * cos(a); pt[1] = cy + sl / 2f + r * sin(a)
                pt[2] = atan2(-cos(a), sin(a))
            }
        }
    }

    // ---------- input ----------

    private fun sliderAt(y: Float): Int {
        for (i in 0..2) {
            val top = sliderTop + i * sliderBand - sliderBand * 0.15f
            if (y >= top && y <= top + sliderBand) return i
        }
        return -1
    }

    private fun setSlider(i: Int, x: Float) {
        val v = ((x - sliderLeft) / (sliderRight - sliderLeft)).coerceIn(0f, 1f).toDouble()
        when (i) {
            0 -> sim.magnetLead = v
            1 -> sim.power = v
            2 -> sim.sharp = v
        }
    }

    private fun sliderValue(i: Int): Float = when (i) {
        0 -> sim.magnetLead.toFloat()
        1 -> sim.power.toFloat()
        else -> sim.sharp.toFloat()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = e.actionIndex
                if (sim.crashed) {
                    if (System.nanoTime() - crashNanos > 700_000_000L) {
                        saveBest()
                        sim.reset()
                        crashNanos = 0L
                    }
                } else {
                    val s = sliderAt(e.getY(idx))
                    if (s >= 0) {
                        pointerSlider[e.getPointerId(idx)] = s
                        setSlider(s, e.getX(idx))
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    val s = pointerSlider[e.getPointerId(i)] ?: continue
                    setSlider(s, e.getX(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                pointerSlider.remove(e.getPointerId(e.actionIndex))
            }
            MotionEvent.ACTION_CANCEL -> pointerSlider.clear()
        }
        return true
    }

    // ---------- gambar ----------

    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        if (running) {
            if (lastNanos != 0L) {
                val dt = min(0.05, (now - lastNanos) / 1e9)
                val wasCrashed = sim.crashed
                sim.step(dt)
                if (!wasCrashed && sim.crashed) {
                    crashNanos = now
                    saveBest()
                }
            }
            lastNanos = now
        }

        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)
        drawTrack(canvas)
        drawMagnet(canvas)
        drawTrain(canvas)
        drawHud(canvas)
        drawSliders(canvas)
        if (sim.crashed) drawCrash(canvas)

        if (running) postInvalidateOnAnimation()
    }

    private fun drawTrack(canvas: Canvas) {
        val l = cx - r
        val rr = cx + r
        val t = cy - sl / 2f - r
        val b = cy + sl / 2f + r
        canvas.drawRoundRect(l, t, rr, b, r, r, trackGlow)
        canvas.drawRoundRect(l, t, rr, b, r, r, trackLine)

        // Cincin cahaya saat kereta terlalu cepat untuk terlihat per frame
        val blur = ((sim.lapsPerSecond - 4.0) / 4.0).coerceIn(0.0, 1.0).toFloat()
        if (blur > 0f) {
            stroke.color = Color.argb((blur * 120).toInt(), 120, 200, 255)
            stroke.strokeWidth = 4f * d
            canvas.drawRoundRect(l, t, rr, b, r, r, stroke)
        }
    }

    private fun drawMagnet(canvas: Canvas) {
        val u = (sim.lapPos + sim.magnetLead * 0.2).toFloat()
        trackPoint(u)
        val eff = sim.efficiency.toFloat()
        val col = lerpColor(Color.rgb(255, 70, 70), Color.rgb(70, 255, 150), eff)

        // Sinar dari kereta ke magnet
        val mx = pt[0]
        val my = pt[1]
        val ang = pt[2]
        trackPoint(sim.lapPos.toFloat())
        stroke.color = Color.argb((40 + 160 * eff).toInt(), Color.red(col), Color.green(col), Color.blue(col))
        stroke.strokeWidth = (1f + 2f * eff) * d
        canvas.drawLine(pt[0], pt[1], mx, my, stroke)

        // Kumparan magnet
        canvas.save()
        canvas.translate(mx, my)
        canvas.rotate(Math.toDegrees(ang.toDouble()).toFloat())
        fill.color = Color.argb((60 + 120 * eff).toInt(), Color.red(col), Color.green(col), Color.blue(col))
        canvas.drawCircle(0f, 0f, 16f * d, fill)
        fill.color = col
        canvas.drawRoundRect(-4f * d, -11f * d, 4f * d, 11f * d, 2f * d, 2f * d, fill)
        canvas.restore()
    }

    private fun drawTrain(canvas: Canvas) {
        val speed = sim.speed.toFloat()
        val spacing = 0.004f + 0.012f * speed
        val bodyColor = when {
            sim.overheating -> lerpColor(Color.rgb(255, 150, 40), Color.rgb(255, 40, 40),
                if ((System.nanoTime() / 80_000_000L) % 2L == 0L) 0f else 1f)
            sim.overloaded -> Color.rgb(255, 220, 60)
            else -> Color.rgb(90, 220, 255)
        }

        // Jejak di belakang kereta
        for (i in 14 downTo 1) {
            trackPoint(sim.lapPos.toFloat() - i * spacing)
            val a = ((1f - i / 15f) * (0.15f + 0.45f * speed) * 255f).toInt()
            fill.color = Color.argb(a, Color.red(bodyColor), Color.green(bodyColor), Color.blue(bodyColor))
            canvas.drawCircle(pt[0], pt[1], (3f + 3f * (1f - i / 15f)) * d, fill)
        }

        trackPoint(sim.lapPos.toFloat())
        canvas.save()
        canvas.translate(pt[0], pt[1])
        canvas.rotate(Math.toDegrees(pt[2].toDouble()).toFloat())

        // Bentuk kereta berubah mengikuti slider BENTUK
        val half = 17f * d
        val wd = 6f * d
        val nose = (2f + 15f * sim.sharp.toFloat()) * d
        bodyPath.reset()
        bodyPath.moveTo(-half, -wd)
        bodyPath.lineTo(-half, wd)
        bodyPath.lineTo(half - nose, wd)
        bodyPath.lineTo(half, 0f)
        bodyPath.lineTo(half - nose, -wd)
        bodyPath.close()
        fill.color = bodyColor
        canvas.drawPath(bodyPath, fill)
        canvas.restore()
    }

    private fun drawHud(canvas: Canvas) {
        val w = width.toFloat()
        text.textAlign = Paint.Align.CENTER

        // Kecepatan sekarang
        text.color = Color.WHITE
        text.textSize = 30f * d
        canvas.drawText(String.format(Locale.US, "%.6f%% c", sim.speed * 100.0), w / 2f, 62f * d, text)

        text.textSize = 12f * d
        text.color = Color.rgb(150, 170, 210)
        canvas.drawText(
            String.format(Locale.US, "%,.0f km/s   |   gamma %.1f", sim.speed * 299792.458, sim.gamma),
            w / 2f, 84f * d, text
        )

        // Rekor
        val bestV = sim.bestP / sqrt(1.0 + sim.bestP * sim.bestP)
        text.textSize = 13f * d
        text.color = Color.rgb(255, 205, 90)
        canvas.drawText(String.format(Locale.US, "REKOR  %.6f%% c", bestV * 100.0), w / 2f, 106f * d, text)

        // Bar keutuhan kereta
        val bl = w * 0.25f
        val br = w * 0.75f
        val by = 120f * d
        fill.color = Color.rgb(25, 30, 45)
        canvas.drawRoundRect(bl, by, br, by + 6f * d, 3f * d, 3f * d, fill)
        val integ = sim.integrity.toFloat()
        fill.color = lerpColor(Color.rgb(255, 60, 60), Color.rgb(80, 230, 140), integ)
        canvas.drawRoundRect(bl, by, bl + (br - bl) * integ, by + 6f * d, 3f * d, 3f * d, fill)
    }

    private fun drawSliders(canvas: Canvas) {
        for (i in 0..2) {
            val top = sliderTop + i * sliderBand
            val y = top + sliderBand * 0.6f

            text.textAlign = Paint.Align.LEFT
            text.textSize = 11f * d
            text.color = Color.rgb(150, 170, 210)
            canvas.drawText(labels[i], sliderLeft, top + sliderBand * 0.25f, text)

            stroke.color = Color.rgb(40, 55, 90)
            stroke.strokeWidth = 4f * d
            stroke.strokeCap = Paint.Cap.ROUND
            canvas.drawLine(sliderLeft, y, sliderRight, y, stroke)

            val v = sliderValue(i)
            val x = sliderLeft + (sliderRight - sliderLeft) * v
            stroke.color = Color.rgb(61, 123, 255)
            canvas.drawLine(sliderLeft, y, x, y, stroke)

            fill.color = Color.WHITE
            canvas.drawCircle(x, y, 9f * d, fill)
        }
    }

    private fun drawCrash(canvas: Canvas) {
        val w = width.toFloat()
        fill.color = Color.argb(170, 0, 0, 0)
        canvas.drawRect(0f, 0f, w, height.toFloat(), fill)

        text.textAlign = Paint.Align.CENTER
        text.color = Color.rgb(255, 80, 80)
        text.textSize = 26f * d
        canvas.drawText("KERETA HANCUR", w / 2f, height * 0.40f, text)

        val bestV = sim.bestP / sqrt(1.0 + sim.bestP * sim.bestP)
        text.color = Color.rgb(255, 205, 90)
        text.textSize = 15f * d
        canvas.drawText(String.format(Locale.US, "Puncak  %.6f%% c", bestV * 100.0), w / 2f, height * 0.40f + 34f * d, text)

        if ((System.nanoTime() - crashNanos) > 700_000_000L) {
            text.color = Color.WHITE
            text.textSize = 13f * d
            canvas.drawText("Ketuk untuk ulang", w / 2f, height * 0.40f + 66f * d, text)
        }
    }

    private fun lerpColor(a: Int, b: Int, t: Float): Int {
        val k = max(0f, min(1f, t))
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt()
        )
    }
}
