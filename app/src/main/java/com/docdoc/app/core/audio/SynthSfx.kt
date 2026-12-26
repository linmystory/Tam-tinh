package com.docdoc.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Tổng hợp âm thanh offline thuần Android bằng AudioTrack (thay thế www/sfx.js).
 * - Không cần tệp MP3/WAV kèm theo, không dùng rung.
 * - Hỗ trợ: chuông đồng Tây Tạng cho La bàn 8 hướng & tiếng tung đồng xu cho Kinh Dịch.
 */
object SynthSfx {
    private const val SAMPLE_RATE = 22_050

    fun playSingingBowl(baseFreqHz: Double = 288.0, durationMs: Int = 950, volume: Float = 0.35f) {
        thread(isDaemon = true, name = "sfx-bowl") {
            val totalSamples = (SAMPLE_RATE * (durationMs / 1000.0)).toInt().coerceAtLeast(1)
            val pcm = ShortArray(totalSamples)
            val harmonics = listOf(1.0 to 0.55, 2.71 to 0.25, 4.92 to 0.14, 6.23 to 0.06)
            for (i in 0 until totalSamples) {
                val t = i.toDouble() / SAMPLE_RATE
                val attack = (t / 0.012).coerceAtMost(1.0)
                val env = attack * exp(-t * 3.4)
                var sample = 0.0
                for ((mult, amp) in harmonics) {
                    sample += amp * sin(2.0 * PI * baseFreqHz * mult * t)
                }
                val v = (sample * env * volume * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                pcm[i] = v.toShort()
            }
            playPcmMono(pcm)
        }
    }

    fun playCompassDirectionChime(directionIndex: Int) {
        // 8 tần số Ngũ cung ấm cho 8 hướng Bắc -> Tây Bắc
        val freqs = doubleArrayOf(261.63, 293.66, 329.63, 392.00, 440.00, 392.00, 329.63, 293.66)
        val f = freqs[((directionIndex % 8) + 8) % 8]
        playSingingBowl(baseFreqHz = f, durationMs = 700, volume = 0.28f)
    }

    fun playCoinToss() {
        thread(isDaemon = true, name = "sfx-coin") {
            val totalSamples = (SAMPLE_RATE * 0.42).toInt()
            val pcm = ShortArray(totalSamples)
            val hits = listOf(0.0 to 2150.0, 0.11 to 2680.0, 0.23 to 3120.0)
            for (i in 0 until totalSamples) {
                val t = i.toDouble() / SAMPLE_RATE
                var sample = 0.0
                for ((start, freq) in hits) {
                    val dt = t - start
                    if (dt >= 0.0) {
                        val env = exp(-dt * 28.0)
                        val shimmer = sin(2.0 * PI * freq * dt) + 0.45 * sin(2.0 * PI * freq * 1.63 * dt)
                        val noise = (Random.nextDouble() * 2.0 - 1.0) * 0.12 * exp(-dt * 55.0)
                        sample += env * (shimmer * 0.4 + noise)
                    }
                }
                val v = (sample * 0.35 * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                pcm[i] = v.toShort()
            }
            playPcmMono(pcm)
        }
    }

    private fun playPcmMono(pcm: ShortArray) {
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
        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            Thread.sleep((pcm.size * 1000L / SAMPLE_RATE) + 80L)
        } catch (_: Throwable) {
        } finally {
            try { track.stop() } catch (_: Throwable) {}
            try { track.release() } catch (_: Throwable) {}
        }
    }
}
