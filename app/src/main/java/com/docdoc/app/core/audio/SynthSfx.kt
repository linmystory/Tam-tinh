package com.docdoc.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Tổng hợp âm thanh chuông xoay đồng & đồng xu offline thuần Android bằng AudioTrack.
 * Khớp 100% thông số www/sfx.js:
 * - Tứ Chính (Bắc, Đông, Nam, Tây): 1 tiếng chuông tròn ngân.
 * - Tứ Duy (Đông Bắc, Đông Nam, Tây Nam, Tây Bắc): 2 tiếng lướt cách nhau 95 ms.
 * - Tiếng gõ dùi mềm chạm thành chuông (mallet attack).
 * - Cảnh báo Đại Không Vong: 2 tiếng chuông đồng trầm đục rõ rệt (196 Hz -> 174,61 Hz).
 * - Chống chồng tiếng khi xoay la bàn nhanh bằng bộ đếm thế hệ & ngắt AudioTrack cũ.
 */
object SynthSfx {
    private const val SAMPLE_RATE = 22_050

    private data class DirectionProfile(
        val name: String,
        val freqs: DoubleArray,
        val durSec: Double,
        val detuneHz: Double
    )

    private data class BowlPartial(
        val ratio: Double,
        val amp: Double,
        val decayMul: Double,
        val beat: Boolean
    )

    private val DIRECTION_PROFILES = arrayOf(
        DirectionProfile("Bắc",      doubleArrayOf(329.63),         0.62, 1.15), // Bắc: Mi4 trầm ấm
        DirectionProfile("Đông Bắc", doubleArrayOf(329.63, 440.00), 0.30, 1.35), // Đông Bắc: lướt Bắc -> Đông
        DirectionProfile("Đông",     doubleArrayOf(440.00),         0.56, 1.40), // Đông: La4 sáng rõ
        DirectionProfile("Đông Nam", doubleArrayOf(440.00, 587.33), 0.30, 1.55), // Đông Nam: lướt Đông -> Nam
        DirectionProfile("Nam",      doubleArrayOf(587.33),         0.54, 1.65), // Nam: Rê5 ấm cao
        DirectionProfile("Tây Nam",  doubleArrayOf(587.33, 659.25), 0.30, 1.75), // Tây Nam: lướt Nam -> Tây
        DirectionProfile("Tây",      doubleArrayOf(659.25),         0.52, 1.85), // Tây: Mi5 thanh gọn
        DirectionProfile("Tây Bắc",  doubleArrayOf(659.25, 392.00), 0.30, 1.45)  // Tây Bắc: lướt Tây -> trầm
    )
    private val BOWL_PARTIALS = listOf(
        BowlPartial(1.00, 0.52, 1.00, beat = true),
        BowlPartial(2.71, 0.24, 0.68, beat = false),
        BowlPartial(4.92, 0.14, 0.45, beat = false),
        BowlPartial(6.23, 0.10, 0.32, beat = false)
    )

    private val WARN_PARTIALS = listOf(
        BowlPartial(1.00, 1.00, 1.00, beat = true),
        BowlPartial(2.38, 0.32, 0.55, beat = false)
    )

    private val playGen = AtomicInteger(0)
    private val activeTrack = AtomicReference<AudioTrack?>(null)

    /** Tiếng gõ dùi mềm rất khẽ khi chạm thành chuông đồng (khớp playMalletAttack từ sfx.js bản cũ). */
    private fun mixMalletAttack(
        buf: DoubleArray,
        baseFreqHz: Double,
        startSec: Double,
        gainPeak: Double
    ) {
        val centerFreq = (baseFreqHz * 2.2).coerceIn(550.0, 3600.0)
        val q = 2.6
        val omega = 2.0 * PI * centerFreq / SAMPLE_RATE
        val alpha = sin(omega) / (2.0 * q)
        val b0 = alpha
        val b2 = -alpha
        val a0 = 1.0 + alpha
        val a1 = -2.0 * kotlin.math.cos(omega)
        val a2 = 1.0 - alpha

        val startIdx = (startSec * SAMPLE_RATE).toInt().coerceAtLeast(0)
        val count = (0.04 * SAMPLE_RATE).toInt()
        val rng = java.util.Random(42L + baseFreqHz.toLong())
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (i in 0 until count) {
            val idx = startIdx + i
            if (idx >= buf.size) break
            val t = i.toDouble() / SAMPLE_RATE
            val white = rng.nextDouble() * 2.0 - 1.0
            val y = (b0 * white + b2 * x2 - a1 * y1 - a2 * y2) / a0
            x2 = x1; x1 = white
            y2 = y1; y1 = y
            val env = (gainPeak * 0.22) * exp(-t / 0.008)
            buf[idx] += y * env
        }
    }

