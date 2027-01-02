package com.docdoc.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import android.view.accessibility.AccessibilityManager
import java.util.Locale
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TtsPlaybackState {
    IDLE,
    PLAYING,
    PAUSED
}

/** Nguồn sự thật duy nhất (Single Source of Truth) theo mô hình Media3 / YouTube / Spotify. */
data class TtsPlaybackSession(
    val state: TtsPlaybackState = TtsPlaybackState.IDLE,
    val contentId: String = "",
    val title: String = ""
)

data class TtsEngineInfo(
    val name: String,
    val label: String,
    val voiceCount: Int
)

data class TtsVoiceInfo(
    val name: String,
    val label: String,
    val localeTag: String,
    val isVietnamese: Boolean,
    val isNetwork: Boolean
)

/**
 * Lớp điều phối TTS thuần Android với đầy đủ cơ chế chống khựng/mất tiếng đầu như bản cũ:
 * - AudioAttributes dùng chung (USAGE_MEDIA + CONTENT_TYPE_SPEECH).
 * - Giữ AudioFocus xuyên suốt phiên đọc (không xin/nhả lại giữa từng câu).
 * - Giữ PARTIAL_WAKE_LOCK và bật TtsKeepAliveService (mediaPlayback) khi đọc dài/tắt màn hình.
 * - Phát khoảng lặng làm nóng (playSilentUtterance 250ms) ở đầu phiên đọc để đánh thức luồng âm thanh.
 * - Tự động chia đoạn theo ranh giới câu/đoạn (<= 3.500 ký tự) và xếp hàng liên tục (QUEUE_ADD) không tạo khoảng trống round-trip.
 */
