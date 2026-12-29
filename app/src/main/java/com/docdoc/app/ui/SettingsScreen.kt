package com.docdoc.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

@OptIn(ExperimentalLayoutApi::class)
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
    var status by remember { mutableStateOf("Khóa API được mã hóa AES-256-GCM bằng Android Keystore.") }
    var usage by remember { mutableStateOf(onlineConfig.getUsageChars()) }
    var cacheStats by remember { mutableStateOf(OnlineTts.cacheInfo()) }

    LaunchedEffect(selectedEnginePkg) {
        // Đợi nhẹ để engine mới khởi tạo xong rồi nạp lại danh sách giọng nói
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

    val displayedVoices = voices
    var ttsSectionTab by remember { mutableIntStateOf(if (onlineConfig.getActiveMode() == "online") 1 else 0) } // 0 = Offline, 1 = Online
    val activeEngineLabel = engines.firstOrNull { it.name == selectedEnginePkg }?.label
        ?: selectedEnginePkg.ifBlank { "Mặc định hệ thống" }
    val activeVoiceLabel = displayedVoices.firstOrNull { it.name == selectedVoiceName }?.label
        ?: selectedVoiceName.ifBlank { "Mặc định của bộ đọc" }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val ttsModeOptions = listOf(
            0 to "Công cụ TTS offline (trên thiết bị)",
            1 to "Công cụ TTS online"
        )
        val activeTtsModeLabel = ttsModeOptions.firstOrNull { it.first == ttsSectionTab }?.second
            ?: ttsModeOptions.first().second
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Công cụ TTS", fontWeight = FontWeight.SemiBold)
                SettingsDropdownButton(
                    label = "Chọn công cụ đọc",
                    selectedText = activeTtsModeLabel,
                    options = ttsModeOptions,
                    onSelect = { idx ->
                        ttsSectionTab = idx
                        if (idx == 0) {
                            onlineConfig.setActiveMode("offline")
                            activeMode = "offline"
                        } else if (selectedOnlineVoiceId.isNotBlank()) {
                            onlineConfig.setActiveMode("online")
                            activeMode = "online"
                        }
                    }
                )
            }
        }

        if (ttsSectionTab == 0) {
        // BỘ ĐỌC (TTS ENGINE) TRÊN THIẾT BỊ
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Bộ đọc trên thiết bị (${engines.size})", fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = {
                        clickSound()
                        engines = ttsManager.listEngines(logDiagnostics = true)
                        voices = ttsManager.listVoices(vietnameseFirst = true)
                        deviceTtsNote = "Đã quét lại: tìm thấy ${engines.size} bộ đọc trên thiết bị."
                    }) {
                        Text("Quét lại")
                    }
                }
                if (engines.isEmpty()) {
                    Text("Đang khởi tạo hoặc không lấy được danh sách bộ đọc.", style = MaterialTheme.typography.bodySmall)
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
                            deviceTtsNote = "Đã chuyển sang giọng trên máy (tự tắt Online, khóa API vẫn giữ nguyên). Đang nạp $pkg..."
                            ttsManager.switchEngine(pkg)
                            scope.launch {
                                delay(700)
                                voices = ttsManager.listVoices(vietnameseFirst = true)
                                selectedVoiceName = ttsManager.currentVoiceName
                                deviceTtsNote = "Đã chuyển bộ đọc (${voices.size} giọng khả dụng)."
                            }
                        }
                    )
                }
            }
        }

        // PHẦN B: CHỌN GIỌNG NÓI BÊN TRONG BỘ ĐỌC ĐANG CHỌN
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Giọng nói trong bộ đọc (${displayedVoices.size})", fontWeight = FontWeight.SemiBold)
                if (displayedVoices.isEmpty()) {
                    Text("Chưa nạp được danh sách giọng nói cho bộ đọc này.", style = MaterialTheme.typography.bodySmall)
                } else {
                    SettingsDropdownButton(
                        label = "Giọng nói",
                        selectedText = activeVoiceLabel,
                        options = displayedVoices.map { it.name to it.label },
                        onSelect = { vName ->
                            onlineConfig.setActiveMode("offline")
                            activeMode = "offline"
                            val ok = ttsManager.setVoiceByName(vName)
                            selectedVoiceName = vName
                            deviceTtsNote = if (ok) "Đã chọn giọng trên máy (đã tắt Online): $vName" else "Không đổi được giọng này trên máy."
                        }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClickOutlinedButton(text = "Nghe thử giọng", onClick = {
                        ttsManager.speak(
                            "Xin chào, đây là giọng đọc thử của ứng dụng Tam Tinh.",
                            rate = speechRate,
                            pitch = speechPitch
                        )
                    })
                    ClickOutlinedButton(text = "Làm mới", onClick = {
                        engines = ttsManager.listEngines()
                        voices = ttsManager.listVoices(vietnameseFirst = true)
                        deviceTtsNote = "Đã làm mới: ${engines.size} bộ đọc, ${voices.size} giọng."
                    })
                }
                if (deviceTtsNote.isNotBlank()) {
                    Text(deviceTtsNote, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        }

        val activeRateLabel = rateLevels.firstOrNull { it.first == speechRate }?.second
            ?: String.format("%.2gx", speechRate)
        val activePitchLabel = pitchLevels.firstOrNull { it.first == speechPitch }?.second
            ?: String.format("%.2g", speechPitch)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

        // GIỌNG ĐỌC ONLINE (TÙY CHỌN — TÁCH RIÊNG VỚI BỘ ĐỌC TRÊN THIẾT BỊ)
        if (ttsSectionTab == 1) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Giọng đọc Online (API riêng)", fontWeight = FontWeight.SemiBold)
                val providerOptions = listOf("google" to "Google Cloud", "azure" to "Azure Speech")
                val activeProviderLabel = providerOptions.firstOrNull { it.first == provider }?.second ?: "Google Cloud"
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
                        "Chế độ đang dùng: Online ($provider · $selectedOnlineVoiceId · ${onlineConfig.getLang(provider)})"
                    } else {
                        "Chế độ đang dùng: Bộ đọc trên thiết bị (chọn giọng Online bên dưới để tự bật Online)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("Khóa API ($provider)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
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
                    val activeLabel = onlineVoices.firstOrNull { it.id == selectedOnlineVoiceId }?.label
                        ?: selectedOnlineVoiceId.ifBlank { onlineVoices.first().label }
                    SettingsDropdownButton(
                        label = "Giọng Online (${onlineVoices.size})",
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
                            ttsManager.speakOnlineTest(cfg, sample, rate = speechRate, pitch = speechPitch)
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

        }

        // GIỮ MÀN HÌNH LUÔN SÁNG (đặt ngay bên dưới phần Công cụ TTS)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    clickSound()
                    onKeepAwakeChange(!keepAwake)
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Giữ màn hình luôn sáng — tắt thì màn hình tự tắt như bình thường",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                )
                Switch(
                    checked = keepAwake,
                    onCheckedChange = {
                        clickSound()
                        onKeepAwakeChange(it)
                    }
                )
            }
        }

        // PHẦN D: SÁCH & TRUYỆN ĐÃ NGHE (chỉ lưu sách & truyện; Báo, Văn bản, Trang web không lưu)
        if (listenedBooksStore != null) {
            var listenedBooks by remember { mutableStateOf(listenedBooksStore.list()) }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Sách & truyện đã nghe (${listenedBooks.size})", fontWeight = FontWeight.SemiBold)
                    if (listenedBooks.isEmpty()) {
                        Text(
                            "Chưa có sách hoặc truyện nào. Báo, văn bản và trang web không được lưu.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        listenedBooks.forEach { bk ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(bk.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        "${bk.sourceLabel} · ${bk.lastChapterTitle} (${bk.lastChapterIndex + 1}/${bk.totalChapters}) · đã nghe ${bk.heardChapters.size} chương",
                                        style = MaterialTheme.typography.bodySmall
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

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Giới thiệu ứng dụng", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text("Tam Tinh", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                Text("Đọc báo, sách truyện & xem lịch pháp", style = MaterialTheme.typography.bodyMedium)
                val appContext = LocalContext.current
                val verName = remember(appContext) {
                    try { appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName.orEmpty() } catch (_: Throwable) { "?" }
                }
                Text("Phiên bản $verName · Yêu cầu Android 15 trở lên", style = MaterialTheme.typography.bodySmall)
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
}