    private fun mixSingingBowl(
        buf: DoubleArray,
        baseFreqHz: Double,
        startSec: Double,
        durSec: Double,
        gainPeak: Double,
        detuneHz: Double,
        partials: List<BowlPartial> = BOWL_PARTIALS
    ) {
        mixMalletAttack(buf, baseFreqHz, startSec, gainPeak)
        val startIdx = (startSec * SAMPLE_RATE).toInt().coerceAtLeast(0)
        val durSamples = (durSec * SAMPLE_RATE).toInt().coerceAtLeast(1)
        val endIdx = min(buf.size, startIdx + durSamples + (0.04 * SAMPLE_RATE).toInt())

        // Tiếng gõ dùi mềm chạm thành chuông đồng
        val malletSamples = min(buf.size - startIdx, (0.032 * SAMPLE_RATE).toInt())
        for (k in 0 until malletSamples) {
            val t = k.toDouble() / SAMPLE_RATE
            val malletEnv = exp(-t * 140.0)
            val malletTone = sin(2.0 * PI * min(2200.0, baseFreqHz * 2.2) * t)
            val malletNoise = (Random.nextDouble() * 2.0 - 1.0) * 0.25
            buf[startIdx + k] += (malletTone * 0.65 + malletNoise) * malletEnv * gainPeak * 0.32
        }

        // Bội âm chuông xoay đồng với độ ngân & nhịp phách (beating) tự nhiên
        for (i in startIdx until endIdx) {
            val dt = (i - startIdx).toDouble() / SAMPLE_RATE
            var sum = 0.0
            for (p in partials) {
                val pDur = durSec * p.decayMul
                if (dt > pDur + 0.03) continue
                val fBase = baseFreqHz * p.ratio
                val attack = (dt / 0.008).coerceAtMost(1.0)
                val decay = exp(-dt * (3.6 / p.decayMul.coerceAtLeast(0.25)))
                val env = attack * decay
                val osc = if (p.beat) {
                    0.5 * (sin(2.0 * PI * fBase * dt) + sin(2.0 * PI * (fBase + detuneHz) * dt))
                } else {
                    sin(2.0 * PI * fBase * dt)
                }
                sum += osc * env * p.amp
            }
            buf[i] += sum * gainPeak
        }
    }

