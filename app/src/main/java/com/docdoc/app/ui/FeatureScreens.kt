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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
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
private fun YearInputField(
    label: String,
    year: Int,
    onYearChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showCanChi: Boolean = true,
    minYear: Int = 1800,
    maxYear: Int = 2199
) {
    var text by remember(year) { mutableStateOf(year.toString()) }
    val parsed = text.toIntOrNull()
    val isValid = parsed != null && parsed in minYear..maxYear
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            val digits = raw.filter { it.isDigit() }.take(4)
            text = digits
            val v = digits.toIntOrNull()
            if (v != null && v in minYear..maxYear) onYearChange(v)
        },
        label = { Text("$label ($minYear–$maxYear)") },
        singleLine = true,
        isError = text.length == 4 && !isValid,
        supportingText = if (showCanChi && isValid) {
            { parsed?.let { Text(LunarCalendar.canChiYear(it)) } }
        } else if (text.length == 4 && !isValid) {
            { Text("Hỗ trợ từ năm $minYear đến $maxYear") }
        } else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
fun NewsScreen(
    newsCatalog: NewsCatalog,
    articleExtractor: ArticleExtractor,
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float = 1.0f,
    speakFinishedSeq: Int = 0,
    transportStepSeq: Int = 0,
    transportStepDir: Int = 0,
    onArticleLoaded: (String, String) -> Unit = { _, _ -> },
    onSaveItemsChanged: (List<ChapterSaveItem>) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val clickSound = rememberClickSound()
    val newsCtx = LocalContext.current
    val newsStore = remember(newsCtx) { AppStore(newsCtx) }
    var activeArticleIdx by remember { mutableIntStateOf(-1) }
    val papers = remember { newsCatalog.papers }
    var selectedPaper by remember {
        mutableIntStateOf(
            newsStore.getInt("news_selected_paper", -1).let { saved ->
                if (saved in -1..papers.lastIndex) saved else -1
            }
        )
    }
    var selectedCat by remember {
        mutableIntStateOf(
            newsStore.getInt("news_selected_cat", 0).let { saved ->
                val valid = newsCatalog.availableCategories(selectedPaper)
                if (saved in valid) saved else (valid.firstOrNull() ?: 0)
            }
        )
    }
    LaunchedEffect(selectedPaper, selectedCat) {
        newsStore.putInt("news_selected_paper", selectedPaper)
        newsStore.putInt("news_selected_cat", selectedCat)
    }
    var items by remember { mutableStateOf<List<NewsItem>>(emptyList()) }
    var status by remember { mutableStateOf("Sẵn sàng (${papers.size} báo)") }
    var readingTitle by remember { mutableStateOf("") }
    var readingArticleLink by remember { mutableStateOf("") }

    LaunchedEffect(speakFinishedSeq) {
        if (speakFinishedSeq > 0) {
            readingTitle = ""
            readingArticleLink = ""
        }
    }
    LaunchedEffect(transportStepSeq) {
        if (transportStepSeq > 0 && items.isNotEmpty()) {
            val nextIdx = if (activeArticleIdx in items.indices) {
                activeArticleIdx + transportStepDir
            } else {
                if (transportStepDir > 0) 0 else items.lastIndex
            }
            if (nextIdx !in items.indices) {
                if (transportStepDir > 0) status = "Đã ở bài cuối danh sách."
                return@LaunchedEffect
            }
            activeArticleIdx = nextIdx
            val article = items[nextIdx]
            readingTitle = "Đang tải bài..."
            try {
                val ex = articleExtractor.fetchAndExtract(article.link, article.title)
                readingTitle = ex.title
                readingArticleLink = article.link
                onArticleLoaded(ex.title, "${ex.title}\n${ex.url}")
                onSaveItemsChanged(listOf(ChapterSaveItem(ex.title, text = "${ex.title}. ${ex.text}")))
                ttsManager.speak("${ex.title}. ${ex.text}", rate = speechRate, pitch = speechPitch)
            } catch (t: Throwable) {
                readingTitle = ""
                readingArticleLink = ""
                status = "Lỗi tải bài: ${t.message}"
            }
        }
    }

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
        ?: "Trang chủ"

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
                    selectedCat = validCats.firstOrNull() ?: 0
                }
            }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ClickOutlinedButton(
                text = "‹",
                onClick = {
                    val cur = catOptions.indexOfFirst { it.first == selectedCat }.coerceAtLeast(0)
                    if (catOptions.isNotEmpty()) {
                        val prev = (cur - 1 + catOptions.size) % catOptions.size
                        selectedCat = catOptions[prev].first
                    }
                }
            )
            Box(modifier = Modifier.weight(1f)) {
                SelectorDropdownButton(
                    label = "Chuyên mục",
                    selectedText = activeCatLabel,
                    options = catOptions,
                    onSelect = { catIdx -> selectedCat = catIdx }
                )
            }
            ClickOutlinedButton(
                text = "›",
                onClick = {
                    val cur = catOptions.indexOfFirst { it.first == selectedCat }.coerceAtLeast(0)
                    if (catOptions.isNotEmpty()) {
                        val next = (cur + 1) % catOptions.size
                        selectedCat = catOptions[next].first
                    }
                }
            )
        }

        LaunchedEffect(selectedPaper, selectedCat) {
            readingArticleLink = ""
            readingTitle = ""
            activeArticleIdx = -1
            status = "Đang tự động tải RSS..."
            val res = newsCatalog.fetchCategory(selectedPaper, selectedCat)
            items = res
            status = if (res.isEmpty()) "Không có tin mới hoặc lỗi mạng." else "Đã tải ${res.size} bài."
        }

        Text(
            text = if (readingTitle.isNotBlank()) "Đang đọc: $readingTitle" else status,
            style = MaterialTheme.typography.bodySmall
        )

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items.size) { idx ->
                val article = items[idx]
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            clickSound()
                            if (readingArticleLink == article.link) {
                                ttsManager.stop()
                                readingArticleLink = ""
                                readingTitle = ""
                                return@clickable
                            }
                            activeArticleIdx = idx
                            readingArticleLink = article.link
                            readingTitle = "Đang tải bài..."
                            scope.launch {
                                try {
                                    val ex = articleExtractor.fetchAndExtract(article.link, article.title)
                                    if (readingArticleLink != article.link) return@launch
                                    readingTitle = ex.title
                                    onArticleLoaded(ex.title, "${ex.title}\n${ex.url}")
                                    onSaveItemsChanged(listOf(ChapterSaveItem(ex.title, text = "${ex.title}. ${ex.text}")))
                                    ttsManager.speak("${ex.title}. ${ex.text}", rate = speechRate, pitch = speechPitch)
                                } catch (t: Throwable) {
                                    if (readingArticleLink == article.link) {
                                        readingArticleLink = ""
                                        readingTitle = ""
                                    }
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
    transportStepSeq: Int = 0,
    transportStepDir: Int = 0,
    listenedBooksStore: ListenedBooksStore? = null,
    onSaveItemsChanged: (List<ChapterSaveItem>) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val clickSound = rememberClickSound()
    val viSources = remember {
        listOf(
            "mtc" to "Mê Truyện Chữ",
            "ws" to "Wikisource",
            "tf" to "Truyện Full",
            "ttv" to "Tàng Thư Viện",
            "mth" to "MeTruyenHot"
        )
    }
    val foreignSources = remember {
        listOf(
            "gb" to "Gutenberg",
            "std" to "Standard Ebooks",
            "ol" to "Open Library",
            "ia" to "Internet Archive",
            "fb" to "Feedbooks",
            "ao3" to "AO3",
            "rr" to "Royal Road"
        )
    }
    val booksCtx = LocalContext.current
    val booksStore = remember(booksCtx) { AppStore(booksCtx) }
    var activeBookTab by remember {
        mutableIntStateOf(booksStore.getInt("books_active_tab", 0).coerceIn(0, 2))
    }
    val sources = remember(activeBookTab) {
        if (activeBookTab == 1) foreignSources else viSources
    }
    val tabSourceKey = if (activeBookTab == 1) "books_selected_source_en" else "books_selected_source_vi"
    val defaultSource = if (activeBookTab == 1) "gb" else "mtc"
    val validSourceIds = remember(sources) { sources.map { it.first }.toSet() }
    var selectedSource by remember(activeBookTab) {
        mutableStateOf(
            booksStore.getString(tabSourceKey, defaultSource).let { saved ->
                if (saved in validSourceIds) saved else defaultSource
            }
        )
    }
    LaunchedEffect(activeBookTab) {
        booksStore.putInt("books_active_tab", activeBookTab)
    }
    val sourceCats = remember(selectedSource) { BookCategories.forSource(selectedSource) }
    var selectedCat by remember(selectedSource) {
        val saved = booksStore.getString("books_selected_cat_$selectedSource", "")
        val initial = if (sourceCats.any { it.first == saved }) saved
            else sourceCats.firstOrNull()?.first.orEmpty()
        mutableStateOf(initial)
    }
    val browseCache = remember { mutableMapOf<String, Pair<List<Triple<String, String, String>>, String>>() }
    var query by remember { mutableStateOf("") }
    var chapterQuery by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Đang tải danh sách...") }
    var results by remember { mutableStateOf<List<Triple<String, String, String>>>(emptyList()) }
    var chapters by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var viewingChapters by remember { mutableStateOf(false) }
    var activeChapterIdx by remember { mutableIntStateOf(-1) }
    var activeBookTitle by remember { mutableStateOf("") }
    var epubParts by remember { mutableStateOf<List<DocPart>>(emptyList()) }
    var autoNextChapter by remember { mutableStateOf(true) }

    LaunchedEffect(selectedSource, selectedCat) {
        if (activeBookTab != 2) booksStore.putString(tabSourceKey, selectedSource)
        if (sourceCats.isNotEmpty()) {
            booksStore.putString("books_selected_cat_$selectedSource", selectedCat)
        }
    }

    suspend fun loadCategoryAuto(src: String, catSlug: String) {
        val cats = BookCategories.forSource(src)
        if (cats.isEmpty()) return
        val catLabel = cats.firstOrNull { it.first == catSlug }?.second ?: catSlug
        val cacheKey = "$src|$catSlug"
        browseCache[cacheKey]?.let { (cachedList, cachedMsg) ->
            results = cachedList
            status = cachedMsg
            return
        }
        status = "Đang tải danh mục '$catLabel'..."
        try {
            val (list, msg) = when (src) {
                "ws" -> {
                    val found = wikisourceClient.browse(catSlug)
                    found.map { Triple(it.title, it.snippet, it.title) } to
                        "Đã tải ${found.size} mục Wikisource '$catLabel'."
                }
                "tf", "mtc", "ttv", "mth" -> {
                    val found = storyLibrary.browseCategory(src, catSlug)
                    found.map { Triple(it.title, src.uppercase(), it.url) } to
                        "Đã tải ${found.size} truyện mục '$catLabel'."
                }
                "gb" -> {
                    val qTopic = if (catSlug.isBlank()) "classics" else catSlug
                    val (found, fallback) = gutenbergClient.search(qTopic)
                    found.map { Triple(it.title, "${it.authors} (${it.lang})", it.epubUrl) } to
                        ("Đã tải ${found.size} sách Gutenberg mục '$catLabel'" + if (fallback) " (OPDS)." else ".")
                }
                else -> {
                    val qTopic = catSlug.replace('-', ' ').replace('_', ' ').ifBlank { "fiction" }
                    val found = foreignBooksClient.search(src, qTopic)
                    found.map { Triple(it.title, it.subtitle, it.url) } to
                        "Đã tải ${found.size} sách/truyện mục '$catLabel'."
                }
            }
            results = list
            status = msg
            if (list.isNotEmpty()) browseCache[cacheKey] = list to msg
        } catch (t: Throwable) {
            DiagLogger.event("books", "Browse [$src][$catSlug] err: ${t.message}")
            status = "Lỗi tải danh mục: ${t.message}"
        }
    }

    LaunchedEffect(activeBookTab, selectedSource, selectedCat, viewingChapters) {
        if (activeBookTab != 2 && !viewingChapters && query.isBlank() && sourceCats.isNotEmpty()) {
            loadCategoryAuto(selectedSource, selectedCat)
        }
    }

    suspend fun playChapterAt(idx: Int, warmup: Boolean = true) {
        val pair = chapters.getOrNull(idx) ?: return
        val (cTitle, cUrl) = pair
        activeChapterIdx = idx
        status = "Đang tải $cTitle (${idx + 1}/${chapters.size})..."
        try {
            val txt = when (selectedSource) {
                "ws" -> wikisourceClient.chapterText(cUrl)
                "rr" -> foreignBooksClient.fetchChapterText(cUrl)
                "gb", "std", "ol", "ia", "fb", "ao3" -> epubParts.getOrNull(idx)?.text
                    ?: throw IllegalStateException("Không tìm thấy nội dung phần này trong ePub.")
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
            DiagLogger.event("books", "Chapter err: ${t.message}")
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

    LaunchedEffect(transportStepSeq) {
        if (transportStepSeq > 0 && chapters.isNotEmpty()) {
            val nextIdx = if (activeChapterIdx in chapters.indices) {
                activeChapterIdx + transportStepDir
            } else {
                if (transportStepDir > 0) 0 else chapters.lastIndex
            }
            if (nextIdx !in chapters.indices) {
                if (transportStepDir > 0) status = "Đã ở chương cuối danh sách."
                return@LaunchedEffect
            }
            playChapterAt(nextIdx)
        }
    }

    val activeSourceLabel = sources.firstOrNull { it.first == selectedSource }?.second ?: "Wikisource"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val bookTabs = remember { listOf(0 to "Sách Việt", 1 to "Nước ngoài", 2 to "Tệp máy") }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            bookTabs.forEach { (idx, label) ->
                FilterChip(
                    selected = activeBookTab == idx,
                    onClick = {
                        clickSound()
                        if (activeBookTab != idx) {
                            ttsManager.stop()
                            activeBookTab = idx
                            results = emptyList()
                            chapters = emptyList()
                            epubParts = emptyList()
                            chapterQuery = ""
                            viewingChapters = false
                            activeChapterIdx = -1
                            query = ""
                        }
                    },
                    label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (activeBookTab == 2) {
            LocalFileReaderSection(
                ttsManager = ttsManager,
                speechRate = speechRate,
                speechPitch = speechPitch,
                speakFinishedSeq = speakFinishedSeq,
                onSaveItemsChanged = onSaveItemsChanged
            )
            return@Column
        }
        SelectorDropdownButton(
            label = "Nguồn sách / truyện",
            selectedText = activeSourceLabel,
            options = sources,
            onSelect = { id ->
                selectedSource = id
                results = emptyList()
                chapters = emptyList()
                epubParts = emptyList()
                chapterQuery = ""
                viewingChapters = false
                activeChapterIdx = -1
            }
        )

        if (sourceCats.isNotEmpty() && !viewingChapters) {
            val activeCatLabel = sourceCats.firstOrNull { it.first == selectedCat }?.second
                ?: sourceCats.first().second
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ClickOutlinedButton(
                    text = "‹",
                    onClick = {
                        val cur = sourceCats.indexOfFirst { it.first == selectedCat }.coerceAtLeast(0)
                        val prev = (cur - 1 + sourceCats.size) % sourceCats.size
                        query = ""
                        selectedCat = sourceCats[prev].first
                    }
                )
                Box(modifier = Modifier.weight(1f)) {
                    SelectorDropdownButton(
                        label = "Thể loại",
                        selectedText = activeCatLabel,
                        options = sourceCats,
                        onSelect = { slug ->
                            query = ""
                            selectedCat = slug
                        }
                    )
                }
                ClickOutlinedButton(
                    text = "›",
                    onClick = {
                        val cur = sourceCats.indexOfFirst { it.first == selectedCat }.coerceAtLeast(0)
                        val next = (cur + 1) % sourceCats.size
                        query = ""
                        selectedCat = sourceCats[next].first
                    }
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
                        DiagLogger.event("books", "Search [$selectedSource] err: ${t.message}")
                            status = "Lỗi: ${t.message}"
                    }
                }
            })

            if (viewingChapters) {
                ClickOutlinedButton(text = "Quay lại", onClick = { viewingChapters = false; chapterQuery = "" })
            }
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
                                                activeBookTitle = title
                                                status = "Đang tải ePub $title..."
                                                val epubFile = foreignBooksClient.downloadEpub(booksCtx, target)
                                                val parsed = DocumentReader.readEpub(epubFile)
                                                val parts = if (selectedSource == "gb") {
                                                    gutenbergClient.cleanLicense(parsed)
                                                } else {
                                                    parsed
                                                }
                                                if (parts.isEmpty()) {
                                                    throw IllegalStateException("Tệp ePub không có nội dung văn bản đọc được.")
                                                }
                                                epubParts = parts
                                                chapters = parts.mapIndexed { i, p -> p.title.ifBlank { "Phần ${i + 1}" } to "$target#$i" }
                                                viewingChapters = true
                                                onSaveItemsChanged(parts.map { p -> ChapterSaveItem(p.title, text = p.text) })
                                                status = "Đã mở ePub: ${parts.size} phần."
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
fun LocalFileReaderSection(
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float,
    speakFinishedSeq: Int = 0,
    onSaveItemsChanged: (List<ChapterSaveItem>) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var content by remember { mutableStateOf("") }
    var docParts by remember { mutableStateOf<List<DocPart>>(emptyList()) }
    var activePartIdx by remember { mutableIntStateOf(-1) }
    var autoNextPart by remember { mutableStateOf(true) }
    var loadedFileName by remember { mutableStateOf("") }
    var isSpeaking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Chọn tệp PDF, DOCX, TXT, ePub hoặc HTML từ máy để đọc (không giới hạn số chương).") }

    fun speakPartAt(idx: Int, warmup: Boolean = true) {
        val part = docParts.getOrNull(idx) ?: return
        activePartIdx = idx
        content = part.text.take(50_000)
        isSpeaking = true
        val label = part.title.ifBlank { "Phần ${idx + 1}" }
        status = "Đang đọc: $label (${idx + 1}/${docParts.size})"
        val speakText = if (docParts.size > 1 && part.title.isNotBlank()) "${part.title}. ${part.text}" else part.text
        ttsManager.speak(speakText, rate = speechRate, pitch = speechPitch, warmup = warmup)
    }

    LaunchedEffect(speakFinishedSeq) {
        if (speakFinishedSeq > 0) {
            if (autoNextPart && docParts.size > 1 && activePartIdx >= 0) {
                val nextIdx = activePartIdx + 1
                if (nextIdx < docParts.size) {
                    speakPartAt(nextIdx, warmup = false)
                } else {
                    isSpeaking = false
                    status = "Đã đọc hết phần cuối (${docParts.size}/${docParts.size})."
                }
            } else {
                isSpeaking = false
            }
        }
    }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        status = "Đang đọc tệp..."
        scope.launch {
            try {
                val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
                val rawDisplayName = try {
                    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                } catch (_: Throwable) { null }.orEmpty()
                val displayName = rawDisplayName.lowercase()
                val baseTitle = rawDisplayName.substringBeforeLast('.').ifBlank { "Tài liệu" }
                val isPdf = mime.contains("pdf") || displayName.endsWith(".pdf")
                val isEpub = mime.contains("epub") || displayName.endsWith(".epub")
                val isDocx = mime.contains("wordprocessingml") || displayName.endsWith(".docx")
                val isHtml = mime.contains("html") || displayName.endsWith(".html") || displayName.endsWith(".htm")

                val parts = when {
                    isPdf -> DocumentReader.readPdfWithOcr(context, uri) { msg -> status = msg }
                    isEpub || isDocx -> {
                        val ext = if (isEpub) "epub" else "docx"
                        val tmp = File(context.cacheDir, "picked_doc.$ext")
                        context.contentResolver.openInputStream(uri)?.use { inp ->
                            tmp.outputStream().use { out -> inp.copyTo(out) }
                        }
                        val parsed = if (isEpub) DocumentReader.readEpub(tmp) else DocumentReader.readDocx(tmp)
                        try { tmp.delete() } catch (_: Throwable) {}
                        parsed
                    }
                    else -> {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                        val decoded = DocumentReader.decodeSmartText(bytes)
                        if (isHtml) DocumentReader.readHtmlFile(baseTitle, decoded)
                        else DocumentReader.readPlainText(baseTitle, decoded)
                    }
                }
                if (parts.isEmpty()) {
                    throw IllegalStateException("Tệp không có nội dung văn bản đọc được.")
                }
                loadedFileName = rawDisplayName.ifBlank { baseTitle }
                docParts = parts
                activePartIdx = 0
                isSpeaking = false
                content = parts[0].text.take(50_000)
                val totalChars = parts.sumOf { it.text.length }
                onSaveItemsChanged(parts.mapIndexed { i, p -> ChapterSaveItem(p.title.ifBlank { "Phần ${i + 1}" }, text = p.text) })
                status = if (parts.size > 1) {
                    "Đã mở $loadedFileName: ${parts.size} phần/chương ($totalChars ký tự, không giới hạn)."
                } else {
                    "Đã mở $loadedFileName: $totalChars ký tự."
                }
            } catch (t: Throwable) {
                status = "Lỗi đọc tệp: ${t.message}"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ClickOutlinedButton(text = "Mở tệp (PDF/DOCX/TXT/ePub)", onClick = {
                docPicker.launch(arrayOf("text/*", "application/pdf", "application/epub+zip", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/zip", "application/octet-stream"))
            })
            if (docParts.isNotEmpty()) {
                ClickOutlinedButton(text = "Xóa", onClick = {
                    ttsManager.stop()
                    isSpeaking = false
                    docParts = emptyList()
                    activePartIdx = -1
                    loadedFileName = ""
                    content = ""
                    onSaveItemsChanged(emptyList())
                    status = "Chọn tệp PDF, DOCX, TXT, ePub hoặc HTML từ máy để đọc (không giới hạn số chương)."
                })
            }
        }
        Text(status, style = MaterialTheme.typography.bodySmall)
        if (docParts.size > 1) {
            val partOptions = remember(docParts) {
                docParts.mapIndexed { i, p -> i to "${i + 1}/${docParts.size}: ${p.title.ifBlank { "Phần ${i + 1}" }}" }
            }
            val currentLabel = partOptions.firstOrNull { it.first == activePartIdx }?.second
                ?: partOptions.first().second
            SelectorDropdownButton(
                label = "Chọn phần / chương (${docParts.size} phần)",
                selectedText = currentLabel,
                options = partOptions,
                onSelect = { idx -> speakPartAt(idx) }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ClickOutlinedButton(
                        text = "‹ Trước",
                        enabled = activePartIdx > 0,
                        onClick = { if (activePartIdx > 0) speakPartAt(activePartIdx - 1) }
                    )
                    ClickOutlinedButton(
                        text = "Sau ›",
                        enabled = activePartIdx in 0 until docParts.lastIndex,
                        onClick = { if (activePartIdx < docParts.lastIndex) speakPartAt(activePartIdx + 1) }
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Tự sang phần", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = autoNextPart, onCheckedChange = { autoNextPart = it })
                }
            }
        }
        if (content.isNotBlank()) {
            ClickButton(
                text = if (isSpeaking) "Dừng" else "Đọc tệp",
                onClick = {
                    if (isSpeaking) {
                        ttsManager.stop()
                        isSpeaking = false
                    } else if (docParts.isNotEmpty()) {
                        val idx = if (activePartIdx in docParts.indices) activePartIdx else 0
                        speakPartAt(idx)
                    }
                }
            )
            Text(
                text = content.take(1500) + if (content.length > 1500) "..." else "",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
fun TextScreen(
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float,
    speakFinishedSeq: Int = 0,
    onSaveItemsChanged: (List<ChapterSaveItem>) -> Unit = {}
) {
    var content by remember { mutableStateOf("") }
    var isSpeaking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Dán hoặc nhập văn bản để đọc (tối đa 50.000 ký tự).") }

    LaunchedEffect(speakFinishedSeq) {
        if (speakFinishedSeq > 0) isSpeaking = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(status, style = MaterialTheme.typography.bodySmall)
        val textMaxChars = 50_000
        OutlinedTextField(
            value = content,
            onValueChange = { raw ->
                val clipped = if (raw.length > textMaxChars) {
                    status = "Văn bản trực tiếp tối đa 50.000 ký tự (đã giữ 50.000 ký tự đầu)."
                    raw.take(textMaxChars)
                } else {
                    if (isSpeaking && raw.isBlank()) {
                        ttsManager.stop()
                        isSpeaking = false
                    }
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            ClickOutlinedButton(
                text = "Xóa",
                enabled = content.isNotEmpty() || isSpeaking,
                onClick = {
                    ttsManager.stop()
                    isSpeaking = false
                    content = ""
                    onSaveItemsChanged(emptyList())
                    status = "Đã xóa văn bản."
                }
            )
        }
        ClickButton(
            text = if (isSpeaking) "Dừng" else "Đọc văn bản",
            enabled = isSpeaking || content.isNotBlank(),
            onClick = {
                if (isSpeaking) {
                    ttsManager.stop()
                    isSpeaking = false
                } else if (content.isNotBlank()) {
                    isSpeaking = true
                    ttsManager.speak(content, rate = speechRate, pitch = speechPitch)
                }
            }
        )
    }
}

@Composable
fun WebScreen(
    articleExtractor: ArticleExtractor,
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float,
    speakFinishedSeq: Int = 0,
    onSaveItemsChanged: (List<ChapterSaveItem>) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var urlInput by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var extractedText by remember { mutableStateOf("") }
    var isSpeaking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Dán địa chỉ https:// để tải và đọc nội dung trang web.") }

    LaunchedEffect(speakFinishedSeq) {
        if (speakFinishedSeq > 0) isSpeaking = false
    }
    DisposableEffect(Unit) {
        onDispose {
            if (isSpeaking) ttsManager.stop()
        }
    }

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
                val rawUrl = urlInput.trim()
                val u = if (rawUrl.isNotEmpty() && !rawUrl.contains("://")) "https://$rawUrl" else rawUrl
                if (!u.startsWith("https://", ignoreCase = true)) {
                    status = "Chỉ hỗ trợ địa chỉ https://"
                    return@ClickButton
                }
                urlInput = u
                status = "Đang tải trang..."
                scope.launch {
                    try {
                        val ex = articleExtractor.fetchAndExtract(u)
                        title = ex.title
                        extractedText = ex.text
                        isSpeaking = false
                        onSaveItemsChanged(listOf(ChapterSaveItem(ex.title.ifBlank { "Trang web" }, text = "${ex.title}. ${ex.text}")))
                        status = "Đã tải (${ex.protocol}): ${ex.title}"
                    } catch (t: Throwable) {
                        status = "Lỗi tải trang: ${t.message}"
                    }
                }
            })
            ClickOutlinedButton(
                text = if (isSpeaking) "Dừng" else "Đọc trang",
                enabled = isSpeaking || extractedText.isNotBlank(),
                onClick = {
                    if (isSpeaking) {
                        ttsManager.stop()
                        isSpeaking = false
                    } else {
                        val full = if (title.isNotBlank()) "$title. $extractedText" else extractedText
                        isSpeaking = true
                        ttsManager.speak(full, rate = speechRate, pitch = speechPitch)
                    }
                }
            )
            ClickOutlinedButton(
                text = "Xóa",
                enabled = urlInput.isNotBlank() || extractedText.isNotBlank(),
                onClick = {
                    if (isSpeaking) {
                        ttsManager.stop()
                        isSpeaking = false
                    }
                    urlInput = ""
                    title = ""
                    extractedText = ""
                    onSaveItemsChanged(emptyList())
                    status = "Dán địa chỉ https:// để tải và đọc nội dung trang web."
                }
            )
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
    speechPitch: Float = 1.0f,
    compassBiasUt: Double = -1.0,
    compassInterference: Boolean = false
) {
    val clickSound = rememberClickSound()
    var tab by remember { mutableIntStateOf(0) } // 0 = La bàn, 1 = Phong thủy
    var sfxOn by remember { mutableStateOf(true) }
    var stereoOnHeadphones by remember { mutableStateOf(true) }
    var autoSpeak by remember { mutableStateOf(true) }
    var sample1 by remember { mutableStateOf<Int?>(null) }
    var sample2 by remember { mutableStateOf<Int?>(null) }
    var sample3 by remember { mutableStateOf<Int?>(null) }
    var ownerDay by remember { mutableIntStateOf(1) }
    var ownerMonth by remember { mutableIntStateOf(1) }
    var ownerYear by remember { mutableIntStateOf(1990) }
    var ownerIsMale by remember { mutableStateOf(true) }
    var buildYear by remember { mutableIntStateOf(java.util.Calendar.getInstance().get(java.util.Calendar.YEAR).coerceIn(1800, 2199)) }
    var showPeriodExplain by remember { mutableStateOf(false) }
    var lastChimeDir by remember { mutableIntStateOf(-1) }
    var lastChimeMs by remember { mutableLongStateOf(0L) }
    var lastSpokenDir by remember { mutableIntStateOf(-1) }
    var lastSpokenDeg by remember { mutableStateOf<Int?>(null) }
    var lastSpokenMs by remember { mutableStateOf(0L) }
    var lastWarnMs by remember { mutableStateOf(0L) }
    var wasOnCourse by remember { mutableStateOf(true) }
    val dir = CompassDirections.directionOf(compassAzimuth)
    val mountain = CompassDirections.mountainOf(compassAzimuth)
    val currentKvKey = CompassDirections.khongVongKey(compassAzimuth)
    val postureVi = when (compassPosture) {
        "upright" -> "Cầm đứng"
        "facedown" -> "Úp mặt"
        else -> "Đặt phẳng"
    }
    val fsContext = LocalContext.current
    val maxOwnerDay = LunarCalendar.maxDaysInMonth(ownerMonth, ownerYear)
    val safeOwnerDay = ownerDay.coerceIn(1, maxOwnerDay)
    val ownerLunar = remember(safeOwnerDay, ownerMonth, ownerYear) {
        LunarCalendar.solarToLunar(safeOwnerDay, ownerMonth, ownerYear)
    }
    val ownerKua = remember(ownerLunar.year, ownerIsMale) {
        LunarCalendar.kuaNumber(ownerLunar.year, ownerIsMale)
    }
    val ownerKuaName = remember(ownerKua) { TuViAssets.kuaName(fsContext, ownerKua) }
    val ownerBatTrachTable = remember(ownerKua) {
        val arr = TuViAssets.loadData(fsContext)?.optJSONObject("BAT_TRACH_TABLE")?.optJSONArray(ownerKua.toString())
        List(8) { i -> arr?.optString(i).orEmpty() }
    }
    val currentBatTrachStar = ownerBatTrachTable.getOrNull(dir.index).orEmpty()
    val goodBatTrachStars = setOf("Sinh Khí", "Thiên Y", "Diên Niên", "Phục Vị")
    val currentBatTrachIsGood = currentBatTrachStar in goodBatTrachStars
    val uiScope = rememberCoroutineScope()
    var pendingSpeakJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var lockedAzimuth by remember { mutableStateOf<Int?>(null) }
    val displayAzimuth = lockedAzimuth ?: compassAzimuth
    val displayDir = CompassDirections.directionOf(displayAzimuth)
    val displayMountain = CompassDirections.mountainOf(displayAzimuth)
    val fsDetail = remember(displayAzimuth) { CompassAssets.explainForDegree(fsContext, displayAzimuth) }
    val fieldWarning = compassInterference || (compassFieldUt >= 0 && (compassFieldUt < 20.0 || compassFieldUt > 65.0))

    LaunchedEffect(Unit) {
        if (!compassRunning) onToggleCompass()
    }
    DisposableEffect(Unit) {
        onDispose {
            pendingSpeakJob?.cancel()
            if (compassRunning) onToggleCompass()
        }
    }

    LaunchedEffect(compassRunning, lockedAzimuth, compassAzimuth, compassPosture, tab) {
        if (!compassRunning) {
            lastChimeDir = -1
            lastChimeMs = 0L
            lastSpokenDir = -1
            lastSpokenDeg = null
            lastSpokenMs = 0L
            lastWarnMs = 0L
            wasOnCourse = true
            return@LaunchedEffect
        }
        if (compassPosture == "facedown") return@LaunchedEffect
        val now = System.currentTimeMillis()
        val targetLock = lockedAzimuth
        if (targetLock != null) {
            val (onCourse, hintText) = CompassDirections.headingLockHint(compassAzimuth, targetLock)
            if (!onCourse) {
                wasOnCourse = false
                if (autoSpeak && now - lastSpokenMs >= 3000L) {
                    val prevDeg = lastSpokenDeg
                    if (prevDeg == null || CompassDirections.degDelta(compassAzimuth, prevDeg) >= 12) {
                        lastSpokenDeg = compassAzimuth
                        lastSpokenMs = now
                        ttsManager.speak(hintText, rate = speechRate, pitch = speechPitch)
                    }
                }
            } else if (!wasOnCourse) {
                wasOnCourse = true
                if (sfxOn && now - lastChimeMs >= 400L) {
                    lastChimeMs = now
                    SynthSfx.playLockConfirmChime()
                }
                if (autoSpeak && now - lastSpokenMs >= 2000L) {
                    lastSpokenDeg = compassAzimuth
                    lastSpokenMs = now
                    ttsManager.speak("Đã về đúng hướng đã khóa.", rate = speechRate, pitch = speechPitch)
                }
            }
            return@LaunchedEffect
        }

        // Cảnh báo Không Vong riêng ở tab Phong thủy: Đại = 3 tiếng trầm đục, Tiểu = 2 tiếng trầm đục
        if (tab == 1 && (currentKvKey == "dai" || currentKvKey == "tieu") && now - lastWarnMs >= 2600L) {
            lastWarnMs = now
            if (sfxOn) {
                if (currentKvKey == "dai") SynthSfx.playDaiKhongVongTone()
                else SynthSfx.playTieuKhongVongTone()
            }
            if (autoSpeak) {
                pendingSpeakJob?.cancel()
                val warnTitle = if (currentKvKey == "dai") "Đại Không Vong" else "Tiểu Không Vong"
                val delayMs = if (sfxOn) 240L else 0L
                val snapDeg = compassAzimuth
                val snapMountain = mountain
                lastSpokenMs = now
                lastSpokenDeg = snapDeg
                pendingSpeakJob = uiScope.launch {
                    if (delayMs > 0L) kotlinx.coroutines.delay(delayMs)
                    ttsManager.speak(
                        "Cảnh báo $warnTitle, $snapDeg độ, giáp sơn $snapMountain",
                        rate = speechRate,
                        pitch = speechPitch
                    )
                }
            }
            return@LaunchedEffect
        }

        // Đồng bộ 100% chuông & giọng đọc khi đổi sang hướng khác (đệm chống rung ±3°, nghỉ >= 400ms).
        // Khi vẫn ở trong cùng một hướng (di chuyển >= 20°): chỉ đọc giọng, KHÔNG kêu chuông.
        val centerDeg = dir.index * 45
        val distFromCenter = CompassDirections.degDelta(compassAzimuth, centerDeg)
        val enteredNewDirection = dir.index != lastChimeDir && distFromCenter <= 19.5 && now - lastChimeMs >= 400L

        if (enteredNewDirection) {
            lastChimeDir = dir.index
            lastChimeMs = now
            lastSpokenDir = dir.index
            lastSpokenDeg = compassAzimuth
            lastSpokenMs = now
            if (sfxOn) {
                SynthSfx.playCompassDirectionChime(dir.index, fsContext, stereoOnHeadphones)
            }
            if (autoSpeak) {
                pendingSpeakJob?.cancel()
                val btSuffix = if (tab == 1 && currentBatTrachStar.isNotBlank()) {
                    val quality = if (currentBatTrachIsGood) "hướng tốt" else "hướng xấu"
                    ", cung $currentBatTrachStar ($quality)"
                } else ""
                val spoken = if (tab == 0) {
                    "$compassAzimuth độ, hướng ${dir.name}"
                } else {
                    "$compassAzimuth độ, hướng ${dir.name}, sơn $mountain, quẻ ${dir.trigram}, hành ${dir.element}$btSuffix"
                }
                val delayMs = if (sfxOn) 180L else 0L
                pendingSpeakJob = uiScope.launch {
                    if (delayMs > 0L) kotlinx.coroutines.delay(delayMs)
                    ttsManager.speak(spoken, rate = speechRate, pitch = speechPitch)
                }
            }
            return@LaunchedEffect
        }

        val prevDeg = lastSpokenDeg
        val movedWithinSameDir = dir.index == lastSpokenDir &&
            (prevDeg == null || CompassDirections.degDelta(compassAzimuth, prevDeg) >= 20)
        if (movedWithinSameDir && autoSpeak && now - lastSpokenMs >= 3000L) {
            lastSpokenDeg = compassAzimuth
            lastSpokenMs = now
            val btSuffix = if (tab == 1 && currentBatTrachStar.isNotBlank()) {
                val quality = if (currentBatTrachIsGood) "hướng tốt" else "hướng xấu"
                ", cung $currentBatTrachStar ($quality)"
            } else ""
            val spoken = if (tab == 0) {
                "$compassAzimuth độ, hướng ${dir.name}"
            } else {
                "$compassAzimuth độ, hướng ${dir.name}, sơn $mountain$btSuffix"
            }
            ttsManager.speak(spoken, rate = speechRate, pitch = speechPitch)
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
                Text(
                    text = lockedAzimuth?.let { locked ->
                        val (_, hintTxt) = CompassDirections.headingLockHint(compassAzimuth, locked)
                        "Khóa ${displayDir.name} ${displayAzimuth}° · $hintTxt"
                    } ?: compassStatus,
                    style = MaterialTheme.typography.bodySmall
                )
                if (fieldWarning) {
                    Text(
                        text = if (compassBiasUt >= 60.0) {
                            "Cảnh báo nhiễu từ/nam châm (lệch ${compassBiasUt} µT, từ trường ${compassFieldUt} µT) — hãy tránh xa loa, sắt hoặc ốp nam châm và xoay máy hình số 8."
                        } else {
                            "Cảnh báo nhiễu từ trường (${compassFieldUt} µT) — hãy xoay điện thoại theo hình số 8 để hiệu chuẩn lại cảm biến."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            clickSound()
                            ttsManager.speak(
                                "${displayAzimuth} độ, hướng ${displayDir.name}",
                                rate = speechRate,
                                pitch = speechPitch
                            )
                        }
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${displayAzimuth}° — ${displayDir.name}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text("Tư thế: $postureVi · Từ trường: ${if (compassFieldUt >= 0) "$compassFieldUt µT" else "—"}")
                        Text("Chạm vào thẻ này để nghe đọc hướng hiện tại", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClickButton(
                        text = if (lockedAzimuth != null) "Mở khóa hướng" else "Khóa hướng",
                        onClick = {
                            if (lockedAzimuth == null) {
                                lockedAzimuth = compassAzimuth
                                wasOnCourse = true
                                lastSpokenDeg = compassAzimuth
                            } else {
                                lockedAzimuth = null
                                lastSpokenDir = -1
                                lastSpokenDeg = null
                            }
                        }
                    )
                    ClickOutlinedButton(
                        text = if (compassRunning) "Tạm dừng" else "Bật lại",
                        onClick = onToggleCompass
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClickOutlinedButton(text = "Thử chuông đồng", onClick = {
                        SynthSfx.playCompassDirectionChime(displayDir.index, fsContext, stereoOnHeadphones)
                    })
                    ClickOutlinedButton(text = "Tiểu KV (2)", onClick = {
                        SynthSfx.playTieuKhongVongTone()
                    })
                    ClickOutlinedButton(text = "Đại KV (3)", onClick = {
                        SynthSfx.playDaiKhongVongTone()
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
                            Text("Lia chuông trái/phải khi đeo tai nghe", modifier = Modifier.weight(1f))
                            Switch(checked = stereoOnHeadphones, onCheckedChange = { stereoOnHeadphones = it })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Tự động đọc hướng khi xoay máy", modifier = Modifier.weight(1f))
                            Switch(checked = autoSpeak, onCheckedChange = { autoSpeak = it })
                        }
                    }
                }
            } else {
                val toaDeg = CompassDirections.toaDegOf(displayAzimuth)
                val toaMountain = CompassDirections.mountainOf(toaDeg)
                val kvKey = CompassDirections.khongVongKey(displayAzimuth)
                val kvLabel = when (kvKey) {
                    "dai" -> "Đại Không Vong (giáp ranh 2 quái — nên tránh)"
                    "tieu" -> "Tiểu Không Vong (giáp ranh 2 sơn — khí yếu)"
                    "sat" -> "Sát tuyến (gần biên sơn — cần đo kỹ)"
                    "kiem" -> "Kiêm hướng (lai pha sơn bên cạnh)"
                    else -> "Chính hướng (khí thuần trong sơn)"
                }
                val kvIsWarn = kvKey == "dai" || kvKey == "tieu" || kvKey == "sat"
                val threeNeedles = CompassDirections.threeNeedlesOf(displayAzimuth.toDouble())
                val phanKim = CompassDirections.phanKimOf(displayAzimuth.toDouble())
                val mountainGloss = CompassDirections.glossForMountain(displayMountain)

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Tọa $toaMountain ($toaDeg°) — Hướng $displayMountain ($displayAzimuth°)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text("Hướng ${displayDir.name} · Quẻ ${displayDir.trigram} · Hành ${displayDir.element}")
                        if (mountainGloss.isNotBlank()) {
                            Text(mountainGloss, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            text = "Tuyến: $kvLabel",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = if (kvIsWarn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                        ClickOutlinedButton(
                            text = "Đọc phân tích phong thủy",
                            onClick = {
                                ttsManager.speak(
                                    CompassDirections.describeForSpeech(displayAzimuth) + " Tuyến $kvLabel.",
                                    rate = speechRate,
                                    pitch = speechPitch
                                )
                            }
                        )
                    }
                }

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Tam Châm & 120 Phân Kim", fontWeight = FontWeight.Bold)
                        Text("Địa Bàn (Chính châm): ${threeNeedles.diaBan}", style = MaterialTheme.typography.bodyMedium)
                        Text("Nhân Bàn (Trung châm -7,5°): ${threeNeedles.nhanBan}", style = MaterialTheme.typography.bodyMedium)
                        Text("Thiên Bàn (Phùng châm +7,5°): ${threeNeedles.thienBan}", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Phân Kim #${phanKim.index120}: ${phanKim.label} — ${phanKim.status}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (phanKim.isGood) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                        Text(phanKim.advice, style = MaterialTheme.typography.bodySmall)
                    }
                }

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Đo 3 điểm lấy trung bình", fontWeight = FontWeight.Bold)
                        Text(
                            "Đứng cách tường 1–2 m, tránh cổng sắt/tủ điện. Ghi 3 điểm (trái, giữa, phải mặt tiền) để kiểm tra nhiễu từ.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            ClickOutlinedButton(
                                text = if (sample1 != null) "Đ1: ${sample1}°" else "Lưu Đ1",
                                onClick = { sample1 = compassAzimuth },
                                modifier = Modifier.weight(1f)
                            )
                            ClickOutlinedButton(
                                text = if (sample2 != null) "Đ2: ${sample2}°" else "Lưu Đ2",
                                onClick = { sample2 = compassAzimuth },
                                modifier = Modifier.weight(1f)
                            )
                            ClickOutlinedButton(
                                text = if (sample3 != null) "Đ3: ${sample3}°" else "Lưu Đ3",
                                onClick = { sample3 = compassAzimuth },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        val samples = listOfNotNull(sample1, sample2, sample3)
                        if (samples.isNotEmpty()) {
                            val radList = samples.map { Math.toRadians(it.toDouble()) }
                            val sumSin = radList.sumOf { kotlin.math.sin(it) }
                            val sumCos = radList.sumOf { kotlin.math.cos(it) }
                            val avgDeg = ((Math.toDegrees(kotlin.math.atan2(sumSin, sumCos)) + 360.0) % 360.0)
                                .let { kotlin.math.round(it).toInt() % 360 }
                            val avgMountain = CompassDirections.mountainOf(avgDeg)
                            val avgToa = CompassDirections.mountainOf(CompassDirections.toaDegOf(avgDeg))
                            var maxSpread = 0
                            for (i in samples.indices) {
                                for (j in i + 1 until samples.size) {
                                    val d = CompassDirections.degDelta(samples[i], samples[j])
                                    if (d > maxSpread) maxSpread = d
                                }
                            }
                            val spreadNote = if (samples.size < 2) {
                                "Đã lưu ${samples.size}/3 điểm."
                            } else if (maxSpread <= 3) {
                                "Lệch tối đa ${maxSpread}° — độ tin cậy tốt."
                            } else {
                                "Lệch tối đa ${maxSpread}° (> 3°) — nghi ngờ nhiễu từ, nên đo lại."
                            }
                            Text(
                                "Trung bình (${samples.size}/3): $avgDeg° (Tọa $avgToa — Hướng $avgMountain)",
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                spreadNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (samples.size >= 2 && maxSpread > 3) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ClickButton(
                                    text = "Đọc kết quả đo",
                                    onClick = {
                                        ttsManager.speak(
                                            "Kết quả trung bình ${samples.size} điểm là $avgDeg độ, tọa $avgToa, hướng $avgMountain. $spreadNote",
                                            rate = speechRate,
                                            pitch = speechPitch
                                        )
                                    }
                                )
                                ClickOutlinedButton(
                                    text = "Đặt lại",
                                    onClick = {
                                        sample1 = null
                                        sample2 = null
                                        sample3 = null
                                    }
                                )
                            }
                        }
                    }
                }

                val displayBtStar = ownerBatTrachTable.getOrNull(displayDir.index).orEmpty()
                val displayBtGood = displayBtStar in goodBatTrachStars
                val dayOptions = (1..maxOwnerDay).map { "$it" }
                val monthOptions = (1..12).map { "Tháng $it" }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            clickSound()
                            if (displayBtStar.isNotBlank()) {
                                val q = if (displayBtGood) "hướng tốt" else "hướng xấu"
                                ttsManager.speak(
                                    "Gia chủ mệnh $ownerKuaName, âm lịch năm ${ownerLunar.year}. Hướng ${displayDir.name} thuộc cung $displayBtStar, $q.",
                                    rate = speechRate,
                                    pitch = speechPitch
                                )
                            }
                        }
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Gia chủ & Bát Trạch", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = ownerIsMale, onClick = { clickSound(); ownerIsMale = true }, label = { Text("Nam") })
                            FilterChip(selected = !ownerIsMale, onClick = { clickSound(); ownerIsMale = false }, label = { Text("Nữ") })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            SelectorDropdownButton(
                                label = "Ngày sinh",
                                selectedText = "$safeOwnerDay",
                                options = dayOptions.mapIndexed { idx, s -> idx to s },
                                onSelect = { ownerDay = it + 1 },
                                modifier = Modifier.weight(1f)
                            )
                            SelectorDropdownButton(
                                label = "Tháng sinh",
                                selectedText = "$ownerMonth",
                                options = monthOptions.mapIndexed { idx, s -> idx to s },
                                onSelect = { ownerMonth = it + 1 },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        YearInputField(
                            label = "Năm sinh dương lịch",
                            year = ownerYear,
                            onYearChange = { ownerYear = it }
                        )
                        if (displayBtStar.isNotBlank()) {
                            Text(
                                "Cung phi: $ownerKuaName (ÂL ${LunarCalendar.canChiYear(ownerLunar.year)} ${ownerLunar.year})",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "Hướng ${displayDir.name}: $displayBtStar (${if (displayBtGood) "Hướng tốt" else "Hướng xấu"})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (displayBtGood) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                val fsChart = remember(buildYear, displayAzimuth) {
                    FlyingStarEngine.buildChart(buildYear, displayAzimuth, currentPeriod = 9)
                }
                val facingPalaceNum = FlyingStarEngine.dirIndexToPalace(displayDir.index)

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Năm vận & Huyền Không Phi Tinh", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            TextButton(onClick = { clickSound(); showPeriodExplain = !showPeriodExplain }) {
                                Text(if (showPeriodExplain) "Ẩn giải thích" else "Giải thích năm vận")
                            }
                        }
                        if (showPeriodExplain) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Năm vận là gì?", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    Text(
                                        "Huyền Không Phi Tinh chia thời gian thành 9 Vận (Cửu Vận), mỗi Vận kéo dài 20 năm. Năm ngôi nhà xây xong hoặc nhập trạch quyết định sao đương vận nhập Trung cung:",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        "• Vận 7: 1984–2003  ·  Vận 8: 2004–2023\n• Vận 9 (hiện tại): 2024–2043  ·  Vận 1 tiếp: 2044–2063",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        "Trong mỗi ô tinh bàn: số giữa bên dưới là Vận tinh, trên-trái là Sơn tinh (chủ nhân đinh/sức khỏe), trên-phải là Hướng tinh (chủ tài lộc/công việc).",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                        YearInputField(
                            label = "Năm xây dựng / nhập trạch",
                            year = buildYear,
                            onYearChange = { buildYear = it },
                            showCanChi = false
                        )
                        if (fsChart != null) {
                            Text(
                                "Vận ${fsChart.period} (${fsChart.periodStart}–${fsChart.periodEnd}) · ${fsChart.patternName}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "Tọa ${fsChart.sittingMountain} (${fsChart.sittingMeta.nguyenLong}, ${if (fsChart.sittingMeta.isYang) "Dương" else "Âm"}) → Hướng ${fsChart.facingMountain} (${fsChart.facingMeta.nguyenLong}, ${if (fsChart.facingMeta.isYang) "Dương" else "Âm"})",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(fsChart.patternSummary, style = MaterialTheme.typography.bodySmall)
                            Text(fsChart.currentPeriodNote, style = MaterialTheme.typography.bodySmall)

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                FlyingStarEngine.GRID_LAYOUT.forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                                        row.forEach { pNum ->
                                            val ps = fsChart.palaces[pNum]
                                            val isFacing = pNum == facingPalaceNum
                                            val bg = if (isFacing) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            }
                                            Surface(
                                                color = bg,
                                                shape = MaterialTheme.shapes.small,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally
                                                ) {
                                                    if (ps != null) {
                                                        Text(
                                                            "${ps.sonStar} · ${ps.huongStar}",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                        Text(
                                                            "${ps.vanStar} (${ps.palaceName})",
                                                            style = MaterialTheme.typography.labelSmall
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            val fp = fsChart.palaces[facingPalaceNum]
                            if (fp != null) {
                                val pairNote = FlyingStarEngine.pairComment(fp.sonStar, fp.huongStar)
                                Text(
                                    "Cung Hướng (${fp.palaceName} – ${fp.dirName}): Sơn tinh ${fp.sonStar} (${FlyingStarEngine.starRoleInPeriod(fp.sonStar, 9)}), Hướng tinh ${fp.huongStar} (${FlyingStarEngine.starRoleInPeriod(fp.huongStar, 9)}).",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (pairNote.isNotBlank()) {
                                    Text(pairNote, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                }
                                ClickOutlinedButton(
                                    text = "Đọc tinh bàn Vận ${fsChart.period}",
                                    onClick = {
                                        val speakTxt = "Nhà xây năm ${fsChart.buildYear}, thuộc Vận ${fsChart.period}, tọa ${fsChart.sittingMountain} hướng ${fsChart.facingMountain}. " +
                                            "Cách cục ${fsChart.patternName}. ${fsChart.patternSummary} " +
                                            "Cung hướng ${fp.palaceName} có Sơn tinh ${fp.sonStar} và Hướng tinh ${fp.huongStar}. " +
                                            pairNote
                                        ttsManager.speak(speakTxt, rate = speechRate, pitch = speechPitch)
                                    }
                                )
                            }
                        }
                    }
                }

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Giải nghĩa sơn $displayMountain", fontWeight = FontWeight.Bold)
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
private fun InterpretationExpandAndSpeakCard(
    title: String,
    shortLines: List<String>,
    detailLines: List<String>,
    speechText: String,
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float,
    speakFinishedSeq: Int,
    resetKey: Any? = null
) {
    var expanded by remember(resetKey) { mutableStateOf(false) }
    var isSpeaking by remember(resetKey) { mutableStateOf(false) }
    LaunchedEffect(speakFinishedSeq) {
        if (isSpeaking) isSpeaking = false
    }
    DisposableEffect(resetKey) {
        onDispose {
            if (isSpeaking) {
                ttsManager.stop()
                isSpeaking = false
            }
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            shortLines.filter { it.isNotBlank() }.forEach { line ->
                Text(line, style = MaterialTheme.typography.bodyMedium)
            }
            if (detailLines.isNotEmpty() || speechText.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (detailLines.isNotEmpty()) {
                        ClickOutlinedButton(
                            text = if (expanded) "Ẩn luận giải" else "Xem luận giải thêm",
                            onClick = { expanded = !expanded },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    ClickButton(
                        text = if (isSpeaking) "Dừng" else "Nghe",
                        onClick = {
                            if (isSpeaking) {
                                ttsManager.stop()
                                isSpeaking = false
                            } else {
                                val textToRead = speechText.trim()
                                if (textToRead.isNotEmpty()) {
                                    isSpeaking = true
                                    ttsManager.speak(textToRead, rate = speechRate, pitch = speechPitch)
                                }
                            }
                        }
                    )
                }
            }
            if (expanded && detailLines.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    detailLines.filter { it.isNotBlank() }.forEach { line ->
                        Text(line, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun IChingScreen(
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float = 1.0f,
    speakFinishedSeq: Int = 0
) {
    val icContext = LocalContext.current
    var result by remember { mutableStateOf<IChingCastResult?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Gieo quẻ Kinh Dịch", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        ClickButton(text = "Gieo quẻ", onClick = {
            ttsManager.stop()
            SynthSfx.playCoinToss()
            result = IChingEngine.castHexagram()
        })
        val allHex = remember { IChingAssets.allHexagramsSorted(icContext) }
        var browseHexNum by remember { mutableIntStateOf(1) }
        val browseHexOptions = remember(allHex) { allHex.map { it.number to "${it.number}. ${it.name}" } }
        val browseHexLabel = browseHexOptions.firstOrNull { it.first == browseHexNum }?.second ?: "1. Thuần Càn"
        if (allHex.isNotEmpty()) {
            SelectorDropdownButton(
                label = "Tra cứu nhanh 64 quẻ",
                selectedText = browseHexLabel,
                options = browseHexOptions,
                onSelect = { num ->
                    browseHexNum = num
                    val found = allHex.firstOrNull { it.number == num }
                    val bits = IChingEngine.HEXAGRAM_NAMES.entries.firstOrNull {
                        it.value.substringBefore('.').trim().toIntOrNull() == num
                    }?.key
                    if (found != null && bits != null) {
                        result = IChingCastResult(
                            linesBottomToTop = bits.map { if (it == '1') 7 else 8 },
                            primaryBits = bits,
                            transformedBits = bits,
                            movingLines = emptyList(),
                            primaryName = "${found.number}. ${found.name}",
                            transformedName = "${found.number}. ${found.name}"
                        )
                    }
                }
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            result?.let { r ->
                val primaryDetail = remember(r.primaryName) { IChingAssets.detailByName(icContext, r.primaryName) }
                val transDetail = remember(r.transformedName) { IChingAssets.detailByName(icContext, r.transformedName) }
                val movingTxt = if (r.movingLines.isEmpty()) "Không có hào động" else "Hào động: ${r.movingLines.joinToString(", ")}"
                val shortLines = buildList {
                    add("Hào (dưới lên trên): ${r.linesBottomToTop.joinToString(" - ")}")
                    add(movingTxt)
                    add("Quẻ biến: ${r.transformedName}")
                    if (primaryDetail != null && primaryDetail.judgement.isNotBlank()) {
                        add(primaryDetail.judgement)
                    }
                }
                val lowerTri = remember(r.primaryBits) { IChingAssets.trigramOf(icContext, r.primaryBits.take(3)) }
                val upperTri = remember(r.primaryBits) { IChingAssets.trigramOf(icContext, r.primaryBits.drop(3)) }
                val palace = remember(r.primaryBits) { IChingAssets.palaceTheUng(icContext, r.primaryBits) }
                val detailLines = buildList {
                    if (upperTri != null && lowerTri != null) {
                        add("Ngoại quái (trên): ${upperTri.symbol} ${upperTri.name} (${upperTri.han}, ${upperTri.element} · ${upperTri.nature}) · Nội quái (dưới): ${lowerTri.symbol} ${lowerTri.name} (${lowerTri.han}, ${lowerTri.element} · ${lowerTri.nature})")
                    }
                    if (palace != null) {
                        add("Bát cung: Cung ${palace.palaceName} · ${palace.stageName} · Hào Thế: ${palace.theLine} · Hào Ứng: ${palace.ungLine}")
                    }
                    if (primaryDetail != null) {
                        if (primaryDetail.han.isNotBlank()) add("Chữ Hán quẻ chính: ${primaryDetail.han}")
                        if (primaryDetail.image.isNotBlank()) add("Lời khuyên / Tượng quẻ chính: ${primaryDetail.image}")
                    }
                    for (pos in r.movingLines) {
                        val isYang = r.primaryBits.getOrNull(pos - 1) == '1'
                        val label = IChingAssets.lineLabel(pos, isYang)
                        val meaning = IChingAssets.linePositionMeaning(icContext, pos)
                        if (meaning.isNotBlank()) add("Hào động $label (vị trí $pos): $meaning")
                    }
                    if (r.transformedName != r.primaryName && transDetail != null) {
                        val hanPart = if (transDetail.han.isNotBlank()) " (${transDetail.han})" else ""
                        add("Quẻ biến ${r.transformedName}$hanPart:")
                        if (transDetail.judgement.isNotBlank()) add(transDetail.judgement)
                        if (transDetail.image.isNotBlank()) add(transDetail.image)
                    }
                    add("Nguồn tham khảo cổ thư: Chu Dịch / Kinh Dịch (ưu tiên bản Ngô Tất Tố, NXB Văn Học; đối chiếu Nguyễn Hiến Lê, Phan Bội Châu).")
                }
                val fullSpeech = buildString {
                    append("Quẻ chính: ").append(r.primaryName).append(". ")
                    append(movingTxt).append(". ")
                    if (primaryDetail != null) {
                        if (primaryDetail.judgement.isNotBlank()) append(primaryDetail.judgement).append(" ")
                        if (primaryDetail.image.isNotBlank()) append(primaryDetail.image).append(" ")
                    }
                    if (r.transformedName != r.primaryName) {
                        append("Quẻ biến: ").append(r.transformedName).append(". ")
                        if (transDetail != null) {
                            if (transDetail.judgement.isNotBlank()) append(transDetail.judgement).append(" ")
                            if (transDetail.image.isNotBlank()) append(transDetail.image)
                        }
                    }
                }
                InterpretationExpandAndSpeakCard(
                    title = "Quẻ chính: ${r.primaryName}",
                    shortLines = shortLines,
                    detailLines = detailLines,
                    speechText = fullSpeech,
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = r.linesBottomToTop.joinToString("-")
                )
            }
        }
    }
}

@Composable
fun TuViScreen(
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float = 1.0f,
    speakFinishedSeq: Int = 0
) {
    val context = LocalContext.current
    val clickSound = rememberClickSound()
    val cal = remember { Calendar.getInstance() }
    val currentDay = remember { cal.get(Calendar.DAY_OF_MONTH) }
    val currentMonth = remember { cal.get(Calendar.MONTH) + 1 }
    val currentYear = remember { cal.get(Calendar.YEAR) }
    val currentHourIdx = remember { ((cal.get(Calendar.HOUR_OF_DAY) + 1) / 2) % 12 }
    val currentLunarYear = remember(currentDay, currentMonth, currentYear) {
        LunarCalendar.solarToLunar(currentDay, currentMonth, currentYear).year
    }

    // 4 tab cố định giống bản cũ: 0=Ngày tốt, 1=Xem tuổi, 2=Hợp tuổi, 3=Lá số
    var tab by remember { mutableIntStateOf(0) }

    // Khung riêng cho tab Ngày tốt (không làm nhảy năm xem bên Xem tuổi / Lá số)
    var viewDay by remember { mutableIntStateOf(currentDay) }
    var viewMonth by remember { mutableIntStateOf(currentMonth) }
    var viewYear by remember { mutableIntStateOf(currentYear) }
    var viewHourIdx by remember { mutableIntStateOf(currentHourIdx) }

    // Ngày/tháng/năm/giờ sinh dương lịch (dùng chung cho Lá số & Xem tuổi, tự quy đổi ÂL)
    var birthDay by remember { mutableIntStateOf(15) }
    var birthMonth by remember { mutableIntStateOf(6) }
    var birthYear by remember { mutableIntStateOf(1990) }
    var birthHourIdx by remember { mutableIntStateOf(0) }
    var isMale by remember { mutableStateOf(true) }

    // Năm xem riêng cho tab Xem tuổi & Lá số (tính theo năm Âm lịch cho nhất quán)
    var targetLunarYear by remember { mutableIntStateOf(currentLunarYear) }

    // Khung riêng cho tab Hợp tuổi: cả 2 người A & B đều thống nhất theo năm sinh Âm lịch
    var compatYearA by remember { mutableIntStateOf(1990) }
    var compatMaleA by remember { mutableStateOf(true) }
    var compatYearB by remember { mutableIntStateOf(1992) }
    var compatMaleB by remember { mutableStateOf(false) }

    val monthOptions = remember { (1..12).map { m -> m to "Tháng $m" } }
    val hourOptions = remember {
        LunarCalendar.CHI.mapIndexed { idx, chi ->
            idx to "Giờ $chi (${LunarCalendar.HOUR_RANGES[idx]})"
        }
    }
    val genderOptions = remember { listOf(true to "Nam", false to "Nữ") }

    val maxViewDay = LunarCalendar.maxDaysInMonth(viewMonth, viewYear)
    val safeViewDay = viewDay.coerceIn(1, maxViewDay)
    val viewDayOptions = remember(maxViewDay) { (1..maxViewDay).map { d -> d to "Ngày $d" } }

    val maxBirthDay = LunarCalendar.maxDaysInMonth(birthMonth, birthYear)
    val safeBirthDay = birthDay.coerceIn(1, maxBirthDay)
    val birthDayOptions = remember(maxBirthDay) { (1..maxBirthDay).map { d -> d to "Ngày $d" } }

    val dayAlmanac = remember(safeViewDay, viewMonth, viewYear, viewHourIdx) {
        LunarCalendar.evaluateDay(safeViewDay, viewMonth, viewYear, viewHourIdx)
    }
    val birthAlmanac = remember(safeBirthDay, birthMonth, birthYear, birthHourIdx) {
        LunarCalendar.evaluateDay(safeBirthDay, birthMonth, birthYear, birthHourIdx)
    }
    val birthLunarYear = birthAlmanac.lunar.year
    val hk = remember(dayAlmanac.lunar.year) { RitualCatalog.hanhKhienForYear(dayAlmanac.lunar.year) }

    // Mọi phép tính Xem tuổi đều dùng năm Âm lịch đồng nhất (tránh lệch trước Tết)
    val tuoiMu = LunarCalendar.tuoiMu(birthLunarYear, targetLunarYear)
    val kimLau = LunarCalendar.checkKimLau(tuoiMu)
    val hoangOc = LunarCalendar.checkHoangOc(tuoiMu)
    val tamTai = LunarCalendar.isTamTai(birthLunarYear, targetLunarYear)
    val saoChieu = remember(context, tuoiMu, isMale) { TuViAssets.saoCuuDieu(context, tuoiMu, isMale) }
    val kuaOwner = LunarCalendar.kuaNumber(birthLunarYear, isMale)
    val kuaNameOwner = remember(context, kuaOwner) { TuViAssets.kuaName(context, kuaOwner) }

    // Hợp tuổi: cả hai bên A và B cùng dùng năm sinh Âm lịch
    val kuaA = LunarCalendar.kuaNumber(compatYearA, compatMaleA)
    val kuaNameA = remember(context, kuaA) { TuViAssets.kuaName(context, kuaA) }
    val kuaB = LunarCalendar.kuaNumber(compatYearB, compatMaleB)
    val kuaNameB = remember(context, kuaB) { TuViAssets.kuaName(context, kuaB) }

    val fixedTabs = listOf("Ngày tốt", "Xem tuổi", "Hợp tuổi", "Lá số")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Tử Vi & Xem tuổi", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            fixedTabs.forEachIndexed { idx, label ->
                val selected = tab == idx
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            clickSound()
                            tab = idx
                        }
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp)
                    )
                }
            }
        }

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
                        selectedText = "$safeViewDay",
                        options = viewDayOptions,
                        onSelect = { viewDay = it },
                        modifier = Modifier.weight(1f)
                    )
                    SelectorDropdownButton(
                        label = "Tháng",
                        selectedText = "$viewMonth",
                        options = monthOptions,
                        onSelect = { viewMonth = it },
                        modifier = Modifier.weight(1f)
                    )
                }
                YearInputField(
                    label = "Năm xem dương lịch",
                    year = viewYear,
                    onYearChange = { viewYear = it }
                )
                SelectorDropdownButton(
                    label = "Giờ",
                    selectedText = "${LunarCalendar.CHI[viewHourIdx]} (${LunarCalendar.HOUR_RANGES[viewHourIdx]})",
                    options = hourOptions,
                    onSelect = { viewHourIdx = it }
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
                val shortDay = listOf(
                    "Âm lịch: ${dayAlmanac.lunar.day}/${dayAlmanac.lunar.month}$leapLabel/${dayAlmanac.lunar.year} — ${dayAlmanac.yearCanChi}",
                    "Tiết khí: ${dayAlmanac.tietKhi24} · Ngày ${dayAlmanac.dayCanChi} (${dayAlmanac.dayNapAm})",
                    "Trực ${dayAlmanac.trucName} · Sao ${dayAlmanac.star28Name} (${dayAlmanac.star28Nature}) · ${dayAlmanac.lucDieuName}"
                )
                val folkWarnings = buildList {
                    if (dayAlmanac.isDuongCongKy) add("Dương Công Kỵ Nhật")
                    if (dayAlmanac.isTamNuong) add("Tam Nương")
                    if (dayAlmanac.isNguyetKy) add("Nguyệt Kỵ")
                }
                val folkText = if (folkWarnings.isEmpty()) "Không phạm Dương Công / Tam Nương / Nguyệt Kỵ."
                    else "Cảnh báo dân gian (Ngọc Hạp Thông Thư): ${folkWarnings.joinToString(", ")}."
                val travel = dayAlmanac.selectedHourTravel
                val travelKind = if (travel.isGood) "Cát" else "Hung"
                val all12Summary = dayAlmanac.allHours.joinToString("; ") { h ->
                    val kind = if (h.isHoangDao) "HĐ" else "Hắc Đạo"
                    "${h.chi} (${h.range}): ${h.spirit} [$kind] · ${h.travel.name}"
                }
                val catLine = if (dayAlmanac.catThan.isEmpty()) "Không có cát thần chính (Thiên/Nguyệt Đức, Thiên Xá, Hợp)."
                    else dayAlmanac.catThan.joinToString(", ")
                val hungLine = if (dayAlmanac.hungThan.isEmpty()) "Không phạm hung thần chính (Nguyệt Phá, Sát Chủ, Thụ Tử, Kỵ)."
                    else dayAlmanac.hungThan.joinToString(", ")
                val thanSatNotes = remember(context, dayAlmanac.catThan, dayAlmanac.hungThan) {
                    (dayAlmanac.catThan + dayAlmanac.hungThan).mapNotNull { raw ->
                        val clean = raw.substringBefore(" (").trim()
                        val txt = TuViAssets.guideEntryText(context, "THAN_SAT_DETAIL", clean)
                        if (txt.isNotBlank()) "Thần sát $clean: $txt" else null
                    }
                }
                val detailDay = listOf(
                    "Cát thần (sao tốt): $catLine",
                    "Hung thần (sao xấu): $hungLine",
                    "Năm: ${dayAlmanac.yearCanChi} · Tháng âm: ${dayAlmanac.monthCanChi} · Nguyệt kiến Tiết khí: ${dayAlmanac.tietKhiMonthCanChi} · Giờ: ${dayAlmanac.hourCanChi}",
                    "Trực ${dayAlmanac.trucName}: $trucDetail",
                    "Sao ${dayAlmanac.star28Name} (${dayAlmanac.star28Nature}): $starDetail",
                    "Lục Diệu ${dayAlmanac.lucDieuName}: $lucDieuDetail",
                    "Giờ xuất hành Lý Thuần Phong (${LunarCalendar.CHI[viewHourIdx]}): ${travel.name} ($travelKind) — ${travel.meaning}",
                    "Bành Tổ bách kỵ: ${dayAlmanac.banhToCan}. ${dayAlmanac.banhToChi}.",
                    folkText,
                    "Giờ Hoàng Đạo: ${dayAlmanac.gioHoangDao.joinToString(", ")}",
                    "Đủ 12 canh giờ (Thần Sát & Lý Thuần Phong): $all12Summary",
                    "Đương niên năm ${dayAlmanac.yearCanChi}: ${hk.quan}. ${hk.hanhBinh} ${hk.phanQuan}",
                    "Nguồn: Âm lịch Hồ Ngọc Đức (UTC+7) · Hiệp Kỷ Biện Phương Thư (Tập 1 & 2) · Ngọc Hạp Thông Thư (Thiên Thành, 2021). Ghi chú: Lý Thuần Phong theo thứ tự Lịch Việt."
                ) + thanSatNotes
                InterpretationExpandAndSpeakCard(
                    title = "Dương lịch: $safeViewDay/$viewMonth/$viewYear",
                    shortLines = shortDay,
                    detailLines = detailDay,
                    speechText = (listOf("Dương lịch $safeViewDay tháng $viewMonth năm $viewYear.") + shortDay + detailDay).joinToString(" "),
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = "tab0-$safeViewDay-$viewMonth-$viewYear-$viewHourIdx"
                )
            }
            1 -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectorDropdownButton(
                        label = "Ngày sinh",
                        selectedText = "$safeBirthDay",
                        options = birthDayOptions,
                        onSelect = { birthDay = it },
                        modifier = Modifier.weight(1f)
                    )
                    SelectorDropdownButton(
                        label = "Tháng sinh",
                        selectedText = "$birthMonth",
                        options = monthOptions,
                        onSelect = { birthMonth = it },
                        modifier = Modifier.weight(1f)
                    )
                }
                YearInputField(
                    label = "Năm sinh dương lịch",
                    year = birthYear,
                    onYearChange = { birthYear = it }
                )
                YearInputField(
                    label = "Năm xem âm lịch",
                    year = targetLunarYear,
                    onYearChange = { targetLunarYear = it }
                )
                SelectorDropdownButton(
                    label = "Giới tính",
                    selectedText = if (isMale) "Nam" else "Nữ",
                    options = genderOptions,
                    onSelect = { isMale = it }
                )
                val bLeap = if (birthAlmanac.lunar.leap) " (nhuận)" else ""
                val shortAge = listOf(
                    "Âm lịch sinh: ${birthAlmanac.lunar.day}/${birthAlmanac.lunar.month}$bLeap/$birthLunarYear (${LunarCalendar.canChiYear(birthLunarYear)})",
                    "Tuổi mụ: $tuoiMu · Kim Lâu: ${kimLau ?: "Không phạm"}",
                    "Hoang Ốc: $hoangOc · Tam Tai: ${if (tamTai) "Phạm Tam Tai" else "Không phạm"}"
                )
                val starKey = saoChieu.substringBefore(" (").trim()
                val starExplain = remember(context, starKey) {
                    if (starKey.isNotBlank()) TuViAssets.guideEntryText(context, "CUU_DIEU_DETAIL", starKey) else ""
                }
                val klKey = (kimLau ?: "").substringBefore(" (").trim()
                val klExplain = remember(context, klKey) {
                    if (klKey.isNotBlank()) TuViAssets.guideEntryText(context, "KIM_LAU_DETAIL", klKey) else ""
                }
                val hoKey = hoangOc.substringBefore(" (").trim()
                val hoExplain = remember(context, hoKey) {
                    if (hoKey.isNotBlank()) TuViAssets.guideEntryText(context, "HOANG_OC_DETAIL", hoKey) else ""
                }
                val (btGood, btBad) = remember(context, kuaOwner) { TuViAssets.batTrachDirs(context, kuaOwner) }
                val detailAge = listOf(
                    "Cung Phi Bát Trạch: $kuaNameOwner (Quái số $kuaOwner)",
                    if (btGood.isNotEmpty()) "4 hướng tốt: ${btGood.joinToString(", ")}" else "",
                    if (btBad.isNotEmpty()) "4 hướng xấu: ${btBad.joinToString(", ")}" else "",
                    if (saoChieu.isNotBlank()) "Sao Cửu Diệu chiếu mệnh: $saoChieu" else "",
                    if (starExplain.isNotBlank()) "Luận sao $starKey: $starExplain" else "",
                    if (klExplain.isNotBlank()) "Luận Kim Lâu ($klKey): $klExplain" else "",
                    if (hoExplain.isNotBlank()) "Luận Hoang Ốc ($hoKey): $hoExplain" else ""
                ).filter { it.isNotBlank() }
                InterpretationExpandAndSpeakCard(
                    title = "Tuổi ${LunarCalendar.canChiYear(birthLunarYear)} ($birthLunarYear ÂL) · Xem năm ${LunarCalendar.canChiYear(targetLunarYear)} ($targetLunarYear ÂL)",
                    shortLines = shortAge,
                    detailLines = detailAge,
                    speechText = (listOf("Xem tuổi ${LunarCalendar.canChiYear(birthLunarYear)} âm lịch trong năm ${LunarCalendar.canChiYear(targetLunarYear)}.") + shortAge + detailAge).joinToString(" "),
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = "tab1-$safeBirthDay-$birthMonth-$birthYear-$targetLunarYear-$isMale"
                )
            }
            2 -> {
                Text(
                    "Nhập năm sinh Âm lịch cho cả hai người A và B để đồng nhất Cung Phi, Can Chi và Nạp Âm.",
                    style = MaterialTheme.typography.bodySmall
                )
                YearInputField(
                    label = "Năm sinh A (âm lịch)",
                    year = compatYearA,
                    onYearChange = { compatYearA = it }
                )
                SelectorDropdownButton(
                    label = "Giới tính A",
                    selectedText = if (compatMaleA) "Nam" else "Nữ",
                    options = genderOptions,
                    onSelect = { compatMaleA = it }
                )
                YearInputField(
                    label = "Năm sinh B (âm lịch)",
                    year = compatYearB,
                    onYearChange = { compatYearB = it }
                )
                SelectorDropdownButton(
                    label = "Giới tính B",
                    selectedText = if (compatMaleB) "Nam" else "Nữ",
                    options = genderOptions,
                    onSelect = { compatMaleB = it }
                )
                val (compatScore, scoreLines) = remember(context, compatYearA, compatYearB, compatMaleA, compatMaleB) {
                    TuViAssets.scorePairCompatibility(context, compatYearA, compatYearB, compatMaleA, compatMaleB)
                }
                val compatLines = remember(context, compatYearA, compatYearB) {
                    TuViAssets.describePairCompatibility(context, compatYearA, compatYearB)
                }
                val shortCompat = listOf(
                    scoreLines.firstOrNull().orEmpty(),
                    "Cung Phi A: $kuaNameA · Cung Phi B: $kuaNameB"
                ).filter { it.isNotBlank() }
                val duTinhExplain = remember(context, scoreLines) {
                    val cungLine = scoreLines.firstOrNull { it.contains("Cung Phi", ignoreCase = true) }.orEmpty()
                    val matchedStar = listOf("Sinh Khí", "Thiên Y", "Diên Niên", "Phục Vị", "Tuyệt Mệnh", "Ngũ Quỷ", "Lục Sát", "Họa Hại")
                        .firstOrNull { cungLine.contains(it, ignoreCase = true) }
                    if (matchedStar != null) {
                        val txt = TuViAssets.guideEntryText(context, "DU_TINH_COMPAT_DETAIL", matchedStar)
                        if (txt.isNotBlank()) "Luận Du Tinh ($matchedStar): $txt" else ""
                    } else ""
                }
                val detailCompat = (scoreLines.drop(1) + compatLines + listOfNotNull(duTinhExplain.takeIf { it.isNotBlank() })).distinct()
                InterpretationExpandAndSpeakCard(
                    title = "${LunarCalendar.canChiYear(compatYearA)} ($compatYearA ÂL) & ${LunarCalendar.canChiYear(compatYearB)} ($compatYearB ÂL)",
                    shortLines = shortCompat,
                    detailLines = detailCompat,
                    speechText = (listOf("Hợp tuổi ${LunarCalendar.canChiYear(compatYearA)} và ${LunarCalendar.canChiYear(compatYearB)} âm lịch.") + shortCompat + detailCompat).joinToString(" "),
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = "tab2-$compatYearA-$compatMaleA-$compatYearB-$compatMaleB"
                )
            }
            else -> {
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
                YearInputField(
                    label = "Năm sinh dương lịch",
                    year = birthYear,
                    onYearChange = { birthYear = it }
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
                YearInputField(
                    label = "Năm xem Tiểu vận (âm lịch)",
                    year = targetLunarYear,
                    onYearChange = { targetLunarYear = it }
                )
                val bLeap = if (birthAlmanac.lunar.leap) " (nhuận)" else ""
                val chart = remember(context, birthAlmanac.lunar, birthAlmanac.yearCanIdx, birthAlmanac.yearChiIdx, birthHourIdx, isMale, targetLunarYear) {
                    TuViAssets.buildChart(
                        context = context,
                        birthLunar = birthAlmanac.lunar,
                        birthYearCanIdx = birthAlmanac.yearCanIdx,
                        birthYearChiIdx = birthAlmanac.yearChiIdx,
                        birthHourChiIdx = birthHourIdx,
                        isMale = isMale,
                        targetYear = targetLunarYear
                    )
                }
                val shortChart = listOf(
                    "Âm lịch sinh: ${birthAlmanac.lunar.day}/${birthAlmanac.lunar.month}$bLeap/$birthLunarYear",
                    if (chart != null) "${chart.cucName} · ${chart.yinYangGender} · Cung Mệnh: ${chart.menhLabel} · Cung Thân: ${chart.thanLabel}"
                        else "Cung Phi Bát Trạch: $kuaNameOwner (Quái số $kuaOwner) · Tuổi mụ năm $targetLunarYear: $tuoiMu"
                )
                val detailChart = buildList {
                    add("Tứ trụ: Năm ${birthAlmanac.yearCanChi} · Tháng ${birthAlmanac.monthCanChi} · Ngày ${birthAlmanac.dayCanChi} · Giờ ${birthAlmanac.hourCanChi}")
                    add("Cung Phi Bát Trạch: $kuaNameOwner (Quái số $kuaOwner)")
                    if (chart != null) {
                        add("Chủ Mệnh: ${chart.chuMenh} · Chủ Thân: ${chart.chuThan}")
                        val cucDesc = TuViAssets.guideEntryText(context, "CUC_DETAIL", chart.cucName)
                        if (cucDesc.isNotBlank()) add("Luận ${chart.cucName}: $cucDesc")
                        val menhPalace = chart.palacesOrdered.firstOrNull { it.isMenh }
                        if (menhPalace != null) {
                            val palDesc = TuViAssets.guideEntryText(context, "PALACE_DETAIL", "Mệnh")
                            if (palDesc.isNotBlank()) add("Ý nghĩa cung Mệnh: $palDesc")
                            menhPalace.mainStars.forEach { starRaw ->
                                val starKey = starRaw.substringBefore(" (").trim()
                                val sDesc = TuViAssets.guideEntryText(context, "MAIN_STAR_DETAIL", starKey)
                                if (sDesc.isNotBlank()) add("Chính tinh $starKey (Mệnh): $sDesc")
                            }
                            val menhTsDesc = TuViAssets.guideEntryText(context, "TRANG_SINH_DETAIL", menhPalace.trangSinh)
                            if (menhTsDesc.isNotBlank()) add("Vòng Tràng Sinh cung Mệnh (${menhPalace.trangSinh}): $menhTsDesc")
                        }
                        add(chart.tieuVanLabel)
                        if (chart.hoaSummary.isNotEmpty()) {
                            add("Tứ Hóa: ${chart.hoaSummary.joinToString("; ")}")
                            listOf("Hóa Lộc", "Hóa Quyền", "Hóa Khoa", "Hóa Kỵ").forEach { th ->
                                val desc = TuViAssets.guideEntryText(context, "TU_HOA_DETAIL", th)
                                if (desc.isNotBlank()) add("$th: $desc")
                            }
                        }
                        chart.palacesOrdered.forEach { p ->
                            val tag = buildList {
                                if (p.isMenh) add("Mệnh")
                                if (p.isThan) add("Thân")
                            }.joinToString("/").let { if (it.isNotEmpty()) " [$it]" else "" }
                            val mainTxt = if (p.mainStars.isNotEmpty()) p.mainStars.joinToString(", ") else "Vô chính diệu"
                            val subTxt = if (p.subStars.isNotEmpty()) " · Phụ: ${p.subStars.joinToString(", ")}" else ""
                            val tsDesc = TuViAssets.guideEntryText(context, "TRANG_SINH_DETAIL", p.trangSinh)
                            val tsSuffix = if (tsDesc.isNotBlank()) " ($tsDesc)" else ""
                            add("${p.name} (${p.chi})$tag — $mainTxt$subTxt · ${p.trangSinh}$tsSuffix · Đại vận ${p.daiVan}")
                        }
                        if (chart.schoolNote.isNotBlank()) add("Ghi chú học thuật: ${chart.schoolNote}")
                    }
                    add("Kim Lâu năm $targetLunarYear ÂL: ${kimLau ?: "Không phạm"} · Hoang Ốc: $hoangOc · Tam Tai: ${if (tamTai) "Phạm" else "Không phạm"}")
                    if (saoChieu.isNotBlank()) add("Sao Cửu Diệu chiếu mệnh năm $targetLunarYear ÂL: $saoChieu")
                }
                InterpretationExpandAndSpeakCard(
                    title = "Bản mệnh: ${birthAlmanac.yearCanChi} — ${birthAlmanac.yearNapAm} (${birthAlmanac.yearElement})",
                    shortLines = shortChart,
                    detailLines = detailChart,
                    speechText = (listOf("Bản mệnh ${birthAlmanac.yearCanChi}, ${birthAlmanac.yearNapAm}, hành ${birthAlmanac.yearElement}.") + shortChart + detailChart).joinToString(" "),
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = "tab3-$safeBirthDay-$birthMonth-$birthYear-$birthHourIdx-$isMale-$targetLunarYear"
                )
            }
        }
        }
    }
}

@Composable
fun RitualScreen(ttsManager: TtsEngineManager, speechRate: Float, speechPitch: Float = 1.0f, speakFinishedSeq: Int = 0) {
    val context = LocalContext.current
    val rituals = remember(context) { RitualCatalog.loadAll(context) }
    val today = remember { LocalDate.now() }
    var selectedIdx by remember { mutableIntStateOf(0) }
    var speaking by remember { mutableStateOf(false) }
    var showCustomize by remember { mutableStateOf(false) }
    var selDay by remember { mutableIntStateOf(today.dayOfMonth) }
    var selMonth by remember { mutableIntStateOf(today.monthValue) }
    var selYear by remember { mutableIntStateOf(today.year) }
    var hostName by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var ancestorName by remember { mutableStateOf("") }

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
    val maxDay = LunarCalendar.maxDaysInMonth(selMonth, selYear)
    val safeDay = selDay.coerceIn(1, maxDay)
    val dayInfo = remember(safeDay, selMonth, selYear) {
        LunarCalendar.evaluateDay(safeDay, selMonth, selYear)
    }
    val personalizedFull = remember(active.id, safeDay, selMonth, selYear, hostName, address, ancestorName) {
        RitualCatalog.applyPersonalization(active.fullText, safeDay, selMonth, selYear, hostName, address, ancestorName)
    }
    val personalizedVi = remember(active.id, safeDay, selMonth, selYear, hostName, address, ancestorName) {
        RitualCatalog.applyPersonalization(
            active.viOnlyText.ifBlank { active.fullText },
            safeDay, selMonth, selYear, hostName, address, ancestorName
        )
    }
    val shareTitle = remember(active.title) { RitualCatalog.cleanShareTitle(active.title) }

    val ritualOptions = remember(rituals) { rituals.mapIndexed { idx, r -> idx to r.title } }
    val dayOptions = remember(maxDay) { (1..maxDay).map { it to "Ngày $it" } }
    val monthOptions = remember { (1..12).map { it to "Tháng $it" } }
    val leapTxt = if (dayInfo.lunar.leap) " nhuận" else ""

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
            Text(
                text = "Ngày đang gán: ${safeDay.toString().padStart(2, '0')}/${selMonth.toString().padStart(2, '0')}/$selYear " +
                    "(${dayInfo.lunar.day}/${dayInfo.lunar.month}$leapTxt/${dayInfo.lunar.year} ÂL · " +
                    "Năm ${dayInfo.yearCanChi}, tháng ${dayInfo.monthCanChi}, ngày ${dayInfo.dayCanChi})",
                style = MaterialTheme.typography.bodySmall
            )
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
                            ttsManager.speak(personalizedVi, rate = speechRate, pitch = speechPitch)
                        }
                    }
                )
                ClickOutlinedButton(
                    text = "Chia sẻ bản tiếng Việt",
                    onClick = {
                        sharePlainText(
                            context,
                            shareTitle,
                            RitualCatalog.formatShareText(
                                active,
                                day = safeDay,
                                month = selMonth,
                                year = selYear,
                                hostName = hostName,
                                address = address,
                                ancestorName = ancestorName
                            )
                        )
                    }
                )
            }
            ClickOutlinedButton(
                text = if (showCustomize) "Ẩn tùy chỉnh ngày & gia chủ" else "Tùy chỉnh ngày & thông tin gia chủ (tùy chọn)",
                onClick = { showCustomize = !showCustomize }
            )
            if (showCustomize) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Chọn ngày tháng năm (mặc định là hôm nay)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
                            Box(modifier = Modifier.weight(1f)) {
                                SelectorDropdownButton(
                                    label = "Ngày DL",
                                    selectedText = "$safeDay",
                                    options = dayOptions,
                                    onSelect = { selDay = it }
                                )
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                SelectorDropdownButton(
                                    label = "Tháng DL",
                                    selectedText = "$selMonth",
                                    options = monthOptions,
                                    onSelect = { selMonth = it }
                                )
                            }
                            Box(modifier = Modifier.weight(1.35f)) {
                                YearInputField(
                                    label = "Năm DL",
                                    year = selYear,
                                    onYearChange = { selYear = it },
                                    showCanChi = false
                                )
                            }
                        }
                        ClickOutlinedButton(
                            text = "Đặt lại ngày hôm nay",
                            onClick = {
                                val now = LocalDate.now()
                                selDay = now.dayOfMonth
                                selMonth = now.monthValue
                                selYear = now.year
                            }
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Phần gia chủ (tùy chọn)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlinedTextField(
                            value = hostName,
                            onValueChange = { hostName = it },
                            label = { Text("Tên gia chủ (không bắt buộc)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = address,
                            onValueChange = { address = it },
                            label = { Text("Địa chỉ (không bắt buộc)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = ancestorName,
                            onValueChange = { ancestorName = it },
                            label = { Text("Tên người được cúng / giỗ (nếu có)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            val ritualLines = remember(personalizedFull) {
                personalizedFull.lines().map { it.trim() }.filter { it.isNotEmpty() }
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ritualLines.forEach { line ->
                        val isSectionHeader = line.startsWith("[") && line.endsWith("]")
                        Text(
                            text = line,
                            style = if (isSectionHeader) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge,
                            fontWeight = if (isSectionHeader) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSectionHeader) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            if (active.bowNote.isNotBlank()) {
                Text(
                    text = "${active.bowNote} (Khi chia sẻ chỉ gửi bản tiếng Việt trang trọng, không kèm chữ Hán hay hướng dẫn lạy/vái.)",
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
