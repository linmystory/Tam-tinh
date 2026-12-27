package com.docdoc.app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.speech.tts.TextToSpeech
import android.util.Log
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
    val source: String
)

/**
 * Bộ máy la bàn số thuần Android (tách từ CompassPlugin.kt, không phụ thuộc Capacitor).
 * - Không cần quyền GPS/mạng, không rung.
 * - Ưu tiên TYPE_ROTATION_VECTOR; thiếu thì dự phòng TYPE_ACCELEROMETER + TYPE_MAGNETIC_FIELD.
 * - Tự bù trục khi cầm đứng (remapCoordinateSystem) và phát hiện máy úp mặt.
 */
class CompassEngine(
    context: Context,
    private val onReading: (CompassReading) -> Unit
) : SensorEventListener {

    private val appCtx = context.applicationContext
    private var sensorManager: SensorManager? = null
    private var rotationSensor: Sensor? = null
    private var accelSensor: Sensor? = null
    private var magnetSensor: Sensor? = null

    private val accelValues = FloatArray(3)
    private val magnetValues = FloatArray(3)
    private val rotationMatrix = FloatArray(9)
    private val remappedMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private var hasAccel = false
    private var hasMagnet = false
    private var lastFieldUt = -1.0

    private var running = false
    private var pausedByLifecycle = false
    private var lastPosture = ""
    private var lastAccuracy = SensorManager.SENSOR_STATUS_UNRELIABLE
    private var lastEmitMs = 0L
    private var smoothSin = 0.0
    private var smoothCos = 1.0
    private var hasSmooth = false
    private var lastEmitDeg = -1
    private var lastEmitPosture = ""
    private var lastEmitAcc = Int.MIN_VALUE
    private var lastEmitField = -999.0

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

    fun checkAvailability(): CompassAvailability {
        val sm = ensureManager()
        val hasRot = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null
        val hasPair = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null &&
            sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null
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
            accelSensor != null && magnetSensor != null -> "accel_magnet"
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
        lastFieldUt = -1.0
        lastEmitMs = 0L
        lastPosture = ""
        lastEmitDeg = -1
        lastEmitPosture = ""
        lastEmitAcc = Int.MIN_VALUE
        lastEmitField = -999.0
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
        if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD || sensor?.type == Sensor.TYPE_ROTATION_VECTOR) {
            lastAccuracy = accuracy
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!running || event == null) return
        val hasNewOrientation: Boolean
        when (event.sensor.type) {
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
        when {
            isFaceDown -> {
                posture = "facedown"
                activeMatrix = rotationMatrix
            }
            isUpright -> {
                posture = "upright"
                SensorManager.remapCoordinateSystem(
                    rotationMatrix,
                    SensorManager.AXIS_X,
                    SensorManager.AXIS_Z,
                    remappedMatrix
                )
                activeMatrix = remappedMatrix
            }
            else -> {
                posture = "flat"
                activeMatrix = rotationMatrix
            }
        }
        if (posture != lastPosture) {
            hasSmooth = false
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
            smoothSin = smoothSin * (1.0 - ALPHA) + s * ALPHA
            smoothCos = smoothCos * (1.0 - ALPHA) + c * ALPHA
        }

        val now = System.currentTimeMillis()
        if (now - lastEmitMs < EMIT_INTERVAL_MS) return

        val deg = ((Math.toDegrees(atan2(smoothSin, smoothCos)) + 360.0) % 360.0).roundToInt() % 360
        val fieldRounded = if (lastFieldUt >= 0.0) (lastFieldUt * 10.0).roundToInt() / 10.0 else -1.0
        val changed = deg != lastEmitDeg || posture != lastEmitPosture ||
            lastAccuracy != lastEmitAcc || abs(fieldRounded - lastEmitField) >= 0.5
        if (!changed && now - lastEmitMs < HEARTBEAT_INTERVAL_MS) return

        lastEmitMs = now
        lastEmitDeg = deg
        lastEmitPosture = posture
        lastEmitAcc = lastAccuracy
        lastEmitField = fieldRounded

        onReading(
            CompassReading(
                azimuth = deg,
                accuracy = lastAccuracy,
                posture = posture,
                fieldUt = fieldRounded,
                source = if (rotationSensor != null) "rotation_vector" else "accel_magnet"
            )
        )
    }

    private fun registerSensors(): Boolean {
        val sm = ensureManager() ?: return false
        rotationSensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        accelSensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        magnetSensor = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        val started = if (rotationSensor != null) {
            val okRot = sm.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_UI)
            if (magnetSensor != null) sm.registerListener(this, magnetSensor, SensorManager.SENSOR_DELAY_UI)
            okRot
        } else if (accelSensor != null && magnetSensor != null) {
            val okA = sm.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_UI)
            val okM = sm.registerListener(this, magnetSensor, SensorManager.SENSOR_DELAY_UI)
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
        private const val ALPHA = 0.22
        private const val EMIT_INTERVAL_MS = 250L
        private const val HEARTBEAT_INTERVAL_MS = 1200L
    }
}
