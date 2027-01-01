package com.docdoc.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Tổng hợp âm thanh chuông xoay đồng & đồng xu offline thuần Android bằng AudioTrack.
 * Khớp thông số www/sfx.js và nâng cấp v5.2.11:
 * - Tứ Chính (Bắc, Đông, Nam, Tây): 1 tiếng chuông tròn ngân.
 * - Tứ Duy (Đông Bắc, Đông Nam, Tây Nam, Tây Bắc): 2 tiếng lướt cách nhau 95 ms.
 * - Tiếng gõ dùi mềm chạm thành chuông (mallet attack).
 * - Cảnh báo Tiểu Không Vong: 2 tiếng chuông đồng trầm đục (196 Hz -> 174,61 Hz).
 * - Cảnh báo Đại Không Vong: 3 tiếng chuông đồng trầm đục rõ rệt (196 Hz -> 174,61 Hz -> 155,56 Hz).
 * - Âm thanh nổi Stereo nhẹ nhàng CHỈ bật khi kết nối tai nghe (loa ngoài luôn phát mono cân bằng).
 * - Chuông xác nhận nhẹ khi quay về đúng hướng đã khóa (Heading Lock).
 * - Chống chồng tiếng khi xoay la bàn nhanh bằng bộ đếm thế hệ & ngắt AudioTrack cũ.
 */
enum class CompassSoundMode(val label: String) {
    TU_TUONG("Tứ Tượng (Rồng · Hổ · Chim · Nước)"),
    SINGING_BOWL("Chuông xoay đồng")
}

object SynthSfx {
    private const val SAMPLE_RATE = 22_050

    private data class DirectionProfile(
        val name: String,
        val freqs: DoubleArray,
        val durSec: Double,
        val detuneHz: Double,
        val pan: Float // -1.0 (trái hoàn toàn) .. 0.0 (giữa) .. +1.0 (phải hoàn toàn)
    )

    private data class BowlPartial(
        val ratio: Double,
        val amp: Double,
        val decayMul: Double,
        val beat: Boolean
    )

    private val DIRECTION_PROFILES = arrayOf(
        DirectionProfile("Bắc",      doubleArrayOf(329.63),         0.62, 1.15,  0.00f), // Bắc: giữa
        DirectionProfile("Đông Bắc", doubleArrayOf(329.63, 440.00), 0.30, 1.35,  0.22f), // Đông Bắc: hơi phải
        DirectionProfile("Đông",     doubleArrayOf(440.00),         0.56, 1.40,  0.34f), // Đông: phải nhẹ
        DirectionProfile("Đông Nam", doubleArrayOf(440.00, 587.33), 0.30, 1.55,  0.22f), // Đông Nam: hơi phải
        DirectionProfile("Nam",      doubleArrayOf(587.33),         0.54, 1.65,  0.00f), // Nam: giữa
        DirectionProfile("Tây Nam",  doubleArrayOf(587.33, 659.25), 0.30, 1.75, -0.22f), // Tây Nam: hơi trái
        DirectionProfile("Tây",      doubleArrayOf(659.25),         0.52, 1.85, -0.34f), // Tây: trái nhẹ
        DirectionProfile("Tây Bắc",  doubleArrayOf(659.25, 392.00), 0.30, 1.45, -0.22f)  // Tây Bắc: hơi trái
    )

    // Khớp 100% BOWL_PARTIALS trong sfx.js bản cũ (âm gốc rõ, 2 bậc đầu có nhịp ngân)
    private val BOWL_PARTIALS = listOf(
        BowlPartial(1.00, 1.00, 1.00, beat = true),
        BowlPartial(2.76, 0.28, 0.52, beat = true),
        BowlPartial(5.40, 0.08, 0.26, beat = false)
    )

    private val WARN_PARTIALS = listOf(
        BowlPartial(1.00, 1.00, 1.00, beat = true),
        BowlPartial(2.38, 0.32, 0.55, beat = false)
    )

