package com.example.maglevrush

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Suara sintetis sederhana (tanpa file audio): dengung motor, desis udara,
 * bip peringatan, dan ledakan saat hancur. Parameternya diisi dari GameView.
 */
class Sound {
    @Volatile var freq = 60.0      // Hz, nada dasar dengung motor
    @Volatile var amp = 0.0        // 0..1, keras dengung
    @Volatile var noise = 0.0      // 0..1, desis udara
    @Volatile var beepHz = 0.0     // 0 = mati
    @Volatile var beepRate = 4.0   // bip per detik
    @Volatile var boom = 0.0       // 1 = baru meledak, meluruh sendiri

    @Volatile private var running = false
    private var thread: Thread? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread { loop() }.apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        try {
            thread?.join(400)
        } catch (e: InterruptedException) {
        }
        thread = null
    }

    private fun loop() {
        val rate = 22050
        var track: AudioTrack? = null
        try {
            val minBuf = AudioTrack.getMinBufferSize(
                rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val bufBytes = maxOf(minBuf, 4096)
            val tr = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track = tr
            tr.play()

            val buf = ShortArray(512)
            var ph = 0.0
            var bp = 0.0
            var bt = 0.0
            var f = 60.0
            var a = 0.0
            var n = 0.0
            var lp = 0.0
            val rnd = Random(7)
            val twoPi = 2.0 * PI

            while (running) {
                val tf = freq
                val ta = amp
                val tn = noise
                val bhz = beepHz
                val brate = beepRate
                for (i in buf.indices) {
                    f += (tf - f) * 0.0006
                    a += (ta - a) * 0.0008
                    n += (tn - n) * 0.0008
                    ph += twoPi * f / rate
                    if (ph > twoPi) ph -= twoPi

                    var s = a * (0.55 * sin(ph) + 0.25 * sin(2.0 * ph) + 0.12 * sin(3.0 * ph))

                    val white = rnd.nextDouble() * 2.0 - 1.0
                    lp += (white - lp) * 0.15
                    s += n * 0.5 * lp

                    if (bhz > 0.0) {
                        bp += twoPi * bhz / rate
                        if (bp > twoPi) bp -= twoPi
                        bt += brate / rate
                        if (bt >= 1.0) bt -= 1.0
                        val gate = if (bt < 0.5) 1.0 else 0.0
                        s += 0.18 * gate * sin(bp)
                    }

                    val bm = boom
                    if (bm > 0.001) {
                        s += bm * 0.9 * (white * 0.6 + lp * 0.8)
                        boom = bm * 0.99992
                    }

                    val v = (s * 0.6).coerceIn(-1.0, 1.0)
                    buf[i] = (v * 32000.0).toInt().toShort()
                }
                tr.write(buf, 0, buf.size)
            }
        } catch (e: Throwable) {
            // perangkat tanpa audio atau gagal inisialisasi: game tetap jalan tanpa suara
        } finally {
            try {
                track?.stop()
            } catch (e: Throwable) {
            }
            try {
                track?.release()
            } catch (e: Throwable) {
            }
        }
    }
}
