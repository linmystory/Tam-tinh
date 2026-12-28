package com.docdoc.app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.Display
import android.view.Surface
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class CompassAvailability(
    val available: Boolean,
    val source: String
)

data class CompassReading(
    val azimuth: Int,
    val accuracy: Int,
    val posture: String,
    val fieldUt: Double,
    val source: String,
    val biasUt: Double = -1.0,
    val fieldInterference: Boolean = false
)

/**
 * Bộ máy la bàn số thuần Android (tách từ CompassPlugin.kt, không phụ thuộc Capacitor).
 * - Không cần quyền GPS/mạng, không rung.
 * - Ưu tiên TYPE_ROTATION_VECTOR; thiếu thì dự phòng TYPE_ACCELEROMETER + cảm biến từ trường.
 * - Nâng cấp v5.2.11:
 *   + SENSOR_DELAY_GAME kết hợp bộ lọc thông thấp thích ứng (chậm: mượt/đứng im; nhanh: bám sát tức thì).
 *   + Vùng chết ±1° chống nhảy vặt khi giữ yên máy.
 *   + Bù xoay trục theo hướng màn hình (DisplayManager.DEFAULT_DISPLAY.rotation) cho cả đặt phẳng & cầm đứng.
 *   + Ưu tiên TYPE_MAGNETIC_FIELD_UNCALIBRATED để phát hiện sớm nhiễu sắt/nam châm (bias hard-iron),
 *     tự động dự phòng về TYPE_MAGNETIC_FIELD trên máy không hỗ trợ.
 */