    private val playGen = AtomicInteger(0)
    private val activeTrack = AtomicReference<AudioTrack?>(null)
    @Volatile
    private var tuTuongPool: SoundPool? = null
    private val tuTuongSoundIds = HashMap<Int, Int>() // dirIdx (0,2,4,6) -> soundId
    private var kvTieuSoundId: Int = 0
    private var kvDaiSoundId: Int = 0
    private var ichingCastSoundId: Int = 0
    private val tuTuongLoaded = HashSet<Int>()
    private val lastPoolStreamId = AtomicInteger(0)
    private val poolLock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var pendingSecondRunnable: Runnable? = null

    /** Nạp sẵn 4 tệp âm thanh Tứ Tượng (.ogg trong res/raw/) vào RAM với độ trễ < 10 ms.
     *  Dùng USAGE_ASSISTANCE_SONIFICATION để phát song song cùng TalkBack/TTS mà không cướp AudioFocus. */
    fun preloadTuTuong(context: Context) {
        synchronized(poolLock) {
            if (tuTuongPool != null) return
            try {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val pool = SoundPool.Builder()
                    .setMaxStreams(2)
                    .setAudioAttributes(attrs)
                    .build()
                pool.setOnLoadCompleteListener { _, sampleId, status ->
                    if (status == 0) {
                        synchronized(poolLock) { tuTuongLoaded.add(sampleId) }
                    }
                }
                val appCtx = context.applicationContext
                tuTuongSoundIds[0] = pool.load(appCtx, R.raw.tt_bac_huyen_vu, 1)     // Bắc: Huyền Vũ (nước)
                tuTuongSoundIds[2] = pool.load(appCtx, R.raw.tt_dong_thanh_long, 1)  // Đông: Thanh Long (rồng)
                tuTuongSoundIds[4] = pool.load(appCtx, R.raw.tt_nam_chu_tuoc, 1)     // Nam: Chu Tước (chim)
                tuTuongSoundIds[6] = pool.load(appCtx, R.raw.tt_tay_bach_ho, 1)      // Tây: Bạch Hổ (hổ)
                kvTieuSoundId = pool.load(appCtx, R.raw.kv_tieu, 1)                  // Tiểu Không Vong (chuông đồng 2 nhịp)
                kvDaiSoundId = pool.load(appCtx, R.raw.kv_dai, 1)
                ichingCastSoundId = pool.load(appCtx, R.raw.iching_cast, 1)      // Gió huyền không + chuông bát Tây Tạng + nhiều thẻ tre rơi                    // Đại Không Vong (Đại Hồng Chung)
                tuTuongPool = pool
            } catch (_: Throwable) {
                tuTuongPool = null
            }
        }
    }

