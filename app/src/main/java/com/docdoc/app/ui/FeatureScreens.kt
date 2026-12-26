package com.docdoc.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import java.io.File
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.util.Calendar

@Composable
fun NewsScreen(
    newsCatalog: NewsCatalog,
    articleExtractor: ArticleExtractor,
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float = 1.0f,
    onArticleLoaded: (String, String) -> Unit = { _, _ -> }
) {
    val scope = rememberCoroutineScope()
    val clickSound = rememberClickSound()
    val papers = remember { newsCatalog.papers }
    var selectedPaper by remember { mutableIntStateOf(-1) }
    var selectedCat by remember { mutableIntStateOf(1) }
    var items by remember { mutableStateOf<List<NewsItem>>(emptyList()) }
    var status by remember { mutableStateOf("Sẵn sàng (${papers.size} báo)") }
    var readingTitle by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = selectedPaper == -1,
                onClick = { clickSound(); selectedPaper = -1 },
                label = { Text("Tất cả báo") }
            )
            papers.forEachIndexed { idx, p ->
                FilterChip(
                    selected = selectedPaper == idx,
                    onClick = { clickSound(); selectedPaper = idx },
                    label = { Text(p.name) }
                )
            }
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            newsCatalog.availableCategories(selectedPaper).forEach { catIdx ->
                val label = newsCatalog.categoryNames().getOrNull(catIdx) ?: "Mục $catIdx"
                FilterChip(
                    selected = selectedCat == catIdx,
                    onClick = { clickSound(); selectedCat = catIdx },
                    label = { Text(label) }
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ClickButton(text = "Tải tin", onClick = {
                status = "Đang tải RSS..."
                scope.launch {
                    val res = newsCatalog.fetchCategory(selectedPaper, selectedCat)
                    items = res
                    status = if (res.isEmpty()) "Không có tin mới hoặc lỗi mạng." else "Đã tải ${res.size} bài."
                }
            })
            ClickOutlinedButton(text = "Dừng đọc", onClick = {
                ttsManager.stop()
                readingTitle = ""
                onArticleLoaded("", "")
            })
        }

        Text(
            text = if (readingTitle.isNotBlank()) "Đang đọc: $readingTitle" else status,
            style = MaterialTheme.typography.bodySmall
        )

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items) { article ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            clickSound()
                            readingTitle = "Đang tải bài..."
                            scope.launch {
                                try {
                                    val ex = articleExtractor.fetchAndExtract(article.link, article.title)
                                    readingTitle = ex.title
                                    onArticleLoaded(ex.title, "${ex.title}\n${ex.url}")
                                    ttsManager.speak("${ex.title}. ${ex.text}", rate = speechRate, pitch = speechPitch)
                                } catch (t: Throwable) {
                                    readingTitle = ""
                                    status = "Lỗi tải bài: ${t.message}"
                                }
                            }
                        }
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(article.title, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${article.source} · ${article.pubDate}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (article.summary.isNotBlank()) {
                            Text(article.summary, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BooksScreen(
    wikisourceClient: WikisourceClient,
    gutenbergClient: GutenbergClient,
    foreignBooksClient: ForeignBooksClient,
    storyLibrary: StoryLibrary,
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float = 1.0f
) {
    val scope = rememberCoroutineScope()
    val clickSound = rememberClickSound()
    val sources = remember {
        listOf(
            "ws" to "Wikisource",
            "gb" to "Gutenberg",
            "tf" to "Truyện Full",
            "mtc" to "Mê Truyện Chữ",
            "ttv" to "Tàng Thư Viện",
            "mth" to "MeTruyenHot",
            "ol" to "Open Library",
            "ia" to "Internet Archive",
            "fb" to "Feedbooks",
            "ao3" to "AO3",
            "rr" to "Royal Road"
        )
    }
    var selectedSource by remember { mutableStateOf("ws") }
    var query by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Chọn nguồn và nhập từ khóa tìm kiếm.") }
    var results by remember { mutableStateOf<List<Triple<String, String, String>>>(emptyList()) } // title, sub, targetUrl
    var chapters by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) } // chapterTitle, chapterUrl
    var viewingChapters by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            sources.forEach { (id, label) ->
                FilterChip(
                    selected = selectedSource == id,
                    onClick = {
                        clickSound()
                        selectedSource = id
                        results = emptyList()
                        chapters = emptyList()
                        viewingChapters = false
                    },
                    label = { Text(label) }
                )
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Từ khóa tìm sách / truyện") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ClickButton(text = "Tìm kiếm", onClick = {
                val q = query.trim()
                if (q.isEmpty()) return@ClickButton
                viewingChapters = false
                chapters = emptyList()
                status = "Đang tìm..."
                scope.launch {
                    try {
                        when (selectedSource) {
                            "ws" -> {
                                val list = wikisourceClient.search(q)
                                results = list.map { Triple(it.title, it.snippet, it.title) }
                                status = "Tìm thấy ${list.size} mục trên Wikisource."
                            }
                            "gb" -> {
                                val (list, fallback) = gutenbergClient.search(q)
                                results = list.map { Triple(it.title, "${it.authors} (${it.lang})", it.epubUrl) }
                                status = "Tìm thấy ${list.size} sách Gutenberg" + if (fallback) " (OPDS)." else "."
                            }
                            "tf", "mtc", "ttv", "mth" -> {
                                val list = storyLibrary.search(selectedSource, q)
                                results = list.map { Triple(it.title, selectedSource.uppercase(), it.url) }
                                status = "Tìm thấy ${list.size} truyện."
                            }
                            else -> {
                                val list = foreignBooksClient.search(selectedSource, q)
                                results = list.map { Triple(it.title, it.subtitle, it.url) }
                                status = "Tìm thấy ${list.size} sách/truyện."
                            }
                        }
                    } catch (t: Throwable) {
                        status = "Lỗi: ${t.message}"
                    }
                }
            })
            if (viewingChapters) {
                ClickOutlinedButton(text = "Quay lại", onClick = { viewingChapters = false })
            }
            ClickOutlinedButton(text = "Dừng đọc", onClick = { ttsManager.stop() })
        }

        Text(status, style = MaterialTheme.typography.bodySmall)

        if (viewingChapters) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(chapters) { (cTitle, cUrl) ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                clickSound()
                                status = "Đang tải $cTitle..."
                                scope.launch {
                                    try {
                                        val txt = when (selectedSource) {
                                            "ws" -> wikisourceClient.chapterText(cUrl)
                                            "rr" -> foreignBooksClient.fetchChapterText(cUrl)
                                            else -> storyLibrary.fetchChapterText(cUrl)
                                        }
                                        status = "Đang đọc: $cTitle"
                                        ttsManager.speak(txt, rate = speechRate, pitch = speechPitch)
                                    } catch (t: Throwable) {
                                        status = "Lỗi đọc chương: ${t.message}"
                                    }
                                }
                            }
                    ) {
                        Text(cTitle, modifier = Modifier.padding(12.dp), fontWeight = FontWeight.Medium)
                    }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(results) { (title, sub, target) ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                clickSound()
                                scope.launch {
                                    try {
                                        when (selectedSource) {
                                            "ws" -> {
                                                status = "Đang tải mục lục $title..."
                                                val list = wikisourceClient.chapters(target)
                                                if (list.size <= 1) {
                                                    val txt = wikisourceClient.chapterText(target)
                                                    status = "Đang đọc: $title"
                                                    ttsManager.speak(txt, rate = speechRate, pitch = speechPitch)
                                                } else {
                                                    chapters = list.map { it to it }
                                                    viewingChapters = true
                                                    status = "${list.size} chương."
                                                }
                                            }
                                            "tf", "mtc", "ttv", "mth" -> {
                                                status = "Đang tải mục lục $title..."
                                                val list = storyLibrary.fetchChapters(target)
                                                chapters = list.map { it.title to it.url }
                                                viewingChapters = true
                                                status = "${list.size} chương."
                                            }
                                            "rr" -> {
                                                status = "Đang tải mục lục $title..."
                                                val list = foreignBooksClient.fetchRoyalRoadChapters(target)
                                                chapters = list
                                                viewingChapters = true
                                                status = "${list.size} chương."
                                            }
                                            else -> {
                                                status = "Đường dẫn ePub: $target"
                                            }
                                        }
                                    } catch (t: Throwable) {
                                        status = "Lỗi: ${t.message}"
                                    }
                                }
                            }
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(title, fontWeight = FontWeight.SemiBold)
                            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TextScreen(
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var content by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Dán văn bản hoặc mở tệp TXT/DOCX/ePub/PDF scan để đọc.") }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        status = "Đang đọc tệp..."
        scope.launch {
            try {
                val mime = context.contentResolver.getType(uri).orEmpty()
                val text = when {
                    mime.contains("pdf") -> {
                        val parts = DocumentReader.readPdfWithOcr(context, uri) { msg -> status = msg }
                        parts.joinToString("\n\n") { it.text }
                    }
                    mime.contains("epub") || mime.contains("wordprocessingml") -> {
                        val ext = if (mime.contains("epub")) "epub" else "docx"
                        val tmp = File(context.cacheDir, "picked_doc.$ext")
                        context.contentResolver.openInputStream(uri)?.use { inp ->
                            tmp.outputStream().use { out -> inp.copyTo(out) }
                        }
                        val parts = if (ext == "epub") DocumentReader.readEpub(tmp) else DocumentReader.readDocx(tmp)
                        try { tmp.delete() } catch (_: Throwable) {}
                        parts.joinToString("\n\n") { "${it.title}\n${it.text}" }
                    }
                    else -> {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.readText().orEmpty()
                    }
                }
                content = text
                status = "Đã nạp ${text.length} ký tự."
            } catch (t: Throwable) {
                status = "Lỗi đọc tệp: ${t.message}"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ClickOutlinedButton(text = "Mở tệp (TXT/DOCX/ePub/PDF)", onClick = {
            docPicker.launch(arrayOf("text/*", "application/pdf", "application/epub+zip", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        })
        Text(status, style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
            value = content,
            onValueChange = { content = it },
            label = { Text("Dán hoặc nhập văn bản cần đọc") },
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ClickButton(text = "Đọc văn bản", onClick = {
                if (content.isNotBlank()) ttsManager.speak(content, rate = speechRate, pitch = speechPitch)
            })
            ClickOutlinedButton(text = "Dừng", onClick = { ttsManager.stop() })
            ClickOutlinedButton(text = "Lưu âm thanh", onClick = {
                val engine = ttsManager.engineInstance()
                if (engine == null || content.isBlank()) {
                    status = "Cần có văn bản và bộ đọc sẵn sàng để lưu âm thanh."
                } else {
                    status = "Đang xuất tệp âm thanh..."
                    scope.launch {
                        try {
                            val saved = AudioExporter.exportToDownloads(
                                context, engine, "van_ban", content, speechRate, speechPitch
                            )
                            status = "Đã lưu: $saved"
                        } catch (t: Throwable) {
                            status = "Lỗi xuất âm thanh: ${t.message}"
                        }
                    }
                }
            })
        }
    }
}

@Composable
fun WebScreen(
    articleExtractor: ArticleExtractor,
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float
) {
    val scope = rememberCoroutineScope()
    var urlInput by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var extractedText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Dán địa chỉ https:// để tải và đọc nội dung trang web.") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = urlInput,
            onValueChange = { urlInput = it },
            label = { Text("Dán link trang web (https://)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ClickButton(text = "Tải trang", onClick = {
                val u = urlInput.trim()
                if (!u.startsWith("https://", ignoreCase = true)) {
                    status = "Chỉ hỗ trợ địa chỉ https://"
                    return@ClickButton
                }
                status = "Đang tải trang..."
                scope.launch {
                    try {
                        val ex = articleExtractor.fetchAndExtract(u)
                        title = ex.title
                        extractedText = ex.text
                        status = "Đã tải (${ex.protocol}): ${ex.title}"
                    } catch (t: Throwable) {
                        status = "Lỗi tải trang: ${t.message}"
                    }
                }
            })
            ClickOutlinedButton(
                text = "Đọc trang",
                enabled = extractedText.isNotBlank(),
                onClick = {
                    val full = if (title.isNotBlank()) "$title. $extractedText" else extractedText
                    ttsManager.speak(full, rate = speechRate, pitch = speechPitch)
                }
            )
            ClickOutlinedButton(text = "Dừng", onClick = { ttsManager.stop() })
        }
        Text(status, style = MaterialTheme.typography.bodySmall)
        if (extractedText.isNotBlank()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (title.isNotBlank()) Text(title, fontWeight = FontWeight.Bold)
                    Text(extractedText, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
fun CompassScreen(
    compassStatus: String,
    compassAzimuth: Int,
    compassPosture: String,
    compassFieldUt: Double,
    compassRunning: Boolean,
    onToggleCompass: () -> Unit
) {
    val clickSound = rememberClickSound()
    var tab by remember { mutableIntStateOf(0) } // 0 = La bàn, 1 = Phong thủy
    val dir = CompassDirections.directionOf(compassAzimuth)
    val mountain = CompassDirections.mountainOf(compassAzimuth)
    val postureVi = when (compassPosture) {
        "upright" -> "Cầm đứng"
        "facedown" -> "Úp mặt"
        else -> "Đặt phẳng"
    }
    val fsContext = LocalContext.current
    val fsDetail = remember(compassAzimuth) { CompassAssets.explainForDegree(fsContext, compassAzimuth) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("La bàn nói", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = tab == 0, onClick = { clickSound(); tab = 0 }, label = { Text("La bàn") })
            FilterChip(selected = tab == 1, onClick = { clickSound(); tab = 1 }, label = { Text("Phong thủy") })
        }

        if (tab == 0) {
            Text(compassStatus, style = MaterialTheme.typography.bodySmall)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${compassAzimuth}° — ${dir.name}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("Sơn: $mountain · Quẻ: ${dir.trigram} · Hành: ${dir.element}")
                    Text("Tư thế: $postureVi · Từ trường: ${if (compassFieldUt >= 0) "$compassFieldUt µT" else "—"}")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ClickButton(
                    text = if (compassRunning) "Dừng la bàn" else "Bật la bàn",
                    onClick = onToggleCompass
                )
                ClickOutlinedButton(text = "Thử chuông đồng", onClick = {
                    SynthSfx.playCompassDirectionChime(dir.index)
                })
            }
        } else {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Sơn $mountain — Hướng ${dir.name} (${dir.trigram}, ${dir.element})", fontWeight = FontWeight.Bold)
                    Text(
                        if (fsDetail.isNotBlank()) fsDetail else "Chưa có giải nghĩa chi tiết cho góc này.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

@Composable
fun IChingScreen(ttsManager: TtsEngineManager, speechRate: Float, speechPitch: Float = 1.0f) {
    var result by remember { mutableStateOf<IChingCastResult?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Gieo quẻ Kinh Dịch", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ClickButton(text = "Gieo quẻ", onClick = {
                SynthSfx.playCoinToss()
                result = IChingEngine.castHexagram()
            })
            ClickOutlinedButton(text = "Đọc kết quả", enabled = result != null, onClick = {
                result?.let { r ->
                    val movingTxt = if (r.movingLines.isEmpty()) "không có hào động" else "hào động ${r.movingLines.joinToString(", ")}"
                    ttsManager.speak("Quẻ chính: ${r.primaryName}. $movingTxt. Quẻ biến: ${r.transformedName}.", rate = speechRate, pitch = speechPitch)
                }
            })
        }
        result?.let { r ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Quẻ chính: ${r.primaryName}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Hào (dưới lên trên): ${r.linesBottomToTop.joinToString(" - ")}")
                    Text("Hào động: ${if (r.movingLines.isEmpty()) "Không có" else r.movingLines.joinToString(", ")}")
                    Text("Quẻ biến: ${r.transformedName}", fontWeight = FontWeight.SemiBold)
                    val icContext = LocalContext.current
                    val detail = remember(r.primaryName) { IChingAssets.detailByName(icContext, r.primaryName) }
                    if (detail != null) {
                        if (detail.han.isNotBlank()) Text("Hán: ${detail.han}", style = MaterialTheme.typography.bodySmall)
                        if (detail.judgement.isNotBlank()) Text(detail.judgement, style = MaterialTheme.typography.bodySmall)
                        if (detail.image.isNotBlank()) Text(detail.image, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun TuViScreen() {
    val clickSound = rememberClickSound()
    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    var tab by remember { mutableIntStateOf(0) } // 0=Lịch, 1=Lá số, 2=Xem tuổi, 3=Hợp tuổi
    var birthYearInput by remember { mutableStateOf("1990") }
    var partnerYearInput by remember { mutableStateOf("1992") }
    var targetYearInput by remember { mutableStateOf(currentYear.toString()) }

    val birth = birthYearInput.toIntOrNull() ?: 1990
    val partner = partnerYearInput.toIntOrNull() ?: 1992
    val target = targetYearInput.toIntOrNull() ?: currentYear
    val tuoiMu = LunarCalendar.tuoiMu(birth, target)
    val kimLau = LunarCalendar.checkKimLau(tuoiMu)
    val hoangOc = LunarCalendar.checkHoangOc(tuoiMu)
    val tamTai = LunarCalendar.isTamTai(birth, target)
    val hk = RitualCatalog.hanhKhienForYear(target)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Tử Vi & Xem tuổi", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("Lịch", "Lá số", "Xem tuổi", "Hợp tuổi").forEachIndexed { idx, label ->
                FilterChip(selected = tab == idx, onClick = { clickSound(); tab = idx }, label = { Text(label) })
            }
        }

        when (tab) {
            0 -> {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Năm ${LunarCalendar.canChiYear(target)} ($target)", fontWeight = FontWeight.Bold)
                        Text("Đương niên: ${hk.quan}")
                        Text(hk.hanhBinh, style = MaterialTheme.typography.bodySmall)
                        Text(hk.phanQuan, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            1 -> {
                OutlinedTextField(
                    value = birthYearInput,
                    onValueChange = { birthYearInput = it.filter(Char::isDigit).take(4) },
                    label = { Text("Năm sinh") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Bản mệnh sơ lược: ${LunarCalendar.canChiYear(birth)}", fontWeight = FontWeight.Bold)
                        Text("Can: ${LunarCalendar.CAN[LunarCalendar.canIndex(birth)]} · Chi: ${LunarCalendar.CHI[LunarCalendar.chiIndex(birth)]}")
                        Text("Tuổi mụ năm $target: $tuoiMu")
                    }
                }
            }
            2 -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = birthYearInput,
                        onValueChange = { birthYearInput = it.filter(Char::isDigit).take(4) },
                        label = { Text("Năm sinh") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = targetYearInput,
                        onValueChange = { targetYearInput = it.filter(Char::isDigit).take(4) },
                        label = { Text("Năm xem") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Tuổi ${LunarCalendar.canChiYear(birth)} · Năm xem ${LunarCalendar.canChiYear(target)}", fontWeight = FontWeight.Bold)
                        Text("Tuổi mụ: $tuoiMu")
                        Text("Kim Lâu: ${kimLau ?: "Không phạm"}")
                        Text("Hoang Ốc: $hoangOc")
                        Text("Tam Tai: ${if (tamTai) "Phạm Tam Tai" else "Không phạm"}")
                    }
                }
            }
            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = birthYearInput,
                        onValueChange = { birthYearInput = it.filter(Char::isDigit).take(4) },
                        label = { Text("Năm sinh A") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = partnerYearInput,
                        onValueChange = { partnerYearInput = it.filter(Char::isDigit).take(4) },
                        label = { Text("Năm sinh B") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                val diff = kotlin.math.abs(LunarCalendar.chiIndex(birth) - LunarCalendar.chiIndex(partner))
                val relation = when (diff) {
                    0 -> "Cùng Địa Chi (tương đồng)"
                    4, 8 -> "Tam Hợp (hòa hợp tốt)"
                    6 -> "Lục Xung (cần dung hòa)"
                    else -> "Bình hòa"
                }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${LunarCalendar.canChiYear(birth)} & ${LunarCalendar.canChiYear(partner)}", fontWeight = FontWeight.Bold)
                        Text("Địa Chi: $relation")
                    }
                }
            }
        }
    }
}

@Composable
fun RitualScreen(ttsManager: TtsEngineManager, speechRate: Float, speechPitch: Float = 1.0f, speakFinishedSeq: Int = 0) {
    val context = LocalContext.current
    val clickSound = rememberClickSound()
    val rituals = remember(context) { RitualCatalog.loadAll(context) }
    var selectedIdx by remember { mutableIntStateOf(0) }
    var speaking by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(speakFinishedSeq) {
        if (speakFinishedSeq > 0) speaking = false
    }

    if (rituals.isEmpty()) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text("Không nạp được dữ liệu Văn khấn.", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }

    val active = rituals[selectedIdx.coerceIn(0, rituals.lastIndex)]

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            rituals.forEachIndexed { idx, r ->
                FilterChip(
                    selected = idx == selectedIdx,
                    onClick = {
                        clickSound()
                        selectedIdx = idx
                        if (speaking) {
                            ttsManager.stop()
                            speaking = false
                        }
                    },
                    label = { Text(r.title) }
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(active.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ClickButton(
                    text = if (speaking) "Dừng đọc" else "Nghe bài khấn",
                    onClick = {
                        if (speaking) {
                            ttsManager.stop()
                            speaking = false
                        } else {
                            speaking = true
                            ttsManager.speak(active.viOnlyText.ifBlank { active.fullText }, rate = speechRate, pitch = speechPitch)
                        }
                    }
                )
                ClickOutlinedButton(
                    text = "Chia sẻ bản tiếng Việt",
                    onClick = {
                        sharePlainText(context, active.title, RitualCatalog.formatShareText(active))
                    }
                )
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = active.fullText,
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyLarge
                )
            }
            if (active.bowNote.isNotBlank()) {
                Text(
                    text = active.bowNote,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun DiagScreen() {
    val context = LocalContext.current
    var summary by remember { mutableStateOf(DiagLogger.getSummary(context)) }
    var message by remember { mutableStateOf("") }
    var lastZipUri by remember { mutableStateOf<Uri?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Nhật ký chẩn đoán", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Tổng dung lượng: ${DiagEventTracker.formatSize(summary.totalBytes)}")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ClickButton(text = "Xuất ZIP", onClick = {
                message = try {
                    val res = DiagLogger.exportZip(context)
                    lastZipUri = res.uri
                    "Đã lưu: ${res.savedTo} (${res.bytes} bytes)"
                } catch (t: Throwable) {
                    "Lỗi: ${t.message}"
                }
            })
            ClickOutlinedButton(text = "Chia sẻ ZIP", enabled = lastZipUri != null, onClick = {
                lastZipUri?.let { uri -> try { DiagLogger.shareZip(context, uri) } catch (t: Throwable) { message = "Lỗi chia sẻ: ${t.message}" } }
            })
            ClickOutlinedButton(text = "Xóa log", onClick = {
                DiagLogger.clearLogs(context)
                summary = DiagLogger.getSummary(context)
                message = "Đã xóa toàn bộ nhật ký."
            })
        }
        if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
        Card(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = summary.nativeTail.ifBlank { "(Chưa ghi nhận lỗi crash native nào.)" },
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