class TtsEngineManager(
    context: Context,
    private val onStatusChanged: (ready: Boolean, engineName: String) -> Unit = { _, _ -> },
    private val onSpeakFinished: (utteranceId: String, ok: Boolean) -> Unit = { _, _ -> }
) {
    private val appCtx = context.applicationContext
    private val seq = AtomicInteger(0)

    private val speechAudioAttrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    @Volatile private var tts: TextToSpeech? = null
    @Volatile var ready: Boolean = false
        private set
    @Volatile var currentEngine: String = ""
        private set
    @Volatile var currentVoiceName: String = ""
        private set
    @Volatile private var activeFinalUtteranceId: String? = null
    @Volatile private var activeListenerInstalled: Boolean = false
    @Volatile private var audioFocusRequest: AudioFocusRequest? = null
    @Volatile private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var activeChunks: List<String> = emptyList()
    @Volatile private var activeChunkIndex: Int = 0
    @Volatile private var activeRate: Float = 1.0f
    @Volatile private var activePitch: Float = 1.0f
    @Volatile private var activeBatchId: Int = 0
    @Volatile private var activeQueuedUpTo: Int = -1
    private val queueLock = Any()
    private var stopServiceRunnable: Runnable? = null
    @Volatile private var pausedByCall: Boolean = false
    @Volatile private var stoppedByUser: Boolean = false
    @Volatile private var activeContentId: String = ""
    @Volatile private var activeTitle: String = ""
    @Volatile private var lastChunks: List<String> = emptyList()
    @Volatile private var lastChunkIndex: Int = 0
    @Volatile private var lastRate: Float = 1.0f
    @Volatile private var lastPitch: Float = 1.0f
    @Volatile private var lastContentId: String = ""
    @Volatile private var lastTitle: String = ""
    @Volatile private var activeWasOnline: Boolean = false
    @Volatile private var activeOnlineConfig: OnlineTts.Config? = null
    @Volatile private var lastWasOnline: Boolean = false
    @Volatile private var lastOnlineConfig: OnlineTts.Config? = null
    @Volatile private var extInterruptRetries: Int = 0
    @Volatile private var lastRetryChunkIdx: Int = -1
    private val _playbackState = MutableStateFlow(TtsPlaybackState.IDLE)
    val playbackState: StateFlow<TtsPlaybackState> = _playbackState.asStateFlow()
    private val _playbackSession = MutableStateFlow(TtsPlaybackSession())
    val playbackSession: StateFlow<TtsPlaybackSession> = _playbackSession.asStateFlow()

    @Volatile var isSpeakingNow: Boolean = false
        private set
    @Volatile var canResumeLast: Boolean = false
        private set

    private fun updatePlaybackState(state: TtsPlaybackState) {
        when (state) {
            TtsPlaybackState.PLAYING -> {
                isSpeakingNow = true
                canResumeLast = false
            }
            TtsPlaybackState.PAUSED -> {
                isSpeakingNow = false
                canResumeLast = true
            }
            TtsPlaybackState.IDLE -> {
                isSpeakingNow = false
                canResumeLast = false
            }
        }
        _playbackState.value = state
        val sid = when (state) {
            TtsPlaybackState.PLAYING -> activeContentId.ifEmpty { lastContentId }
            TtsPlaybackState.PAUSED -> lastContentId.ifEmpty { activeContentId }
            TtsPlaybackState.IDLE -> ""
        }
        val stitle = when (state) {
            TtsPlaybackState.PLAYING -> activeTitle.ifEmpty { lastTitle }
            TtsPlaybackState.PAUSED -> lastTitle.ifEmpty { activeTitle }
            TtsPlaybackState.IDLE -> ""
        }
        _playbackSession.value = TtsPlaybackSession(state = state, contentId = sid, title = stitle)
    }
    @Volatile var onlineConfigProvider: (() -> OnlineTts.Config?)? = null
    private val onlineGen = AtomicInteger(0)
    private val onlineExecutor = Executors.newSingleThreadExecutor()
    private val speedPlayer by lazy { SpeedAudioPlayer(speechAudioAttrs) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var resumeRunnable: Runnable? = null
    private var modeListener: AudioManager.OnModeChangedListener? = null

    fun init(enginePackage: String? = null) {
        shutdown()
        TtsKeepAliveService.onStopRequested = { stop() }
        registerAudioModeListener()
        val listener = TextToSpeech.OnInitListener { status ->
            val ok = status == TextToSpeech.SUCCESS
            ready = ok
            val engine = tts
            if (ok && engine != null) {
                try {
                    engine.setAudioAttributes(speechAudioAttrs)
                    engine.language = Locale.forLanguageTag("vi-VN")
                    currentEngine = enginePackage?.takeIf { it.isNotBlank() } ?: engine.defaultEngine.orEmpty()
                    currentVoiceName = engine.voice?.name.orEmpty()
                    installProgressListener(engine)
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

    private fun installProgressListener(engine: TextToSpeech) {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val id = utteranceId.orEmpty()
                val (b, idx) = parseUtteranceBatchAndIndex(id) ?: return
                if (b == activeBatchId) {
                    activeChunkIndex = idx.coerceIn(0, (activeChunks.size - 1).coerceAtLeast(0))
                    renewWakeLock()
                }
            }
            override fun onDone(utteranceId: String?) {
                if (pausedByCall) return
                val id = utteranceId.orEmpty()
                if (id.isEmpty()) return
                val parsed = parseUtteranceBatchAndIndex(id)
                if (parsed != null && parsed.first == activeBatchId) {
                    val finishedIdx = parsed.second
                    if (id == activeFinalUtteranceId) {
                        lastChunkIndex = 0
                        extInterruptRetries = 0
                        updatePlaybackState(TtsPlaybackState.IDLE)
                        clearActivePlaybackState()
                        mainHandler.post {
                            releaseSessionLocks()
                            onSpeakFinished(id, true)
                        }
                    } else {
                        // Cửa sổ trượt: đọc xong 1 đoạn thì nạp ngay đoạn kế tiếp để luôn có sẵn 2–3 đoạn đệm trong engine
                        enqueueWindowAhead(engine, parsed.first, finishedIdx + 1)
                    }
                    return
                }
                if (id == activeFinalUtteranceId) {
                    lastChunkIndex = 0
                    extInterruptRetries = 0
                    updatePlaybackState(TtsPlaybackState.IDLE)
                    clearActivePlaybackState()
                    mainHandler.post {
                        releaseSessionLocks()
                        onSpeakFinished(id, true)
                    }
                }
            }
            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                if (interrupted && !pausedByCall && !stoppedByUser && !utteranceId.isNullOrEmpty()) {
                    DiagLogger.logNative(appCtx, TAG, "Utterance externally interrupted: $utteranceId")
                    val parsed = parseUtteranceBatchAndIndex(utteranceId)
                    if (parsed != null && parsed.first == activeBatchId && activeChunks.isNotEmpty()) {
                        val idx = parsed.second.coerceIn(0, activeChunks.lastIndex)
                        activeChunkIndex = idx
                        lastChunks = activeChunks
                        lastChunkIndex = idx
                        if (idx != lastRetryChunkIdx) {
                            lastRetryChunkIdx = idx
                            extInterruptRetries = 0
                        }
                        if (extInterruptRetries < 3) {
                            extInterruptRetries++
                            resumeRunnable?.let { mainHandler.removeCallbacks(it) }
                            val r = Runnable {
                                if (!pausedByCall && !stoppedByUser && activeChunks.isNotEmpty()) {
                                    resumeFromPausedState()
                                }
                            }
                            resumeRunnable = r
                            mainHandler.postDelayed(r, 1200L)
                        } else {
                            updatePlaybackState(TtsPlaybackState.PAUSED)
                        }
                    }
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                DiagLogger.logNative(appCtx, TAG, "Utterance error: ${utteranceId.orEmpty()}")
                handleUtteranceError(utteranceId)
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                DiagLogger.logNative(appCtx, TAG, "Utterance error: ${utteranceId.orEmpty()} code=$errorCode")
                handleUtteranceError(utteranceId)
            }
        })
        activeListenerInstalled = true
    }

    private fun parseUtteranceBatchAndIndex(id: String): Pair<Int, Int>? {
        if (!id.startsWith("tt_") || id.startsWith("tt_warmup_")) return null
        val parts = id.split('_')
        if (parts.size != 3) return null
        val b = parts[1].toIntOrNull() ?: return null
        val idx = parts[2].toIntOrNull() ?: return null
        return b to idx
    }

    private fun handleUtteranceError(utteranceId: String?) {
        if (pausedByCall) return
        val id = utteranceId.orEmpty()
        val engine = tts
        val parsed = parseUtteranceBatchAndIndex(id)
        if (parsed != null && parsed.first == activeBatchId && id != activeFinalUtteranceId && engine != null) {
            enqueueWindowAhead(engine, parsed.first, parsed.second + 1)
            return
        }
        if (id.isNotEmpty() && id == activeFinalUtteranceId) {
            updatePlaybackState(TtsPlaybackState.IDLE)
            clearActivePlaybackState()
            mainHandler.post {
                releaseSessionLocks()
                onSpeakFinished(id, false)
            }
        }
    }

    private fun renewWakeLock() {
        try {
            val held = wakeLock
            if (held != null && held.isHeld) {
                held.acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (_: Throwable) {}
    }

    /** Giữ luôn tối đa PREFETCH_WINDOW đoạn đã nạp sẵn trong engine để không khựng mà cũng không nghẽn TalkBack. */
    private fun enqueueWindowAhead(engine: TextToSpeech, batchId: Int, completedPlusOne: Int) {
        synchronized(queueLock) {
            if (pausedByCall || batchId != activeBatchId) return
            val chunks = activeChunks
            if (chunks.isEmpty()) return
            val targetLast = (completedPlusOne + PREFETCH_WINDOW - 1).coerceAtMost(chunks.lastIndex)
            val startFrom = (activeQueuedUpTo + 1).coerceAtLeast(completedPlusOne)
            if (startFrom > targetLast) return
            for (i in startFrom..targetLast) {
                try {
                    engine.speak(chunks[i], TextToSpeech.QUEUE_ADD, null, "tt_${batchId}_$i")
                    activeQueuedUpTo = i
                } catch (t: Throwable) {
                    DiagLogger.logNative(appCtx, TAG, "enqueueWindowAhead failed at $i: ${t.message}")
                    break
                }
            }
            renewWakeLock()
        }
    }

    private fun acquireSessionLocks(warmup: Boolean) {
        try {
            if (warmup || audioFocusRequest == null) {
                val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (am != null) {
                    val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(speechAudioAttrs)
                        .setWillPauseWhenDucked(false)
                        .setAcceptsDelayedFocusGain(true)
                        .setOnAudioFocusChangeListener { change ->
                            // KHÔNG bao giờ tự gọi stop() ở đây: khi chạm màn hình có trình đọc màn hình
                            // (TalkBack, Jieshuo/Talkman, MultiTTS...), Android có thể phát AUDIOFOCUS_LOSS
                            // khiến ứng dụng bị ngắt đọc đột ngột. Cuộc gọi thật đã do OnModeChangedListener xử lý.
                            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                                DiagLogger.event("tts_focus", "Ignored audioFocus=$change to keep reading alive")
                            }
                        }
                        .build()
                    val res = am.requestAudioFocus(req)
                    if (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                        audioFocusRequest = req
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Không xin được AudioFocus: ${t.message}")
        }
        try {
            val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                val held = wakeLock
                if (held != null && held.isHeld) {
                    held.acquire(WAKE_LOCK_TIMEOUT_MS)
                } else {
                    val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TamTinh:TtsSpeak")
                    wl.setReferenceCounted(false)
                    wl.acquire(WAKE_LOCK_TIMEOUT_MS)
                    wakeLock = wl
                }
            }
        } catch (_: Throwable) {}
        stopServiceRunnable?.let { mainHandler.removeCallbacks(it) }
        stopServiceRunnable = null
        try {
            TtsKeepAliveService.start(appCtx)
        } catch (_: Throwable) {}
    }

    private fun releaseSessionLocks() {
        try {
            val req = audioFocusRequest
            audioFocusRequest = null
            if (req != null) {
                val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                am?.abandonAudioFocusRequest(req)
            }
        } catch (_: Throwable) {}
        try {
            val wl = wakeLock
            if (wl != null && wl.isHeld) wl.release()
        } catch (_: Throwable) {}
        stopServiceRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (activeFinalUtteranceId == null && !pausedByCall) {
                try { TtsKeepAliveService.stop() } catch (_: Throwable) {}
            }
        }
        stopServiceRunnable = r
        mainHandler.postDelayed(r, 650L)
    }

    private fun clearActivePlaybackState() {
        synchronized(queueLock) {
            activeFinalUtteranceId = null
            activeChunks = emptyList()
            activeChunkIndex = 0
            activeBatchId = 0
            activeQueuedUpTo = -1
            pausedByCall = false
            activeWasOnline = false
            activeOnlineConfig = null
        }
    }

    private fun isCallAudioMode(mode: Int): Boolean =
        mode == AudioManager.MODE_RINGTONE ||
            mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION

    private fun registerAudioModeListener() {
        try {
            val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            unregisterAudioModeListener()
            val listener = AudioManager.OnModeChangedListener { mode ->
                if (isCallAudioMode(mode)) {
                    pauseForCall(mode)
                } else if (mode == AudioManager.MODE_NORMAL) {
                    scheduleResumeAfterCall()
                }
            }
            am.addOnModeChangedListener(appCtx.mainExecutor, listener)
            modeListener = listener
        } catch (t: Throwable) {
            Log.w(TAG, "Không đăng ký được OnModeChangedListener: ${t.message}")
        }
    }

    private fun unregisterAudioModeListener() {
        resumeRunnable?.let { mainHandler.removeCallbacks(it) }
        resumeRunnable = null
        val old = modeListener ?: return
        modeListener = null
        try {
            val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.removeOnModeChangedListener(old)
        } catch (_: Throwable) {}
    }

    private fun pauseForCall(mode: Int) {
        resumeRunnable?.let { mainHandler.removeCallbacks(it) }
        resumeRunnable = null
        if (activeFinalUtteranceId == null || activeChunks.isEmpty() || pausedByCall) return
        pausedByCall = true
        lastChunks = activeChunks
        lastChunkIndex = activeChunkIndex.coerceIn(0, activeChunks.lastIndex)
        updatePlaybackState(TtsPlaybackState.PAUSED)
        onlineGen.incrementAndGet()
        try { speedPlayer.abortAsync() } catch (_: Throwable) {}
        try { tts?.stop() } catch (_: Throwable) {}
        releaseSessionLocks()
        DiagLogger.logNative(appCtx, TAG, "Paused TTS for call (mode=$mode, chunk=$activeChunkIndex/${activeChunks.size})")
    }

    private fun scheduleResumeAfterCall() {
        if (!pausedByCall || activeChunks.isEmpty()) return
        resumeRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            resumeRunnable = null
            if (!pausedByCall || activeChunks.isEmpty()) return@Runnable
            val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (am != null && isCallAudioMode(am.mode)) return@Runnable
            resumeFromPausedState()
        }
        resumeRunnable = r
        mainHandler.postDelayed(r, CALL_RESUME_DELAY_MS)
    }

    private fun resumeFromPausedState() {
        if (lastWasOnline || activeWasOnline) {
            val cfg = onlineConfigProvider?.invoke() ?: activeOnlineConfig ?: lastOnlineConfig
            val remaining = if (activeChunks.isNotEmpty()) activeChunks else lastChunks
            val startIdx = (if (activeChunks.isNotEmpty()) activeChunkIndex else lastChunkIndex).coerceIn(0, (remaining.size - 1).coerceAtLeast(0))
            if (cfg != null && remaining.isNotEmpty()) {
                startOnlineChunks(
                    cfg = cfg,
                    chunks = remaining,
                    startIdx = startIdx,
                    rate = activeRate,
                    pitch = activePitch,
                    warmup = true,
                    contentId = activeContentId.ifEmpty { lastContentId },
                    title = activeTitle.ifEmpty { lastTitle },
                    fallbackFullText = remaining.drop(startIdx).joinToString(" ")
                )
                return
            }
        }
        val engine = tts ?: run {
            clearActivePlaybackState()
            return
        }
        if (!ready) {
            clearActivePlaybackState()
            return
        }
        val remaining = activeChunks
        val startIdx = activeChunkIndex.coerceIn(0, (remaining.size - 1).coerceAtLeast(0))
        if (remaining.isEmpty()) {
            clearActivePlaybackState()
            return
        }
        pausedByCall = false
        stoppedByUser = false
        updatePlaybackState(TtsPlaybackState.PLAYING)
        val batchId = seq.incrementAndGet()
        activeBatchId = batchId
        val finalUid = "tt_${batchId}_${remaining.lastIndex}"
        activeFinalUtteranceId = finalUid
        try {
            if (!activeListenerInstalled) installProgressListener(engine)
            acquireSessionLocks(warmup = true)
            engine.setSpeechRate(activeRate.coerceIn(0.5f, 3.0f))
            engine.setPitch(activePitch.coerceIn(0.5f, 2.0f))
            synchronized(queueLock) {
                activeQueuedUpTo = startIdx - 1
                engine.playSilentUtterance(WARMUP_SILENCE_MS, TextToSpeech.QUEUE_FLUSH, "tt_warmup_$batchId")
                val initEnd = (startIdx + PREFETCH_WINDOW - 1).coerceAtMost(remaining.lastIndex)
                for (i in startIdx..initEnd) {
                    engine.speak(remaining[i], TextToSpeech.QUEUE_ADD, null, "tt_${batchId}_$i")
                    activeQueuedUpTo = i
                }
            }
            DiagLogger.logNative(appCtx, TAG, "Resumed TTS after call at chunk=$startIdx/${remaining.size}")
        } catch (t: Throwable) {
            updatePlaybackState(if (lastChunks.isNotEmpty()) TtsPlaybackState.PAUSED else TtsPlaybackState.IDLE)
            clearActivePlaybackState()
            releaseSessionLocks()
            DiagLogger.logNative(appCtx, TAG, "resumeFromPausedState failed: ${t.message}")
        }
    }

    /** Gọi lại sau khi AudioExporter xuất tệp để khôi phục listener đọc. */
    fun restoreProgressListener() {
        val engine = tts ?: return
        if (ready) {
            try {
                installProgressListener(engine)
            } catch (_: Throwable) {}
        }
    }

    /** Chuyển sang một bộ đọc (TTS engine) khác trên thiết bị. */
    fun switchEngine(enginePackage: String) {
        init(enginePackage.ifBlank { null })
    }

    /**
     * Liệt kê đầy đủ bộ đọc (TTS engine) trên mọi thiết bị Android 11–17+ bằng cách gộp 3 nguồn:
     * 1. TextToSpeech.getEngines() (chuẩn AOSP, dùng MATCH_DEFAULT_ONLY).
     * 2. PackageManager.queryIntentServices(TTS_SERVICE, MATCH_ALL | GET_META_DATA) để bắt cả
     *    các bộ đọc thiếu <category android:name="android.intent.category.DEFAULT" /> hoặc bị OEM lọc.
     * 3. PackageManager.queryIntentActivities(CHECK_TTS_DATA, MATCH_ALL) để bắt các bộ đọc đặc thù
     *    chỉ khai báo activity kiểm tra dữ liệu giọng.
     * Hoạt động ngay cả khi TextToSpeech chưa kịp khởi tạo xong (tts == null).
     */
    fun listEngines(logDiagnostics: Boolean = false): List<TtsEngineInfo> {
        val pm = appCtx.packageManager
        val activeEngine = tts
        val activeVoiceCount = if (ready) {
            try { activeEngine?.voices?.size ?: 0 } catch (_: Throwable) { 0 }
        } else {
            0
        }
        val merged = LinkedHashMap<String, TtsEngineInfo>()

        val fromTtsApi = ArrayList<String>()
        try {
            activeEngine?.engines?.forEach { info ->
                val pkg = info.name.orEmpty().trim()
                if (pkg.isEmpty()) return@forEach
                fromTtsApi.add(pkg)
                val label = info.label?.takeIf { it.isNotBlank() } ?: pkg
                merged[pkg] = TtsEngineInfo(
                    name = pkg,
                    label = label,
                    voiceCount = if (pkg == currentEngine) activeVoiceCount else 0
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "tts.engines lỗi: ${t.message}")
        }

        val fromServices = ArrayList<String>()
        try {
            val svcIntent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
            val flags = PackageManager.ResolveInfoFlags.of(
                (PackageManager.MATCH_ALL or PackageManager.GET_META_DATA).toLong()
            )
            val resolved = pm.queryIntentServices(svcIntent, flags)
            resolved.forEach { ri ->
                val si = ri.serviceInfo ?: return@forEach
                val pkg = si.packageName.orEmpty().trim()
                if (pkg.isEmpty()) return@forEach
                fromServices.add(pkg)
                if (!merged.containsKey(pkg)) {
                    val rawLabel = try { ri.loadLabel(pm)?.toString().orEmpty().trim() } catch (_: Throwable) { "" }
                    val appLabel = try {
                        val ai = pm.getApplicationInfo(pkg, 0)
                        pm.getApplicationLabel(ai).toString().trim()
                    } catch (_: Throwable) { "" }
                    val label = rawLabel.ifBlank { appLabel.ifBlank { pkg } }
                    merged[pkg] = TtsEngineInfo(
                        name = pkg,
                        label = label,
                        voiceCount = if (pkg == currentEngine) activeVoiceCount else 0
                    )
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "queryIntentServices(TTS_SERVICE) lỗi: ${t.message}")
        }

        val fromCheckData = ArrayList<String>()
        try {
            val checkIntent = Intent(TextToSpeech.Engine.ACTION_CHECK_TTS_DATA)
            val flags = PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
            val resolved = pm.queryIntentActivities(checkIntent, flags)
            resolved.forEach { ri ->
                val ai = ri.activityInfo ?: return@forEach
                val pkg = ai.packageName.orEmpty().trim()
                if (pkg.isEmpty()) return@forEach
                fromCheckData.add(pkg)
                if (!merged.containsKey(pkg)) {
                    val rawLabel = try { ri.loadLabel(pm)?.toString().orEmpty().trim() } catch (_: Throwable) { "" }
                    val appLabel = try {
                        val appInfo = pm.getApplicationInfo(pkg, 0)
                        pm.getApplicationLabel(appInfo).toString().trim()
                    } catch (_: Throwable) { "" }
                    val label = rawLabel.ifBlank { appLabel.ifBlank { pkg } }
                    merged[pkg] = TtsEngineInfo(
                        name = pkg,
                        label = label,
                        voiceCount = if (pkg == currentEngine) activeVoiceCount else 0
                    )
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "queryIntentActivities(CHECK_TTS_DATA) lỗi: ${t.message}")
        }

        val result = merged.values.sortedWith(
            compareByDescending<TtsEngineInfo> { it.name == currentEngine }
                .thenBy { it.label.lowercase(Locale.ROOT) }
        )

        if (logDiagnostics) {
            val extraFromPm = (fromServices + fromCheckData).distinct().filterNot { it in fromTtsApi }
            DiagLogger.logNative(
                appCtx,
                TAG,
                "TTS engines: api=${fromTtsApi.distinct().size} [${fromTtsApi.distinct().joinToString(",")}]; " +
                    "svc=${fromServices.distinct().size}; checkData=${fromCheckData.distinct().size}; " +
                    "merged=${result.size}; extra=[${extraFromPm.joinToString(",")}]"
            )
        }
        return result
    }

    /** Liệt kê giọng nói trong bộ đọc hiện tại, xếp tiếng Việt lên đầu. */
    fun listVoices(vietnameseFirst: Boolean = true): List<TtsVoiceInfo> {
        val engine = tts ?: return emptyList()
        if (!ready) return emptyList()
        return try {
            val rawVoices: Set<Voice> = engine.voices ?: return emptyList()
            val mapped = rawVoices.map { v ->
                val langTag = v.locale?.toLanguageTag().orEmpty()
                val isVi = langTag.startsWith("vi", ignoreCase = true) ||
                    v.locale?.language.equals("vi", ignoreCase = true)
                val netLabel = if (v.isNetworkConnectionRequired) "mạng" else "offline"
                val nice = "${v.name} ($langTag · $netLabel)"
                TtsVoiceInfo(
                    name = v.name,
                    label = nice,
                    localeTag = langTag,
                    isVietnamese = isVi,
                    isNetwork = v.isNetworkConnectionRequired
                )
            }
            if (vietnameseFirst) {
                mapped.sortedWith(compareByDescending<TtsVoiceInfo> { it.isVietnamese }.thenBy { it.label })
            } else {
                mapped.sortedBy { it.label }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** Chọn giọng nói theo tên trong bộ đọc hiện tại. */
    fun setVoiceByName(voiceName: String): Boolean {
        val engine = tts ?: return false
        if (!ready || voiceName.isBlank()) return false
        return try {
            val target = engine.voices?.firstOrNull { it.name == voiceName } ?: return false
            val res = engine.setVoice(target)
            if (res == TextToSpeech.SUCCESS) {
                currentVoiceName = target.name
                true
            } else {
                false
            }
        } catch (t: Throwable) {
            DiagLogger.logNative(appCtx, TAG, "setVoice failed: ${t.message}")
            false
        }
    }

    /**
     * Đọc văn bản với hàng đợi nối tiếp không khựng:
     * @param warmup true cho lần bắt đầu đọc mới (đánh thức audio route 250ms tránh mất âm đầu);
     *               false khi chuyển tiếp tự động sang chương kế tiếp để nối mạch mượt.
     */
    fun speak(
        text: String,
        rate: Float = 1.0f,
        pitch: Float = 1.0f,
        warmup: Boolean = true,
        contentId: String = "",
        title: String = ""
    ): String? {
        if (text.isBlank()) return null
        val onlineCfg = onlineConfigProvider?.invoke()
        if (onlineCfg != null) {
            return speakOnline(onlineCfg, text, rate, pitch, warmup, contentId, title)
        }
        return speakOffline(text, rate, pitch, warmup, contentId, title)
    }

    /** Đọc thử trực tiếp bằng cấu hình giọng online cụ thể (dùng trong màn hình Cài đặt). */
    fun speakOnlineTest(cfg: OnlineTts.Config, text: String, rate: Float = 1.0f, pitch: Float = 1.0f): String? {
        if (text.isBlank()) return null
        return speakOnline(cfg, text, rate, pitch, warmup = true)
    }

    private fun speakOnline(
        cfg: OnlineTts.Config,
        text: String,
        rate: Float,
        pitch: Float,
        warmup: Boolean,
        contentId: String = "",
        title: String = ""
    ): String? {
        val chunks = splitIntoChunks(text, 1200)
        if (chunks.isEmpty()) return null
        return startOnlineChunks(
            cfg = cfg,
            chunks = chunks,
            startIdx = 0,
            rate = rate,
            pitch = pitch,
            warmup = warmup,
            contentId = contentId,
            title = title,
            fallbackFullText = text
        )
    }

    private fun startOnlineChunks(
        cfg: OnlineTts.Config,
        chunks: List<String>,
        startIdx: Int,
        rate: Float,
        pitch: Float,
        warmup: Boolean,
        contentId: String,
        title: String,
        fallbackFullText: String
    ): String? {
        stop()
        val myGen = onlineGen.incrementAndGet()
        val safeStart = startIdx.coerceIn(0, chunks.lastIndex)
        val batchId = seq.incrementAndGet()
        val finalUid = "tt_on_${batchId}_${chunks.lastIndex}"
        activeChunks = chunks
        activeChunkIndex = safeStart
        activeRate = rate
        activePitch = pitch
        activeBatchId = batchId
        val resolvedId = contentId.trim().ifEmpty { "adhoc:$batchId" }
        val resolvedTitle = title.trim()
        activeContentId = resolvedId
        activeTitle = resolvedTitle
        activeWasOnline = true
        activeOnlineConfig = cfg
        lastChunks = chunks
        lastChunkIndex = safeStart
        lastRate = rate
        lastPitch = pitch
        lastContentId = resolvedId
        lastTitle = resolvedTitle
        lastWasOnline = true
        lastOnlineConfig = cfg
        pausedByCall = false
        stoppedByUser = false
        extInterruptRetries = 0
        lastRetryChunkIdx = -1
        updatePlaybackState(TtsPlaybackState.PLAYING)
        activeFinalUtteranceId = finalUid
        acquireSessionLocks(warmup)
        try {
            speedPlayer.setPlaybackSpeedAndPitch(rate, pitch)
        } catch (_: Throwable) {}

        onlineExecutor.execute {
            val isCancelled = SpeedAudioPlayer.CancelFlag { onlineGen.get() != myGen || pausedByCall }
            val tmpFile = File(appCtx.cacheDir, "online_play_${myGen}.wav")
            var spokeAny = false
            try {
                for (i in safeStart..chunks.lastIndex) {
                    if (isCancelled.isCancelled) return@execute
                    activeChunkIndex = i
                    OnlineTts.synthesizeToWav(cfg, chunks[i], tmpFile)
                    if (isCancelled.isCancelled) return@execute
                    val wavBytes = tmpFile.readBytes()
                    val decoded = decodePcm16Wav(wavBytes) ?: throw java.io.IOException("Định dạng WAV không hợp lệ")
                    val (pcm, sampleRate, channels) = decoded
                    speedPlayer.setPlaybackSpeedAndPitch(rate, pitch)
                    speedPlayer.write(pcm, sampleRate, channels, isCancelled)
                    spokeAny = true
                }
                if (!isCancelled.isCancelled) {
                    speedPlayer.finish(isCancelled)
                    lastChunkIndex = 0
                    updatePlaybackState(TtsPlaybackState.IDLE)
                    clearActivePlaybackState()
                    mainHandler.post {
                        releaseSessionLocks()
                        onSpeakFinished(finalUid, true)
                    }
                } else {
                    speedPlayer.release()
                }
            } catch (t: Throwable) {
                speedPlayer.release()
                if (!isCancelled.isCancelled) {
                    DiagLogger.logNative(appCtx, TAG, "Online TTS failed (${t.message}), fallback offline")
                    val remaining = if (spokeAny) chunks.drop(activeChunkIndex).joinToString(" ") else fallbackFullText
                    mainHandler.post {
                        if (onlineGen.get() == myGen && !pausedByCall) {
                            val fbUid = speakOffline(
                                remaining,
                                rate,
                                pitch,
                                warmup = !spokeAny,
                                contentId = resolvedId,
                                title = resolvedTitle
                            )
                            if (fbUid == null) {
                                updatePlaybackState(TtsPlaybackState.IDLE)
                                clearActivePlaybackState()
                                releaseSessionLocks()
                                onSpeakFinished(finalUid, false)
                            }
                        }
                    }
                }
            } finally {
                try { tmpFile.delete() } catch (_: Throwable) {}
            }
        }
        return finalUid
    }

    private fun decodePcm16Wav(wav: ByteArray): Triple<ShortArray, Int, Int>? {
        if (wav.size < 44) return null
        if (String(wav, 0, 4, Charsets.US_ASCII) != "RIFF" || String(wav, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        var off = 12
        var sampleRate = 24000
        var channels = 1
        var dataStart = -1
        var dataSize = 0
        while (off + 8 <= wav.size) {
            val id = String(wav, off, 4, Charsets.US_ASCII)
            val sz = ((wav[off + 4].toInt() and 0xFF)) or
                ((wav[off + 5].toInt() and 0xFF) shl 8) or
                ((wav[off + 6].toInt() and 0xFF) shl 16) or
                ((wav[off + 7].toInt() and 0xFF) shl 24)
            if (id == "fmt " && sz >= 16 && off + 8 + sz <= wav.size) {
                channels = (wav[off + 10].toInt() and 0xFF) or ((wav[off + 11].toInt() and 0xFF) shl 8)
                sampleRate = (wav[off + 12].toInt() and 0xFF) or
                    ((wav[off + 13].toInt() and 0xFF) shl 8) or
                    ((wav[off + 14].toInt() and 0xFF) shl 16) or
                    ((wav[off + 15].toInt() and 0xFF) shl 24)
            } else if (id == "data") {
                dataStart = off + 8
                dataSize = sz.coerceAtMost(wav.size - dataStart)
                break
            }
            off += 8 + sz + (sz and 1)
        }
        if (dataStart < 0 || dataSize < 2 || channels !in 1..2 || sampleRate <= 0) return null
        val samples = dataSize / 2
        val pcm = ShortArray(samples)
        var p = dataStart
        for (i in 0 until samples) {
            val lo = wav[p].toInt() and 0xFF
            val hi = wav[p + 1].toInt()
            pcm[i] = ((hi shl 8) or lo).toShort()
            p += 2
        }
        return Triple(pcm, sampleRate, channels)
    }

    private fun speakOffline(
        text: String,
        rate: Float = 1.0f,
        pitch: Float = 1.0f,
        warmup: Boolean = true,
        contentId: String = "",
        title: String = ""
    ): String? {
        val engine = tts ?: return null
        if (!ready || text.isBlank()) return null
        val safeMax = try {
            (TextToSpeech.getMaxSpeechInputLength() - 200).coerceIn(500, LIVE_SPEECH_CHUNK_MAX)
        } catch (_: Throwable) {
            LIVE_SPEECH_CHUNK_MAX
        }
        val chunks = splitIntoChunks(text, safeMax)
        if (chunks.isEmpty()) return null

        onlineGen.incrementAndGet()
        try { speedPlayer.abortAsync() } catch (_: Throwable) {}
        resumeRunnable?.let { mainHandler.removeCallbacks(it) }
        resumeRunnable = null
        val batchId = seq.incrementAndGet()
        val finalUid = "tt_${batchId}_${chunks.lastIndex}"
        activeChunks = chunks
        activeChunkIndex = 0
        activeRate = rate
        activePitch = pitch
        activeBatchId = batchId
        val resolvedId = contentId.trim().ifEmpty { "adhoc:$batchId" }
        val resolvedTitle = title.trim()
        activeContentId = resolvedId
        activeTitle = resolvedTitle
        lastChunks = chunks
        lastChunkIndex = 0
        lastRate = rate
        lastPitch = pitch
        lastContentId = resolvedId
        lastTitle = resolvedTitle
        activeWasOnline = false
        activeOnlineConfig = null
        lastWasOnline = false
        lastOnlineConfig = null
        pausedByCall = false
        stoppedByUser = false
        extInterruptRetries = 0
        lastRetryChunkIdx = -1
        updatePlaybackState(TtsPlaybackState.PLAYING)
        activeFinalUtteranceId = finalUid

        return try {
            if (!activeListenerInstalled) installProgressListener(engine)
            acquireSessionLocks(warmup)
            engine.setSpeechRate(rate.coerceIn(0.5f, 3.0f))
            engine.setPitch(pitch.coerceIn(0.5f, 2.0f))

            synchronized(queueLock) {
                activeQueuedUpTo = -1
                if (warmup) {
                    engine.playSilentUtterance(WARMUP_SILENCE_MS, TextToSpeech.QUEUE_FLUSH, "tt_warmup_$batchId")
                }
                val initEnd = (PREFETCH_WINDOW - 1).coerceAtMost(chunks.lastIndex)
                for (idx in 0..initEnd) {
                    val mode = if (idx == 0 && !warmup) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                    val uid = "tt_${batchId}_$idx"
                    engine.speak(chunks[idx], mode, null, uid)
                    activeQueuedUpTo = idx
                }
            }
            finalUid
        } catch (t: Throwable) {
            updatePlaybackState(if (lastChunks.isNotEmpty()) TtsPlaybackState.PAUSED else TtsPlaybackState.IDLE)
            clearActivePlaybackState()
            releaseSessionLocks()
            DiagLogger.logNative(appCtx, TAG, "speak failed: ${t.message}")
            null
        }
    }

    fun engineInstance(): TextToSpeech? = if (ready) tts else null

    fun stop() {
        onlineGen.incrementAndGet()
        try { speedPlayer.abortAsync() } catch (_: Throwable) {}
        resumeRunnable?.let { mainHandler.removeCallbacks(it) }
        resumeRunnable = null
        stoppedByUser = true
        if (activeChunks.isNotEmpty()) {
            lastChunks = activeChunks
            lastChunkIndex = activeChunkIndex.coerceIn(0, activeChunks.lastIndex)
            if (activeContentId.isNotEmpty()) lastContentId = activeContentId
            if (activeTitle.isNotEmpty()) lastTitle = activeTitle
            updatePlaybackState(TtsPlaybackState.PAUSED)
        } else if (lastChunks.isNotEmpty() && _playbackState.value == TtsPlaybackState.PAUSED) {
            updatePlaybackState(TtsPlaybackState.PAUSED)
        } else {
            updatePlaybackState(TtsPlaybackState.IDLE)
        }
        clearActivePlaybackState()
        try { tts?.stop() } catch (_: Throwable) {}
        releaseSessionLocks()
    }

    /** Đọc tiếp từ đúng đoạn vừa dừng / bị ngắt. Nếu truyền expectedContentId thì chỉ phát tiếp khi khớp đúng nội dung. */
    fun resumeOrReplayLast(expectedContentId: String? = null): Boolean {
        if (!expectedContentId.isNullOrEmpty() && lastContentId != expectedContentId) return false
        val saved = lastChunks
        if (saved.isEmpty()) return false
        val startIdx = lastChunkIndex.coerceIn(0, saved.lastIndex)
        if (lastWasOnline) {
            val cfg = onlineConfigProvider?.invoke() ?: lastOnlineConfig
            if (cfg != null) {
                return startOnlineChunks(
                    cfg = cfg,
                    chunks = saved,
                    startIdx = startIdx,
                    rate = lastRate,
                    pitch = lastPitch,
                    warmup = true,
                    contentId = lastContentId,
                    title = lastTitle,
                    fallbackFullText = saved.drop(startIdx).joinToString(" ")
                ) != null
            }
        }
        if (!ready || tts == null) return false
        activeChunks = saved
        activeChunkIndex = startIdx
        activeRate = lastRate
        activePitch = lastPitch
        activeContentId = lastContentId
        activeTitle = lastTitle
        stoppedByUser = false
        pausedByCall = false
        extInterruptRetries = 0
        lastRetryChunkIdx = -1
        updatePlaybackState(TtsPlaybackState.PLAYING)
        resumeFromPausedState()
        return true
    }

    /** Dừng và xoá sạch phiên phát hiện tại (đưa về IDLE, xoá định danh bài cũ). */
    fun clearSession() {
        stop()
        lastChunks = emptyList()
        lastChunkIndex = 0
        lastContentId = ""
        lastTitle = ""
        activeContentId = ""
        activeTitle = ""
        lastWasOnline = false
        lastOnlineConfig = null
        updatePlaybackState(TtsPlaybackState.IDLE)
    }

    fun shutdown() {
        ready = false
        updatePlaybackState(TtsPlaybackState.IDLE)
        unregisterAudioModeListener()
        clearActivePlaybackState()
        activeListenerInstalled = false
        releaseSessionLocks()
        if (TtsKeepAliveService.onStopRequested != null) {
            TtsKeepAliveService.onStopRequested = null
        }
        val old = tts
        tts = null
        if (old != null) {
            try { old.stop() } catch (_: Throwable) {}
            try { old.shutdown() } catch (_: Throwable) {}
        }
    }

    companion object {
        private const val TAG = "TtsEngineManager"
        const val DEFAULT_CHUNK_MAX = 3500
        private const val LIVE_SPEECH_CHUNK_MAX = 900
        private const val PREFETCH_WINDOW = 3
        private const val WARMUP_SILENCE_MS = 250L
        private const val WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1000L
        private const val CALL_RESUME_DELAY_MS = 750L

        /**
         * Chia văn bản dài thành các đoạn <= maxChunkLen theo ưu tiên:
         * xuống dòng -> kết thúc câu (. ! ? ; : …) -> khoảng trắng -> cắt cứng.
         */
        fun splitIntoChunks(raw: String, maxChunkLen: Int = DEFAULT_CHUNK_MAX): List<String> {
            val text = raw.trim()
            if (text.isEmpty()) return emptyList()
            val limit = maxChunkLen.coerceAtLeast(200)
            if (text.length <= limit) return listOf(text)

            val out = ArrayList<String>()
            var pos = 0
            val len = text.length
            while (pos < len) {
                while (pos < len && text[pos].isWhitespace()) pos++
                if (pos >= len) break
                val remaining = len - pos
                if (remaining <= limit) {
                    val tail = text.substring(pos).trim()
                    if (tail.isNotEmpty()) out.add(tail)
                    break
                }
                val endMax = pos + limit
                val minBreak = pos + (limit / 2)
                var cut = -1

                // 1) Ưu tiên xuống dòng
                for (i in endMax downTo minBreak) {
                    if (text[i - 1] == '\n') {
                        cut = i
                        break
                    }
                }
                // 2) Ranh giới câu
                if (cut == -1) {
                    for (i in endMax downTo minBreak) {
                        val c = text[i - 1]
                        if (c == '.' || c == '!' || c == '?' || c == ';' || c == '…') {
                            cut = i
                            break
                        }
                    }
                }
                // 3) Khoảng trắng gần nhất
                if (cut == -1) {
                    for (i in endMax downTo minBreak) {
                        if (text[i - 1].isWhitespace()) {
                            cut = i
                            break
                        }
                    }
                }
                // 4) Cắt cứng nếu một từ/chuỗi liên tục quá dài
                if (cut == -1) cut = endMax

                val piece = text.substring(pos, cut).trim()
                if (piece.isNotEmpty()) out.add(piece)
                pos = cut
            }
            return out
        }
    }
}