    /** Phát âm thanh Tứ Tượng theo hướng (độ trễ < 10 ms, tự ngắt tiếng cũ khi xoay nhanh):
     *  - Tứ Chính (Bắc/Đông/Nam/Tây): 1 tiếng rõ ràng, đầy đủ âm lượng & thời lượng (~1,1–1,2s).
     *  - Tứ Ngung (Đông Bắc/Đông Nam/Tây Nam/Tây Bắc): 2 tiếng Tứ Tượng nối tiếp đúng thứ tự tên tiếng Việt.
     *  Tự fallback về chuông xoay đồng nếu tệp chưa nạp xong. */
    fun playTuTuongDirectionSound(
        directionIndex: Int,
        context: Context? = null,
        stereoOnHeadphones: Boolean = true,
        volume: Float = 0.72f
    ) {
        if (context != null && tuTuongPool == null) {
            preloadTuTuong(context)
        }
        val idx = ((directionIndex % 8) + 8) % 8
        val pair: Pair<Int, Int?> = when (idx) {
            0 -> 0 to null // Bắc: Huyền Vũ (nước/sóng trầm)
            2 -> 2 to null // Đông: Thanh Long (rồng)
            4 -> 4 to null // Nam: Chu Tước (chim)
            6 -> 6 to null // Tây: Bạch Hổ (hổ)
            1 -> 2 to 0    // Đông Bắc: Thanh Long -> Huyền Vũ
            3 -> 2 to 4    // Đông Nam: Thanh Long -> Chu Tước
            5 -> 6 to 4    // Tây Nam: Bạch Hổ -> Chu Tước
            else -> 6 to 0 // Tây Bắc: Bạch Hổ -> Huyền Vũ
        }
        val firstSoundId = synchronized(poolLock) { tuTuongSoundIds[pair.first] }
        val secondSoundId = pair.second?.let { synchronized(poolLock) { tuTuongSoundIds[it] } }
        val pool = synchronized(poolLock) { tuTuongPool }
        val firstReady = synchronized(poolLock) { firstSoundId != null && firstSoundId in tuTuongLoaded }
        val secondReady = pair.second == null || synchronized(poolLock) { secondSoundId != null && secondSoundId in tuTuongLoaded }

        if (pool == null || firstSoundId == null || !firstReady || !secondReady) {
            playCompassDirectionChime(idx, context, stereoOnHeadphones)
            return
        }

        // Hủy tiếng thứ 2 đang chờ (nếu có) và ngắt ngay âm thanh cũ khi xoay hướng mới
        pendingSecondRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSecondRunnable = null
        val myGen = playGen.incrementAndGet()
        activeTrack.getAndSet(null)?.let { old ->
            try { old.stop(); old.release() } catch (_: Throwable) {}
        }
        val prevStream = lastPoolStreamId.getAndSet(0)
        if (prevStream != 0) {
            try { pool.stop(prevStream) } catch (_: Throwable) {}
        }

        val pan = DIRECTION_PROFILES[idx].pan
        val useStereo = stereoOnHeadphones && pan != 0.0f && isHeadphonesConnected(context)

        fun playOne(soundId: Int, vol: Float, rate: Float): Int {
            val leftVol = if (useStereo) (vol * (1f - pan.coerceAtLeast(0f))).coerceIn(0f, 1f) else vol
            val rightVol = if (useStereo) (vol * (1f + pan.coerceAtMost(0f))).coerceIn(0f, 1f) else vol
            return try {
                pool.play(soundId, leftVol, rightVol, 1, 0, rate)
            } catch (_: Throwable) {
                0
            }
        }

        if (secondSoundId == null) {
            // 4 hướng chính: 1 tiếng đầy đủ, rõ ràng
            val stream = playOne(firstSoundId, volume.coerceIn(0f, 1f), 1.0f)
            if (stream != 0) {
                lastPoolStreamId.set(stream)
            } else {
                playCompassDirectionChime(idx, context, stereoOnHeadphones)
            }
        } else {
            // 4 hướng phụ: tiếng dẫn (nhanh gọn) -> ngắt nhẹ -> tiếng chính nối tiếp sau 380 ms
            val stream1 = playOne(firstSoundId, (volume * 0.88f).coerceIn(0f, 1f), 1.04f)
            if (stream1 != 0) lastPoolStreamId.set(stream1)
            val r = Runnable {
                pendingSecondRunnable = null
                if (playGen.get() != myGen) return@Runnable
                val prev = lastPoolStreamId.getAndSet(0)
                if (prev != 0) {
                    try { pool.stop(prev) } catch (_: Throwable) {}
                }
                val stream2 = playOne(secondSoundId, (volume * 0.96f).coerceIn(0f, 1f), 1.0f)
                if (stream2 != 0) lastPoolStreamId.set(stream2)
            }
            pendingSecondRunnable = r
            mainHandler.postDelayed(r, 380L)
        }
    }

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
        val a1 = -2.0 * cos(omega)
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

