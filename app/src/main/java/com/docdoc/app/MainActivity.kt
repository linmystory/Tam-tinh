package com.docdoc.app

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

data class ChapterSaveItem(
    val title: String,
    val text: String? = null,
    val loader: (suspend () -> String)? = null
)

enum class AppScreen(val title: String) {
    NEWS("Báo"),
    BOOKS("Sách"),
    TEXT("Văn bản"),
    WEB("Trang web"),
    COMPASS("La bàn nói"),
    ICHING("Kinh Dịch"),
    TUVI("Tử Vi & Xem tuổi"),
    RITUALS("Văn khấn"),
    SETTINGS("Cài đặt"),
    DIAG("Nhật ký chẩn đoán")
}

class MainActivity : ComponentActivity() {
    private lateinit var store: AppStore
    private lateinit var onlineConfig: OnlineTtsConfig
    private lateinit var cronetClient: CronetHttpClient
    private lateinit var ttsManager: TtsEngineManager
    private lateinit var newsCatalog: NewsCatalog
    private lateinit var articleExtractor: ArticleExtractor
    private lateinit var wikisourceClient: WikisourceClient
    private lateinit var gutenbergClient: GutenbergClient
    private lateinit var foreignBooksClient: ForeignBooksClient
    private lateinit var storyLibrary: StoryLibrary
    private lateinit var listenedBooksStore: ListenedBooksStore
    private lateinit var compassEngine: CompassEngine

    private var compassStatus by mutableStateOf("Chưa bật")
    private var compassAzimuth by mutableIntStateOf(0)
    private var compassPosture by mutableStateOf("flat")
    private var compassFieldUt by mutableDoubleStateOf(-1.0)
    private var compassBiasUt by mutableDoubleStateOf(-1.0)
    private var compassInterference by mutableStateOf(false)
    private var compassRunning by mutableStateOf(false)
    private var speakFinishedSeq by mutableIntStateOf(0)
    private var pendingSharedUrl by mutableStateOf("")
    private var sharedUrlSeq by mutableIntStateOf(0)

    private var speechRate by mutableFloatStateOf(1.0f)
    private var speechPitch by mutableFloatStateOf(1.0f)
    private var keepAwake by mutableStateOf(false)

    companion object {
        const val REMOTE_STATUS_BASE = "https://raw.githubusercontent.com/linmystory/Tam-tinh/main/trang-thai"
        @Volatile
        private var startupGreetingSpoken = false
    }