    private fun toPcm16(buf: DoubleArray): ShortArray {
        val pcm = ShortArray(buf.size)
        for (i in buf.indices) {
            val v = (buf[i] * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[i] = v.toShort()
        }
        return pcm
    }

    fun playSingingBowl(baseFreqHz: Double = 329.63, durationMs: Int = 620, volume: Float = 0.32f) {
        val durSec = (durationMs / 1000.0).coerceIn(0.15, 2.5)
        val gen = playGen.incrementAndGet()
        thread(isDaemon = true, name = "sfx-bowl") {
            val totalSamples = (SAMPLE_RATE * (durSec + 0.08)).toInt()
            val buf = DoubleArray(totalSamples)
            mixSingingBowl(buf, baseFreqHz, 0.0, durSec, volume.toDouble(), 1.25)
            playPcmMono(toPcm16(buf), gen)
        }
    }

    /** Chuông xoay đồng theo 8 hướng: Tứ Chính 1 tiếng, Tứ Duy 2 tiếng lướt cách nhau 95 ms. */
    fun playCompassDirectionChime(directionIndex: Int) {
        val idx = ((directionIndex % 8) + 8) % 8
        val prof = DIRECTION_PROFILES[idx]
        val gen = playGen.incrementAndGet()
        thread(isDaemon = true, name = "sfx-dir-$idx") {
            val totalSec = (prof.freqs.size - 1) * 0.095 + prof.durSec + 0.12
            val buf = DoubleArray((SAMPLE_RATE * totalSec).toInt())
            prof.freqs.forEachIndexed { i, freq ->
                mixSingingBowl(
                    buf = buf,
                    baseFreqHz = freq,
                    startSec = i * 0.095,
                    durSec = prof.durSec,
                    gainPeak = 0.34,
                    detuneHz = prof.detuneHz,
                    partials = BOWL_PARTIALS
                )
            }
            playPcmMono(toPcm16(buf), gen)
        }
    }

    /** Cảnh báo Đại Không Vong: hai tiếng chuông đồng trầm đục rõ rệt (196 Hz -> 174,61 Hz). */
    fun playWarningTone() {
        val gen = playGen.incrementAndGet()
        thread(isDaemon = true, name = "sfx-warn") {
            val totalSec = 0.17 + 0.36 + 0.12
            val buf = DoubleArray((SAMPLE_RATE * totalSec).toInt())
            mixSingingBowl(buf, 196.0,  0.0,  0.28, 0.32, 2.2, WARN_PARTIALS)
            mixSingingBowl(buf, 174.61, 0.17, 0.36, 0.32, 2.4, WARN_PARTIALS)
            playPcmMono(toPcm16(buf), gen)
        }
    }

    /** Chuỗi lắc 3 đồng xu kim loại khi gieo quẻ Kinh Dịch. */
    fun playCoinToss() {
        val gen = playGen.incrementAndGet()
        thread(isDaemon = true, name = "sfx-coin") {
            val totalSamples = (SAMPLE_RATE * 0.45).toInt()
            val buf = DoubleArray(totalSamples)
            val hits = listOf(
                0.00 to 2450.0,
                0.06 to 2980.0,
                0.12 to 2680.0,
                0.19 to 3150.0,
                0.26 to 2550.0,
                0.33 to 2860.0
            )
            for (i in 0 until totalSamples) {
                val t = i.toDouble() / SAMPLE_RATE
                var sample = 0.0
                for ((start, freq) in hits) {
                    val dt = t - start
                    if (dt >= 0.0 && dt < 0.18) {
                        val env = exp(-dt * 28.0)
                        val shimmer = sin(2.0 * PI * freq * dt) +
                            0.45 * sin(2.0 * PI * freq * 2.13 * dt) +
                            0.25 * sin(2.0 * PI * freq * 3.47 * dt)
                        val noise = (Random.nextDouble() * 2.0 - 1.0) * 0.10 * exp(-dt * 55.0)
                        sample += env * (shimmer * 0.22 + noise)
                    }
                }
                buf[i] = sample * 0.55
            }
            playPcmMono(toPcm16(buf), gen)
        }
    }

    private fun stopCurrentTrack() {
        val prev = activeTrack.getAndSet(null) ?: return
        try { prev.pause() } catch (_: Throwable) {}
        try { prev.flush() } catch (_: Throwable) {}
        try { prev.stop() } catch (_: Throwable) {}
        try { prev.release() } catch (_: Throwable) {}
    }

    private fun playPcmMono(pcm: ShortArray, gen: Int) {
        if (gen != playGen.get()) return
        stopCurrentTrack()
        val bytes = pcm.size * 2
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        } catch (_: Throwable) {
            return
        }
        if (gen != playGen.get()) {
            try { track.release() } catch (_: Throwable) {}
            return
        }
        activeTrack.set(track)
        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            val totalWaitMs = (pcm.size * 1000L / SAMPLE_RATE) + 60L
            var waited = 0L
            while (waited < totalWaitMs && gen == playGen.get()) {
                Thread.sleep(25L)
                waited += 25L
            }
        } catch (_: Throwable) {
        } finally {
            if (activeTrack.compareAndSet(track, null)) {
                try { track.stop() } catch (_: Throwable) {}
                try { track.release() } catch (_: Throwable) {}
            } else {
                try { track.release() } catch (_: Throwable) {}
            }
        }
    }
}