    /** Chuyển buffer mono sang stereo interleaved (L, R) với cân bằng công suất dịu tai. */
    private fun toPcm16Stereo(buf: DoubleArray, pan: Float): ShortArray {
        val p = pan.coerceIn(-1f, 1f).toDouble()
        val angle = (p + 1.0) * (PI / 4.0)
        val rawL = cos(angle)
        val rawR = sin(angle)
        val norm = max(rawL, rawR).coerceAtLeast(1e-6)
        val gainL = rawL / norm
        val gainR = rawR / norm

        val pcm = ShortArray(buf.size * 2)
        for (i in buf.indices) {
            val s = buf[i] * Short.MAX_VALUE
            val l = (s * gainL).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            val r = (s * gainR).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[i * 2] = l.toShort()
            pcm[i * 2 + 1] = r.toShort()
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

    /** Kiểm tra xem thiết bị hiện có đang kết nối tai nghe (dây, USB, Bluetooth A2DP hoặc BLE) hay không. */
    fun isHeadphonesConnected(context: Context?): Boolean {
        if (context == null) return false
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            outputs.any { dev ->
                dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
        } catch (_: Throwable) {
            false
        }
    }

    /** Chuông xoay đồng theo 8 hướng: Tứ Chính 1 tiếng, Tứ Duy 2 tiếng lướt 95 ms.
     *  Mặc định loa ngoài phát mono ở giữa; chỉ lia stereo nhẹ khi đang đeo tai nghe và tùy chọn bật. */
    fun playCompassDirectionChime(
        directionIndex: Int,
        context: Context? = null,
        stereoOnHeadphones: Boolean = true
    ) {
        val idx = ((directionIndex % 8) + 8) % 8
        val prof = DIRECTION_PROFILES[idx]
        val useStereo = stereoOnHeadphones && prof.pan != 0.0f && isHeadphonesConnected(context)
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
            if (useStereo) {
                playPcmStereo(toPcm16Stereo(buf, prof.pan), gen)
            } else {
                playPcmMono(toPcm16(buf), gen)
            }
        }
    }

    /** Chuông xác nhận nhẹ 2 nốt đi lên (Đô5 -> Mi5) khi quay về đúng hướng đã khóa (luôn mono cân bằng). */
    fun playLockConfirmChime() {
        val gen = playGen.incrementAndGet()
        thread(isDaemon = true, name = "sfx-lock-ok") {
            val totalSec = 0.08 + 0.24 + 0.08
            val buf = DoubleArray((SAMPLE_RATE * totalSec).toInt())
            mixSingingBowl(buf, 523.25, 0.00, 0.18, 0.24, 1.0, BOWL_PARTIALS)
            mixSingingBowl(buf, 659.25, 0.08, 0.24, 0.26, 1.1, BOWL_PARTIALS)
            playPcmMono(toPcm16(buf), gen)
        }
    }

    /** Dừng ngay mọi âm thanh SoundPool & AudioTrack đang phát (dùng khi rời màn hình La bàn). */
    fun stopActiveSounds() {
        pendingSecondRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSecondRunnable = null
        playGen.incrementAndGet()
        activeTrack.getAndSet(null)?.let { old ->
            try { old.stop(); old.release() } catch (_: Throwable) {}
        }
        val pool = synchronized(poolLock) { tuTuongPool }
        val prevStream = lastPoolStreamId.getAndSet(0)
        if (pool != null && prevStream != 0) {
            try { pool.stop(prevStream) } catch (_: Throwable) {}
        }
    }

    private fun playPoolWarning(soundId: Int, volume: Float = 0.68f): Boolean {
        val pool = synchronized(poolLock) { tuTuongPool }
        val ready = synchronized(poolLock) { soundId != 0 && soundId in tuTuongLoaded }
        if (pool == null || !ready) return false
        stopActiveSounds()
        return try {
            val stream = pool.play(soundId, volume, volume, 2, 0, 1.0f)
            lastPoolStreamId.set(stream)
            stream != 0
        } catch (_: Throwable) {
            false
        }
    }

    /** Cảnh báo Tiểu Không Vong: ưu tiên tệp chuông đồng thật kv_tieu.ogg, fallback 2 tiếng chuông tổng hợp. */
    fun playTieuKhongVongTone() {
        val id = synchronized(poolLock) { kvTieuSoundId }
        if (playPoolWarning(id, 0.66f)) return
        val gen = playGen.incrementAndGet()
        thread(isDaemon = true, name = "sfx-warn-tieu") {
            val totalSec = 0.19 + 0.34 + 0.12
            val buf = DoubleArray((SAMPLE_RATE * totalSec).toInt())
            mixSingingBowl(buf, 196.0,  0.00, 0.28, 0.32, 2.2, WARN_PARTIALS)
            mixSingingBowl(buf, 174.61, 0.19, 0.34, 0.32, 2.4, WARN_PARTIALS)
            playPcmMono(toPcm16(buf), gen)
        }
    }

    /** Cảnh báo Đại Không Vong: ưu tiên tệp Đại Hồng Chung thật kv_dai.ogg, fallback 3 tiếng chuông tổng hợp. */
    fun playDaiKhongVongTone() {
        val id = synchronized(poolLock) { kvDaiSoundId }
        if (playPoolWarning(id, 0.72f)) return
        val gen = playGen.incrementAndGet()
        thread(isDaemon = true, name = "sfx-warn-dai") {
            val totalSec = 0.38 + 0.38 + 0.14
            val buf = DoubleArray((SAMPLE_RATE * totalSec).toInt())
            mixSingingBowl(buf, 196.0,  0.00, 0.26, 0.34, 2.2, WARN_PARTIALS)
            mixSingingBowl(buf, 174.61, 0.19, 0.26, 0.34, 2.4, WARN_PARTIALS)
            mixSingingBowl(buf, 155.56, 0.38, 0.38, 0.36, 2.6, WARN_PARTIALS)
            playPcmMono(toPcm16(buf), gen)
        }
    }

    /** Tương thích ngược: trỏ về tiếng cảnh báo trầm 2 nốt (Tiểu Không Vong). */
    fun playWarningTone() = playTieuKhongVongTone()

    /** Âm thanh gieo quẻ Kinh Dịch: gió huyền không → chuông bát Tây Tạng → nhiều thẻ tre rơi (2.3s). */
    fun playCoinToss(context: Context? = null) {
        if (context != null && tuTuongPool == null) {
            preloadTuTuong(context)
        }
        val id = synchronized(poolLock) { ichingCastSoundId }
        if (id != 0 && playPoolWarning(id, 0.90f)) return
        val gen = playGen.incrementAndGet()
        thread(isDaemon = true, name = "sfx-iching-fallback") {
            val totalSamples = (SAMPLE_RATE * 1.35).toInt()
            val buf = DoubleArray(totalSamples)
            // Chuông bát trầm nhẹ mở đầu (0.0 -> 0.85s)
            mixSingingBowl(buf, 196.0, 0.00, 0.85, 0.32, 1.8, WARN_PARTIALS)
            // Chuỗi nhiều thẻ tre rơi (0.45 -> 1.25s)
            val hits = listOf(
                0.45 to 920.0, 0.49 to 1280.0, 0.54 to 780.0, 0.60 to 1520.0,
                0.66 to 1080.0, 0.73 to 860.0, 0.81 to 1390.0, 0.91 to 1010.0, 1.03 to 1180.0
            )
            for ((idx, pair) in hits.withIndex()) {
                val (start, freq) = pair
                val amp = 0.42 * (1.0 - idx * 0.08).coerceAtLeast(0.25)
                val sIdx = (start * SAMPLE_RATE).toInt()
                val eLen = min((SAMPLE_RATE * 0.075).toInt(), totalSamples - sIdx)
                for (k in 0 until eLen) {
                    val dt = k.toDouble() / SAMPLE_RATE
                    val env = exp(-dt * 52.0)
                    val wood = sin(2.0 * PI * freq * dt) * 0.6 +
                        sin(2.0 * PI * freq * 1.47 * dt) * 0.25 +
                        (Random.nextDouble() * 2.0 - 1.0) * 0.28 * exp(-dt * 120.0)
                    buf[sIdx + k] += wood * env * amp
                }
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
        playPcm(pcm, AudioFormat.CHANNEL_OUT_MONO, frameCount = pcm.size, gen = gen)
    }

    private fun playPcmStereo(pcm: ShortArray, gen: Int) {
        playPcm(pcm, AudioFormat.CHANNEL_OUT_STEREO, frameCount = pcm.size / 2, gen = gen)
    }

    private fun playPcm(pcm: ShortArray, channelMask: Int, frameCount: Int, gen: Int) {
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
                        .setChannelMask(channelMask)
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
            val totalWaitMs = (frameCount * 1000L / SAMPLE_RATE) + 60L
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
