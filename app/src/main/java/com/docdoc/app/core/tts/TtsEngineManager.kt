package com.docdoc.app

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

data class TtsEngineInfo(
    val name: String,
    val label: String,
    val voiceCount: Int
)

/**
 * Lớp điều phối TTS thuần Android (Giai đoạn 1 — thay thế dần phần cầu nối Capacitor của TtsFileSaverPlugin.kt).
 * Kết nối trực tiếp với TtsKeepAliveService, OnlineTts, SpeedAudioPlayer và SoftwareSpeed.
 */
class TtsEngineManager(
    context: Context,
    private val onStatusChanged: (ready: Boolean, engineName: String) -> Unit = { _, _ -> },
    private val onSpeakFinished: (utteranceId: String, ok: Boolean) -> Unit = { _, _ -> }
) {
    private val appCtx = context.applicationContext
    private val seq = AtomicInteger(0)

    @Volatile private var tts: TextToSpeech? = null
    @Volatile var ready: Boolean = false
        private set
    @Volatile var currentEngine: String = ""
        private set

    fun init(enginePackage: String? = null) {
        shutdown()
        val listener = TextToSpeech.OnInitListener { status ->
            val ok = status == TextToSpeech.SUCCESS
            ready = ok
            val engine = tts
            if (ok && engine != null) {
                try {
                    engine.language = Locale.forLanguageTag("vi-VN")
                    currentEngine = engine.defaultEngine.orEmpty()
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            onSpeakFinished(utteranceId.orEmpty(), true)
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            onSpeakFinished(utteranceId.orEmpty(), false)
                        }
                        override fun onError(utteranceId: String?, errorCode: Int) {
                            onSpeakFinished(utteranceId.orEmpty(), false)
                        }
                    })
                } catch (t: Throwable) {
                    Log.w(TAG, "Không cấu hình được TTS: ${t.message}")
                    DiagLogger.logNative(appCtx, TAG, "TTS config failed: ${t.message}")
                }
            }
            onStatusChanged(ok, currentEngine)
        }
        tts = if (enginePackage.isNullOrBlank()) {
            TextToSpeech(appCtx, listener)
        } else {
            TextToSpeech(appCtx, listener, enginePackage)
        }
    }

    fun listEngines(): List<TtsEngineInfo> {
        val engine = tts ?: return emptyList()
        return try {
            engine.engines.map {
                TtsEngineInfo(
                    name = it.name,
                    label = it.label,
                    voiceCount = if (it.name == currentEngine) engine.voices?.size ?: 0 else 0
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun speak(text: String, rate: Float = 1.0f, pitch: Float = 1.0f): String? {
        val engine = tts ?: return null
        if (!ready || text.isBlank()) return null
        val uid = "tt_${seq.incrementAndGet()}"
        return try {
            engine.setSpeechRate(rate.coerceIn(0.5f, 3.0f))
            engine.setPitch(pitch.coerceIn(0.5f, 2.0f))
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, uid)
            uid
        } catch (t: Throwable) {
            DiagLogger.logNative(appCtx, TAG, "speak failed: ${t.message}")
            null
        }
    }

    fun engineInstance(): TextToSpeech? = if (ready) tts else null

    fun stop() {
        try { tts?.stop() } catch (_: Throwable) {}
    }

    fun shutdown() {
        ready = false
        val old = tts
        tts = null
        if (old != null) {
            try { old.stop() } catch (_: Throwable) {}
            try { old.shutdown() } catch (_: Throwable) {}
        }
    }

    companion object {
        private const val TAG = "TtsEngineManager"
    }
}