    private fun applyKeepAwake(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        DiagLogger.logMemoryTrim(this, level)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DiagLogger.installCrashHandler(this)
        DiagLogger.recordExitReasonsAsync(this)
        DiagLogger.installStrictModeLogger(this)
        val appVer = try { packageManager.getPackageInfo(packageName, 0).versionName.orEmpty() } catch (_: Throwable) { "?" }
        DiagEventTracker.event(this, "app", "Tam Tinh v$appVer started")

        store = AppStore(this)
        speechRate = store.getFloat("tts_rate", 1.0f).coerceIn(0.5f, 2.0f)
        speechPitch = store.getFloat("tts_pitch", 1.0f).coerceIn(0.5f, 2.0f)
        keepAwake = store.getInt("keep_awake", 0) == 1
        applyKeepAwake(keepAwake)

        cronetClient = CronetHttpClient(this)
        onlineConfig = OnlineTtsConfig(this, store, cronetClient)
        OnlineTts.cacheDir = java.io.File(filesDir, "online_tts_cache")
        OnlineTts.usageListener = { chars -> onlineConfig.addUsageChars(chars) }
        newsCatalog = NewsCatalog(this, store, cronetClient)
        articleExtractor = ArticleExtractor(cronetClient, this, store)
        wikisourceClient = WikisourceClient(cronetClient)
        gutenbergClient = GutenbergClient(cronetClient)
        foreignBooksClient = ForeignBooksClient(cronetClient)
        storyLibrary = StoryLibrary(store, cronetClient)
        listenedBooksStore = ListenedBooksStore(store)
        cronetClient.registerQuicHosts(storyLibrary.quicHints())
        lifecycleScope.launch(Dispatchers.IO) {
            newsCatalog.refreshFromRemote("$REMOTE_STATUS_BASE/papers.json")
            articleExtractor.refreshRules("$REMOTE_STATUS_BASE/article_rules.json")
            storyLibrary.refreshConfig("$REMOTE_STATUS_BASE/library.json")
        }

        ttsManager = TtsEngineManager(
            context = this,
            onSpeakFinished = { _, _ -> runOnUiThread { speakFinishedSeq++ } }
        )
        ttsManager.onlineConfigProvider = { onlineConfig.buildConfig() }
        ttsManager.init()
        val launchedFromShare = handleIncomingIntent(intent)
        if (launchedFromShare) {
            startupGreetingSpoken = true
        }
        if (!startupGreetingSpoken) {
            lifecycleScope.launch {
                delay(900L)
                if (!startupGreetingSpoken && !isFinishing && !isDestroyed) {
                    startupGreetingSpoken = true
                    ttsManager.speak("Tam Tinh. Đọc báo, sách truyện và xem lịch pháp.", rate = speechRate, pitch = speechPitch)
                }
            }
        }

        compassEngine = CompassEngine(this) { reading ->
            runOnUiThread {
                compassAzimuth = reading.azimuth
                compassPosture = reading.posture
                compassFieldUt = reading.fieldUt
                compassBiasUt = reading.biasUt
                compassInterference = reading.fieldInterference
            }
        }
        val avail = compassEngine.checkAvailability()
        compassStatus = if (avail.available) "Sẵn sàng (${avail.source})" else "Không có cảm biến từ trường"

        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                TamTinhNativeApp(
                    onlineConfig = onlineConfig,
                    newsCatalog = newsCatalog,
                    articleExtractor = articleExtractor,
                    wikisourceClient = wikisourceClient,
                    gutenbergClient = gutenbergClient,
                    foreignBooksClient = foreignBooksClient,
                    storyLibrary = storyLibrary,
                    listenedBooksStore = listenedBooksStore,
                    ttsManager = ttsManager,
                    compassStatus = compassStatus,
                    compassAzimuth = compassAzimuth,
                    compassPosture = compassPosture,
                    compassFieldUt = compassFieldUt,
                    compassBiasUt = compassBiasUt,
                    compassInterference = compassInterference,
                    compassRunning = compassRunning,
                    speakFinishedSeq = speakFinishedSeq,
                    sharedUrl = pendingSharedUrl,
                    sharedUrlSeq = sharedUrlSeq,
                    speechRate = speechRate,
                    onRateChange = {
                        speechRate = it
                        store.putFloat("tts_rate", it)
                    },
                    speechPitch = speechPitch,
                    onPitchChange = {
                        speechPitch = it
                        store.putFloat("tts_pitch", it)
                    },
                    keepAwake = keepAwake,
                    onKeepAwakeChange = {
                        keepAwake = it
                        store.putInt("keep_awake", if (it) 1 else 0)
                        applyKeepAwake(it)
                    },
                    onToggleCompass = {
                        if (!compassRunning) {
                            compassEngine.start()
                                .onSuccess {
                                    compassRunning = true
                                    compassStatus = "Đang chạy ($it)"
                                }
                                .onFailure {
                                    compassStatus = it.message ?: "Lỗi cảm biến"
                                }
                        } else {
                            compassEngine.stop()
                            compassRunning = false
                            compassStatus = "Đã dừng"
                        }
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?): Boolean {
        if (intent == null || intent.action != Intent.ACTION_SEND) return false
        val raw = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        if (raw.isBlank()) return false
        val url = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
            .find(raw)
            ?.value
            ?.trimEnd('.', ',', ';', ')', ']', '"', '\'')
            ?.let { if (it.startsWith("http://", ignoreCase = true)) "https://" + it.substring(7) else it }
            .orEmpty()
        if (url.isBlank()) return false
        pendingSharedUrl = url
        sharedUrlSeq++
        DiagEventTracker.event(this, "share", "Received shared URL: $url")
        return true
    }

    override fun onPause() {
        compassEngine.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        compassEngine.onResume()
    }

    override fun onDestroy() {
        compassEngine.release()
        ttsManager.shutdown()
        cronetClient.shutdown()
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TamTinhNativeApp(
    onlineConfig: OnlineTtsConfig,
    newsCatalog: NewsCatalog,
    articleExtractor: ArticleExtractor,
    wikisourceClient: WikisourceClient,
    gutenbergClient: GutenbergClient,
    foreignBooksClient: ForeignBooksClient,
    storyLibrary: StoryLibrary,
    listenedBooksStore: ListenedBooksStore,
    ttsManager: TtsEngineManager,
    compassStatus: String,
    compassAzimuth: Int,
    compassPosture: String,
    compassFieldUt: Double,
    compassBiasUt: Double,
    compassInterference: Boolean,
    compassRunning: Boolean,
    speakFinishedSeq: Int,
    sharedUrl: String = "",
    sharedUrlSeq: Int = 0,
    speechRate: Float,
    onRateChange: (Float) -> Unit,
    speechPitch: Float,
    onPitchChange: (Float) -> Unit,
    keepAwake: Boolean,
    onKeepAwakeChange: (Boolean) -> Unit,
    onToggleCompass: () -> Unit
) {
    val clickSound = rememberClickSound()
    var currentScreen by rememberSaveable { mutableStateOf(AppScreen.NEWS) }
    var lastPrimaryTab by rememberSaveable { mutableStateOf(AppScreen.NEWS) }
    val primaryTabs = listOf(AppScreen.NEWS, AppScreen.BOOKS, AppScreen.TEXT, AppScreen.WEB)
    var lastContentScreen by rememberSaveable { mutableStateOf(AppScreen.NEWS) }
    var lastHandledShareSeq by rememberSaveable { mutableIntStateOf(0) }
    var textDraftContent by remember { mutableStateOf("") }
    LaunchedEffect(sharedUrlSeq) {
        if (sharedUrlSeq > 0 && sharedUrl.isNotBlank()) {
            currentScreen = AppScreen.WEB
        }
    }
    LaunchedEffect(currentScreen) {
        DiagLogger.logBreadcrumb(currentScreen.title)
        if (currentScreen in primaryTabs) {
            lastPrimaryTab = currentScreen
        }
        if (currentScreen != AppScreen.SETTINGS && currentScreen != AppScreen.DIAG) {
            if (currentScreen != lastContentScreen) {
                ttsManager.stop()
                lastContentScreen = currentScreen
            }
        }
    }
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }
    var transportStepSeq by remember { mutableIntStateOf(0) }
    var transportStepDir by remember { mutableIntStateOf(0) }
    var shareTitle by remember { mutableStateOf("") }
    var shareBody by remember { mutableStateOf("") }
    var saveItems by remember { mutableStateOf<List<ChapterSaveItem>>(emptyList()) }
    var topBarSpeechText by remember { mutableStateOf("") }
    val ttsSession by ttsManager.playbackSession.collectAsState()
    val ttsState = ttsSession.state
    val isTtsPlaying = ttsState == TtsPlaybackState.PLAYING
    val isTtsPaused = ttsState == TtsPlaybackState.PAUSED
    var showSaveDialog by remember { mutableStateOf(false) }
    val selectedSaveIdx = remember { mutableStateListOf<Int>() }
    var isExporting by remember { mutableStateOf(false) }
    val uiScope = rememberCoroutineScope()

    val menuItems = listOf(
        AppScreen.RITUALS,
        AppScreen.TUVI,
        AppScreen.ICHING,
        AppScreen.COMPASS,
        AppScreen.SETTINGS,
        AppScreen.DIAG
    )

    fun startExport(picked: List<ChapterSaveItem>) {
        val engine = ttsManager.engineInstance()
        if (engine == null) {
            Toast.makeText(context, "Bộ đọc chưa sẵn sàng để xuất âm thanh.", Toast.LENGTH_SHORT).show()
            return
        }
        isExporting = true
        val startMsg = if (picked.size == 1) "Đang lưu âm thanh: ${picked[0].title}..." else "Bắt đầu xuất ${picked.size} mục..."
        Toast.makeText(context, startMsg, Toast.LENGTH_SHORT).show()
        uiScope.launch(Dispatchers.IO) {
            var okCount = 0
            var lastPath = ""
            picked.forEachIndexed { i, item ->
                try {
                    val body = item.text ?: item.loader?.invoke().orEmpty()
                    if (body.isNotBlank()) {
                        lastPath = AudioExporter.exportToDownloads(
                            context = context,
                            tts = engine,
                            title = item.title.take(40),
                            text = body,
                            rate = speechRate,
                            pitch = speechPitch,
                            onFinishedRestoreListener = { ttsManager.restoreProgressListener() }
                        )
                        okCount++
                    }
                    if (picked.size > 1) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Đã xử lý ${i + 1}/${picked.size}: ${item.title}", Toast.LENGTH_SHORT).show()
                        }
                    }
                } catch (t: Throwable) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Lỗi '${item.title}': ${t.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            withContext(Dispatchers.Main) {
                isExporting = false
                val doneMsg = if (picked.size == 1 && okCount == 1) {
                    "Đã lưu âm thanh: $lastPath"
                } else {
                    "Hoàn tất: đã lưu $okCount/${picked.size} tệp WAV vào Downloads/TamTinh."
                }
                Toast.makeText(context, doneMsg, Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(currentScreen) {
        DiagLogger.logBreadcrumb(currentScreen.name, currentScreen.title)
    }
    BackHandler(enabled = menuExpanded || showSaveDialog || currentScreen != AppScreen.NEWS) {
        when {
            menuExpanded -> menuExpanded = false
            showSaveDialog -> showSaveDialog = false
            currentScreen !in primaryTabs -> currentScreen = lastPrimaryTab
            currentScreen != AppScreen.NEWS -> currentScreen = AppScreen.NEWS
        }
    }

    LaunchedEffect(currentScreen, ttsState, topBarSpeechText, shareTitle) {
        val snapText = when (currentScreen) {
            AppScreen.NEWS -> if (shareTitle.isNotBlank()) "Bài: $shareTitle" else ""
            else -> topBarSpeechText
        }
        DiagLogger.recordUiSnapshot(currentScreen.title, ttsState.name, snapText)
    }

    LaunchedEffect(currentScreen) {
        saveItems = emptyList()
        selectedSaveIdx.clear()
        showSaveDialog = false
        // Theo mô hình YouTube/Spotify: đổi tab không xoá phiên đang phát nền,
        // nhưng luôn xoá văn bản chờ đọc cũ của màn hình trước để nút Nghe trên thanh trên cùng đọc đúng tab đang đứng.
        topBarSpeechText = ""
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (currentScreen in primaryTabs) "Tam Tinh" else currentScreen.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (currentScreen !in primaryTabs) {
                        IconButton(
                            onClick = {
                                clickSound()
                                currentScreen = lastPrimaryTab
                            },
                            modifier = Modifier.semantics { contentDescription = "Quay lại" }
                        ) {
                            Icon(
                                imageVector = AppIcons.ArrowBack,
                                contentDescription = null
                            )
                        }
                    }
                },
                actions = {
                    val saveAudioAllowed = currentScreen == AppScreen.NEWS ||
                        currentScreen == AppScreen.BOOKS ||
                        currentScreen == AppScreen.TEXT ||
                        currentScreen == AppScreen.WEB
                    val listenAllowed =
                        currentScreen == AppScreen.ICHING ||
                        currentScreen == AppScreen.TUVI ||
                        currentScreen == AppScreen.RITUALS
                    if (saveAudioAllowed) {
                        TextButton(
                            onClick = {
                                clickSound()
                                val singleOnlyScreen = currentScreen == AppScreen.NEWS ||
                                    currentScreen == AppScreen.WEB ||
                                    currentScreen == AppScreen.TEXT
                                when {
                                    saveItems.isEmpty() -> {
                                        Toast.makeText(context, "Chưa có nội dung hoặc chương nào để lưu âm thanh.", Toast.LENGTH_SHORT).show()
                                    }
                                    singleOnlyScreen || saveItems.size == 1 -> {
                                        startExport(listOf(saveItems.first()))
                                    }
                                    else -> {
                                        selectedSaveIdx.clear()
                                        showSaveDialog = true
                                    }
                                }
                            },
                            enabled = !isExporting,
                            modifier = Modifier.semantics { contentDescription = "Lưu âm thanh" }
                        ) {
                            Text(if (isExporting) "Đang lưu..." else "Lưu âm thanh")
                        }
                    } else if (currentScreen == AppScreen.COMPASS) {
                        TextButton(
                            onClick = {
                                clickSound()
                                onToggleCompass()
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .semantics {
                                    contentDescription = if (compassRunning) "Tạm dừng la bàn" else "Bật lại la bàn"
                                    stateDescription = if (compassRunning) "Đang bật" else "Đang tắt"
                                }
                        ) {
                            Text(if (compassRunning) "Tắt" else "Bật")
                        }
                    } else if (listenAllowed) {
                        val textToRead = topBarSpeechText.trim()
                        val screenContentId = if (textToRead.isNotEmpty()) "${currentScreen.name}:${textToRead.hashCode()}" else ""
                        val isThisScreenSession = screenContentId.isNotEmpty() && ttsSession.contentId == screenContentId
                        val screenTtsState = if (isThisScreenSession) ttsSession.state else TtsPlaybackState.IDLE
                        val topLabel = when (screenTtsState) {
                            TtsPlaybackState.PLAYING -> "Tạm dừng"
                            TtsPlaybackState.PAUSED -> "Phát"
                            TtsPlaybackState.IDLE -> "Nghe"
                        }
                        val topDesc = when (screenTtsState) {
                            TtsPlaybackState.PLAYING -> "Tạm dừng đọc ${currentScreen.title}"
                            TtsPlaybackState.PAUSED -> "Phát tiếp ${currentScreen.title}"
                            TtsPlaybackState.IDLE -> "Nghe toàn bộ ${currentScreen.title}"
                        }
                        val topStateDesc = when (screenTtsState) {
                            TtsPlaybackState.PLAYING -> "Đang phát"
                            TtsPlaybackState.PAUSED -> "Đang tạm dừng"
                            TtsPlaybackState.IDLE -> "Chưa phát"
                        }
                        TextButton(
                            onClick = {
                                clickSound()
                                when (screenTtsState) {
                                    TtsPlaybackState.PLAYING -> ttsManager.stop()
                                    TtsPlaybackState.PAUSED -> {
                                        if (!ttsManager.resumeOrReplayLast(expectedContentId = screenContentId)) {
                                            if (textToRead.isNotEmpty()) {
                                                ttsManager.speak(
                                                    textToRead,
                                                    rate = speechRate,
                                                    pitch = speechPitch,
                                                    contentId = screenContentId,
                                                    title = currentScreen.title
                                                )
                                            }
                                        }
                                    }
                                    TtsPlaybackState.IDLE -> {
                                        if (textToRead.isNotEmpty()) {
                                            ttsManager.speak(
                                                textToRead,
                                                rate = speechRate,
                                                pitch = speechPitch,
                                                contentId = screenContentId,
                                                title = currentScreen.title
                                            )
                                        } else {
                                            Toast.makeText(context, "Chưa có nội dung để nghe. Hãy tra cứu hoặc gieo quẻ trước.", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .semantics {
                                    contentDescription = topDesc
                                    stateDescription = topStateDesc
                                }
                        ) {
                            Text(topLabel)
                        }
                    }
                    Box {
                        IconButton(
                            onClick = { clickSound(); menuExpanded = true },
                            modifier = Modifier.semantics { contentDescription = "Tùy chọn khác" }
                        ) {
                            Icon(imageVector = AppIcons.MoreVert, contentDescription = null)
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            if (currentScreen == AppScreen.NEWS) {
                                DropdownMenuItem(
                                    text = { Text("Chia sẻ bài báo hiện tại") },
                                    onClick = {
                                        clickSound()
                                        menuExpanded = false
                                        if (shareBody.isBlank()) {
                                            Toast.makeText(context, "Chưa có bài báo nào đang mở để chia sẻ.", Toast.LENGTH_SHORT).show()
                                        } else {
                                            sharePlainText(context, shareTitle.ifBlank { "Tam Tinh" }, shareBody)
                                        }
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Làm mới danh mục báo & truyện") },
                                onClick = {
                                    clickSound()
                                    menuExpanded = false
                                    Toast.makeText(context, "Đang làm mới danh mục...", Toast.LENGTH_SHORT).show()
                                    uiScope.launch(Dispatchers.IO) {
                                        val okNews = newsCatalog.refreshFromRemote("${MainActivity.REMOTE_STATUS_BASE}/papers.json")
                                        val okRules = articleExtractor.refreshRules("${MainActivity.REMOTE_STATUS_BASE}/article_rules.json")
                                        val okLib = storyLibrary.refreshConfig("${MainActivity.REMOTE_STATUS_BASE}/library.json")
                                        val msg = when {
                                            (okNews || okRules) && okLib -> "Đã cập nhật danh mục báo, luật lọc và truyện."
                                            okNews && okRules -> "Đã cập nhật danh mục báo và luật lọc bài."
                                            okNews -> "Đã cập nhật danh mục báo."
                                            okRules -> "Đã cập nhật luật lọc bài báo."
                                            okLib -> "Đã cập nhật danh mục truyện."
                                            else -> "Chưa có cập nhật mới hoặc không kết nối được."
                                        }
                                        withContext(Dispatchers.Main) {
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            )
                            menuItems.forEach { item ->
                                DropdownMenuItem(
                                    text = { Text(item.title) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = AppIcons.forMenu(item),
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        clickSound()
                                        menuExpanded = false
                                        currentScreen = item
                                    }
                                )
                            }
                        }
                    }
                }
            )
        },
        bottomBar = {
            Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                if (currentScreen in primaryTabs) {
                    val hasTransportBar = currentScreen == AppScreen.NEWS || currentScreen == AppScreen.BOOKS
                    if (hasTransportBar) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            val prevDesc = if (currentScreen == AppScreen.BOOKS) "Chương trước" else "Bài báo trước"
                            val nextDesc = if (currentScreen == AppScreen.BOOKS) "Chương sau" else "Bài báo sau"
                            androidx.compose.material3.OutlinedButton(
                                onClick = {
                                    clickSound()
                                    transportStepDir = -1
                                    transportStepSeq++
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .semantics { contentDescription = prevDesc }
                            ) {
                                Text("‹ Trước")
                            }
                            Spacer(modifier = Modifier.padding(horizontal = 6.dp))
                            val activeTitleLabel = ttsSession.title.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                            val transportLabel = if (isTtsPlaying) "Tạm dừng" else "Phát"
                            val transportDesc = when {
                                isTtsPlaying -> "Tạm dừng đọc$activeTitleLabel"
                                isTtsPaused -> "Phát tiếp$activeTitleLabel"
                                else -> "Phát lại bài$activeTitleLabel"
                            }
                            val transportStateDesc = when (ttsState) {
                                TtsPlaybackState.PLAYING -> "Đang phát"
                                TtsPlaybackState.PAUSED -> "Đang tạm dừng"
                                TtsPlaybackState.IDLE -> "Chưa phát"
                            }
                            androidx.compose.material3.ElevatedButton(
                                onClick = {
                                    clickSound()
                                    if (isTtsPlaying) {
                                        ttsManager.stop()
                                    } else {
                                        ttsManager.resumeOrReplayLast(expectedContentId = ttsSession.contentId.ifEmpty { null })
                                    }
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .semantics {
                                        contentDescription = transportDesc
                                        stateDescription = transportStateDesc
                                    }
                            ) {
                                Icon(
                                    imageVector = if (isTtsPlaying) AppIcons.PauseBars else AppIcons.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(transportLabel)
                            }
                            Spacer(modifier = Modifier.padding(horizontal = 6.dp))
                            androidx.compose.material3.OutlinedButton(
                                onClick = {
                                    clickSound()
                                    transportStepDir = 1
                                    transportStepSeq++
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .semantics { contentDescription = nextDesc }
                            ) {
                                Text("Sau ›")
                            }
                        }
                    }
                    NavigationBar {
                        primaryTabs.forEach { tab ->
                            NavigationBarItem(
                                selected = currentScreen == tab,
                                onClick = { clickSound(); currentScreen = tab },
                                icon = {
                                    Icon(
                                        imageVector = AppIcons.forTab(tab, currentScreen == tab),
                                        contentDescription = null
                                    )
                                },
                                label = { Text(tab.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding).imePadding()) {
            when (currentScreen) {
                AppScreen.NEWS -> NewsScreen(
                    newsCatalog, articleExtractor, ttsManager, speechRate, speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    transportStepSeq = transportStepSeq,
                    transportStepDir = transportStepDir,
                    onArticleLoaded = { t, b -> shareTitle = t; shareBody = b },
                    onSaveItemsChanged = { saveItems = it }
                )
                AppScreen.BOOKS -> BooksScreen(
                    wikisourceClient, gutenbergClient, foreignBooksClient, storyLibrary, ttsManager, speechRate, speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    transportStepSeq = transportStepSeq,
                    transportStepDir = transportStepDir,
                    listenedBooksStore = listenedBooksStore,
                    onSaveItemsChanged = { saveItems = it }
                )
                AppScreen.TEXT -> TextScreen(
                    ttsManager, speechRate, speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    content = textDraftContent,
                    onContentChange = { textDraftContent = it },
                    onSaveItemsChanged = { saveItems = it }
                )
                AppScreen.WEB -> WebScreen(
                    articleExtractor, ttsManager, speechRate, speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    sharedUrl = sharedUrl,
                    sharedUrlSeq = sharedUrlSeq,
                    lastHandledShareSeq = lastHandledShareSeq,
                    onMarkShareHandled = { lastHandledShareSeq = it },
                    onSaveItemsChanged = { saveItems = it }
                )
                AppScreen.COMPASS -> CompassScreen(
                    compassStatus, compassAzimuth, compassPosture, compassFieldUt, compassRunning, onToggleCompass,
                    ttsManager, speechRate, speechPitch,
                    compassBiasUt = compassBiasUt,
                    compassInterference = compassInterference,
                    onActiveSpeechTextChanged = { topBarSpeechText = it }
                )
                AppScreen.ICHING -> IChingScreen(
                    ttsManager, speechRate, speechPitch, speakFinishedSeq,
                    onActiveSpeechTextChanged = { topBarSpeechText = it }
                )
                AppScreen.TUVI -> TuViScreen(
                    ttsManager, speechRate, speechPitch, speakFinishedSeq,
                    onActiveSpeechTextChanged = { topBarSpeechText = it }
                )
                AppScreen.RITUALS -> RitualScreen(
                    ttsManager, speechRate, speechPitch, speakFinishedSeq,
                    onActiveSpeechTextChanged = { topBarSpeechText = it }
                )
                AppScreen.SETTINGS -> SettingsScreen(
                    onlineConfig = onlineConfig,
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    onRateChange = onRateChange,
                    speechPitch = speechPitch,
                    onPitchChange = onPitchChange,
                    keepAwake = keepAwake,
                    onKeepAwakeChange = onKeepAwakeChange,
                    listenedBooksStore = listenedBooksStore
                )
                AppScreen.DIAG -> DiagScreen()
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { if (!isExporting) showSaveDialog = false },
            title = { Text("Chọn chương / mục để lưu âm thanh (WAV)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            clickSound()
                            selectedSaveIdx.clear()
                            selectedSaveIdx.addAll(saveItems.indices)
                        }) { Text("Chọn tất cả (${saveItems.size})") }
                        TextButton(onClick = {
                            clickSound()
                            selectedSaveIdx.clear()
                        }) { Text("Bỏ chọn") }
                    }
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                        itemsIndexed(saveItems) { idx, item ->
                            val checked = idx in selectedSaveIdx
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .toggleable(
                                        value = checked,
                                        role = Role.Checkbox,
                                        onValueChange = { nowChecked ->
                                            clickSound()
                                            if (nowChecked) {
                                                if (idx !in selectedSaveIdx) selectedSaveIdx.add(idx)
                                            } else {
                                                selectedSaveIdx.remove(idx)
                                            }
                                        }
                                    )
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = null
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(item.title, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = selectedSaveIdx.isNotEmpty() && !isExporting,
                    onClick = {
                        clickSound()
                        val picked = selectedSaveIdx.sorted().mapNotNull { saveItems.getOrNull(it) }
                        showSaveDialog = false
                        startExport(picked)
                    }
                ) { Text("Lưu ${selectedSaveIdx.size} mục (WAV)") }
            },
            dismissButton = {
                TextButton(onClick = { clickSound(); showSaveDialog = false }) { Text("Đóng") }
            }
        )
    }
}