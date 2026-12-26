package com.docdoc.app

import android.os.Bundle
import android.widget.Toast
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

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
    private lateinit var compassEngine: CompassEngine

    private var compassStatus by mutableStateOf("Chưa bật")
    private var compassAzimuth by mutableIntStateOf(0)
    private var compassPosture by mutableStateOf("flat")
    private var compassFieldUt by mutableDoubleStateOf(-1.0)
    private var compassRunning by mutableStateOf(false)
    private var speakFinishedSeq by mutableIntStateOf(0)

    private var speechRate by mutableFloatStateOf(1.0f)
    private var speechPitch by mutableFloatStateOf(1.0f)
    private var keepAwake by mutableStateOf(false)

    companion object {
        const val REMOTE_STATUS_BASE = "https://raw.githubusercontent.com/linmystory/TamTinhNative/main/trang-thai"
    }

    private fun applyKeepAwake(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DiagLogger.installCrashHandler(this)
        DiagEventTracker.event(this, "app", "Tam Tinh Native v2.0.3 started")

        store = AppStore(this)
        speechRate = store.getFloat("tts_rate", 1.0f).coerceIn(0.5f, 2.0f)
        speechPitch = store.getFloat("tts_pitch", 1.0f).coerceIn(0.5f, 2.0f)
        keepAwake = store.getInt("keep_awake", 0) == 1
        applyKeepAwake(keepAwake)

        cronetClient = CronetHttpClient(this)
        onlineConfig = OnlineTtsConfig(this, store, cronetClient)
        newsCatalog = NewsCatalog(this, store, cronetClient)
        articleExtractor = ArticleExtractor(cronetClient)
        wikisourceClient = WikisourceClient(cronetClient)
        gutenbergClient = GutenbergClient(cronetClient)
        foreignBooksClient = ForeignBooksClient(cronetClient)
        storyLibrary = StoryLibrary(store, cronetClient)
        cronetClient.registerQuicHosts(storyLibrary.quicHints())
        lifecycleScope.launch(Dispatchers.IO) {
            newsCatalog.refreshFromRemote("$REMOTE_STATUS_BASE/papers.json")
            storyLibrary.refreshConfig("$REMOTE_STATUS_BASE/library.json")
        }

        ttsManager = TtsEngineManager(
            context = this,
            onSpeakFinished = { _, _ -> runOnUiThread { speakFinishedSeq++ } }
        )
        ttsManager.init()

        compassEngine = CompassEngine(this) { reading ->
            runOnUiThread {
                compassAzimuth = reading.azimuth
                compassPosture = reading.posture
                compassFieldUt = reading.fieldUt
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
                    ttsManager = ttsManager,
                    compassStatus = compassStatus,
                    compassAzimuth = compassAzimuth,
                    compassPosture = compassPosture,
                    compassFieldUt = compassFieldUt,
                    compassRunning = compassRunning,
                    speakFinishedSeq = speakFinishedSeq,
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
    ttsManager: TtsEngineManager,
    compassStatus: String,
    compassAzimuth: Int,
    compassPosture: String,
    compassFieldUt: Double,
    compassRunning: Boolean,
    speakFinishedSeq: Int,
    speechRate: Float,
    onRateChange: (Float) -> Unit,
    speechPitch: Float,
    onPitchChange: (Float) -> Unit,
    keepAwake: Boolean,
    onKeepAwakeChange: (Boolean) -> Unit,
    onToggleCompass: () -> Unit
) {
    val clickSound = rememberClickSound()
    var currentScreen by remember { mutableStateOf(AppScreen.NEWS) }
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }
    var shareTitle by remember { mutableStateOf("") }
    var shareBody by remember { mutableStateOf("") }
    val uiScope = rememberCoroutineScope()

    val primaryTabs = listOf(AppScreen.NEWS, AppScreen.BOOKS, AppScreen.TEXT, AppScreen.WEB)
    val menuItems = listOf(
        AppScreen.RITUALS,
        AppScreen.TUVI,
        AppScreen.ICHING,
        AppScreen.COMPASS,
        AppScreen.SETTINGS,
        AppScreen.DIAG
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (currentScreen in primaryTabs) "Tam Tinh" else currentScreen.title) },
                actions = {
                    Box {
                        IconButton(onClick = { clickSound(); menuExpanded = true }) {
                            Text("⋮", style = MaterialTheme.typography.titleLarge)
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
                                        val okLib = storyLibrary.refreshConfig("${MainActivity.REMOTE_STATUS_BASE}/library.json")
                                        val msg = when {
                                            okNews && okLib -> "Đã cập nhật danh mục báo và truyện."
                                            okNews -> "Đã cập nhật danh mục báo."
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
            NavigationBar {
                primaryTabs.forEach { tab ->
                    NavigationBarItem(
                        selected = currentScreen == tab,
                        onClick = { clickSound(); currentScreen = tab },
                        icon = { Text(when (tab) {
                            AppScreen.NEWS -> "📰"
                            AppScreen.BOOKS -> "📚"
                            AppScreen.TEXT -> "📝"
                            else -> "🌐"
                        }) },
                        label = { Text(tab.title) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (currentScreen) {
                AppScreen.NEWS -> NewsScreen(newsCatalog, articleExtractor, ttsManager, speechRate, speechPitch) { t, b -> shareTitle = t; shareBody = b }
                AppScreen.BOOKS -> BooksScreen(wikisourceClient, gutenbergClient, foreignBooksClient, storyLibrary, ttsManager, speechRate, speechPitch)
                AppScreen.TEXT -> TextScreen(ttsManager, speechRate, speechPitch)
                AppScreen.WEB -> WebScreen(articleExtractor, ttsManager, speechRate, speechPitch)
                AppScreen.COMPASS -> CompassScreen(
                    compassStatus, compassAzimuth, compassPosture, compassFieldUt, compassRunning, onToggleCompass
                )
                AppScreen.ICHING -> IChingScreen(ttsManager, speechRate, speechPitch)
                AppScreen.TUVI -> TuViScreen()
                AppScreen.RITUALS -> RitualScreen(ttsManager, speechRate, speechPitch, speakFinishedSeq)
                AppScreen.SETTINGS -> SettingsScreen(
                    onlineConfig = onlineConfig,
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    onRateChange = onRateChange,
                    speechPitch = speechPitch,
                    onPitchChange = onPitchChange,
                    keepAwake = keepAwake,
                    onKeepAwakeChange = onKeepAwakeChange
                )
                AppScreen.DIAG -> DiagScreen()
            }
        }
    }
}
