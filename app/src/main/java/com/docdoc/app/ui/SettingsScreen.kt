package com.docdoc.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class SettingsPage {
    MAIN,
    TTS_MENU,
    TTS_OFFLINE,
    TTS_ONLINE
}

private fun formatVoiceDisplayLabel(rawLabel: String, fallbackName: String): String {
    val base = rawLabel.ifBlank { fallbackName }.ifBlank { "Mặc định của bộ đọc" }
    return base
        .replace(Regex("^NOT_SET\\b", RegexOption.IGNORE_CASE), "Mặc định")
        .replace(Regex("\\bNOT_SET\\b", RegexOption.IGNORE_CASE), "Mặc định")
}

@Composable
private fun <T> SettingsDropdownButton(
    label: String,
    selectedText: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit
) {
    SelectorDropdownButton(
        label = label,
        selectedText = selectedText,
        options = options,
        onSelect = onSelect
    )
}

@Composable
private fun SettingsMenuRow(
    title: String,
    subtitle: String,
    badge: String? = null,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .semantics(mergeDescendants = true) {}
            .clickable(role = Role.Button, onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!badge.isNullOrBlank()) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "›",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {}
            )
        }
    }
}

@Composable
private fun SettingsSubPageHeader(
    backLabel: String,
    title: String,
    onBack: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(
            onClick = onBack,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics { contentDescription = "Quay lại $backLabel" }
        ) {
            Text("‹ $backLabel")
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
private fun SpeedPitchCard(
    speechRate: Float,
    onRateChange: (Float) -> Unit,
    speechPitch: Float,
    onPitchChange: (Float) -> Unit
) {
    val rateLevels = listOf(
        0.5f to "0.5x - Rất chậm",
        0.6f to "0.6x - Chậm nhiều",
        0.75f to "0.75x - Chậm",
        0.85f to "0.85x - Hơi chậm",
        1.0f to "1.0x - Bình thường",
        1.15f to "1.15x - Hơi nhanh",
        1.25f to "1.25x - Nhanh",
        1.5f to "1.5x - Khá nhanh",
        1.75f to "1.75x - Rất nhanh",
        2.0f to "2.0x - Nhanh nhất"
    )
    val pitchLevels = listOf(
        0.5f to "0.5 - Trầm nhất",
        0.75f to "0.75 - Trầm",
        1.0f to "1.0 - Bình thường",
        1.25f to "1.25 - Cao",
        1.5f to "1.5 - Khá cao",
        1.75f to "1.75 - Cao hơn",
        2.0f to "2.0 - Cao nhất"
    )
    val activeRateLabel = rateLevels.firstOrNull { it.first == speechRate }?.second
        ?: String.format("%.2gx", speechRate)
    val activePitchLabel = pitchLevels.firstOrNull { it.first == speechPitch }?.second
        ?: String.format("%.2g", speechPitch)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Tốc độ & cao độ giọng nói", fontWeight = FontWeight.SemiBold)
            SettingsDropdownButton(
                label = "Tốc độ đọc",
                selectedText = activeRateLabel,
                options = rateLevels,
                onSelect = { onRateChange(it) }
            )
            SettingsDropdownButton(
                label = "Cao độ giọng nói",
                selectedText = activePitchLabel,
                options = pitchLevels,
                onSelect = { onPitchChange(it) }
            )
        }
    }
}