class CompassEngine(
    context: Context,
    private val onReading: (CompassReading) -> Unit
) : SensorEventListener {

    private val appCtx = context.applicationContext
    private var sensorManager: SensorManager? = null
    private var displayManager: DisplayManager? = null
    private var rotationSensor: Sensor? = null
    private var accelSensor: Sensor? = null
    private var magnetUncalibSensor: Sensor? = null
    private var magnetSensor: Sensor? = null

    private val accelValues = FloatArray(3)
    private val magnetValues = FloatArray(3)
    private val rotationMatrix = FloatArray(9)
    private val remappedMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private var hasAccel = false
    private var hasMagnet = false
    private var lastFieldUt = -1.0
    private var lastBiasUt = -1.0

    private var running = false
    private var pausedByLifecycle = false
    private var lastPosture = ""
    private var lastAccuracy = SensorManager.SENSOR_STATUS_UNRELIABLE
    private var lastEmitMs = 0L
    private var smoothSin = 0.0
    private var smoothCos = 1.0
    private var hasSmooth = false
    private var postureBlendFrames = 0
    private var lastEmitDeg = -1
    private var lastEmitPosture = ""
    private var lastEmitAcc = Int.MIN_VALUE
    private var lastEmitField = -999.0
    private var lastEmitInterference = false

    private val ttsLock = Any()
    @Volatile private var shortTts: TextToSpeech? = null
    @Volatile private var shortTtsReady = false
    @Volatile private var pendingShortText: String? = null

    private fun ensureManager(): SensorManager? {
        if (sensorManager == null) {
            sensorManager = appCtx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        }
        return sensorManager
    }

    private fun getDisplayRotation(): Int {
        return try {
            if (displayManager == null) {
                displayManager = appCtx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            }
            displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        } catch (_: Throwable) {
            Surface.ROTATION_0
        }
    }

    fun checkAvailability(): CompassAvailability {
        val sm = ensureManager()
        val hasRot = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null
        val hasMag = sm?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED) != null ||
            sm?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null
        val hasPair = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null && hasMag
        return CompassAvailability(
            available = hasRot || hasPair,
            source = when {
                hasRot -> "rotation_vector"
                hasPair -> "accel_magnet"
                else -> "none"
            }
        )
    }

    fun start(): Result<String> {
        if (ensureManager() == null) {
            return Result.failure(IllegalStateException("Thiết bị không hỗ trợ dịch vụ cảm biến."))
        }
        pausedByLifecycle = false
        stopSensors()
        val ok = registerSensors()
        val source = when {
            rotationSensor != null -> "rotation_vector"
            accelSensor != null && (magnetUncalibSensor != null || magnetSensor != null) -> "accel_magnet"
            else -> "none"
        }
        return if (ok) {
            Result.success(source)
        } else {
            Result.failure(IllegalStateException("Thiết bị này không có cảm biến từ trường để dùng la bàn."))
        }
    }

    fun stop() {
        pausedByLifecycle = false
        stopSensors()
    }

    fun onPause() {
        pendingShortText = null
        try { shortTts?.stop() } catch (_: Throwable) {}
        if (running) {
            pausedByLifecycle = true
            stopSensors()
        }
    }

    fun onResume() {
        if (pausedByLifecycle) {
            pausedByLifecycle = false
            registerSensors()
        }
    }

    fun release() {
        pausedByLifecycle = false
        stopSensors()
        shutdownShortTts()
    }

    fun speakShort(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        try {
            ensureShortTts()
            synchronized(ttsLock) {
                val engine = shortTts
                if (shortTtsReady && engine != null) {
                    engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "cmp_short")
                } else {
                    pendingShortText = clean
                }
            }
        } catch (t: Throwable) {
            DiagLogger.logNative(appCtx, TAG, "speakShort failed: ${t.message}")
        }
    }

    fun stopShort() {
        synchronized(ttsLock) {
            pendingShortText = null
            try { shortTts?.stop() } catch (_: Throwable) {}
        }
    }

    private fun stopSensors() {
        try {
            sensorManager?.unregisterListener(this)
        } catch (t: Throwable) {
            Log.w(TAG, "Không thể hủy đăng ký cảm biến: ${t.message}")
        }
        running = false
        hasAccel = false
        hasMagnet = false
        hasSmooth = false
        postureBlendFrames = 0
        lastFieldUt = -1.0
        lastBiasUt = -1.0
        lastEmitMs = 0L
        lastPosture = ""
        lastEmitDeg = -1
        lastEmitPosture = ""
        lastEmitAcc = Int.MIN_VALUE
        lastEmitField = -999.0
        lastEmitInterference = false
    }

    private fun ensureShortTts() {
        synchronized(ttsLock) {
            if (shortTts != null) return
            try {
                shortTts = TextToSpeech(appCtx) { status ->
                    synchronized(ttsLock) {
                        if (status == TextToSpeech.SUCCESS) {
                            try {
                                val engine = shortTts ?: return@synchronized
                                engine.language = Locale.forLanguageTag("vi-VN")
                                shortTtsReady = true
                                val p = pendingShortText
                                pendingShortText = null
                                if (!p.isNullOrBlank()) {
                                    engine.speak(p, TextToSpeech.QUEUE_FLUSH, null, "cmp_short")
                                }
                            } catch (t: Throwable) {
                                Log.w(TAG, "Không khởi tạo được TTS nhanh: ${t.message}")
                            }
                        } else {
                            DiagLogger.logNative(appCtx, TAG, "shortTts init failed status=$status")
                        }
                    }
                }
            } catch (t: Throwable) {
                DiagLogger.logNative(appCtx, TAG, "shortTts exception: ${t.message}")
            }
        }
    }

    private fun shutdownShortTts() {
        val engine: TextToSpeech?
        synchronized(ttsLock) {
            pendingShortText = null
            shortTtsReady = false
            engine = shortTts
            shortTts = null
        }
        if (engine != null) {
            try { engine.stop() } catch (_: Throwable) {}
            try { engine.shutdown() } catch (_: Throwable) {}
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        val t = sensor?.type ?: return
        if (t == Sensor.TYPE_MAGNETIC_FIELD ||
            t == Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED ||
            t == Sensor.TYPE_ROTATION_VECTOR
        ) {
            lastAccuracy = accuracy
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!running || event == null) return
        val hasNewOrientation: Boolean
        when (event.sensor.type) {
            Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED -> {
                val ux = event.values[0].toDouble()
                val uy = event.values[1].toDouble()
                val uz = event.values[2].toDouble()
                val bx = if (event.values.size >= 6) event.values[3].toDouble() else 0.0
                val by = if (event.values.size >= 6) event.values[4].toDouble() else 0.0
                val bz = if (event.values.size >= 6) event.values[5].toDouble() else 0.0
                val cx = ux - bx
                val cy = uy - by
                val cz = uz - bz
                magnetValues[0] = cx.toFloat()
                magnetValues[1] = cy.toFloat()
                magnetValues[2] = cz.toFloat()
                hasMagnet = true
                lastFieldUt = sqrt(cx * cx + cy * cy + cz * cz)
                lastBiasUt = sqrt(bx * bx + by * by + bz * bz)
                if (rotationSensor != null || !hasAccel) return
                hasNewOrientation = SensorManager.getRotationMatrix(rotationMatrix, null, accelValues, magnetValues)
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, magnetValues, 0, 3)
                hasMagnet = true
                val mx = magnetValues[0].toDouble()
                val my = magnetValues[1].toDouble()
                val mz = magnetValues[2].toDouble()
                lastFieldUt = sqrt(mx * mx + my * my + mz * mz)
                if (rotationSensor != null || !hasAccel) return
                hasNewOrientation = SensorManager.getRotationMatrix(rotationMatrix, null, accelValues, magnetValues)
            }
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                hasNewOrientation = true
            }
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, accelValues, 0, 3)
                hasAccel = true
                if (!hasMagnet) return
                hasNewOrientation = SensorManager.getRotationMatrix(rotationMatrix, null, accelValues, magnetValues)
            }
            else -> return
        }
        if (!hasNewOrientation) return

        val zUp = rotationMatrix[8]
        val posture: String
        val activeMatrix: FloatArray
        val isFaceDown = if (lastPosture == "facedown") zUp < -0.48f else zUp < -0.62f
        val isUpright = when (lastPosture) {
            "upright" -> abs(zUp) < 0.62f
            else -> abs(zUp) < 0.48f
        }
        val displayRot = getDisplayRotation()
        when {
            isFaceDown -> {
                posture = "facedown"
                activeMatrix = rotationMatrix
            }
            isUpright -> {
                posture = "upright"
                val axisX = when (displayRot) {
                    Surface.ROTATION_90 -> SensorManager.AXIS_MINUS_Y
                    Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X
                    Surface.ROTATION_270 -> SensorManager.AXIS_Y
                    else -> SensorManager.AXIS_X
                }
                SensorManager.remapCoordinateSystem(
                    rotationMatrix,
                    axisX,
                    SensorManager.AXIS_Z,
                    remappedMatrix
                )
                activeMatrix = remappedMatrix
            }
            else -> {
                posture = "flat"
                if (displayRot == Surface.ROTATION_0) {
                    activeMatrix = rotationMatrix
                } else {
                    val (axisX, axisY) = when (displayRot) {
                        Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                        Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                        Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                        else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                    }
                    SensorManager.remapCoordinateSystem(
                        rotationMatrix,
                        axisX,
                        axisY,
                        remappedMatrix
                    )
                    activeMatrix = remappedMatrix
                }
            }
        }
        if (posture != lastPosture) {
            if (lastPosture == "facedown" || posture == "facedown") {
                hasSmooth = false
                postureBlendFrames = 0
            } else {
                // Chuyển mượt giữa đặt phẳng và cầm đứng thay vì cắt đứt góc đột ngột
                postureBlendFrames = POSTURE_BLEND_FRAMES
            }
            lastPosture = posture
        }

        SensorManager.getOrientation(activeMatrix, orientationAngles)
        val rawRad = orientationAngles[0].toDouble()

        val s = sin(rawRad)
        val c = cos(rawRad)
        if (!hasSmooth) {
            smoothSin = s
            smoothCos = c
            hasSmooth = true
        } else {
            val rawDeg = ((Math.toDegrees(rawRad) + 360.0) % 360.0)
            val prevDeg = ((Math.toDegrees(atan2(smoothSin, smoothCos)) + 360.0) % 360.0)
            val deltaDeg = abs(((rawDeg - prevDeg + 540.0) % 360.0) - 180.0)
            val alpha = when {
                postureBlendFrames > 0 -> {
                    postureBlendFrames--
                    ALPHA_POSTURE_BLEND
                }
                deltaDeg < 3.0 -> ALPHA_SLOW
                deltaDeg < 15.0 -> ALPHA_MEDIUM
                else -> ALPHA_FAST
            }
            smoothSin = smoothSin * (1.0 - alpha) + s * alpha
            smoothCos = smoothCos * (1.0 - alpha) + c * alpha
        }

        val now = System.currentTimeMillis()
        if (now - lastEmitMs < EMIT_INTERVAL_MS) return

        val deg = ((Math.toDegrees(atan2(smoothSin, smoothCos)) + 360.0) % 360.0).roundToInt() % 360
        val fieldRounded = if (lastFieldUt >= 0.0) (lastFieldUt * 10.0).roundToInt() / 10.0 else -1.0
        val biasRounded = if (lastBiasUt >= 0.0) (lastBiasUt * 10.0).roundToInt() / 10.0 else -1.0
        val fieldInterference = (fieldRounded >= 0.0 && (fieldRounded < 20.0 || fieldRounded > 65.0)) ||
            (biasRounded >= BIAS_WARN_UT) ||
            (lastAccuracy == SensorManager.SENSOR_STATUS_UNRELIABLE && fieldRounded >= 0.0)

        val degDiff = if (lastEmitDeg < 0) 180 else abs(((deg - lastEmitDeg + 540) % 360) - 180)
        val emitDeg = if (degDiff <= DEADBAND_DEG && lastEmitDeg >= 0) lastEmitDeg else deg

        val changed = emitDeg != lastEmitDeg || posture != lastEmitPosture ||
            lastAccuracy != lastEmitAcc || abs(fieldRounded - lastEmitField) >= 0.5 ||
            fieldInterference != lastEmitInterference
        if (!changed && now - lastEmitMs < HEARTBEAT_INTERVAL_MS) return

        lastEmitMs = now
        lastEmitDeg = emitDeg
        lastEmitPosture = posture
        lastEmitAcc = lastAccuracy
        lastEmitField = fieldRounded
        lastEmitInterference = fieldInterference

        onReading(
            CompassReading(
                azimuth = emitDeg,
                accuracy = lastAccuracy,
                posture = posture,
                fieldUt = fieldRounded,
                source = if (rotationSensor != null) "rotation_vector" else "accel_magnet",
                biasUt = biasRounded,
                fieldInterference = fieldInterference
            )
        )
    }

    private fun registerSensors(): Boolean {
        val sm = ensureManager() ?: return false
        rotationSensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        accelSensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        magnetUncalibSensor = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED)
        magnetSensor = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        val activeMag = magnetUncalibSensor ?: magnetSensor
        val started = if (rotationSensor != null) {
            val okRot = sm.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_GAME)
            if (activeMag != null) sm.registerListener(this, activeMag, SensorManager.SENSOR_DELAY_GAME)
            okRot
        } else if (accelSensor != null && activeMag != null) {
            val okA = sm.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_GAME)
            val okM = sm.registerListener(this, activeMag, SensorManager.SENSOR_DELAY_GAME)
            okA && okM
        } else {
            false
        }
        running = started
        if (!started) stopSensors()
        return started
    }

    companion object {
        private const val TAG = "CompassEngine"
        private const val ALPHA_SLOW = 0.08
        private const val ALPHA_MEDIUM = 0.18
        private const val ALPHA_FAST = 0.40
        private const val ALPHA_POSTURE_BLEND = 0.32
        private const val POSTURE_BLEND_FRAMES = 6
        private const val DEADBAND_DEG = 1
        private const val BIAS_WARN_UT = 60.0
        private const val EMIT_INTERVAL_MS = 220L
        private const val HEARTBEAT_INTERVAL_MS = 1200L
    }
}
