package com.docdoc.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar

@Composable
private fun <T> SelectorDropdownButton(
    label: String,
    selectedText: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val clickSound = rememberClickSound()
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = {
                clickSound()
                expanded = true
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$label: $selectedText",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(" ▼")
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 360.dp)
        ) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        clickSound()
                        expanded = false
                        onSelect(value)
                    }
                )
            }
        }
    }
}

@Composable
fun NewsScreen(
    newsCatalog: NewsCatalog,
    articleExtractor: ArticleExtractor,
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float = 1.0f,
    onArticleLoaded: (String, String) -> Unit = { _, _ -> },
    onSaveItemsChanged: (List<ChapterSaveItem>) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val clickSound = rememberClickSound()
    val papers = remember { newsCatalog.papers }
    var selectedPaper by remember { mutableIntStateOf(-1) }
    var selectedCat by remember { mutableIntStateOf(1) }
    var items by remember { mutableStateOf<List<NewsItem>>(emptyList()) }
    var status by remember { mutableStateOf("Sẵn sàng (${papers.size} báo)") }
    var readingTitle by remember { mutableStateOf("") }

    val paperOptions = remember(papers) {
        buildList {
            add(-1 to "Tất cả báo (${papers.size} đầu báo)")
            papers.forEachIndexed { idx, p -> add(idx to p.name) }
        }
    }
    val activePaperLabel = paperOptions.firstOrNull { it.first == selectedPaper }?.second ?: "Tất cả báo"

    val catIndices = remember(selectedPaper) { newsCatalog.availableCategories(selectedPaper) }
    val catNames = remember { newsCatalog.categoryNames() }
    val catOptions = remember(catIndices, catNames) {
        catIndices.map { catIdx -> catIdx to (catNames.getOrNull(catIdx) ?: "Mục $catIdx") }
    }
    val activeCatLabel = catOptions.firstOrNull { it.first == selectedCat }?.second
        ?: catOptions.firstOrNull()?.second
        ?: "Mới nhất"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SelectorDropdownButton(
            label = "Báo",
            selectedText = activePaperLabel,
            options = paperOptions,
            onSelect = { idx ->
                selectedPaper = idx
                val validCats = newsCatalog.availableCategories(idx)
                if (selectedCat !in validCats) {
                    selectedCat = validCats.firstOrNull() ?: 1
                }
            }
        )

        SelectorDropdownButton(
            label = "Chuyên mục",
            selectedText = activeCatLabel,
            options = catOptions,
            onSelect = { catIdx -> selectedCat = catIdx }
        )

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
                                    onSaveItemsChanged(listOf(ChapterSaveItem(ex.title, text = "${ex.title}. ${ex.text}")))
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
    speechPitch: Float = 1.0f,
    speakFinishedSeq: Int = 0,
    listenedBooksStore: ListenedBooksStore? = null,
    onSaveItemsChanged: (List<ChapterSaveItem>) -> Unit = {}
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
    val sourceCats = remember(selectedSource) { BookCategories.forSource(selectedSource) }
    var selectedCat by remember(selectedSource) { mutableStateOf(sourceCats.firstOrNull()?.first.orEmpty()) }
    var query by remember { mutableStateOf("") }
    var chapterQuery by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Chọn nguồn, thể loại hoặc nhập từ khóa tìm kiếm.") }
    var results by remember { mutableStateOf<List<Triple<String, String, String>>>(emptyList()) }
    var chapters by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var viewingChapters by remember { mutableStateOf(false) }
    var activeChapterIdx by remember { mutableIntStateOf(-1) }
    var activeBookTitle by remember { mutableStateOf("") }
    var autoNextChapter by remember { mutableStateOf(true) }

    suspend fun playChapterAt(idx: Int, warmup: Boolean = true) {
        val pair = chapters.getOrNull(idx) ?: return
        val (cTitle, cUrl) = pair
        activeChapterIdx = idx
        status = "Đang tải $cTitle (${idx + 1}/${chapters.size})..."
        try {
            val txt = when (selectedSource) {
                "ws" -> wikisourceClient.chapterText(cUrl)
                "rr" -> foreignBooksClient.fetchChapterText(cUrl)
                else -> storyLibrary.fetchChapterText(cUrl)
            }
            status = "Đang đọc: $cTitle (${idx + 1}/${chapters.size})"
            val srcLabel = sources.firstOrNull { it.first == selectedSource }?.second ?: selectedSource.uppercase()
            listenedBooksStore?.record(
                sourceId = selectedSource,
                sourceLabel = srcLabel,
                title = activeBookTitle.ifBlank { cTitle },
                chapterTitle = cTitle,
                chapterIndex = idx,
                totalChapters = chapters.size
            )
            ttsManager.speak(txt, rate = speechRate, pitch = speechPitch, warmup = warmup)
        } catch (t: Throwable) {
            status = "Lỗi đọc chương: ${t.message}"
        }
    }

    LaunchedEffect(speakFinishedSeq) {
        if (speakFinishedSeq > 0 && autoNextChapter && viewingChapters && activeChapterIdx >= 0) {
            val nextIdx = activeChapterIdx + 1
            if (nextIdx < chapters.size) {
                playChapterAt(nextIdx, warmup = false)
            } else {
                activeChapterIdx = -1
                status = "Đã đọc hết chương cuối (${chapters.size}/${chapters.size})."
            }
        }
    }

    val activeSourceLabel = sources.firstOrNull { it.first == selectedSource }?.second ?: "Wikisource"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SelectorDropdownButton(
            label = "Nguồn sách / truyện",
            selectedText = activeSourceLabel,
            options = sources,
            onSelect = { id ->
                selectedSource = id
                results = emptyList()
                chapters = emptyList()
                chapterQuery = ""
                viewingChapters = false
                activeChapterIdx = -1
            }
        )

        if (sourceCats.isNotEmpty() && !viewingChapters) {
            val activeCatLabel = sourceCats.firstOrNull { it.first == selectedCat }?.second
                ?: sourceCats.first().second
            SelectorDropdownButton(
                label = "Thể loại",
                selectedText = activeCatLabel,
                options = sourceCats,
                onSelect = { slug -> selectedCat = slug }
            )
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
            if (sourceCats.isNotEmpty() && !viewingChapters) {
                ClickOutlinedButton(text = "Xem danh mục", onClick = {
                    val catSlug = selectedCat
                    val catLabel = sourceCats.firstOrNull { it.first == catSlug }?.second ?: catSlug
                    status = "Đang tải danh mục '$catLabel'..."
                    scope.launch {
                        try {
                            when (selectedSource) {
                                "tf", "mtc", "ttv", "mth" -> {
                                    val list = storyLibrary.browseCategory(selectedSource, catSlug)
                                    results = list.map { Triple(it.title, selectedSource.uppercase(), it.url) }
                                    status = "Đã tải ${list.size} truyện mục '$catLabel'."
                                }
                                "gb" -> {
                                    val qTopic = if (catSlug.isBlank()) "classics" else catSlug
                                    val (list, fallback) = gutenbergClient.search(qTopic)
                                    results = list.map { Triple(it.title, "${it.authors} (${it.lang})", it.epubUrl) }
                                    status = "Đã tải ${list.size} sách Gutenberg mục '$catLabel'" + if (fallback) " (OPDS)." else "."
                                }
                                else -> {
                                    val qTopic = catSlug.replace('-', ' ').replace('_', ' ').ifBlank { "fiction" }
                                    val list = foreignBooksClient.search(selectedSource, qTopic)
                                    results = list.map { Triple(it.title, it.subtitle, it.url) }
                                    status = "Đã tải ${list.size} sách/truyện mục '$catLabel'."
                                }
                            }
                        } catch (t: Throwable) {
                            status = "Lỗi tải danh mục: ${t.message}"
                        }
                    }
                })
            }
            if (viewingChapters) {
                ClickOutlinedButton(text = "Quay lại", onClick = { viewingChapters = false; chapterQuery = "" })
            }
            ClickOutlinedButton(text = "Dừng đọc", onClick = { activeChapterIdx = -1; ttsManager.stop() })
        }

        Text(status, style = MaterialTheme.typography.bodySmall)

        if (viewingChapters) {
            val indexedChapters = remember(chapters, chapterQuery) {
                val q = chapterQuery.trim().lowercase()
                chapters.mapIndexedNotNull { idx, pair ->
                    if (q.isEmpty() || pair.first.lowercase().contains(q) || "${idx + 1}".contains(q)) {
                        idx to pair
                    } else null
                }
            }
            OutlinedTextField(
                value = chapterQuery,
                onValueChange = { chapterQuery = it },
                label = { Text("Tìm chương (tên hoặc số chương)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            var showChapterPicker by remember { mutableStateOf(false) }
            var pickerQuery by remember { mutableStateOf("") }
            if (chapters.isNotEmpty()) {
                val activeMenuLabel = if (activeChapterIdx in chapters.indices) {
                    "${activeChapterIdx + 1}/${chapters.size}: ${chapters[activeChapterIdx].first}"
                } else {
                    "Mở menu chọn chương (${chapters.size} chương)"
                }
                ClickOutlinedButton(
                    text = "Chọn nhanh chương: $activeMenuLabel",
                    onClick = { pickerQuery = chapterQuery; showChapterPicker = true }
                )
            }
            if (showChapterPicker) {
                val pickerFiltered = remember(chapters, pickerQuery) {
                    val q = pickerQuery.trim().lowercase()
                    chapters.mapIndexedNotNull { idx, pair ->
                        if (q.isEmpty() || pair.first.lowercase().contains(q) || "${idx + 1}".contains(q)) {
                            idx to pair
                        } else null
                    }
                }
                AlertDialog(
                    onDismissRequest = { showChapterPicker = false },
                    title = { Text("Chọn chương (${pickerFiltered.size}/${chapters.size})") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = pickerQuery,
                                onValueChange = { pickerQuery = it },
                                label = { Text("Tìm tên hoặc số chương") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                                items(pickerFiltered.size) { pos ->
                                    val (origIdx, pair) = pickerFiltered[pos]
                                    val isActive = origIdx == activeChapterIdx
                                    Text(
                                        text = (if (isActive) "▶ " else "") + "${origIdx + 1}. ${pair.first}",
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                clickSound()
                                                showChapterPicker = false
                                                scope.launch { playChapterAt(origIdx) }
                                            }
                                            .padding(vertical = 10.dp, horizontal = 4.dp)
                                    )
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { clickSound(); showChapterPicker = false }) {
                            Text("Đóng")
                        }
                    }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Tự động đọc tiếp chương sau", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = autoNextChapter,
                    onCheckedChange = { clickSound(); autoNextChapter = it }
                )
            }
            Text("Hiển thị ${indexedChapters.size}/${chapters.size} chương.", style = MaterialTheme.typography.bodySmall)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(indexedChapters.size) { pos ->
                    val (origIdx, pair) = indexedChapters[pos]
                    val isActive = origIdx == activeChapterIdx
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                clickSound()
                                scope.launch { playChapterAt(origIdx) }
                            }
                    ) {
                        Text(
                            text = if (isActive) "▶ ${origIdx + 1}. ${pair.first}" else "${origIdx + 1}. ${pair.first}",
                            modifier = Modifier.padding(12.dp),
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                        )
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
                                                activeBookTitle = title
                                                status = "Đang tải mục lục $title..."
                                                val list = wikisourceClient.chapters(target)
                                                if (list.size <= 1) {
                                                    val txt = wikisourceClient.chapterText(target)
                                                    status = "Đang đọc: $title"
                                                    ttsManager.speak(txt, rate = speechRate, pitch = speechPitch)
                                                } else {
                                                    chapters = list.map { it to it }
                                                    viewingChapters = true
                                                    onSaveItemsChanged(list.map { c -> ChapterSaveItem(c, loader = { wikisourceClient.chapterText(c) }) })
                                                    status = "${list.size} chương."
                                                }
                                            }
                                            "tf", "mtc", "ttv", "mth" -> {
                                                activeBookTitle = title
                                                status = "Đang tải mục lục $title..."
                                                val list = storyLibrary.fetchChapters(target)
                                                chapters = list.map { it.title to it.url }
                                                viewingChapters = true
                                                onSaveItemsChanged(list.map { c -> ChapterSaveItem(c.title, loader = { storyLibrary.fetchChapterText(c.url) }) })
                                                status = "${list.size} chương."
                                            }
                                            "rr" -> {
                                                activeBookTitle = title
                                                status = "Đang tải mục lục $title..."
                                                val list = foreignBooksClient.fetchRoyalRoadChapters(target)
                                                chapters = list
                                                viewingChapters = true
                                                onSaveItemsChanged(list.map { (ct, cu) -> ChapterSaveItem(ct, loader = { foreignBooksClient.fetchChapterText(cu) }) })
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
    speechPitch: Float,
    onSaveItemsChanged: (List<ChapterSaveItem>) -> Unit = {}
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
                        onSaveItemsChanged(parts.mapIndexed { i, p -> ChapterSaveItem(p.title.ifBlank { "Trang ${i + 1}" }, text = p.text) })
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
                        onSaveItemsChanged(parts.mapIndexed { i, p -> ChapterSaveItem(p.title.ifBlank { "Chương ${i + 1}" }, text = p.text) })
                        parts.joinToString("\n\n") { "${it.title}\n${it.text}" }
                    }
                    else -> {
                        val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.readText().orEmpty()
                        if (raw.isNotBlank()) onSaveItemsChanged(listOf(ChapterSaveItem("Văn bản", text = raw)))
                        raw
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
        val textMaxChars = 50_000
        OutlinedTextField(
            value = content,
            onValueChange = { raw ->
                val clipped = if (raw.length > textMaxChars) {
                    status = "Văn bản trực tiếp tối đa 50.000 ký tự (đã giữ 50.000 ký tự đầu)."
                    raw.take(textMaxChars)
                } else {
                    raw
                }
                content = clipped
                onSaveItemsChanged(
                    if (clipped.isNotBlank()) listOf(ChapterSaveItem("Văn bản", text = clipped))
                    else emptyList()
                )
            },
            label = { Text("Dán hoặc nhập văn bản cần đọc (tối đa 50.000 ký tự)") },
            supportingText = { Text("${content.length} / 50.000 ký tự") },
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ClickButton(text = "Đọc văn bản", onClick = {
                if (content.isNotBlank()) ttsManager.speak(content, rate = speechRate, pitch = speechPitch)
            })
            ClickOutlinedButton(text = "Dừng", onClick = { ttsManager.stop() })
        }

    }
}

@Composable
fun WebScreen(
    articleExtractor: ArticleExtractor,
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float,
    onSaveItemsChanged: (List<ChapterSaveItem>) -> Unit = {}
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
                        onSaveItemsChanged(listOf(ChapterSaveItem(ex.title.ifBlank { "Trang web" }, text = "${ex.title}. ${ex.text}")))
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
    onToggleCompass: () -> Unit,
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float = 1.0f
) {
    val clickSound = rememberClickSound()
    var tab by remember { mutableIntStateOf(0) } // 0 = La bàn, 1 = Phong thủy
    var sfxOn by remember { mutableStateOf(true) }
    var autoSpeak by remember { mutableStateOf(true) }
    var lastChimeDir by remember { mutableIntStateOf(-1) }
    var lastWarnedKv by remember { mutableStateOf(false) }
    val dir = CompassDirections.directionOf(compassAzimuth)
    val mountain = CompassDirections.mountainOf(compassAzimuth)
    val posInSon = ((compassAzimuth.toDouble() + 7.5) % 15.0)
    val driftFromSon = kotlin.math.abs(posInSon - 7.5)
    val isDaiKhongVong = driftFromSon > 7.0
    val postureVi = when (compassPosture) {
        "upright" -> "Cầm đứng"
        "facedown" -> "Úp mặt"
        else -> "Đặt phẳng"
    }
    val fsContext = LocalContext.current
    val fsDetail = remember(compassAzimuth) { CompassAssets.explainForDegree(fsContext, compassAzimuth) }

    LaunchedEffect(compassRunning, dir.index, isDaiKhongVong) {
        if (!compassRunning) {
            lastChimeDir = -1
            lastWarnedKv = false
            return@LaunchedEffect
        }
        if (isDaiKhongVong && !lastWarnedKv) {
            lastWarnedKv = true
            if (sfxOn) SynthSfx.playWarningTone()
            if (autoSpeak) {
                ttsManager.speak(
                    "Cảnh báo Đại Không Vong, $compassAzimuth độ, giáp sơn $mountain",
                    rate = speechRate,
                    pitch = speechPitch
                )
            }
            return@LaunchedEffect
        }
        if (!isDaiKhongVong) lastWarnedKv = false
        if (dir.index != lastChimeDir) {
            lastChimeDir = dir.index
            if (sfxOn) {
                SynthSfx.playCompassDirectionChime(dir.index)
            }
            if (autoSpeak) {
                ttsManager.speak(
                    "$compassAzimuth độ, hướng ${dir.name}, sơn $mountain",
                    rate = speechRate,
                    pitch = speechPitch
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("La bàn nói", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = tab == 0, onClick = { clickSound(); tab = 0 }, label = { Text("La bàn") })
            FilterChip(selected = tab == 1, onClick = { clickSound(); tab = 1 }, label = { Text("Phong thủy") })
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {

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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ClickOutlinedButton(text = "Thử cảnh báo Không Vong", onClick = {
                    SynthSfx.playWarningTone()
                })
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Chuông đồng khi quay đổi hướng", modifier = Modifier.weight(1f))
                        Switch(checked = sfxOn, onCheckedChange = { sfxOn = it })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Đọc hướng tự động khi xoay máy", modifier = Modifier.weight(1f))
                        Switch(checked = autoSpeak, onCheckedChange = { autoSpeak = it })
                    }
                }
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
}

@Composable
fun IChingScreen(ttsManager: TtsEngineManager, speechRate: Float, speechPitch: Float = 1.0f) {
    var result by remember { mutableStateOf<IChingCastResult?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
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
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
}

@Composable
fun TuViScreen() {
    val context = LocalContext.current
    val clickSound = rememberClickSound()
    val cal = remember { Calendar.getInstance() }
    val currentDay = remember { cal.get(Calendar.DAY_OF_MONTH) }
    val currentMonth = remember { cal.get(Calendar.MONTH) + 1 }
    val currentYear = remember { cal.get(Calendar.YEAR) }
    val currentHourIdx = remember { ((cal.get(Calendar.HOUR_OF_DAY) + 1) / 2) % 12 }

    var tab by remember { mutableIntStateOf(0) } // 0=Lịch, 1=Lá số, 2=Xem tuổi, 3=Hợp tuổi, 4=Sách cổ học

    // Bộ chọn ngày tháng năm giờ dùng chung (menu danh sách dọc thân thiện TalkBack)
    var selDay by remember { mutableIntStateOf(currentDay) }
    var selMonth by remember { mutableIntStateOf(currentMonth) }
    var selYear by remember { mutableIntStateOf(currentYear) }
    var selHourIdx by remember { mutableIntStateOf(currentHourIdx) }

    var birthDay by remember { mutableIntStateOf(15) }
    var birthMonth by remember { mutableIntStateOf(6) }
    var birthYear by remember { mutableIntStateOf(1990) }
    var birthHourIdx by remember { mutableIntStateOf(0) }
    var isMale by remember { mutableStateOf(true) }

    var partnerYear by remember { mutableIntStateOf(1992) }
    var partnerIsMale by remember { mutableStateOf(false) }

    val yearOptions = remember { (1920..2050).map { y -> y to "Năm $y (${LunarCalendar.canChiYear(y)})" } }
    val monthOptions = remember { (1..12).map { m -> m to "Tháng $m" } }
    val hourOptions = remember {
        LunarCalendar.CHI.mapIndexed { idx, chi ->
            idx to "Giờ $chi (${LunarCalendar.HOUR_RANGES[idx]})"
        }
    }
    val genderOptions = remember { listOf(true to "Nam", false to "Nữ") }

    val maxSelDay = LunarCalendar.maxDaysInMonth(selMonth, selYear)
    val safeSelDay = selDay.coerceIn(1, maxSelDay)
    val selDayOptions = remember(maxSelDay) { (1..maxSelDay).map { d -> d to "Ngày $d" } }

    val maxBirthDay = LunarCalendar.maxDaysInMonth(birthMonth, birthYear)
    val safeBirthDay = birthDay.coerceIn(1, maxBirthDay)
    val birthDayOptions = remember(maxBirthDay) { (1..maxBirthDay).map { d -> d to "Ngày $d" } }

    val guideSections = remember {
        listOf(
            "MAIN_STAR_DETAIL" to "14 Chính Tinh",
            "PALACE_DETAIL" to "12 Cung Tử Vi",
            "TRUC_DETAIL" to "12 Trực",
            "STAR28_DETAIL" to "28 Sao (Nhị Thập Bát Tú)",
            "LUCDIEU_DETAIL" to "6 Lục Diệu",
            "TU_HOA_DETAIL" to "4 Tứ Hóa",
            "TRANG_SINH_DETAIL" to "12 Tràng Sinh",
            "CUC_DETAIL" to "5 Cục",
            "CUU_DIEU_DETAIL" to "9 Sao Cửu Diệu",
            "KIM_LAU_DETAIL" to "5 Hạn Kim Lâu",
            "HOANG_OC_DETAIL" to "6 Cung Hoang Ốc",
            "DU_TINH_COMPAT_DETAIL" to "8 Du Tinh Bát Trạch",
            "NAP_AM_30" to "30 Nạp Âm (60 Hoa Giáp)"
        )
    }
    var selectedGuideKey by remember { mutableStateOf("MAIN_STAR_DETAIL") }
    val activeGuideLabel = guideSections.firstOrNull { it.first == selectedGuideKey }?.second ?: "14 Chính Tinh"
    val guideEntries = remember(context, selectedGuideKey) {
        if (selectedGuideKey == "NAP_AM_30") TuViAssets.napAmList(context)
        else TuViAssets.guideSectionEntries(context, selectedGuideKey)
    }

    val dayAlmanac = remember(safeSelDay, selMonth, selYear, selHourIdx) {
        LunarCalendar.evaluateDay(safeSelDay, selMonth, selYear, selHourIdx)
    }
    val birthAlmanac = remember(safeBirthDay, birthMonth, birthYear, birthHourIdx) {
        LunarCalendar.evaluateDay(safeBirthDay, birthMonth, birthYear, birthHourIdx)
    }
    val hk = remember(dayAlmanac.lunar.year) { RitualCatalog.hanhKhienForYear(dayAlmanac.lunar.year) }

    val tuoiMu = LunarCalendar.tuoiMu(birthYear, selYear)
    val kimLau = LunarCalendar.checkKimLau(tuoiMu)
    val hoangOc = LunarCalendar.checkHoangOc(tuoiMu)
    val tamTai = LunarCalendar.isTamTai(birthYear, selYear)
    val saoChieu = remember(context, tuoiMu, isMale) { TuViAssets.saoCuuDieu(context, tuoiMu, isMale) }
    val kuaA = LunarCalendar.kuaNumber(birthAlmanac.lunar.year, isMale)
    val kuaNameA = remember(context, kuaA) { TuViAssets.kuaName(context, kuaA) }
    val kuaB = LunarCalendar.kuaNumber(partnerYear, partnerIsMale)
    val kuaNameB = remember(context, kuaB) { TuViAssets.kuaName(context, kuaB) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Tử Vi & Xem tuổi", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        SelectorDropdownButton(
            label = "Mục",
            selectedText = when (tab) {
                0 -> "Lịch ngày / tháng / năm / giờ"
                1 -> "Lá số bản mệnh"
                2 -> "Xem tuổi & Hạn năm"
                3 -> "Hợp tuổi & Bát Trạch"
                else -> "Sách cổ học"
            },
            options = listOf(
                0 to "Lịch ngày / tháng / năm / giờ",
                1 to "Lá số bản mệnh",
                2 to "Xem tuổi & Hạn năm",
                3 to "Hợp tuổi & Bát Trạch",
                4 to "Sách cổ học"
            ),
            onSelect = { tab = it }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
        when (tab) {
            0 -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectorDropdownButton(
                        label = "Ngày",
                        selectedText = "$safeSelDay",
                        options = selDayOptions,
                        onSelect = { selDay = it },
                        modifier = Modifier.weight(1f)
                    )
                    SelectorDropdownButton(
                        label = "Tháng",
                        selectedText = "$selMonth",
                        options = monthOptions,
                        onSelect = { selMonth = it },
                        modifier = Modifier.weight(1f)
                    )
                }
                SelectorDropdownButton(
                    label = "Năm xem",
                    selectedText = "$selYear (${LunarCalendar.canChiYear(selYear)})",
                    options = yearOptions,
                    onSelect = { selYear = it }
                )
                SelectorDropdownButton(
                    label = "Giờ",
                    selectedText = "${LunarCalendar.CHI[selHourIdx]} (${LunarCalendar.HOUR_RANGES[selHourIdx]})",
                    options = hourOptions,
                    onSelect = { selHourIdx = it }
                )
                val leapLabel = if (dayAlmanac.lunar.leap) " (nhuận)" else ""
                val trucDetail = remember(context, dayAlmanac.trucName) {
                    TuViAssets.guideEntryText(context, "TRUC_DETAIL", dayAlmanac.trucName)
                }
                val starDetail = remember(context, dayAlmanac.star28Name) {
                    TuViAssets.guideEntryText(context, "STAR28_DETAIL", dayAlmanac.star28Name)
                }
                val lucDieuDetail = remember(context, dayAlmanac.lucDieuName) {
                    TuViAssets.guideEntryText(context, "LUCDIEU_DETAIL", dayAlmanac.lucDieuName)
                }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Dương lịch: $safeSelDay/$selMonth/$selYear",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Âm lịch: ${dayAlmanac.lunar.day}/${dayAlmanac.lunar.month}$leapLabel/${dayAlmanac.lunar.year} — ${dayAlmanac.yearCanChi}",
                            fontWeight = FontWeight.SemiBold
                        )
                        Text("Tiết khí: ${dayAlmanac.tietKhi24}")
                        Text("Năm: ${dayAlmanac.yearCanChi} · Tháng: ${dayAlmanac.monthCanChi}")
                        Text("Ngày: ${dayAlmanac.dayCanChi} (${dayAlmanac.dayNapAm}) · Giờ: ${dayAlmanac.hourCanChi}")
                        Text("Trực ${dayAlmanac.trucName}: $trucDetail", style = MaterialTheme.typography.bodySmall)
                        Text("Sao ${dayAlmanac.star28Name} (${dayAlmanac.star28Nature}): $starDetail", style = MaterialTheme.typography.bodySmall)
                        Text("Lục Diệu ${dayAlmanac.lucDieuName}: $lucDieuDetail", style = MaterialTheme.typography.bodySmall)
                        Text("Giờ Hoàng Đạo: ${dayAlmanac.gioHoangDao.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Đương niên năm ${dayAlmanac.yearCanChi}: ${hk.quan}", fontWeight = FontWeight.Bold)
                        Text(hk.hanhBinh, style = MaterialTheme.typography.bodySmall)
                        Text(hk.phanQuan, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            1 -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectorDropdownButton(
                        label = "Ngày",
                        selectedText = "$safeBirthDay",
                        options = birthDayOptions,
                        onSelect = { birthDay = it },
                        modifier = Modifier.weight(1f)
                    )
                    SelectorDropdownButton(
                        label = "Tháng",
                        selectedText = "$birthMonth",
                        options = monthOptions,
                        onSelect = { birthMonth = it },
                        modifier = Modifier.weight(1f)
                    )
                }
                SelectorDropdownButton(
                    label = "Năm sinh",
                    selectedText = "$birthYear (${LunarCalendar.canChiYear(birthYear)})",
                    options = yearOptions,
                    onSelect = { birthYear = it }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectorDropdownButton(
                        label = "Giờ",
                        selectedText = LunarCalendar.CHI[birthHourIdx],
                        options = hourOptions,
                        onSelect = { birthHourIdx = it },
                        modifier = Modifier.weight(1.4f)
                    )
                    SelectorDropdownButton(
                        label = "Giới",
                        selectedText = if (isMale) "Nam" else "Nữ",
                        options = genderOptions,
                        onSelect = { isMale = it },
                        modifier = Modifier.weight(1f)
                    )
                }
                val bLeap = if (birthAlmanac.lunar.leap) " (nhuận)" else ""
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Bản mệnh: ${birthAlmanac.yearCanChi} — ${birthAlmanac.yearNapAm} (${birthAlmanac.yearElement})", fontWeight = FontWeight.Bold)
                        Text("Âm lịch sinh: ${birthAlmanac.lunar.day}/${birthAlmanac.lunar.month}$bLeap/${birthAlmanac.lunar.year}")
                        Text("Tứ trụ: Năm ${birthAlmanac.yearCanChi} · Tháng ${birthAlmanac.monthCanChi} · Ngày ${birthAlmanac.dayCanChi} · Giờ ${birthAlmanac.hourCanChi}")
                        Text("Cung Phi Bát Trạch: $kuaNameA (Quái số $kuaA)")
                        Text("Tuổi mụ năm $selYear: $tuoiMu")
                    }
                }
            }
            2 -> {
                SelectorDropdownButton(
                    label = "Năm sinh",
                    selectedText = "$birthYear (${LunarCalendar.canChiYear(birthYear)})",
                    options = yearOptions,
                    onSelect = { birthYear = it }
                )
                SelectorDropdownButton(
                    label = "Năm xem",
                    selectedText = "$selYear (${LunarCalendar.canChiYear(selYear)})",
                    options = yearOptions,
                    onSelect = { selYear = it }
                )
                SelectorDropdownButton(
                    label = "Giới tính",
                    selectedText = if (isMale) "Nam" else "Nữ",
                    options = genderOptions,
                    onSelect = { isMale = it }
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Tuổi ${LunarCalendar.canChiYear(birthYear)} · Năm xem ${LunarCalendar.canChiYear(selYear)}", fontWeight = FontWeight.Bold)
                        Text("Tuổi mụ: $tuoiMu")
                        Text("Kim Lâu: ${kimLau ?: "Không phạm"}")
                        Text("Hoang Ốc: $hoangOc")
                        Text("Tam Tai: ${if (tamTai) "Phạm Tam Tai" else "Không phạm"}")
                        if (saoChieu.isNotBlank()) {
                            Text("Sao Cửu Diệu chiếu mệnh: $saoChieu")
                        }
                    }
                }
            }
            3 -> {
                SelectorDropdownButton(
                    label = "Năm sinh A",
                    selectedText = "$birthYear (${LunarCalendar.canChiYear(birthYear)})",
                    options = yearOptions,
                    onSelect = { birthYear = it }
                )
                SelectorDropdownButton(
                    label = "Giới tính A",
                    selectedText = if (isMale) "Nam" else "Nữ",
                    options = genderOptions,
                    onSelect = { isMale = it }
                )
                SelectorDropdownButton(
                    label = "Năm sinh B",
                    selectedText = "$partnerYear (${LunarCalendar.canChiYear(partnerYear)})",
                    options = yearOptions,
                    onSelect = { partnerYear = it }
                )
                SelectorDropdownButton(
                    label = "Giới tính B",
                    selectedText = if (partnerIsMale) "Nam" else "Nữ",
                    options = genderOptions,
                    onSelect = { partnerIsMale = it }
                )
                val compatLines = remember(context, birthYear, partnerYear) {
                    TuViAssets.describePairCompatibility(context, birthYear, partnerYear)
                }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${LunarCalendar.canChiYear(birthYear)} & ${LunarCalendar.canChiYear(partnerYear)}", fontWeight = FontWeight.Bold)
                        compatLines.forEach { line -> Text(line) }
                        Text("Cung Phi A: $kuaNameA · Cung Phi B: $kuaNameB", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            else -> {
                SelectorDropdownButton(
                    label = "Mục tra cứu",
                    selectedText = activeGuideLabel,
                    options = guideSections,
                    onSelect = { selectedGuideKey = it }
                )
                Text("${guideEntries.size} mục nguyên văn", style = MaterialTheme.typography.bodySmall)
                guideEntries.forEach { (title, body) ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(title, fontWeight = FontWeight.Bold)
                            Text(body, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
fun RitualScreen(ttsManager: TtsEngineManager, speechRate: Float, speechPitch: Float = 1.0f, speakFinishedSeq: Int = 0, onSaveItemsChanged: (List<ChapterSaveItem>) -> Unit = {}) {
    val context = LocalContext.current
    val rituals = remember(context) { RitualCatalog.loadAll(context) }
    var selectedIdx by remember { mutableIntStateOf(0) }
    var speaking by remember { mutableStateOf(false) }

    LaunchedEffect(speakFinishedSeq) {
        if (speakFinishedSeq > 0) speaking = false
    }

    if (rituals.isEmpty()) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text("Không nạp được dữ liệu Văn khấn.", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }

    val safeIdx = selectedIdx.coerceIn(0, rituals.lastIndex)
    val active = rituals[safeIdx]
    LaunchedEffect(active.id) {
        onSaveItemsChanged(listOf(ChapterSaveItem(active.title, text = active.viOnlyText.ifBlank { active.fullText })))
    }
    val ritualOptions = remember(rituals) { rituals.mapIndexed { idx, r -> idx to r.title } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SelectorDropdownButton(
            label = "Bài khấn (${rituals.size} bài)",
            selectedText = active.title,
            options = ritualOptions,
            onSelect = { idx ->
                selectedIdx = idx
                if (speaking) {
                    ttsManager.stop()
                    speaking = false
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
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
                            SynthSfx.playCompassDirectionChime(0)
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