@Composable
fun SettingsScreen(
    onlineConfig: OnlineTtsConfig,
    ttsManager: TtsEngineManager,
    speechRate: Float,
    onRateChange: (Float) -> Unit,
    speechPitch: Float,
    onPitchChange: (Float) -> Unit,
    keepAwake: Boolean,
    onKeepAwakeChange: (Boolean) -> Unit,
    listenedBooksStore: ListenedBooksStore? = null
) {
    val scope = rememberCoroutineScope()
    val clickSound = rememberClickSound()
    var currentPage by remember { mutableStateOf(SettingsPage.MAIN) }

    // 1. Trạng thái Bộ đọc (TTS engine) & Giọng nói (voice) TRÊN THIẾT BỊ
    var engines by remember { mutableStateOf(ttsManager.listEngines()) }
    var selectedEnginePkg by remember { mutableStateOf(ttsManager.currentEngine) }
    var voices by remember { mutableStateOf(ttsManager.listVoices(vietnameseFirst = true)) }
    var selectedVoiceName by remember { mutableStateOf(ttsManager.currentVoiceName) }
    var deviceTtsNote by remember { mutableStateOf("") }

    // 2. Trạng thái Giọng đọc ONLINE (tùy chọn)
    var provider by remember { mutableStateOf(onlineConfig.getProvider().ifBlank { "google" }) }
    var apiKey by remember(provider) { mutableStateOf(onlineConfig.getApiKey(provider)) }
    var region by remember { mutableStateOf(onlineConfig.getAzureRegion()) }
    var activeMode by remember { mutableStateOf(onlineConfig.getActiveMode()) }
    var onlineVoices by remember { mutableStateOf<List<OnlineVoiceOption>>(emptyList()) }
    var selectedOnlineVoiceId by remember(provider) { mutableStateOf(onlineConfig.getVoice(provider)) }
    val settingsCtx = LocalContext.current
    val settingsStore = remember(settingsCtx) { AppStore(settingsCtx) }
    var ocrSafeCleanup by remember {
        mutableStateOf(settingsStore.getInt(VietnameseOcrCleaner.PREF_KEY_ENABLED, 1) == 1)
    }
    var status by remember { mutableStateOf("Khóa API được mã hóa AES-256-GCM bằng Android Keystore.") }
    var usage by remember { mutableStateOf(onlineConfig.getUsageChars()) }
    var cacheStats by remember { mutableStateOf(OnlineTts.cacheInfo()) }

    LaunchedEffect(selectedEnginePkg) {
        delay(450)
        engines = ttsManager.listEngines(logDiagnostics = true)
        voices = ttsManager.listVoices(vietnameseFirst = true)
        if (selectedVoiceName.isBlank() || voices.none { it.name == selectedVoiceName }) {
            selectedVoiceName = ttsManager.currentVoiceName.ifBlank {
                voices.firstOrNull { it.isVietnamese }?.name
                    ?: voices.firstOrNull()?.name.orEmpty()
            }
        }
    }

    BackHandler(enabled = currentPage != SettingsPage.MAIN) {
        clickSound()
        currentPage = when (currentPage) {
            SettingsPage.TTS_MENU -> SettingsPage.MAIN
            SettingsPage.TTS_OFFLINE, SettingsPage.TTS_ONLINE -> SettingsPage.TTS_MENU
            SettingsPage.MAIN -> SettingsPage.MAIN
        }
    }

    val activeEngineLabel = engines.firstOrNull { it.name == selectedEnginePkg }?.label
        ?: selectedEnginePkg.ifBlank { "Mặc định hệ thống" }
    val activeVoiceObj = voices.firstOrNull { it.name == selectedVoiceName }
    val activeVoiceLabel = formatVoiceDisplayLabel(
        rawLabel = activeVoiceObj?.label.orEmpty(),
        fallbackName = selectedVoiceName
    )
    val providerLabel = if (provider == "azure") "Azure Speech" else "Google Cloud"
    val ttsMainSummary = if (activeMode == "online" && selectedOnlineVoiceId.isNotBlank()) {
        "Đang dùng: Online ($providerLabel)"
    } else {
        "Đang dùng: Trên thiết bị ($activeEngineLabel)"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when (currentPage) {
            SettingsPage.MAIN -> {
                // Dòng menu riêng cho Công cụ TTS
                SettingsMenuRow(
                    title = "Công cụ TTS",
                    subtitle = ttsMainSummary,
                    onClick = {
                        clickSound()
                        currentPage = SettingsPage.TTS_MENU
                    }
                )

                // Giữ màn hình luôn sáng
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            clickSound()
                            onKeepAwakeChange(!keepAwake)
                        },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Giữ màn hình luôn sáng",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Tắt thì màn hình tự tắt như bình thường",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = keepAwake,
                            onCheckedChange = {
                                clickSound()
                                onKeepAwakeChange(it)
                            }
                        )
                    }
                }

                // Lọc lỗi OCR bảo thủ (giữ nguyên sách cổ & Hán-Việt)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            clickSound()
                            val next = !ocrSafeCleanup
                            ocrSafeCleanup = next
                            settingsStore.putInt(VietnameseOcrCleaner.PREF_KEY_ENABLED, if (next) 1 else 0)
                        },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Lọc lỗi OCR bảo thủ",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Chỉ sửa lỗi kỹ thuật chắc chắn, giữ nguyên từ cổ và Hán-Việt",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = ocrSafeCleanup,
                            onCheckedChange = { next ->
                                clickSound()
                                ocrSafeCleanup = next
                                settingsStore.putInt(VietnameseOcrCleaner.PREF_KEY_ENABLED, if (next) 1 else 0)
                            }
                        )
                    }
                }

                // Sách & truyện đã nghe
                if (listenedBooksStore != null) {
                    var listenedBooks by remember { mutableStateOf(listenedBooksStore.list()) }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "Sách & truyện đã nghe (${listenedBooks.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (listenedBooks.isEmpty()) {
                                Text(
                                    "Chưa có sách hoặc truyện nào. Báo, văn bản và trang web không được lưu.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                listenedBooks.forEach { bk ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                bk.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Text(
                                                "${bk.sourceLabel} · ${bk.lastChapterTitle} (${bk.lastChapterIndex + 1}/${bk.totalChapters}) · đã nghe ${bk.heardChapters.size} chương",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        OutlinedButton(onClick = {
                                            clickSound()
                                            listenedBooksStore.remove(bk.key)
                                            listenedBooks = listenedBooksStore.list()
                                        }) {
                                            Text("Xóa")
                                        }
                                    }
                                }
                                ClickOutlinedButton(text = "Xóa tất cả sách đã nghe", onClick = {
                                    listenedBooksStore.clearAll()
                                    listenedBooks = emptyList()
                                })
                            }
                        }
                    }
                }

                // Giới thiệu ứng dụng
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            "Giới thiệu ứng dụng",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "Tam Tinh",
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            "Đọc báo, sách truyện & xem lịch pháp",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        val appContext = LocalContext.current
                        val verName = remember(appContext) {
                            try {
                                appContext.packageManager
                                    .getPackageInfo(appContext.packageName, 0)
                                    .versionName.orEmpty()
                            } catch (_: Throwable) {
                                "?"
                            }
                        }
                        Text(
                            "Phiên bản $verName · Yêu cầu Android 15 trở lên",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Ứng dụng đọc báo, sách/truyện, văn bản và trang web bằng giọng nói (hỗ trợ cả bộ đọc trên thiết bị lẫn giọng online, lưu file âm thanh theo từng chương, nhận dạng chữ PDF scan, La bàn nói, Gieo quẻ Kinh Dịch, Tử Vi & Xem tuổi, Văn khấn và Nhật ký chẩn đoán).",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "Phát triển bởi: LinMy",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }

            SettingsPage.TTS_MENU -> {
                SettingsSubPageHeader(
                    backLabel = "Cài đặt",
                    title = "Công cụ TTS",
                    onBack = {
                        clickSound()
                        currentPage = SettingsPage.MAIN
                    }
                )
                SettingsMenuRow(
                    title = "Công cụ TTS trên thiết bị",
                    subtitle = "$activeEngineLabel · ${voices.size} giọng khả dụng",
                    badge = if (activeMode != "online") "Đang dùng" else null,
                    onClick = {
                        clickSound()
                        onlineConfig.setActiveMode("offline")
                        activeMode = "offline"
                        currentPage = SettingsPage.TTS_OFFLINE
                    }
                )
                SettingsMenuRow(
                    title = "Công cụ TTS online",
                    subtitle = if (selectedOnlineVoiceId.isNotBlank()) {
                        "$providerLabel · $selectedOnlineVoiceId"
                    } else {
                        "Google Cloud hoặc Azure Speech qua khóa API riêng"
                    },
                    badge = if (activeMode == "online" && selectedOnlineVoiceId.isNotBlank()) "Đang dùng" else null,
                    onClick = {
                        clickSound()
                        if (selectedOnlineVoiceId.isNotBlank()) {
                            onlineConfig.setActiveMode("online")
                            activeMode = "online"
                        }
                        currentPage = SettingsPage.TTS_ONLINE
                    }
                )
            }

            SettingsPage.TTS_OFFLINE -> {
                SettingsSubPageHeader(
                    backLabel = "Công cụ TTS",
                    title = "Công cụ TTS trên thiết bị",
                    onBack = {
                        clickSound()
                        currentPage = SettingsPage.TTS_MENU
                    }
                )

                // Danh sách bộ đọc trên thiết bị
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Bộ đọc trên thiết bị",
                            fontWeight = FontWeight.SemiBold
                        )
                        if (engines.isEmpty()) {
                            Text(
                                "Đang khởi tạo hoặc không lấy được danh sách bộ đọc.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            SettingsDropdownButton(
                                label = "Bộ đọc",
                                selectedText = activeEngineLabel,
                                options = engines.map { it.name to "${it.label} (${it.name})" },
                                onSelect = { pkg ->
                                    onlineConfig.setActiveMode("offline")
                                    activeMode = "offline"
                                    selectedEnginePkg = pkg
                                    selectedVoiceName = ""
                                    deviceTtsNote = "Đang chuyển bộ đọc..."
                                    ttsManager.switchEngine(pkg)
                                    scope.launch {
                                        delay(700)
                                        voices = ttsManager.listVoices(vietnameseFirst = true)
                                        selectedVoiceName = ttsManager.currentVoiceName
                                        deviceTtsNote = "Đã chuyển bộ đọc."
                                    }
                                }
                            )
                        }
                    }
                }

                // Danh sách giọng nói trong bộ đọc
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Giọng nói trong bộ đọc",
                            fontWeight = FontWeight.SemiBold
                        )
                        if (voices.isEmpty()) {
                            Text(
                                "Chưa nạp được danh sách giọng nói cho bộ đọc này.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            SettingsDropdownButton(
                                label = "Giọng nói",
                                selectedText = activeVoiceLabel,
                                options = voices.map {
                                    it.name to formatVoiceDisplayLabel(it.label, it.name)
                                },
                                onSelect = { vName ->
                                    onlineConfig.setActiveMode("offline")
                                    activeMode = "offline"
                                    val ok = ttsManager.setVoiceByName(vName)
                                    selectedVoiceName = vName
                                    val cleanName = formatVoiceDisplayLabel(
                                        rawLabel = voices.firstOrNull { it.name == vName }?.label.orEmpty(),
                                        fallbackName = vName
                                    )
                                    deviceTtsNote = if (ok) {
                                        "Đã chọn giọng: $cleanName"
                                    } else {
                                        "Không đổi được giọng này trên máy."
                                    }
                                }
                            )
                        }
                        ClickOutlinedButton(text = "Nghe thử giọng", onClick = {
                            ttsManager.speak(
                                "Xin chào, đây là giọng đọc thử của ứng dụng Tam Tinh.",
                                rate = speechRate,
                                pitch = speechPitch
                            )
                        })
                        if (deviceTtsNote.isNotBlank()) {
                            Text(deviceTtsNote, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                SpeedPitchCard(
                    speechRate = speechRate,
                    onRateChange = onRateChange,
                    speechPitch = speechPitch,
                    onPitchChange = onPitchChange
                )
            }

            SettingsPage.TTS_ONLINE -> {
                SettingsSubPageHeader(
                    backLabel = "Công cụ TTS",
                    title = "Công cụ TTS online",
                    onBack = {
                        clickSound()
                        currentPage = SettingsPage.TTS_MENU
                    }
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Cấu hình API riêng", fontWeight = FontWeight.SemiBold)
                        val providerOptions = listOf(
                            "google" to "Google Cloud",
                            "azure" to "Azure Speech"
                        )
                        val activeProviderLabel = providerOptions
                            .firstOrNull { it.first == provider }?.second ?: "Google Cloud"
                        SettingsDropdownButton(
                            label = "Nhà cung cấp",
                            selectedText = activeProviderLabel,
                            options = providerOptions,
                            onSelect = { id ->
                                provider = id
                                onlineVoices = emptyList()
                            }
                        )
                        Text(
                            text = if (activeMode == "online" && selectedOnlineVoiceId.isNotBlank()) {
                                "Chế độ đang dùng: Online ($providerLabel · $selectedOnlineVoiceId · ${onlineConfig.getLang(provider)})"
                            } else {
                                "Chọn giọng Online bên dưới để bật chế độ Online (tự dự phòng offline khi mất mạng)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            label = { Text("Khóa API ($providerLabel)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation()
                        )
                        if (provider == "azure") {
                            OutlinedTextField(
                                value = region,
                                onValueChange = { region = it },
                                label = { Text("Vùng Azure (vd: southeastasia)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ClickButton(text = "Lưu cấu hình", onClick = {
                                try {
                                    onlineConfig.setProvider(provider)
                                    onlineConfig.setApiKey(provider, apiKey)
                                    if (provider == "azure") onlineConfig.setAzureRegion(region)
                                    status = "Đã lưu mã hóa bằng Android Keystore."
                                } catch (t: Throwable) {
                                    status = "Lỗi lưu khóa: ${t.message}"
                                }
                            })
                            ClickOutlinedButton(text = "Tải giọng (VI / US / UK)", onClick = {
                                status = "Đang tải giọng Tiếng Việt, Anh–Mỹ và Anh–Anh..."
                                scope.launch {
                                    try {
                                        if (apiKey.isNotBlank()) {
                                            onlineConfig.setProvider(provider)
                                            onlineConfig.setApiKey(provider, apiKey)
                                            if (provider == "azure") onlineConfig.setAzureRegion(region)
                                        }
                                        val list = onlineConfig.fetchVoices(provider)
                                        onlineVoices = list
                                        if (selectedOnlineVoiceId.isBlank() && list.isNotEmpty()) {
                                            val first = list.first()
                                            selectedOnlineVoiceId = first.id
                                            onlineConfig.setVoice(provider, first.id)
                                            onlineConfig.setLang(provider, first.lang)
                                        }
                                        status = "Đã tải ${list.size} giọng (Tiếng Việt, Anh–Mỹ, Anh–Anh)."
                                        usage = onlineConfig.getUsageChars()
                                    } catch (t: Throwable) {
                                        status = "Lỗi: ${t.message}"
                                    }
                                }
                            })
                        }
                        if (onlineVoices.isNotEmpty()) {
                            val activeLabel = onlineVoices
                                .firstOrNull { it.id == selectedOnlineVoiceId }?.label
                                ?: selectedOnlineVoiceId.ifBlank { onlineVoices.first().label }
                            SettingsDropdownButton(
                                label = "Giọng Online",
                                selectedText = activeLabel,
                                options = onlineVoices.map { it.id to it.label },
                                onSelect = { id ->
                                    val picked = onlineVoices.firstOrNull { it.id == id }
                                    selectedOnlineVoiceId = id
                                    onlineConfig.setProvider(provider)
                                    onlineConfig.setVoice(provider, id)
                                    if (picked != null) onlineConfig.setLang(provider, picked.lang)
                                    onlineConfig.setActiveMode("online")
                                    activeMode = "online"
                                    status = "Đã bật giọng Online: ${picked?.label ?: id} (tự dự phòng offline khi mất mạng)."
                                }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ClickOutlinedButton(text = "Nghe thử Online", onClick = {
                                val cfg = onlineConfig.buildConfig(ignoreMode = true)
                                if (cfg == null) {
                                    status = "Hãy nhập khóa API, tải và chọn một giọng trước khi nghe thử."
                                } else {
                                    val sample = if (cfg.lang.startsWith("en")) {
                                        "Hello, this is a voice test from the Tam Tinh app."
                                    } else {
                                        "Xin chào, đây là giọng đọc thử online của ứng dụng Tam Tinh."
                                    }
                                    status = "Đang đọc thử (${cfg.voice})..."
                                    ttsManager.speakOnlineTest(
                                        cfg,
                                        sample,
                                        rate = speechRate,
                                        pitch = speechPitch
                                    )
                                    scope.launch {
                                        delay(1800)
                                        usage = onlineConfig.getUsageChars()
                                        cacheStats = OnlineTts.cacheInfo()
                                    }
                                }
                            })
                            ClickOutlinedButton(text = "Xóa cache", onClick = {
                                OnlineTts.cacheClear()
                                cacheStats = OnlineTts.cacheInfo()
                                status = "Đã xóa toàn bộ bộ nhớ đệm âm thanh Online."
                            })
                        }
                        val cacheMbUsed = "%.1f".format(cacheStats.first / (1024.0 * 1024.0))
                        Text(
                            "Ký tự tháng này: $usage · Cache: ${cacheMbUsed} MB (${cacheStats.second} tệp)",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(status, style = MaterialTheme.typography.bodySmall)
                    }
                }

                SpeedPitchCard(
                    speechRate = speechRate,
                    onRateChange = onRateChange,
                    speechPitch = speechPitch,
                    onPitchChange = onPitchChange
                )
            }
        }
    }
}
