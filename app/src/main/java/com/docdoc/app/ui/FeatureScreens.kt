package com.docdoc.app

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.util.Calendar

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
    var status by remember { mutableStateOf("Sẵn sàng") }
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
                val authorSuffix = if (ex.author.isNotBlank()) ". Tác giả: ${ex.author}." else ""
                ttsManager.speak(VietnameseDateTimeSpeech.normalizeForSpeech("${ex.title}. ${ex.text}$authorSuffix"), rate = speechRate, pitch = speechPitch)
            } catch (_: kotlinx.coroutines.CancellationException) {
            } catch (t: Throwable) {
                DiagLogger.logCaught("NewsStep", t, "load ${article.link}")
                readingTitle = ""
                readingArticleLink = ""
                status = "Lỗi tải bài: ${t.message ?: t.javaClass.simpleName}"
            }
        }
    }

    val paperOptions = remember(papers) {
        buildList {
            add(-1 to "Tất cả báo")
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

        var lastFetchAtMs by remember { mutableLongStateOf(0L) }
        val newsLifecycleOwner = LocalLifecycleOwner.current
        var resumeTick by remember { mutableIntStateOf(0) }
        DisposableEffect(newsLifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    val now = System.currentTimeMillis()
                    if (lastFetchAtMs > 0L && now - lastFetchAtMs >= 180_000L) {
                        resumeTick++
                    }
                }
            }
            newsLifecycleOwner.lifecycle.addObserver(observer)
            onDispose { newsLifecycleOwner.lifecycle.removeObserver(observer) }
        }
        var fetchJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
        DisposableEffect(Unit) {
            onDispose { fetchJob?.cancel() }
        }
        var lastLoadedKey by remember { mutableStateOf("") }
        LaunchedEffect(selectedPaper, selectedCat, resumeTick) {
            val currentKey = "$selectedPaper:$selectedCat"
            val isCategorySwitch = (currentKey != lastLoadedKey)
            if (isCategorySwitch) {
                fetchJob?.cancel()
                fetchJob = null
                readingArticleLink = ""
                readingTitle = ""
                activeArticleIdx = -1
                lastLoadedKey = currentKey
            }
            if (isCategorySwitch || items.isEmpty()) {
                status = "Đang tự động tải RSS..."
            }
            val res = newsCatalog.fetchCategory(selectedPaper, selectedCat)
            if (res.isNotEmpty() || isCategorySwitch) {
                items = res
                if (readingArticleLink.isNotBlank()) {
                    activeArticleIdx = res.indexOfFirst { it.link == readingArticleLink }
                }
            }
            lastFetchAtMs = System.currentTimeMillis()
            status = if (items.isEmpty()) "Không có tin mới hoặc lỗi mạng." else "Đã tải ${items.size} bài."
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
                            fetchJob?.cancel()
                            fetchJob = null
                            if (readingArticleLink == article.link) {
                                ttsManager.stop()
                                readingArticleLink = ""
                                readingTitle = ""
                                activeArticleIdx = -1
                                status = "Đã dừng đọc bài báo."
                                return@clickable
                            }
                            ttsManager.stop()
                            activeArticleIdx = idx
                            readingArticleLink = article.link
                            readingTitle = "Đang tải bài..."
                            val targetLink = article.link
                            val targetTitle = article.title
                            val targetSummary = article.summary
                            fetchJob = scope.launch {
                                try {
                                    val ex = articleExtractor.fetchAndExtract(targetLink, targetTitle)
                                    if (readingArticleLink != targetLink) return@launch
                                    val body = ex.text.ifBlank { targetSummary }
                                    val displayTitle = ex.title.ifBlank { targetTitle }
                                    readingTitle = displayTitle
                                    onArticleLoaded(displayTitle, "$displayTitle\n${ex.url.ifBlank { targetLink }}")
                                    onSaveItemsChanged(listOf(ChapterSaveItem(displayTitle, text = "$displayTitle. $body")))
                                    val authorSuffix = if (ex.author.isNotBlank()) ". Tác giả: ${ex.author}." else ""
                                    val speakPayload = VietnameseDateTimeSpeech.normalizeForSpeech("$displayTitle. $body$authorSuffix")
                                    if (speakPayload.isBlank()) {
                                        status = "Bài báo không có nội dung văn bản để đọc."
                                    } else {
                                        val uid = ttsManager.speak(speakPayload, rate = speechRate, pitch = speechPitch)
                                        if (uid == null) {
                                            DiagLogger.logNative(newsCtx, "News", "ttsManager.speak returned null for $targetLink")
                                            status = "Không khởi động được bộ đọc TTS."
                                        }
                                    }
                                } catch (_: kotlinx.coroutines.CancellationException) {
                                    // Đã hủy khi người dùng dừng hoặc chuyển sang bài khác
                                } catch (t: Throwable) {
                                    DiagLogger.logCaught("News", t, "load $targetLink")
                                    if (readingArticleLink == targetLink) {
                                        readingArticleLink = ""
                                        readingTitle = ""
                                        activeArticleIdx = -1
                                    }
                                    status = "Lỗi tải bài: ${t.message ?: t.javaClass.simpleName}"
                                }
                            }
                        }
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(article.title, fontWeight = FontWeight.SemiBold)
                        val pubEpoch = remember(article.pubDate) { newsCatalog.parsePubDateEpochMs(article.pubDate) }
                        val displayPub = if (pubEpoch > 0L) VietnameseDateTimeSpeech.formatDisplayDateTime(pubEpoch) else article.pubDate
                        val spokenPub = if (pubEpoch > 0L) VietnameseDateTimeSpeech.formatSpokenDateTime(pubEpoch) else article.pubDate
                        Text(
                            text = if (displayPub.isNotBlank()) "${article.source} · $displayPub" else article.source,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.semantics {
                                contentDescription = if (spokenPub.isNotBlank()) "${article.source}, $spokenPub" else article.source
                            }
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
    var activeBookTarget by remember { mutableStateOf("") }
    var historyRev by remember { mutableIntStateOf(0) }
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
                totalChapters = chapters.size,
                bookUrl = activeBookTarget
            )
            historyRev++
            ttsManager.speak(VietnameseDateTimeSpeech.normalizeForSpeech(txt), rate = speechRate, pitch = speechPitch, warmup = warmup)
        } catch (t: Throwable) {
            DiagLogger.event("books", "Chapter err: ${t.message}")
                            status = "Lỗi đọc chương: ${t.message}"
        }
    }

    suspend fun openBookByTarget(
        src: String,
        title: String,
        target: String,
        resumeChapterIdx: Int = -1,
        autoPlay: Boolean = false
    ) {
        try {
            selectedSource = src
            activeBookTitle = title
            activeBookTarget = target
            chapterQuery = ""
            val savedIdx = if (resumeChapterIdx >= 0) {
                resumeChapterIdx
            } else {
                listenedBooksStore?.findByBook(src, title)?.lastChapterIndex ?: -1
            }
            when (src) {
                "ws" -> {
                    status = "Đang tải mục lục $title..."
                    val list = wikisourceClient.chapters(target)
                    if (list.size <= 1) {
                        val txt = wikisourceClient.chapterText(target)
                        status = "Đang đọc: $title"
                        ttsManager.speak(VietnameseDateTimeSpeech.normalizeForSpeech(txt), rate = speechRate, pitch = speechPitch)
                        return
                    } else {
                        chapters = list.map { it to it }
                        viewingChapters = true
                        onSaveItemsChanged(list.map { c -> ChapterSaveItem(c, loader = { wikisourceClient.chapterText(c) }) })
                    }
                }
                "tf", "mtc", "ttv", "mth" -> {
                    status = "Đang tải mục lục $title..."
                    val list = storyLibrary.fetchChapters(target)
                    chapters = list.map { it.title to it.url }
                    viewingChapters = true
                    onSaveItemsChanged(list.map { c -> ChapterSaveItem(c.title, loader = { storyLibrary.fetchChapterText(c.url) }) })
                }
                "rr" -> {
                    status = "Đang tải mục lục $title..."
                    val list = foreignBooksClient.fetchRoyalRoadChapters(target)
                    chapters = list
                    viewingChapters = true
                    onSaveItemsChanged(list.map { (ct, cu) -> ChapterSaveItem(ct, loader = { foreignBooksClient.fetchChapterText(cu) }) })
                }
                else -> {
                    status = "Đang tải ePub $title..."
                    val epubFile = foreignBooksClient.downloadEpub(booksCtx, target)
                    val parsed = DocumentReader.readEpub(epubFile)
                    val parts = if (src == "gb") gutenbergClient.cleanLicense(parsed) else parsed
                    if (parts.isEmpty()) {
                        throw IllegalStateException("Tệp ePub không có nội dung văn bản đọc được.")
                    }
                    epubParts = parts
                    chapters = parts.mapIndexed { i, p -> p.title.ifBlank { "Phần ${i + 1}" } to "$target#$i" }
                    viewingChapters = true
                    onSaveItemsChanged(parts.map { p -> ChapterSaveItem(p.title, text = p.text) })
                }
            }
            activeChapterIdx = if (savedIdx in chapters.indices) savedIdx else -1
            status = "${chapters.size} chương." + if (activeChapterIdx >= 0) " (Đang ở chương ${activeChapterIdx + 1})" else ""
            if (autoPlay && activeChapterIdx in chapters.indices) {
                playChapterAt(activeChapterIdx)
            }
        } catch (t: Throwable) {
            status = "Lỗi: ${t.message}"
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

        if (!viewingChapters) {
            val tabSourceIds = remember(sources) { sources.map { it.first }.toSet() }
            val recentEntry = remember(activeBookTab, historyRev, tabSourceIds) {
                listenedBooksStore?.list()?.firstOrNull {
                    it.sourceId in tabSourceIds && it.bookUrl.isNotBlank()
                }
            }
            if (recentEntry != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            clickSound()
                            scope.launch {
                                openBookByTarget(
                                    src = recentEntry.sourceId,
                                    title = recentEntry.title,
                                    target = recentEntry.bookUrl,
                                    resumeChapterIdx = recentEntry.lastChapterIndex,
                                    autoPlay = false
                                )
                            }
                        }
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Đang nghe dở: ${recentEntry.title}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${recentEntry.sourceLabel} · Chương ${recentEntry.lastChapterIndex + 1}/${recentEntry.totalChapters}" +
                                if (recentEntry.lastChapterTitle.isNotBlank()) " (${recentEntry.lastChapterTitle})" else "",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ClickButton(
                                text = "Nghe tiếp",
                                onClick = {
                                    scope.launch {
                                        openBookByTarget(
                                            src = recentEntry.sourceId,
                                            title = recentEntry.title,
                                            target = recentEntry.bookUrl,
                                            resumeChapterIdx = recentEntry.lastChapterIndex,
                                            autoPlay = true
                                        )
                                    }
                                }
                            )
                            ClickOutlinedButton(
                                text = "Danh sách chương",
                                onClick = {
                                    scope.launch {
                                        openBookByTarget(
                                            src = recentEntry.sourceId,
                                            title = recentEntry.title,
                                            target = recentEntry.bookUrl,
                                            resumeChapterIdx = recentEntry.lastChapterIndex,
                                            autoPlay = false
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        if (viewingChapters) {
            if (activeBookTitle.isNotBlank()) {
                Text(
                    text = activeBookTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (activeChapterIdx in chapters.indices) {
                ClickButton(
                    text = "Nghe tiếp chương ${activeChapterIdx + 1}",
                    onClick = { scope.launch { playChapterAt(activeChapterIdx) } }
                )
            }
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
                                    openBookByTarget(
                                        src = selectedSource,
                                        title = title,
                                        target = target
                                    )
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
    val bookCache = remember(context) { LocalBookCache(context) }

    var docParts by remember { mutableStateOf<List<DocPart>>(emptyList()) }
    var activePartIdx by remember { mutableIntStateOf(-1) }
    var autoNextPart by remember { mutableStateOf(true) }
    var loadedBookTitle by remember { mutableStateOf("") }
    var loadedFileName by remember { mutableStateOf("") }
    var loadedExt by remember { mutableStateOf("") }
    var activeCacheKey by remember { mutableStateOf("") }
    var viewingChapters by remember { mutableStateOf(false) }
    var chapterQuery by remember { mutableStateOf("") }
    var isSpeaking by remember { mutableStateOf(false) }
    val selectedEncoding = TextEncodingMode.AUTO
    var recentBooks by remember { mutableStateOf(bookCache.getRecentBooks()) }
    var status by remember { mutableStateOf("Chọn tệp PDF, DOCX, TXT, ePub hoặc HTML từ máy để đọc.") }


    fun speakPartAt(idx: Int, warmup: Boolean = true) {
        val part = docParts.getOrNull(idx) ?: return
        activePartIdx = idx
        isSpeaking = true
        if (activeCacheKey.isNotBlank()) {
            bookCache.updateProgress(activeCacheKey, idx)
            recentBooks = bookCache.getRecentBooks()
        }
        val label = part.title.ifBlank { "Phần ${idx + 1}" }
        status = "Đang đọc: $label (${idx + 1}/${docParts.size})"
        val speakText = if (docParts.size > 1 && part.title.isNotBlank()) "${part.title}. ${part.text}" else part.text
        ttsManager.speak(VietnameseDateTimeSpeech.normalizeForSpeech(speakText), rate = speechRate, pitch = speechPitch, warmup = warmup)
    }

    fun applyLoadedBook(
        cacheKey: String,
        title: String,
        fileName: String,
        ext: String,
        parts: List<DocPart>,
        initialPartIdx: Int,
        fromCache: Boolean
    ) {
        val safeIdx = initialPartIdx.coerceIn(0, (parts.size - 1).coerceAtLeast(0))
        activeCacheKey = cacheKey
        loadedBookTitle = title
        loadedFileName = fileName
        loadedExt = ext.uppercase()
        docParts = parts
        activePartIdx = safeIdx
        viewingChapters = false
        chapterQuery = ""
        isSpeaking = false
        onSaveItemsChanged(parts.mapIndexed { i, p -> ChapterSaveItem(p.title.ifBlank { "Phần ${i + 1}" }, text = p.text) })
        recentBooks = bookCache.getRecentBooks()
        val totalChars = parts.sumOf { it.text.length }
        val cacheHint = if (fromCache) " (mở nhanh từ bộ nhớ đệm)" else ""
        status = if (parts.size > 1) {
            "Đã mở $title: ${parts.size} chương/phần ($totalChars ký tự)$cacheHint. Chạm vào tên sách để mở danh sách chương."
        } else {
            "Đã mở $title: $totalChars ký tự$cacheHint."
        }
    }

    LaunchedEffect(speakFinishedSeq) {
        if (speakFinishedSeq > 0) {
            if (autoNextPart && docParts.size > 1 && activePartIdx >= 0) {
                val nextIdx = activePartIdx + 1
                if (nextIdx < docParts.size) {
                    speakPartAt(nextIdx, warmup = false)
                } else {
                    isSpeaking = false
                    status = "Đã đọc hết chương cuối (${docParts.size}/${docParts.size})."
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
        status = "Đang kiểm tra tệp..."
        scope.launch {
            try {
                val meta = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val mime = try { context.contentResolver.getType(uri).orEmpty().lowercase() } catch (_: Throwable) { "" }
                    var rawDisplayName = ""
                    var fileSize = -1L
                    var lastModified = 0L
                    try {
                        context.contentResolver.query(
                            uri,
                            arrayOf(
                                android.provider.OpenableColumns.DISPLAY_NAME,
                                android.provider.OpenableColumns.SIZE,
                                android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED
                            ),
                            null, null, null
                        )?.use { c ->
                            if (c.moveToFirst()) {
                                if (!c.isNull(0)) rawDisplayName = c.getString(0).orEmpty()
                                if (!c.isNull(1)) fileSize = c.getLong(1)
                                if (c.columnCount > 2 && !c.isNull(2)) lastModified = c.getLong(2)
                            }
                        }
                    } catch (_: Throwable) {}
                    Triple(mime, rawDisplayName, fileSize to lastModified)
                }
                val mime = meta.first
                val rawDisplayName = meta.second
                val fileSize = meta.third.first
                val lastModified = meta.third.second

                val displayName = rawDisplayName.lowercase()
                val baseTitle = rawDisplayName.substringBeforeLast('.').ifBlank { "Tài liệu" }
                val isPdf = mime.contains("pdf") || displayName.endsWith(".pdf")
                val isEpub = mime.contains("epub") || displayName.endsWith(".epub")
                val isDocx = mime.contains("wordprocessingml") || displayName.endsWith(".docx")
                val isHtml = mime.contains("html") || displayName.endsWith(".html") || displayName.endsWith(".htm")
                val ext = when {
                    isPdf -> "PDF"
                    isEpub -> "EPUB"
                    isDocx -> "DOCX"
                    isHtml -> "HTML"
                    else -> rawDisplayName.substringAfterLast('.', "TXT").uppercase()
                }
                DiagLogger.logNative(context, "Docs", "Picked ext=$ext mime='$mime' size=$fileSize name='$rawDisplayName'")

                val encMode = selectedEncoding
                val cacheKey = bookCache.buildKey(uri.toString(), fileSize, lastModified, encMode)
                val cachedParts = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    bookCache.loadParts(cacheKey)
                }
                if (cachedParts != null && cachedParts.isNotEmpty()) {
                    val savedIdx = bookCache.getRecentBooks()
                        .firstOrNull { it.cacheKey == cacheKey }?.activePartIdx ?: 0
                    applyLoadedBook(
                        cacheKey = cacheKey,
                        title = baseTitle,
                        fileName = rawDisplayName.ifBlank { baseTitle },
                        ext = ext,
                        parts = cachedParts,
                        initialPartIdx = savedIdx,
                        fromCache = true
                    )
                    return@launch
                }

                status = "Đang đọc và phân tích chương..."
                val parts = when {
                    isPdf -> {
                        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
                        DocumentReader.readPdfWithOcr(
                            context = context,
                            uri = uri,
                            displayName = baseTitle,
                            encodingMode = encMode
                        ) { msg -> mainHandler.post { status = msg } }
                    }
                    isEpub || isDocx -> {
                        val tmpExt = if (isEpub) "epub" else "docx"
                        val tmp = File(context.cacheDir, "picked_doc.$tmpExt")
                        context.contentResolver.openInputStream(uri)?.use { inp ->
                            tmp.outputStream().use { out -> inp.copyTo(out) }
                        }
                        val parsed = if (isEpub) {
                            DocumentReader.readEpub(tmp, encodingMode = encMode)
                        } else {
                            DocumentReader.readDocx(tmp, encodingMode = encMode)
                        }
                        try { tmp.delete() } catch (_: Throwable) {}
                        parsed
                    }
                    else -> {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                        val decoded = DocumentReader.decodeSmartText(bytes, encodingMode = encMode)
                        if (isHtml) DocumentReader.readHtmlFile(baseTitle, decoded, encodingMode = encMode)
                        else DocumentReader.readPlainText(baseTitle, decoded, encodingMode = encMode)
                    }
                }
                if (parts.isEmpty()) {
                    throw IllegalStateException("Tệp không có nội dung văn bản đọc được.")
                }
                val finalName = rawDisplayName.ifBlank { baseTitle }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    bookCache.saveBook(
                        cacheKey = cacheKey,
                        title = baseTitle,
                        fileName = finalName,
                        ext = ext,
                        encodingMode = encMode,
                        parts = parts,
                        activePartIdx = 0
                    )
                }
                applyLoadedBook(
                    cacheKey = cacheKey,
                    title = baseTitle,
                    fileName = finalName,
                    ext = ext,
                    parts = parts,
                    initialPartIdx = 0,
                    fromCache = false
                )
            } catch (oom: OutOfMemoryError) {
                DiagLogger.logNative(context, "Docs", "OOM reading doc: ${oom.message}")
                status = "Tệp quá nặng để mở cùng lúc. Hãy thử chia nhỏ tệp hoặc đóng bớt ứng dụng chạy nền."
            } catch (t: Throwable) {
                DiagLogger.logNative(context, "Docs", "Error reading doc: ${t.javaClass.simpleName}: ${t.message}")
                status = "Lỗi đọc tệp: ${t.message ?: t.javaClass.simpleName}"
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!viewingChapters) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ClickButton(
                    text = "Mở tệp (PDF/DOCX/TXT/ePub)",
                    onClick = {
                        try {
                            DiagLogger.logNative(context, "Docs", "Launching OpenDocument picker")
                            docPicker.launch(
                                arrayOf(
                                    "text/*",
                                    "application/pdf",
                                    "application/epub+zip",
                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                    "application/zip",
                                    "application/octet-stream"
                                )
                            )
                        } catch (t: Throwable) {
                            DiagLogger.logNative(context, "Docs", "Picker launch err: ${t.javaClass.simpleName}: ${t.message}")
                            status = "Không mở được trình chọn tệp: ${t.message ?: t.javaClass.simpleName}"
                        }
                    }
                )
                if (docParts.isNotEmpty()) {
                    ClickOutlinedButton(
                        text = "Đóng",
                        onClick = {
                            ttsManager.stop()
                            isSpeaking = false
                            docParts = emptyList()
                            activePartIdx = -1
                            loadedBookTitle = ""
                            loadedFileName = ""
                            loadedExt = ""
                            activeCacheKey = ""
                            viewingChapters = false
                            chapterQuery = ""
                            onSaveItemsChanged(emptyList())
                            status = "Chọn tệp PDF, DOCX, TXT, ePub hoặc HTML từ máy để đọc."
                        }
                    )
                }
            }

        }

        Text(status, style = MaterialTheme.typography.bodySmall)

        if (viewingChapters && docParts.isNotEmpty()) {
            // Giao diện danh sách chương đồng bộ với Sách Việt / Nước ngoài
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ClickOutlinedButton(
                    text = "Quay lại",
                    onClick = {
                        viewingChapters = false
                        chapterQuery = ""
                    }
                )
                ClickButton(
                    text = if (isSpeaking) "Dừng" else "Đọc",
                    onClick = {
                        if (isSpeaking) {
                            ttsManager.stop()
                            isSpeaking = false
                        } else {
                            val idx = if (activePartIdx in docParts.indices) activePartIdx else 0
                            speakPartAt(idx)
                        }
                    }
                )
            }
            Text(
                text = loadedBookTitle.ifBlank { loadedFileName },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            val indexedParts = remember(docParts, chapterQuery) {
                val q = chapterQuery.trim().lowercase()
                docParts.mapIndexedNotNull { idx, part ->
                    if (q.isEmpty() || part.title.lowercase().contains(q) || "${idx + 1}".contains(q)) {
                        idx to part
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
                    checked = autoNextPart,
                    onCheckedChange = { autoNextPart = it }
                )
            }
            Text(
                "Hiển thị ${indexedParts.size}/${docParts.size} chương/phần.",
                style = MaterialTheme.typography.bodySmall
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(indexedParts.size) { pos ->
                    val (origIdx, part) = indexedParts[pos]
                    val isActive = origIdx == activePartIdx
                    val pTitle = part.title.ifBlank { "Phần ${origIdx + 1}" }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { speakPartAt(origIdx) }
                    ) {
                        Text(
                            text = if (isActive) "▶ ${origIdx + 1}. $pTitle" else "${origIdx + 1}. $pTitle",
                            modifier = Modifier.padding(12.dp),
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (docParts.isNotEmpty()) {
                    item(key = "active_book_card") {
                        val currentPos = (activePartIdx.coerceAtLeast(0)) + 1
                        val currentTitle = docParts.getOrNull(activePartIdx.coerceAtLeast(0))?.title.orEmpty()
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (docParts.size > 1) {
                                        viewingChapters = true
                                    } else {
                                        speakPartAt(0)
                                    }
                                }
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = loadedBookTitle.ifBlank { loadedFileName },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "$loadedExt · ${docParts.size} chương/phần · Đang ở mục $currentPos/${docParts.size}" +
                                        if (currentTitle.isNotBlank()) " ($currentTitle)" else "",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ClickButton(
                                        text = if (isSpeaking) "Dừng" else if (activePartIdx > 0) "Nghe tiếp" else "Đọc ngay",
                                        onClick = {
                                            if (isSpeaking) {
                                                ttsManager.stop()
                                                isSpeaking = false
                                            } else {
                                                speakPartAt(activePartIdx.coerceAtLeast(0))
                                            }
                                        }
                                    )
                                    if (docParts.size > 1) {
                                        ClickOutlinedButton(
                                            text = "Danh sách chương",
                                            onClick = { viewingChapters = true }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val displayRecent = if (docParts.isNotEmpty()) {
                    recentBooks.filterNot { it.cacheKey == activeCacheKey }
                } else {
                    recentBooks
                }
                if (displayRecent.isNotEmpty()) {
                    item(key = "recent_header") {
                        Text(
                            text = "Tủ sách gần đây (mở nhanh từ bộ nhớ đệm)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    items(displayRecent.size, key = { displayRecent[it].cacheKey }) { idx ->
                        val rec = displayRecent[idx]
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val cached = bookCache.loadParts(rec.cacheKey)
                                    if (cached != null && cached.isNotEmpty()) {
                                        applyLoadedBook(
                                            cacheKey = rec.cacheKey,
                                            title = rec.title,
                                            fileName = rec.fileName,
                                            ext = rec.ext,
                                            parts = cached,
                                            initialPartIdx = rec.activePartIdx,
                                            fromCache = true
                                        )
                                    } else {
                                        bookCache.removeBook(rec.cacheKey)
                                        recentBooks = bookCache.getRecentBooks()
                                        status = "Bộ nhớ đệm của sách này đã cũ, vui lòng mở lại tệp."
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = rec.title,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${rec.ext} · ${rec.partCount} chương · Đang ở ${rec.activePartIdx + 1}/${rec.partCount} · ${rec.encodingMode.label}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                ClickOutlinedButton(
                                    text = "Xóa",
                                    onClick = {
                                        bookCache.removeBook(rec.cacheKey)
                                        recentBooks = bookCache.getRecentBooks()
                                    }
                                )
                            }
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
    speakFinishedSeq: Int = 0,
    onSaveItemsChanged: (List<ChapterSaveItem>) -> Unit = {}
) {
    var content by remember { mutableStateOf("") }
    var ownedSession by remember { mutableStateOf(false) }
    val ttsState by ttsManager.playbackState.collectAsState()
    val isSpeaking = ttsState == TtsPlaybackState.PLAYING
    val isPaused = ttsState == TtsPlaybackState.PAUSED && ownedSession
    var status by remember { mutableStateOf("Dán hoặc nhập văn bản để đọc (tối đa 50.000 ký tự).") }
    val clickSound = rememberClickSound()

    LaunchedEffect(speakFinishedSeq) {
        if (speakFinishedSeq > 0) ownedSession = false
    }
    DisposableEffect(Unit) {
        onDispose {
            if (ttsManager.playbackState.value == TtsPlaybackState.PLAYING && ownedSession) {
                ttsManager.stop()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(status, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = content,
                onValueChange = { raw ->
                    val next = raw.take(200000)
                    content = next
                    if (isPaused) ownedSession = false
                    onSaveItemsChanged(
                        if (next.isBlank()) emptyList()
                        else listOf(ChapterSaveItem("Văn bản đã nhập", text = next))
                    )
                },
                label = { Text("Dán hoặc nhập văn bản cần đọc (tối đa 200.000 ký tự)") },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${content.length} / 200.000 ký tự",
                    style = MaterialTheme.typography.bodySmall
                )
                ClickOutlinedButton(
                    text = "Xóa",
                    enabled = content.isNotEmpty() || isSpeaking,
                    onClick = {
                        ownedSession = false
                        ttsManager.stop()
                        content = ""
                        onSaveItemsChanged(emptyList())
                        status = "Đã xóa văn bản."
                    }
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val textBtnLabel = when {
                isSpeaking -> "Tạm dừng"
                isPaused -> "Phát"
                else -> "Đọc văn bản"
            }
            val textBtnDesc = when {
                isSpeaking -> "Tạm dừng đọc văn bản"
                isPaused -> "Phát tiếp từ chỗ tạm dừng"
                else -> "Đọc văn bản"
            }
            val textBtnState = when {
                isSpeaking -> "Đang phát"
                isPaused -> "Đang tạm dừng"
                else -> "Chưa phát"
            }
            androidx.compose.material3.Button(
                enabled = isSpeaking || isPaused || content.isNotBlank(),
                onClick = {
                    clickSound()
                    when {
                        isSpeaking -> ttsManager.stop()
                        isPaused -> {
                            if (!ttsManager.resumeOrReplayLast() && content.isNotBlank()) {
                                ownedSession = true
                                ttsManager.speak(
                                    VietnameseDateTimeSpeech.normalizeForSpeech(content),
                                    rate = speechRate,
                                    pitch = speechPitch
                                )
                            }
                        }
                        content.isNotBlank() -> {
                            ownedSession = true
                            ttsManager.speak(
                                VietnameseDateTimeSpeech.normalizeForSpeech(content),
                                rate = speechRate,
                                pitch = speechPitch
                            )
                        }
                    }
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = textBtnDesc
                        stateDescription = textBtnState
                    }
            ) {
                Icon(
                    imageVector = if (isSpeaking) AppIcons.PauseBars else AppIcons.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp).padding(end = 2.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(textBtnLabel)
            }
        }
    }
}

private fun extractCleanWebUrl(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val found = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
        .find(trimmed)
        ?.value
        ?.trimEnd('.', ',', ';', ')', ']', '"', '\'')
    if (!found.isNullOrBlank()) {
        return if (found.startsWith("http://", ignoreCase = true)) {
            "https://" + found.substring(7)
        } else {
            found
        }
    }
    return if (!trimmed.contains(' ')) "https://$trimmed" else ""
}

@Composable
fun WebScreen(
    articleExtractor: ArticleExtractor,
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float,
    speakFinishedSeq: Int = 0,
    sharedUrl: String = "",
    sharedUrlSeq: Int = 0,
    onSaveItemsChanged: (List<ChapterSaveItem>) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val clickSound = rememberClickSound()
    var urlInput by remember { mutableStateOf("") }
    var loadedUrl by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var extractedText by remember { mutableStateOf("") }
    var ownedSession by remember { mutableStateOf(false) }
    val ttsState by ttsManager.playbackState.collectAsState()
    val isSpeaking = ttsState == TtsPlaybackState.PLAYING
    val isPaused = ttsState == TtsPlaybackState.PAUSED && ownedSession
    var isLoading by remember { mutableStateOf(false) }
    var fetchJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var lastHandledShareSeq by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Dán hoặc chia sẻ link trang web từ trình duyệt để đọc ngay.") }

    fun buildWebSpeechText(t: String, a: String, body: String): String = buildString {
        if (t.isNotBlank()) { append(t.trim()); append(". ") }
        if (a.isNotBlank()) { append("Tác giả: "); append(a.trim()); append(". ") }
        append(body.trim())
    }.trim()

    fun startFetchAndSpeak(targetUrl: String) {
        val cleanUrl = extractCleanWebUrl(targetUrl)
        if (!cleanUrl.startsWith("https://", ignoreCase = true)) {
            status = "Không tìm thấy địa chỉ web hợp lệ."
            return
        }
        fetchJob?.cancel()
        urlInput = cleanUrl
        isLoading = true
        status = "Đang tải trang..."
        fetchJob = scope.launch {
            try {
                val ex = articleExtractor.fetchAndExtract(cleanUrl)
                title = ex.title
                author = ex.author
                extractedText = ex.text
                loadedUrl = cleanUrl
                isLoading = false
                val full = buildWebSpeechText(ex.title, ex.author, ex.text)
                onSaveItemsChanged(
                    if (ex.text.isBlank()) emptyList()
                    else listOf(ChapterSaveItem(ex.title.ifBlank { "Trang web" }, text = full))
                )
                if (ex.text.isNotBlank()) {
                    ownedSession = true
                    status = "Đang đọc (${ex.protocol}): ${ex.title.ifBlank { cleanUrl }}"
                    ttsManager.speak(
                        VietnameseDateTimeSpeech.normalizeForSpeech(full),
                        rate = speechRate,
                        pitch = speechPitch
                    )
                } else {
                    status = "Trang không có nội dung văn bản để đọc."
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                isLoading = false
            } catch (t: Throwable) {
                isLoading = false
                status = "Lỗi tải trang: ${t.message}"
            }
        }
    }

    LaunchedEffect(sharedUrlSeq) {
        if (sharedUrlSeq > 0 && sharedUrlSeq != lastHandledShareSeq && sharedUrl.isNotBlank()) {
            lastHandledShareSeq = sharedUrlSeq
            startFetchAndSpeak(sharedUrl)
        }
    }
    LaunchedEffect(speakFinishedSeq) {
        if (speakFinishedSeq > 0) ownedSession = false
    }
    DisposableEffect(Unit) {
        onDispose {
            fetchJob?.cancel()
            if (ttsManager.playbackState.value == TtsPlaybackState.PLAYING && ownedSession) {
                ttsManager.stop()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                ClickOutlinedButton(
                    text = "Xóa",
                    enabled = urlInput.isNotBlank() || extractedText.isNotBlank() || isLoading || isSpeaking,
                    onClick = {
                        fetchJob?.cancel()
                        fetchJob = null
                        isLoading = false
                        ownedSession = false
                        ttsManager.stop()
                        urlInput = ""
                        loadedUrl = ""
                        title = ""
                        author = ""
                        extractedText = ""
                        onSaveItemsChanged(emptyList())
                        status = "Dán hoặc chia sẻ link trang web từ trình duyệt để đọc ngay."
                    }
                )
            }
            if (extractedText.isNotBlank()) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (title.isNotBlank()) Text(title, fontWeight = FontWeight.Bold)
                        if (author.isNotBlank()) {
                            Text(
                                "Tác giả: $author",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Text(extractedText, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val activeAction = isSpeaking || isLoading
            androidx.compose.material3.Button(
                enabled = activeAction || urlInput.isNotBlank() || extractedText.isNotBlank(),
                onClick = {
                    clickSound()
                    if (isLoading) {
                        fetchJob?.cancel()
                        fetchJob = null
                        isLoading = false
                        status = "Đã dừng tải trang."
                        return@Button
                    }
                    if (isSpeaking) {
                        ttsManager.stop()
                        return@Button
                    }
                    val normalizedUrl = extractCleanWebUrl(urlInput)
                    if (isPaused && (normalizedUrl.isBlank() || normalizedUrl == loadedUrl)) {
                        if (ttsManager.resumeOrReplayLast()) return@Button
                    }
                    if (extractedText.isNotBlank() && (normalizedUrl.isBlank() || normalizedUrl == loadedUrl)) {
                        val full = buildWebSpeechText(title, author, extractedText)
                        ownedSession = true
                        ttsManager.speak(
                            VietnameseDateTimeSpeech.normalizeForSpeech(full),
                            rate = speechRate,
                            pitch = speechPitch
                        )
                        return@Button
                    }
                    startFetchAndSpeak(urlInput)
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = when {
                            isLoading -> "Dừng tải trang"
                            isSpeaking -> "Tạm dừng đọc trang"
                            isPaused -> "Phát tiếp từ chỗ tạm dừng"
                            else -> "Đọc trang web"
                        }
                        stateDescription = when {
                            isLoading -> "Đang tải"
                            isSpeaking -> "Đang phát"
                            isPaused -> "Đang tạm dừng"
                            else -> "Chưa phát"
                        }
                    }
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Dừng tải")
                } else {
                    Icon(
                        imageVector = if (isSpeaking) AppIcons.PauseBars else AppIcons.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp).padding(end = 2.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        when {
                            isSpeaking -> "Tạm dừng"
                            isPaused -> "Phát"
                            else -> "Đọc trang"
                        }
                    )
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
    compassInterference: Boolean = false,
    onActiveSpeechTextChanged: (String) -> Unit = {}
) {
    val clickSound = rememberClickSound()
    var tab by remember { mutableIntStateOf(0) } // 0 = La bàn, 1 = Phong thủy
    var sfxOn by remember { mutableStateOf(true) }
    var stereoOnHeadphones by remember { mutableStateOf(true) }
    val compassCtx = LocalContext.current
    var headphonesConnected by remember { mutableStateOf(SynthSfx.isHeadphonesConnected(compassCtx)) }
    DisposableEffect(compassCtx) {
        val am = compassCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                headphonesConnected = SynthSfx.isHeadphonesConnected(compassCtx)
            }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                headphonesConnected = SynthSfx.isHeadphonesConnected(compassCtx)
            }
        }
        am?.registerAudioDeviceCallback(cb, null)
        headphonesConnected = SynthSfx.isHeadphonesConnected(compassCtx)
        onDispose {
            am?.unregisterAudioDeviceCallback(cb)
        }
    }
    var autoSpeak by remember { mutableStateOf(true) }
    var sample1 by remember { mutableStateOf<Int?>(null) }
    var sample2 by remember { mutableStateOf<Int?>(null) }
    var sample3 by remember { mutableStateOf<Int?>(null) }
    var ownerDay by remember { mutableIntStateOf(1) }
    var ownerMonth by remember { mutableIntStateOf(1) }
    var ownerYear by remember { mutableIntStateOf(1990) }
    var ownerIsMale by remember { mutableStateOf(true) }
    var buildYear by remember { mutableIntStateOf(java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("GMT+07:00")).get(java.util.Calendar.YEAR).coerceIn(1800, 2199)) }
    var showPeriodExplain by remember { mutableStateOf(false) }
    var showPhongThuyCustomize by remember { mutableStateOf(false) }
    var show28Tu by remember { mutableStateOf(false) }
    var show36Layers by remember { mutableStateOf(false) }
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

    val loanDauForTop = remember(displayAzimuth) { CompassAssets.tuTuongLoanDauForDegree(displayAzimuth) }
    val activeCompassSpeech = remember(
        tab, displayAzimuth, displayDir, displayMountain, fieldWarning,
        sample1, sample2, sample3, ownerKuaName, ownerLunar.year, ownerBatTrachTable
    ) {
        val kvLabelTop = CompassDirections.khongVongLabel(displayAzimuth)
        if (tab == 0) {
            buildString {
                append(CompassDirections.describeForSpeech(displayAzimuth))
                append(" Tuyến ").append(kvLabelTop).append(".")
                if (fieldWarning) {
                    append(" Cảnh báo từ trường đang nhiễu, nên tránh vật kim loại và hiệu chỉnh la bàn.")
                }
            }
        } else {
            val tn = CompassDirections.threeNeedlesOf(displayAzimuth.toDouble())
            val pk = CompassDirections.phanKimOf(displayAzimuth.toDouble())
            val btStar = ownerBatTrachTable.getOrNull(displayDir.index).orEmpty()
            val btGood = btStar in goodBatTrachStars
            buildString {
                append(CompassDirections.describeForSpeech(displayAzimuth))
                append(" Tuyến ").append(kvLabelTop).append(". ")
                append("Tam châm: Địa bàn ").append(tn.diaBan)
                    .append(", Nhân bàn ").append(tn.nhanBan)
                    .append(", Thiên bàn ").append(tn.thienBan).append(". ")
                append("Phân kim số ").append(pk.index120).append(": ")
                    .append(pk.label).append(", ").append(pk.status).append(". ")
                    .append(pk.advice).append(" ")
                val bsSpeech = CompassAssets.batSatHoangTuyenForDegree(displayAzimuth)
                append("Bát Sát Hoàng Tuyền: ").append(bsSpeech.batSatWaterWarning).append(" ")
                    .append(bsSpeech.hoangTuyenWarning).append(" ")
                    .append(bsSpeech.diaChiHoangTuyenWarning).append(" ")
                val samplesTop = listOfNotNull(sample1, sample2, sample3)
                if (samplesTop.isNotEmpty()) {
                    val radList = samplesTop.map { Math.toRadians(it.toDouble()) }
                    val sumSin = radList.sumOf { kotlin.math.sin(it) }
                    val sumCos = radList.sumOf { kotlin.math.cos(it) }
                    val avgDeg = ((Math.toDegrees(kotlin.math.atan2(sumSin, sumCos)) + 360.0) % 360.0)
                        .let { kotlin.math.round(it).toInt() % 360 }
                    val avgMountain = CompassDirections.mountainOf(avgDeg)
                    val avgToa = CompassDirections.mountainOf(CompassDirections.toaDegOf(avgDeg))
                    append("Trung bình ").append(samplesTop.size).append(" điểm đo là ")
                        .append(avgDeg).append(" độ, tọa ").append(avgToa)
                        .append(", hướng ").append(avgMountain).append(". ")
                }
                append("Tứ tượng Loan Đầu: Trước mặt Tiền Chu Tước hướng ").append(loanDauForTop.frontDir)
                    .append(", sau lưng Hậu Huyền Vũ hướng ").append(loanDauForTop.backDir)
                    .append(", bên trái Tả Thanh Long hướng ").append(loanDauForTop.leftDir)
                    .append(", bên phải Hữu Bạch Hổ hướng ").append(loanDauForTop.rightDir).append(". ")
                if (btStar.isNotBlank()) {
                    val q = if (btGood) "hướng tốt" else "hướng xấu"
                    append("Gia chủ mệnh ").append(ownerKuaName)
                        .append(", âm lịch năm ").append(ownerLunar.year)
                        .append(". Hướng ").append(displayDir.name)
                        .append(" thuộc cung ").append(btStar).append(", ").append(q).append(".")
                }
            }.trim()
        }
    }
    LaunchedEffect(activeCompassSpeech) {
        onActiveSpeechTextChanged(activeCompassSpeech)
    }

    LaunchedEffect(Unit) {
        SynthSfx.preloadTuTuong(fsContext)
        if (!compassRunning) onToggleCompass()
    }
    DisposableEffect(Unit) {
        onDispose {
            pendingSpeakJob?.cancel()
            SynthSfx.stopActiveSounds()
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
                        pendingSpeakJob?.cancel()
                        pendingSpeakJob = null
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
                    pendingSpeakJob?.cancel()
                    pendingSpeakJob = null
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
                val delayMs = if (sfxOn) 350L else 0L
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
        // Khi vẫn ở trong cùng một hướng (di chuyển >= 15°, khớp 1 sơn Phong thủy, nghỉ >= 2,2s): chỉ đọc giọng, KHÔNG kêu chuông.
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
                SynthSfx.playTuTuongDirectionSound(dir.index, fsContext, stereoOnHeadphones)
            }
            if (autoSpeak) {
                pendingSpeakJob?.cancel()
                val btSuffix = if (tab == 1 && currentBatTrachStar.isNotBlank()) {
                    val quality = if (currentBatTrachIsGood) "hướng tốt" else "hướng xấu"
                    ", cung $currentBatTrachStar ($quality)"
                } else ""
                val snapDeg = compassAzimuth
                val snapDirName = dir.name
                val snapMountain = mountain
                val snapTrigram = dir.trigram
                val snapElement = dir.element
                val spoken = if (tab == 0) {
                    "$snapDeg độ, hướng $snapDirName"
                } else {
                    "$snapDeg độ, hướng $snapDirName, sơn $snapMountain, quẻ $snapTrigram, hành $snapElement$btSuffix"
                }
                val isOrdinalDir = (dir.index % 2 == 1)
                val delayMs = if (sfxOn) (if (isOrdinalDir) 650L else 350L) else 0L
                pendingSpeakJob = uiScope.launch {
                    if (delayMs > 0L) kotlinx.coroutines.delay(delayMs)
                    ttsManager.speak(spoken, rate = speechRate, pitch = speechPitch)
                }
            }
            return@LaunchedEffect
        }

        val prevDeg = lastSpokenDeg
        val movedWithinSameDir = dir.index == lastSpokenDir &&
            (prevDeg == null || CompassDirections.degDelta(compassAzimuth, prevDeg) >= 15)
        if (movedWithinSameDir && autoSpeak && now - lastSpokenMs >= 2200L) {
            pendingSpeakJob?.cancel()
            pendingSpeakJob = null
            val snapDeg = compassAzimuth
            lastSpokenDeg = snapDeg
            lastSpokenMs = now
            val btSuffix = if (tab == 1 && currentBatTrachStar.isNotBlank()) {
                val quality = if (currentBatTrachIsGood) "hướng tốt" else "hướng xấu"
                ", cung $currentBatTrachStar ($quality)"
            } else ""
            val spoken = if (tab == 0) {
                "$snapDeg độ, hướng ${dir.name}"
            } else {
                "$snapDeg độ, hướng ${dir.name}, sơn $mountain$btSuffix"
            }
            ttsManager.speak(spoken, rate = speechRate, pitch = speechPitch)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = tab == 0, onClick = { clickSound(); tab = 0 }, label = { Text("La bàn") })
            FilterChip(selected = tab == 1, onClick = { clickSound(); tab = 1 }, label = { Text("Phong thủy") })
        }
        if (tab == 1) {
            val ownerLeapTxt = if (ownerLunar.leap) " (nhuận)" else ""
            val ownerDayOpts = (1..maxOwnerDay).map { idx -> (idx - 1) to "$idx" }
            val ownerMonthOpts = (1..12).map { idx -> (idx - 1) to "Tháng $idx" }
            ClickOutlinedButton(
                text = if (showPhongThuyCustomize) "Ẩn tùy chỉnh gia chủ & năm vận" else "Tùy chỉnh gia chủ & năm vận",
                onClick = { showPhongThuyCustomize = !showPhongThuyCustomize },
                modifier = Modifier.fillMaxWidth()
            )
            if (showPhongThuyCustomize) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Gia chủ (Bát Trạch)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = ownerIsMale, onClick = { clickSound(); ownerIsMale = true }, label = { Text("Nam") })
                            FilterChip(selected = !ownerIsMale, onClick = { clickSound(); ownerIsMale = false }, label = { Text("Nữ") })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            SelectorDropdownButton(
                                label = "Ngày",
                                selectedText = "$safeOwnerDay",
                                options = ownerDayOpts,
                                onSelect = { ownerDay = it + 1 },
                                modifier = Modifier.weight(1f)
                            )
                            SelectorDropdownButton(
                                label = "Tháng",
                                selectedText = "$ownerMonth",
                                options = ownerMonthOpts,
                                onSelect = { ownerMonth = it + 1 },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        YearInputField(
                            label = "Năm sinh dương lịch",
                            year = ownerYear,
                            onYearChange = { ownerYear = it },
                            showCanChi = false
                        )
                        Text(
                            "Âm lịch: ${ownerLunar.day}/${ownerLunar.month}$ownerLeapTxt/${ownerLunar.year} (${LunarCalendar.canChiYear(ownerLunar.year)})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        YearInputField(
                            label = "Năm xây dựng / nhập trạch (Năm vận)",
                            year = buildYear,
                            onYearChange = { buildYear = it },
                            showCanChi = false
                        )
                    }
                }
            }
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
                ClickOutlinedButton(
                    text = if (compassRunning) "Tạm dừng la bàn" else "Bật lại la bàn",
                    onClick = onToggleCompass,
                    modifier = Modifier.fillMaxWidth()
                )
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

                val loanDau = remember(displayAzimuth) { CompassAssets.tuTuongLoanDauForDegree(displayAzimuth) }
                val fixedTuTuong = remember { CompassAssets.tuTuongFixedList(fsContext) }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            clickSound()
                            val spoken = "Tứ Tượng Loan Đầu khi quay mặt hướng ${loanDau.frontDir} ${loanDau.frontDeg} độ: " +
                                "Trước mặt là Tiền Chu Tước hướng ${loanDau.frontDir}, nên thoáng đãng. " +
                                "Sau lưng là Hậu Huyền Vũ hướng ${loanDau.backDir}, làm điểm tựa. " +
                                "Bên trái là Tả Thanh Long hướng ${loanDau.leftDir}, chuộng sinh khí. " +
                                "Bên phải là Hữu Bạch Hổ hướng ${loanDau.rightDir}, chuộng yên tĩnh. " +
                                if (loanDau.coincidesWithFixed) "Trùng với phương vị gốc Tọa Bắc hướng Nam."
                                else "Còn phương vị thiên văn cố định là Đông Thanh Long, Nam Chu Tước, Tây Bạch Hổ, Bắc Huyền Vũ."
                            ttsManager.speak(spoken, rate = speechRate, pitch = speechPitch)
                        }
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Tứ Tượng (Loan Đầu & Thiên Văn)", fontWeight = FontWeight.Bold)
                        Text(
                            "Đứng trong nhà nhìn ra hướng đang đo (${loanDau.frontDir} ${loanDau.frontDeg}°):",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text("• Trước mặt — Tiền Chu Tước: ${loanDau.frontDir} (${loanDau.frontDeg}°) · thoáng, Minh Đường", style = MaterialTheme.typography.bodySmall)
                        Text("• Sau lưng — Hậu Huyền Vũ: ${loanDau.backDir} (${loanDau.backDeg}°) · điểm tựa vững chắc", style = MaterialTheme.typography.bodySmall)
                        Text("• Bên trái — Tả Thanh Long: ${loanDau.leftDir} (${loanDau.leftDeg}°) · động, sinh khí", style = MaterialTheme.typography.bodySmall)
                        Text("• Bên phải — Hữu Bạch Hổ: ${loanDau.rightDir} (${loanDau.rightDeg}°) · tĩnh, gọn gàng", style = MaterialTheme.typography.bodySmall)
                        Text(
                            if (loanDau.coincidesWithFixed) "✓ Đang trùng với phương vị gốc (Tọa Bắc hướng Nam)."
                            else "Phương vị gốc cố định (28 Tú):",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        if (!loanDau.coincidesWithFixed) {
                            fixedTuTuong.forEach { line ->
                                Text("  · $line", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                val displayBtStar = ownerBatTrachTable.getOrNull(displayDir.index).orEmpty()
                val displayBtGood = displayBtStar in goodBatTrachStars
                val btGenderLabel = if (ownerIsMale) "Nam" else "Nữ"

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            clickSound()
                            if (displayBtStar.isNotBlank()) {
                                val q = if (displayBtGood) "hướng tốt" else "hướng xấu"
                                ttsManager.speak(
                                    "Gia chủ $btGenderLabel mệnh $ownerKuaName, âm lịch năm ${LunarCalendar.canChiYear(ownerLunar.year)}. Hướng ${displayDir.name} thuộc cung $displayBtStar, $q.",
                                    rate = speechRate,
                                    pitch = speechPitch
                                )
                            }
                        }
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Gia chủ & Bát Trạch", fontWeight = FontWeight.Bold)
                        Text(
                            "$btGenderLabel · Sinh DL $safeOwnerDay/$ownerMonth/$ownerYear · ÂL ${LunarCalendar.canChiYear(ownerLunar.year)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (displayBtStar.isNotBlank()) {
                            Text(
                                "Cung phi: $ownerKuaName",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "Hướng ${displayDir.name}: $displayBtStar (${if (displayBtGood) "Hướng tốt" else "Hướng xấu"})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (displayBtGood) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            "Chạm nút Tùy chỉnh ở trên để đổi thông tin gia chủ. Chạm thẻ để nghe đọc.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                            Text("Năm vận & Huyền Không Phi Tinh", fontWeight = FontWeight.Bold, maxLines = 2, modifier = Modifier.weight(1f).padding(end = 8.dp))
                            TextButton(onClick = { clickSound(); showPeriodExplain = !showPeriodExplain }) {
                                Text(if (showPeriodExplain) "Ẩn" else "Giải thích", maxLines = 1)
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
                        Text(
                            "Năm xây dựng / nhập trạch: $buildYear",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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

                val batSatInfo = remember(displayAzimuth) { CompassAssets.batSatHoangTuyenForDegree(displayAzimuth) }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            clickSound()
                            val spoken = "Bát Sát và Hoàng Tuyền cho tọa ${batSatInfo.toaMountain} (${batSatInfo.toaQuai}), hướng ${batSatInfo.huongMountain}. " +
                                "${batSatInfo.batSatWaterWarning} ${batSatInfo.batSatDayWarning} " +
                                "${batSatInfo.hoangTuyenWarning} ${batSatInfo.diaChiHoangTuyenWarning}"
                            ttsManager.speak(spoken, rate = speechRate, pitch = speechPitch)
                        }
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Bát Sát & Hoàng Tuyền (La Kinh)", fontWeight = FontWeight.Bold)
                        Text(
                            text = batSatInfo.batSatWaterWarning,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (batSatInfo.batSatDirectHit) FontWeight.Bold else FontWeight.Normal,
                            color = if (batSatInfo.batSatDirectHit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                        if (batSatInfo.batSatDayWarning.isNotBlank()) {
                            Text(batSatInfo.batSatDayWarning, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(batSatInfo.hoangTuyenWarning, style = MaterialTheme.typography.bodySmall)
                        Text(batSatInfo.diaChiHoangTuyenWarning, style = MaterialTheme.typography.bodySmall)
                        Text(
                            "Nguồn: La Kinh Luận Giải.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                val thauDiaLine = remember(displayAzimuth) { CompassAssets.thauDiaSummaryForDegree(fsContext, displayAzimuth) }
                val xuyenSonLine = remember(displayAzimuth) { CompassAssets.xuyenSonSummaryForDegree(fsContext, displayAzimuth) }
                val list28Tu = remember { (0 until 28).map { CompassAssets.nhiThapBatTuAt(fsContext, it) }.filter { it.isNotBlank() } }
                val list36Layers = remember { CompassAssets.laKinh36Layers(fsContext) }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Tầng sâu La Kinh", fontWeight = FontWeight.Bold)
                        if (thauDiaLine.isNotBlank()) {
                            Text(thauDiaLine, style = MaterialTheme.typography.bodySmall)
                        }
                        if (xuyenSonLine.isNotBlank()) {
                            Text(xuyenSonLine, style = MaterialTheme.typography.bodySmall)
                        }
                        if (list28Tu.isNotEmpty()) {
                            ClickOutlinedButton(
                                text = if (show28Tu) "Ẩn Nhị Thập Bát Tú (28 sao)" else "Xem Nhị Thập Bát Tú (28 sao)",
                                onClick = { show28Tu = !show28Tu },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (show28Tu) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        list28Tu.forEachIndexed { idx, line ->
                                            Text("${idx + 1}. $line", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                        if (list36Layers.isNotEmpty()) {
                            ClickOutlinedButton(
                                text = if (show36Layers) "Ẩn mục lục 36 tầng La Kinh" else "Xem mục lục 36 tầng La Kinh",
                                onClick = { show36Layers = !show36Layers },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (show36Layers) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        list36Layers.forEach { line ->
                                            Text(line, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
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

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (headphonesConnected) {
                val hpLabel = if (stereoOnHeadphones) "Tai nghe nổi: Bật" else "Tai nghe nổi: Tắt"
                val hpDesc = if (stereoOnHeadphones) {
                    "Âm thanh nổi trái phải khi đeo tai nghe đang bật. Chạm để tắt."
                } else {
                    "Âm thanh nổi trái phải khi đeo tai nghe đang tắt. Chạm để bật."
                }
                if (stereoOnHeadphones) {
                    FilledTonalButton(
                        onClick = { clickSound(); stereoOnHeadphones = false },
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .semantics { contentDescription = hpDesc }
                    ) {
                        Text(hpLabel, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    OutlinedButton(
                        onClick = { clickSound(); stereoOnHeadphones = true },
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .semantics { contentDescription = hpDesc }
                    ) {
                        Text(hpLabel, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val sfxLabel = if (sfxOn) "Âm hiệu: Bật" else "Âm hiệu: Tắt"
                val sfxDesc = if (sfxOn) {
                    "Âm thanh điều hướng Tứ Tượng và Không Vong đang bật. Chạm để tắt."
                } else {
                    "Âm thanh điều hướng Tứ Tượng và Không Vong đang tắt. Chạm để bật."
                }
                val sfxModifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .semantics { contentDescription = sfxDesc }
                val sfxPad = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                if (sfxOn) {
                    FilledTonalButton(
                        onClick = { clickSound(); sfxOn = false },
                        contentPadding = sfxPad,
                        modifier = sfxModifier
                    ) {
                        Text(sfxLabel, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    OutlinedButton(
                        onClick = { clickSound(); sfxOn = true },
                        contentPadding = sfxPad,
                        modifier = sfxModifier
                    ) {
                        Text(sfxLabel, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                }

                val lockActive = lockedAzimuth != null
                val lockLabel = if (lockActive) "Mở khóa" else "Khóa hướng"
                val lockDesc = if (lockActive) {
                    "Đang khóa hướng ${displayDir.name} ${displayAzimuth} độ. Chạm để mở khóa."
                } else {
                    "Chạm để khóa hướng hiện tại ${compassAzimuth} độ."
                }
                val lockModifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .semantics { contentDescription = lockDesc }
                val onToggleLock = {
                    clickSound()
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
                if (lockActive) {
                    Button(
                        onClick = onToggleLock,
                        contentPadding = sfxPad,
                        modifier = lockModifier
                    ) {
                        Text(lockLabel, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    OutlinedButton(
                        onClick = onToggleLock,
                        contentPadding = sfxPad,
                        modifier = lockModifier
                    ) {
                        Text(lockLabel, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                }

                val autoLabel = if (autoSpeak) "Tự đọc: Bật" else "Tự đọc: Tắt"
                val autoDesc = if (autoSpeak) {
                    "Tự động đọc hướng khi xoay máy đang bật. Chạm để tắt."
                } else {
                    "Tự động đọc hướng khi xoay máy đang tắt. Chạm để bật."
                }
                val autoModifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .semantics { contentDescription = autoDesc }
                if (autoSpeak) {
                    FilledTonalButton(
                        onClick = { clickSound(); autoSpeak = false },
                        contentPadding = sfxPad,
                        modifier = autoModifier
                    ) {
                        Text(autoLabel, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    OutlinedButton(
                        onClick = { clickSound(); autoSpeak = true },
                        contentPadding = sfxPad,
                        modifier = autoModifier
                    ) {
                        Text(autoLabel, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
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
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            shortLines.filter { it.isNotBlank() }.forEach { line ->
                Text(line, style = MaterialTheme.typography.bodyMedium)
            }
            if (detailLines.isNotEmpty()) {
                ClickOutlinedButton(
                    text = if (expanded) "Ẩn luận giải" else "Xem luận giải thêm",
                    onClick = { expanded = !expanded },
                    modifier = Modifier.fillMaxWidth()
                )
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
private fun NgoTatToLineRow(
    position: Int,
    line: NgoTatToLine,
    isYang: Boolean?,
    isMoving: Boolean,
    isPrimaryFocus: Boolean,
    resetKey: Any?
) {
    var expanded by remember(resetKey, position, isMoving) { mutableStateOf(isMoving) }
    var showDetail by remember(resetKey, position) { mutableStateOf(false) }
    val yinYangWord = when (isYang) {
        true -> "Dương"
        false -> "Âm"
        null -> ""
    }
    val statusText = when {
        isPrimaryFocus -> "đang động · hào chính"
        isMoving -> "đang động"
        else -> "tĩnh"
    }
    val headerLabel = if (yinYangWord.isNotEmpty()) {
        "Hào $position ($yinYangWord · $statusText)"
    } else {
        "Hào $position ($statusText)"
    }
    val actionLabel = if (expanded) "Thu gọn" else "Mở"
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = "$actionLabel $headerLabel"
            }
            .clickable { expanded = !expanded },
        tonalElevation = if (isMoving) 2.dp else 0.dp,
        shape = MaterialTheme.shapes.small
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = headerLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isMoving) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (expanded) "Ẩn" else "Xem",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (expanded) {
                if (line.am.isNotBlank()) {
                    Text("Dịch âm: ${line.am}", style = MaterialTheme.typography.bodySmall)
                }
                if (line.nghia.isNotBlank()) {
                    Text("Dịch nghĩa: ${line.nghia}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                }
                if (line.giaiNghia.isNotBlank()) {
                    TextButton(
                        onClick = { showDetail = !showDetail },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(if (showDetail) "Ẩn giải nghĩa" else "Xem giải nghĩa Trình Di – Chu Hy")
                    }
                    if (showDetail) {
                        Text(line.giaiNghia, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private fun buildNgoTatToFullSpeech(
    primaryNtt: NgoTatToHexagram,
    transformedNtt: NgoTatToHexagram?,
    movingLines: List<Int>,
    movingRule: String
): String {
    val sortedMoving = movingLines.distinct().sorted()
    val staticLines = (1..6).filter { it !in sortedMoving }
    return buildString {
        append("Quẻ ${primaryNtt.name}. ")
        if (movingRule.isNotBlank()) append(movingRule).append(" ")
        if (sortedMoving.size == 6 && primaryNtt.dung != null) {
            append(primaryNtt.dung.nghia).append(" ")
        } else if (sortedMoving.size in 1..2) {
            val orderedRead = if (sortedMoving.size == 2) listOf(sortedMoving.last(), sortedMoving.first()) else sortedMoving
            for (pos in orderedRead) {
                val li = primaryNtt.lines[pos] ?: continue
                append("Hào $pos: ").append(li.nghia).append(" ")
            }
        } else if (sortedMoving.size in 4..5 && transformedNtt != null) {
            for (pos in staticLines) {
                val li = transformedNtt.lines[pos] ?: continue
                append("Quẻ biến ${transformedNtt.name}, hào $pos: ").append(li.nghia).append(" ")
            }
        }
        append("Ý nghĩa tổng quẻ: ").append(primaryNtt.thoanTuNghia).append(" ")
        append(primaryNtt.daiTuongNghia).append(" ")
        if (transformedNtt != null && transformedNtt.number != primaryNtt.number) {
            append("Quẻ biến ${transformedNtt.name}: ").append(transformedNtt.thoanTuNghia).append(" ")
        }
    }.trim()
}

@Composable
private fun NgoTatToHexagramCard(
    primaryNtt: NgoTatToHexagram,
    transformedNtt: NgoTatToHexagram?,
    movingLines: List<Int>,
    primaryBits: String,
    movingRule: String,
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float,
    speakFinishedSeq: Int,
    resetKey: Any?
) {
    var showHanBlock by remember(resetKey) { mutableStateOf(false) }
    var showIntro by remember(resetKey) { mutableStateOf(false) }
    var showThoanDetail by remember(resetKey) { mutableStateOf(false) }
    var showTuongDetail by remember(resetKey) { mutableStateOf(false) }
    var showDungDetail by remember(resetKey) { mutableStateOf(false) }

    val sortedMoving = remember(movingLines) { movingLines.distinct().sorted() }
    val staticLines = remember(sortedMoving) { (1..6).filter { it !in sortedMoving } }
    val primaryFocusLine = when (sortedMoving.size) {
        1 -> sortedMoving.first()
        2 -> sortedMoving.last()
        else -> null
    }
    val transformedFocusLine = when (sortedMoving.size) {
        4 -> staticLines.firstOrNull()
        5 -> staticLines.firstOrNull()
        else -> null
    }
    val showDungOnTop = primaryNtt.dung != null && (sortedMoving.size == 6 || sortedMoving.isEmpty())

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Quẻ ${primaryNtt.name}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            if (movingRule.isNotBlank()) {
                Text(
                    text = movingRule,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
            }

            // Khối Chữ Hán riêng ở phía trên (mặc định thu gọn 1 chạm để đọc & nghe Tiếng Việt liền mạch)
            val hasAnyHan = primaryNtt.hanTitle.isNotBlank() || primaryNtt.thoanTuHan.isNotBlank() ||
                primaryNtt.daiTuongHan.isNotBlank() || primaryNtt.lines.values.any { it.han.isNotBlank() }
            if (hasAnyHan) {
                ClickOutlinedButton(
                    text = if (showHanBlock) "Ẩn nguyên văn chữ Hán" else "Xem nguyên văn chữ Hán",
                    onClick = { showHanBlock = !showHanBlock },
                    modifier = Modifier.fillMaxWidth()
                )
                if (showHanBlock) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        tonalElevation = 1.dp,
                        shape = MaterialTheme.shapes.small
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (primaryNtt.hanTitle.isNotBlank()) {
                                Text(
                                    text = primaryNtt.hanTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (primaryNtt.thoanTuHan.isNotBlank()) {
                                Text("Thoán từ: ${primaryNtt.thoanTuHan}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            if (primaryNtt.daiTuongHan.isNotBlank()) {
                                Text("Đại tượng: ${primaryNtt.daiTuongHan}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            for (pos in 1..6) {
                                val h = primaryNtt.lines[pos]?.han.orEmpty()
                                if (h.isNotBlank()) {
                                    Text("Hào $pos: $h", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            if (primaryNtt.dung != null && primaryNtt.dung.han.isNotBlank()) {
                                Text(primaryNtt.dung.han, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            // Bản dịch Tiếng Việt liền mạch: 6 Hào -> Ý nghĩa tổng quẻ -> Quẻ biến
            if (showDungOnTop && primaryNtt.dung != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    tonalElevation = 3.dp,
                    shape = MaterialTheme.shapes.small
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "${primaryNtt.dung.label}${if (sortedMoving.size == 6) " (6 hào động — lời chính)" else " (tham khảo khi 6 hào đều động)"}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text("Dịch âm: ${primaryNtt.dung.am}", style = MaterialTheme.typography.bodySmall)
                        Text("Dịch nghĩa: ${primaryNtt.dung.nghia}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        if (primaryNtt.dung.giaiNghia.isNotBlank()) {
                            TextButton(
                                onClick = { showDungDetail = !showDungDetail },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Text(if (showDungDetail) "Ẩn giải nghĩa" else "Xem giải nghĩa Trình Di – Chu Hy")
                            }
                            if (showDungDetail) {
                                Text(primaryNtt.dung.giaiNghia, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (pos in 1..6) {
                    val lineObj = primaryNtt.lines[pos] ?: continue
                    val isMoving = pos in sortedMoving
                    val isYang = primaryBits.getOrNull(pos - 1)?.let { it == '1' }
                    NgoTatToLineRow(
                        position = pos,
                        line = lineObj,
                        isYang = isYang,
                        isMoving = isMoving,
                        isPrimaryFocus = (primaryFocusLine == pos),
                        resetKey = resetKey
                    )
                }
            }

            Text("Ý nghĩa tổng của quẻ", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (primaryNtt.thoanTuAm.isNotBlank()) {
                Text("Dịch âm: ${primaryNtt.thoanTuAm}", style = MaterialTheme.typography.bodySmall)
            }
            if (primaryNtt.thoanTuNghia.isNotBlank()) {
                Text("Dịch nghĩa: ${primaryNtt.thoanTuNghia}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            }
            if (primaryNtt.daiTuongAm.isNotBlank()) {
                Text("Đại tượng (dịch âm): ${primaryNtt.daiTuongAm}", style = MaterialTheme.typography.bodySmall)
            }
            if (primaryNtt.daiTuongNghia.isNotBlank()) {
                Text("Đại tượng (dịch nghĩa): ${primaryNtt.daiTuongNghia}", style = MaterialTheme.typography.bodySmall)
            }
            if (primaryNtt.gioiThieu.isNotBlank()) {
                TextButton(
                    onClick = { showIntro = !showIntro },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Text(if (showIntro) "Ẩn lời giới thiệu quẻ" else "Xem lời giới thiệu quẻ")
                }
                if (showIntro) {
                    Text(primaryNtt.gioiThieu, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (primaryNtt.thoanTuGiaiNghia.isNotBlank()) {
                TextButton(
                    onClick = { showThoanDetail = !showThoanDetail },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Text(if (showThoanDetail) "Ẩn giải nghĩa Thoán từ" else "Xem giải nghĩa Trình Di – Chu Hy (Thoán từ)")
                }
                if (showThoanDetail) {
                    Text(primaryNtt.thoanTuGiaiNghia, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (primaryNtt.daiTuongGiaiNghia.isNotBlank()) {
                TextButton(
                    onClick = { showTuongDetail = !showTuongDetail },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Text(if (showTuongDetail) "Ẩn giải nghĩa Đại tượng" else "Xem giải nghĩa Trình Di – Chu Hy (Đại tượng)")
                }
                if (showTuongDetail) {
                    Text(primaryNtt.daiTuongGiaiNghia, style = MaterialTheme.typography.bodySmall)
                }
            }

            if (transformedNtt != null && transformedNtt.number != primaryNtt.number) {
                Text(
                    text = "Quẻ biến: ${transformedNtt.name}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text("Dịch âm: ${transformedNtt.thoanTuAm}", style = MaterialTheme.typography.bodySmall)
                Text("Dịch nghĩa: ${transformedNtt.thoanTuNghia}", style = MaterialTheme.typography.bodySmall)
                Text("Đại tượng: ${transformedNtt.daiTuongNghia}", style = MaterialTheme.typography.bodySmall)
                if (transformedFocusLine != null) {
                    transformedNtt.lines[transformedFocusLine]?.let { focusLine ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            tonalElevation = 2.dp,
                            shape = MaterialTheme.shapes.small
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = "Hào tĩnh chính ở quẻ biến: Hào $transformedFocusLine",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text("Dịch âm: ${focusLine.am}", style = MaterialTheme.typography.bodySmall)
                                Text("Dịch nghĩa: ${focusLine.nghia}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }

            Text(
                text = "Nguồn: Kinh Dịch Trọn Bộ — Ngô Tất Tố dịch và chú giải (NXB Văn Học).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

@Composable
fun IChingScreen(
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float = 1.0f,
    speakFinishedSeq: Int = 0,
    onActiveSpeechTextChanged: (String) -> Unit = {}
) {
    val icContext = LocalContext.current
    val icScope = rememberCoroutineScope()
    var result by remember { mutableStateOf<IChingCastResult?>(null) }
    var isCasting by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        SynthSfx.preloadTuTuong(icContext)
    }
    LaunchedEffect(result) {
        if (result == null) onActiveSpeechTextChanged("")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ClickButton(
            text = if (isCasting) "Đang gieo quẻ..." else "Gieo quẻ",
            onClick = {
                if (isCasting) return@ClickButton
                isCasting = true
                ttsManager.stop()
                SynthSfx.playCoinToss(icContext)
                icScope.launch {
                    kotlinx.coroutines.delay(1050L) // Khớp đúng mốc nhiều thẻ tre rơi trong iching_cast.ogg
                    result = IChingEngine.castHexagram()
                    isCasting = false
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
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
                val primaryNtt = remember(primaryDetail?.number) {
                    primaryDetail?.let { IChingAssets.ngoTatToHexagram(icContext, it.number) }
                }
                val transNtt = remember(transDetail?.number) {
                    transDetail?.let { IChingAssets.ngoTatToHexagram(icContext, it.number) }
                }
                val movingRule = remember(r.movingLines, r.primaryBits) {
                    IChingAssets.movingLineRule(r.movingLines, r.primaryBits)
                }
                val nuclearName = remember(r.primaryBits) {
                    IChingEngine.HEXAGRAM_NAMES[IChingAssets.nuclearBits(r.primaryBits)] ?: ""
                }
                val oppositeName = remember(r.primaryBits) {
                    IChingEngine.HEXAGRAM_NAMES[IChingAssets.oppositeBits(r.primaryBits)] ?: ""
                }
                val reverseName = remember(r.primaryBits) {
                    IChingEngine.HEXAGRAM_NAMES[IChingAssets.reverseBits(r.primaryBits)] ?: ""
                }
                val movingTxt = if (r.movingLines.isEmpty()) "Không có hào động" else "Hào động: ${r.movingLines.joinToString(", ")}"
                val shortLines = buildList {
                    add("Hào (dưới lên trên): ${r.linesBottomToTop.joinToString(" - ")}")
                    add(movingTxt)
                    if (movingRule.isNotBlank()) add(movingRule)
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
                    val relatedParts = buildList {
                        if (nuclearName.isNotBlank()) add("Quẻ Hỗ: $nuclearName")
                        if (oppositeName.isNotBlank()) add("Quẻ Thác: $oppositeName")
                        if (reverseName.isNotBlank()) add("Quẻ Tông: $reverseName")
                    }
                    if (relatedParts.isNotEmpty()) {
                        add(relatedParts.joinToString(" · "))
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
                }
                val fullSpeech = buildString {
                    append("Quẻ chính: ").append(r.primaryName).append(". ")
                    append(movingTxt).append(". ")
                    if (movingRule.isNotBlank()) append(movingRule).append(" ")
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
                val nttFullSpeech = remember(primaryNtt, transNtt, r.movingLines, movingRule) {
                    if (primaryNtt != null) buildNgoTatToFullSpeech(primaryNtt, transNtt, r.movingLines, movingRule) else ""
                }
                val combinedIChingSpeech = listOf(fullSpeech.trim(), nttFullSpeech).filter { it.isNotBlank() }.joinToString(" ")
                LaunchedEffect(combinedIChingSpeech) {
                    onActiveSpeechTextChanged(combinedIChingSpeech)
                }
                val resetKey = "${r.linesBottomToTop.joinToString("-")}-${r.primaryBits}"
                InterpretationExpandAndSpeakCard(
                    title = "Quẻ chính: ${r.primaryName}",
                    shortLines = shortLines,
                    detailLines = detailLines,
                    speechText = fullSpeech,
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = resetKey
                )
                if (primaryNtt != null) {
                    NgoTatToHexagramCard(
                        primaryNtt = primaryNtt,
                        transformedNtt = transNtt,
                        movingLines = r.movingLines,
                        primaryBits = r.primaryBits,
                        movingRule = movingRule,
                        ttsManager = ttsManager,
                        speechRate = speechRate,
                        speechPitch = speechPitch,
                        speakFinishedSeq = speakFinishedSeq,
                        resetKey = resetKey
                    )
                }
            } ?: run {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            "Sẵn sàng gieo quẻ & tra cứu Kinh Dịch",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Chạm nút Gieo quẻ phía trên để gieo 6 hào ngẫu nhiên, hoặc chọn trực tiếp một quẻ trong mục Tra cứu nhanh 64 quẻ để xem nguyên văn.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Nguồn: Kinh Dịch (Ngô Tất Tố dịch) & Chu Dịch chính thống.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TuViScreen(
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float = 1.0f,
    speakFinishedSeq: Int = 0,
    onActiveSpeechTextChanged: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val clickSound = rememberClickSound()
    val cal = remember { Calendar.getInstance(java.util.TimeZone.getTimeZone("GMT+07:00")) }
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
    var birthHourIdx by remember { mutableIntStateOf(-1) }
    var isMale by remember { mutableStateOf(true) }
    val hiepKyData = remember(context) { HiepKyAssets.load(context) }
    var selectedDungSuId by remember { mutableStateOf("all") }
    var optionalBirthYearText by remember { mutableStateOf("") }
    val optionalBirthLunarYear = optionalBirthYearText.toIntOrNull()?.takeIf { it in 1900..2100 }
    var showDayPickerSheet by remember { mutableStateOf(false) }
    var showGoodDaysSheet by remember { mutableStateOf(false) }

    // Năm xem riêng cho tab Xem tuổi & Lá số (tính theo năm Âm lịch cho nhất quán)
    var targetLunarYear by remember { mutableIntStateOf(currentLunarYear) }

    // Khung riêng cho tab Hợp tuổi: nhập Ngày/Tháng/Năm Dương lịch để tự quy đổi chuẩn sang năm Can Chi Âm lịch (tránh sai lệch trước Tết)
    var compatDayA by remember { mutableIntStateOf(15) }
    var compatMonthA by remember { mutableIntStateOf(6) }
    var compatSolarYearA by remember { mutableIntStateOf(1990) }
    var compatMaleA by remember { mutableStateOf(true) }
    var compatDayB by remember { mutableIntStateOf(15) }
    var compatMonthB by remember { mutableIntStateOf(6) }
    var compatSolarYearB by remember { mutableIntStateOf(1992) }
    var compatMaleB by remember { mutableStateOf(false) }
    var showCompatCustomize by remember { mutableStateOf(false) }
    var showXemTuoiCustomize by remember { mutableStateOf(false) }

    val safeCompatDayA = compatDayA.coerceIn(1, LunarCalendar.maxDaysInMonth(compatMonthA, compatSolarYearA))
    val safeCompatDayB = compatDayB.coerceIn(1, LunarCalendar.maxDaysInMonth(compatMonthB, compatSolarYearB))
    val compatAlmanacA = remember(safeCompatDayA, compatMonthA, compatSolarYearA) {
        LunarCalendar.evaluateDay(safeCompatDayA, compatMonthA, compatSolarYearA, 0)
    }
    val compatAlmanacB = remember(safeCompatDayB, compatMonthB, compatSolarYearB) {
        LunarCalendar.evaluateDay(safeCompatDayB, compatMonthB, compatSolarYearB, 0)
    }
    val compatYearA = compatAlmanacA.lunar.year
    val compatYearB = compatAlmanacB.lunar.year

    val monthOptions = remember { (1..12).map { m -> m to "Tháng $m" } }
    val hourOptions = remember {
        LunarCalendar.CHI.mapIndexed { idx, chi ->
            idx to "Giờ $chi (${LunarCalendar.HOUR_RANGES[idx]})"
        }
    }
    val viewHourOptions = remember(hourOptions) {
        listOf(-1 to "Cả ngày (chưa chọn giờ)") + hourOptions
    }
    val birthHourOptions = remember(hourOptions) {
        listOf(-1 to "Không rõ giờ", 0 to "Giờ Tý sớm (0h–1h)") +
            hourOptions.drop(1) +
            listOf(12 to "Giờ Tý muộn (23h–24h) · +1 ngày")
    }
    val dungSuOptions = remember(hiepKyData) {
        listOf("all" to "Xem chung") + hiepKyData.dungSuRules.map { it.id to it.label }
    }
    val selectedDungSuRule = remember(hiepKyData, selectedDungSuId) {
        hiepKyData.dungSuRules.firstOrNull { it.id == selectedDungSuId }
    }
    val genderOptions = remember { listOf(true to "Nam", false to "Nữ") }

    val maxViewDay = LunarCalendar.maxDaysInMonth(viewMonth, viewYear)
    val safeViewDay = viewDay.coerceIn(1, maxViewDay)
    val viewDayOptions = remember(maxViewDay) { (1..maxViewDay).map { d -> d to "Ngày $d" } }

    val maxBirthDay = LunarCalendar.maxDaysInMonth(birthMonth, birthYear)
    val safeBirthDay = birthDay.coerceIn(1, maxBirthDay)
    val birthDayOptions = remember(maxBirthDay) { (1..maxBirthDay).map { d -> d to "Ngày $d" } }

    val dayAlmanac = remember(safeViewDay, viewMonth, viewYear, viewHourIdx) {
        LunarCalendar.evaluateDay(safeViewDay, viewMonth, viewYear, viewHourIdx.coerceAtLeast(0))
    }
    var isLateTy by remember { mutableStateOf(false) }
    val isLateTyNextDay = birthHourIdx == 12 || (birthHourIdx == 0 && isLateTy)
    val effectiveBirthSolar = remember(safeBirthDay, birthMonth, birthYear, isLateTyNextDay) {
        if (!isLateTyNextDay) Triple(safeBirthDay, birthMonth, birthYear)
        else {
            val nextCal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("GMT+07:00")).apply {
                set(birthYear, birthMonth - 1, safeBirthDay, 12, 0, 0)
                add(java.util.Calendar.DAY_OF_MONTH, 1)
            }
            Triple(
                nextCal.get(java.util.Calendar.DAY_OF_MONTH),
                nextCal.get(java.util.Calendar.MONTH) + 1,
                nextCal.get(java.util.Calendar.YEAR)
            )
        }
    }
    val effectiveBirthHourChi = if (isLateTyNextDay) 0 else birthHourIdx.coerceAtLeast(0)
    val birthAlmanac = remember(effectiveBirthSolar, effectiveBirthHourChi) {
        LunarCalendar.evaluateDay(effectiveBirthSolar.first, effectiveBirthSolar.second, effectiveBirthSolar.third, effectiveBirthHourChi)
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
    var selectedSchool by remember { mutableStateOf(TuViSchool.TAN_BIEN) }
    var bookSubTab by remember { mutableIntStateOf(0) }
    var showLaSoInputDialog by remember { mutableStateOf(false) }
    var selectedPalaceDetail by remember { mutableStateOf<String?>(null) }
    var selectedDaiVanChi by remember { mutableStateOf<String?>(null) }
    val laSoSchoolOptions = remember {
        listOf(
            TuViSchool.TAN_BIEN to "Theo Tử vi Tân biên",
            TuViSchool.TOAN_THU to "Theo Tử vi Đẩu số Toàn thư"
        )
    }
    val laSoSchoolLabel = if (selectedSchool == TuViSchool.TAN_BIEN) {
        "Tử vi Tân biên"
    } else {
        "Tử vi Đẩu số Toàn thư"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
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

        if (tab == 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        clickSound()
                        showDayPickerSheet = true
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Ngày: $safeViewDay/$viewMonth/$viewYear",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                SelectorDropdownButton(
                    label = "Việc",
                    selectedText = selectedDungSuRule?.label ?: "Xem chung",
                    options = dungSuOptions,
                    onSelect = { selectedDungSuId = it },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (tab == 3) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SelectorDropdownButton(
                    label = "Xem theo",
                    selectedText = if (selectedSchool == TuViSchool.TAN_BIEN) "Tân Biên" else "Toàn Thư",
                    options = laSoSchoolOptions,
                    onSelect = {
                        selectedSchool = it
                        selectedPalaceDetail = null
                        selectedDaiVanChi = null
                    },
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = {
                        clickSound()
                        showLaSoInputDialog = true
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        "Ngày giờ người xem",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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
                val dsEval = remember(hiepKyData, selectedDungSuRule, dayAlmanac, optionalBirthLunarYear) {
                    selectedDungSuRule?.let { hiepKyData.evaluateDungSu(it, dayAlmanac, optionalBirthLunarYear) }
                }
                val hyThanInfo = hiepKyData.hyThanByCan[LunarCalendar.CAN[dayAlmanac.dayCanIdx]]
                val hyThanLine = hyThanInfo?.let { "Hỷ Thần (${LunarCalendar.CAN[dayAlmanac.dayCanIdx]}): hướng ${it.direction}, giờ ${it.hour}" }
                val shortDay = buildList {
                    if (dsEval != null) {
                        add("${dsEval.rule.label}: ${dsEval.levelLabel}")
                        if (dsEval.matchedKi.isNotEmpty()) add("Cần tránh: ${dsEval.matchedKi.joinToString(", ")}")
                        if (dsEval.matchedNghi.isNotEmpty()) add("Nên gặp: ${dsEval.matchedNghi.joinToString(", ")}")
                    }
                    add("Âm lịch: ${dayAlmanac.lunar.day}/${dayAlmanac.lunar.month}$leapLabel/${dayAlmanac.lunar.year} — ${dayAlmanac.yearCanChi}")
                    add("Tiết khí: ${dayAlmanac.tietKhi24} · Ngày ${dayAlmanac.dayCanChi} (${dayAlmanac.dayNapAm})")
                    add("Trực ${dayAlmanac.trucName} · Sao ${dayAlmanac.star28Name} (${dayAlmanac.star28Nature}) · ${dayAlmanac.lucDieuName}")
                }
                val folkWarnings = buildList {
                    if (dayAlmanac.isDuongCongKy) add("Dương Công Kỵ Nhật")
                    if (dayAlmanac.isTamNuong) add("Tam Nương")
                    if (dayAlmanac.isNguyetKy) add("Nguyệt Kỵ")
                }
                val folkText = if (folkWarnings.isEmpty()) "Không phạm Dương Công / Tam Nương / Nguyệt Kỵ."
                    else "Cảnh báo dân gian (Ngọc Hạp Thông Thư / tách riêng hệ chính thống): ${folkWarnings.joinToString(", ")}."
                val bienNguyNote = if (dayAlmanac.isDuongCongKy) hiepKyData.bienNguyNotes["Dương Công Kỵ"] else null
                val all12Summary = dayAlmanac.allHours.joinToString("; ") { h ->
                    val kind = if (h.isHoangDao) "HĐ" else "Hắc Đạo"
                    "${h.chi} (${h.range}): ${h.spirit} [$kind] · ${h.travel.name}"
                }
                val catLine = if (dayAlmanac.catThan.isEmpty()) "Không có cát thần chính."
                    else hiepKyData.formatThanSatWithSource(dayAlmanac.catThan)
                val hungLine = if (dayAlmanac.hungThan.isEmpty()) "Không phạm hung thần chính."
                    else hiepKyData.formatThanSatWithSource(dayAlmanac.hungThan)
                val thanSatNotes = remember(context, dayAlmanac.catThan, dayAlmanac.hungThan) {
                    (dayAlmanac.catThan + dayAlmanac.hungThan).mapNotNull { raw ->
                        val clean = raw.substringBefore(" (").trim()
                        val txt = TuViAssets.guideEntryText(context, "THAN_SAT_DETAIL", clean)
                        if (txt.isNotBlank()) "Thần sát $clean: $txt" else null
                    }
                }
                val hourHeaderLine = if (viewHourIdx < 0) {
                    "Giờ xem: Cả ngày (chưa chọn giờ cụ thể)"
                } else {
                    val travel = dayAlmanac.selectedHourTravel
                    val travelKind = if (travel.isGood) "Cát" else "Hung"
                    "Giờ xuất hành Lý Thuần Phong (${LunarCalendar.CHI[viewHourIdx]}): ${travel.name} ($travelKind) — ${travel.meaning}"
                }
                val detailDay = buildList {
                    if (dsEval != null) {
                        add("Đánh giá ${dsEval.rule.label}: ${dsEval.levelLabel}${if (dsEval.rule.note.isNotBlank()) " (${dsEval.rule.note})" else ""}.")
                        if (dsEval.cheSatNote != null) add("Chế Sát: ${dsEval.cheSatNote}")
                        if (dsEval.ageRelationLine != null) add(dsEval.ageRelationLine)
                    } else if (optionalBirthLunarYear != null) {
                        val ownerChiIdx = ((optionalBirthLunarYear - 4) % 12 + 12) % 12
                        val ownerCC = LunarCalendar.canChiYear(optionalBirthLunarYear)
                        val lucHopMap = intArrayOf(1, 0, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2)
                        val rel = when {
                            (dayAlmanac.dayChiIdx + 6) % 12 == ownerChiIdx -> "LỤC XUNG với tuổi $ownerCC (nên tránh)"
                            dayAlmanac.dayChiIdx == lucHopMap[ownerChiIdx] -> "LỤC HỢP với tuổi $ownerCC (tốt)"
                            dayAlmanac.dayChiIdx != ownerChiIdx && (dayAlmanac.dayChiIdx % 4 == ownerChiIdx % 4) -> "TAM HỢP với tuổi $ownerCC (tốt)"
                            else -> "Bình hòa với tuổi $ownerCC"
                        }
                        add("Đối chiếu tuổi $ownerCC: $rel")
                    }
                    if (hyThanLine != null) add(hyThanLine)
                    add("Cát thần (sao tốt): $catLine")
                    add("Hung thần (sao xấu): $hungLine")
                    add("Năm: ${dayAlmanac.yearCanChi} · Tháng âm: ${dayAlmanac.monthCanChi} · Nguyệt kiến Tiết khí: ${dayAlmanac.tietKhiMonthCanChi}" + (if (viewHourIdx >= 0) " · Giờ: ${dayAlmanac.hourCanChi}" else ""))
                    add("Trực ${dayAlmanac.trucName}: $trucDetail")
                    add("Sao ${dayAlmanac.star28Name} (${dayAlmanac.star28Nature}): $starDetail")
                    add("Lục Diệu ${dayAlmanac.lucDieuName}: $lucDieuDetail")
                    add(hourHeaderLine)
                    add("Bành Tổ bách kỵ: ${dayAlmanac.banhToCan}. ${dayAlmanac.banhToChi}.")
                    add(folkText)
                    if (!bienNguyNote.isNullOrBlank()) add("Ghi chú Biện ngụy: $bienNguyNote")
                    add("Giờ Hoàng Đạo: ${dayAlmanac.gioHoangDao.joinToString(", ")}")
                    add("Đủ 12 canh giờ (Thần Sát & Lý Thuần Phong): $all12Summary")
                    add("Đương niên năm ${dayAlmanac.yearCanChi}: ${hk.quan}. ${hk.hanhBinh} ${hk.phanQuan}")
                    addAll(thanSatNotes)
                    add("Nguồn: Âm lịch Hồ Ngọc Đức (UTC+7) · Khâm định Hiệp kỷ biện phương thư · Ngọc Hạp Thông Thư (tách riêng nhãn dân gian).")
                }
                val tab0Speech = (listOf("Dương lịch $safeViewDay tháng $viewMonth năm $viewYear.") + shortDay + detailDay).joinToString(" ")
                LaunchedEffect(tab0Speech) { onActiveSpeechTextChanged(tab0Speech) }
                InterpretationExpandAndSpeakCard(
                    title = "Dương lịch: $safeViewDay/$viewMonth/$viewYear",
                    shortLines = shortDay,
                    detailLines = detailDay,
                    speechText = tab0Speech,
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = "tab0-$safeViewDay-$viewMonth-$viewYear-$viewHourIdx-$selectedDungSuId-${optionalBirthLunarYear ?: 0}"
                )
                if (selectedDungSuRule != null) {
                    OutlinedButton(
                        onClick = {
                            clickSound()
                            showGoodDaysSheet = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Tìm ngày đẹp cho ${selectedDungSuRule.label} trong tháng $viewMonth/$viewYear")
                    }
                }
            }
            1 -> {
                val birthCanChi = LunarCalendar.canChiYear(birthLunarYear)
                val targetCanChi = LunarCalendar.canChiYear(targetLunarYear)
                val genderLabel = if (isMale) "Nam" else "Nữ"
                val bLeap = if (birthAlmanac.lunar.leap) " (nhuận)" else ""

                // Tóm tắt gọn & nút mở mục tùy chỉnh thông tin xem tuổi
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "$genderLabel · $birthCanChi ($safeBirthDay/$birthMonth/$birthYear DL) · Xem năm $targetCanChi",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        ClickOutlinedButton(
                            text = if (showXemTuoiCustomize) "Xong · Ẩn tùy chỉnh" else "Chọn thông tin xem tuổi",
                            onClick = { showXemTuoiCustomize = !showXemTuoiCustomize },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (showXemTuoiCustomize) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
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
                                selectedText = genderLabel,
                                options = genderOptions,
                                onSelect = { isMale = it }
                            )
                        }
                    }
                }

                val birthNapAm = remember(birthLunarYear) { LunarCalendar.napAmOfYear(birthLunarYear) }
                val phiCungLabel = remember(birthLunarYear, isMale) {
                    LunarCalendar.batTrachPhiCungLabel(birthLunarYear, isMale)
                }
                val tamNguonLabel = remember(birthLunarYear) { TuViAssets.batTrachTamNguonLabel(birthLunarYear) }
                val btKuaObj = remember(context, kuaOwner) { TuViAssets.batTrachKuaInfo(context, kuaOwner) }
                val (btGood, btBad) = remember(context, kuaOwner) { TuViAssets.batTrachDirs(context, kuaOwner) }

                // Thẻ Bản mệnh & Tuổi Âm lịch — chỉ năm Can Chi, nguồn đặt ở cuối thẻ
                val banMenhShort = listOf(
                    "Âm lịch sinh: ${birthAlmanac.lunar.day}/${birthAlmanac.lunar.month}$bLeap năm $birthCanChi",
                    "Nạp Âm: ${birthNapAm.first} (${birthNapAm.second}) · Tuổi mụ năm $targetCanChi: $tuoiMu"
                )
                val banMenhDetail = listOf(
                    "Quy đổi: ${effectiveBirthSolar.first}/${effectiveBirthSolar.second}/${effectiveBirthSolar.third} dương lịch${if (isLateTyNextDay) " (Tý muộn +1 ngày)" else ""} → ${birthAlmanac.lunar.day}/${birthAlmanac.lunar.month}$bLeap năm $birthCanChi âm lịch.",
                    "Năm xem: $targetCanChi âm lịch.",
                    "Nguồn: Quy ước lịch pháp cổ truyền (Hồ Ngọc Đức, UTC+7) & bảng Nạp Âm 60 Hoa Giáp."
                )

                // Thẻ Cung Phi & Bát-Trạch — chỉ đúng cung phi của người đang xem, không chèn thơ/chế phục chung của cả 8 cung
                val kuaTuong = btKuaObj?.optString("tuong", "").orEmpty()
                val kuaNhom = btKuaObj?.optString("nhom", "").orEmpty()
                val kuaHanh = btKuaObj?.optString("hanh", "").orEmpty()
                val kuaAmDuong = btKuaObj?.optString("amDuong", "").orEmpty()
                val kuaLucThan = btKuaObj?.optString("lucThan", "").orEmpty()
                val kuaPhuong = btKuaObj?.optString("phuong", "").orEmpty()
                val kuaThienAt = btKuaObj?.optString("thienAtQuyNhon", "").orEmpty()
                val dinhCucTitle = btKuaObj?.optString("dinhCucTitle", "").orEmpty()

                val btShort = listOf(
                    "Cung Phi: $phiCungLabel · $kuaNhom · $tamNguonLabel",
                    if (kuaTuong.isNotBlank()) "Tượng quái: $kuaTuong · Hành $kuaHanh ($kuaAmDuong) · $kuaLucThan" else "",
                    if (kuaPhuong.isNotBlank()) "Phương vị: $kuaPhuong · Thiên Ất Quý Nhơn: $kuaThienAt" else ""
                ).filter { it.isNotBlank() }

                val btDirDetails = (btGood + btBad).map { entry ->
                    val starName = entry.substringAfter("(").substringBefore(")").trim()
                    val obj = TuViAssets.batTrachDuNienDetail(context, starName)
                    if (obj != null) {
                        val tenSach = obj.optString("tenSach", starName)
                        val sao = obj.optString("sao", "")
                        val hanh = obj.optString("hanh", "")
                        val capBac = obj.optString("capBac", "")
                        val ung = obj.optString("ungNienNgoat", "")
                        "$entry — $tenSach · $sao ($hanh, $capBac) · Ứng năm/tháng: $ung"
                    } else {
                        entry
                    }
                }
                val btDetail = buildList {
                    if (btDirDetails.isNotEmpty()) {
                        add("8 phương hướng & Cửu Tinh Ngũ Hành:")
                        addAll(btDirDetails)
                    }
                    if (dinhCucTitle.isNotBlank()) {
                        add(dinhCucTitle)
                        btKuaObj?.optString("dinhCuc", "")?.takeIf { it.isNotBlank() }?.let { add("Định cục: $it") }
                        btKuaObj?.optString("honNhon", "")?.takeIf { it.isNotBlank() }?.let { add("Hôn nhơn: $it") }
                        btKuaObj?.optString("tuTuc", "")?.takeIf { it.isNotBlank() }?.let { add("Tử tức: $it") }
                        btKuaObj?.optString("tatBenh", "")?.takeIf { it.isNotBlank() }?.let { add("Tật bệnh: $it") }
                        btKuaObj?.optString("taiHoa", "")?.takeIf { it.isNotBlank() }?.let { add("Tai họa: $it") }
                    }
                    add("Nguồn: Kim-Oanh-Ký: Bát-Trạch Minh-Cảnh (Thái-Kim-Oanh, Bình-Dương, 1964).")
                }

                // Tách riêng thẻ Sao Cửu Diệu — chỉ đúng sao chiếu mệnh của người đang xem
                val starKey = saoChieu.substringBefore(" (").trim()
                val starNbText = remember(context, starKey) {
                    if (starKey.isNotBlank()) TuViAssets.xemTuoiCuuDieu(context, starKey) else ""
                }
                val saoShort = listOf(
                    "Tuổi mụ: $tuoiMu · Sao chiếu mệnh: ${saoChieu.ifBlank { "Đang tính" }}"
                )
                val saoDetail = buildList {
                    if (starNbText.isNotBlank()) {
                        add(starNbText)
                    }
                    add("Nguồn: Sách Số Coi Tuổi Làm Nhà và Dựng Vợ Gả Chồng (Chiêm Tinh Gia Huỳnh Liên).")
                }

                // Thẻ Hạn năm & Xây dựng — chỉ đúng kết quả của riêng người đang xem (bỏ bảng 12 con giáp, bàn tay, thơ bốn mùa, dãy tuổi khác)
                val klKeyRaw = kimLau ?: "Không phạm Kim Lâu"
                val klNbText = remember(context, klKeyRaw) {
                    TuViAssets.xemTuoiKimLau(context, klKeyRaw)
                }
                val hoKey = hoangOc.substringBefore(" (").trim()
                val hoNbText = remember(context, hoKey) {
                    if (hoKey.isNotBlank()) TuViAssets.xemTuoiHoangOc(context, hoKey) else ""
                }
                val tamTaiIdx = remember(birthLunarYear, targetLunarYear) {
                    LunarCalendar.tamTaiYearIndex(birthLunarYear, targetLunarYear)
                }
                val tamTaiLabel = when (tamTaiIdx) {
                    1 -> "Phạm Tam Tai (năm 1/3 — khởi)"
                    2 -> "Phạm Tam Tai (năm 2/3 — giữa)"
                    3 -> "Phạm Tam Tai (năm 3/3 — cuối)"
                    else -> "Không phạm"
                }
                val vnKey = remember(tuoiMu) { LunarCalendar.vanNienKey(tuoiMu) }
                val vnItem = remember(context, vnKey) { TuViAssets.xemTuoiVanNien(context, vnKey) }
                val vnTitle = vnItem?.optString("title", vnKey).orEmpty()
                val vnStatus = vnItem?.optString("status", "").orEmpty()

                val hanShort = listOf(
                    "Kim Lâu: ${kimLau ?: "Không phạm"} · Hoang Ốc: $hoangOc",
                    "Tam Tai năm $targetCanChi: $tamTaiLabel",
                    "Năm Vận-niên: $vnTitle${if (vnStatus.isNotBlank()) " ($vnStatus)" else ""}"
                )
                val hanDetail = buildList {
                    if (klNbText.isNotBlank()) {
                        add("Kim Lâu ($klKeyRaw): $klNbText")
                    }
                    if (hoNbText.isNotBlank()) {
                        add("Hoang Ốc ($hoKey): $hoNbText")
                    }
                    add("Tam Tai năm $targetCanChi: $tamTaiLabel.")
                    if (vnTitle.isNotBlank()) {
                        add("Năm Vận-niên tuổi mụ $tuoiMu: $vnTitle${if (vnStatus.isNotBlank()) " ($vnStatus)" else ""}.")
                    }
                    add("Nguồn: Ngọc Hạp Chánh Tông (Viên-Tài Hà-Tấn-Phát) & Sách Số Coi Tuổi Làm Nhà và Dựng Vợ Gả Chồng (Chiêm Tinh Gia Huỳnh Liên).")
                }

                val tab1Speech = (
                    listOf("Xem tuổi $birthCanChi trong năm $targetCanChi.") +
                        banMenhShort +
                        listOf("Cung Phi và Bát Trạch.") + btShort + btDetail +
                        listOf("Sao Cửu Diệu chiếu mệnh.") + saoShort + saoDetail +
                        listOf("Hạn năm và xây dựng.") + hanShort + hanDetail
                    ).joinToString(" ")
                LaunchedEffect(tab1Speech) { onActiveSpeechTextChanged(tab1Speech) }

                val baseResetKey = "tab1-$safeBirthDay-$birthMonth-$birthYear-$targetLunarYear-$isMale"
                InterpretationExpandAndSpeakCard(
                    title = "Bản mệnh & Tuổi Âm lịch — $birthCanChi",
                    shortLines = banMenhShort,
                    detailLines = banMenhDetail,
                    speechText = (banMenhShort + banMenhDetail).joinToString(" "),
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = "$baseResetKey-bm"
                )
                InterpretationExpandAndSpeakCard(
                    title = "Cung Phi & Bát-Trạch — $phiCungLabel",
                    shortLines = btShort,
                    detailLines = btDetail,
                    speechText = (btShort + btDetail).joinToString(" "),
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = "$baseResetKey-bt"
                )
                InterpretationExpandAndSpeakCard(
                    title = "Sao Cửu Diệu chiếu mệnh — $starKey",
                    shortLines = saoShort,
                    detailLines = saoDetail,
                    speechText = (saoShort + saoDetail).joinToString(" "),
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = "$baseResetKey-sao"
                )
                InterpretationExpandAndSpeakCard(
                    title = "Hạn năm & Xây dựng — Năm $targetCanChi",
                    shortLines = hanShort,
                    detailLines = hanDetail,
                    speechText = (hanShort + hanDetail).joinToString(" "),
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = "$baseResetKey-han"
                )
            }
            2 -> {
                val canChiA = LunarCalendar.canChiYear(compatYearA)
                val canChiB = LunarCalendar.canChiYear(compatYearB)
                val genderLabelA = if (compatMaleA) "Nam" else "Nữ"
                val genderLabelB = if (compatMaleB) "Nam" else "Nữ"
                val compatDayOptionsA = remember(compatMonthA, compatSolarYearA) {
                    (1..LunarCalendar.maxDaysInMonth(compatMonthA, compatSolarYearA)).map { d -> d to "Ngày $d" }
                }
                val compatDayOptionsB = remember(compatMonthB, compatSolarYearB) {
                    (1..LunarCalendar.maxDaysInMonth(compatMonthB, compatSolarYearB)).map { d -> d to "Ngày $d" }
                }

                // Tóm tắt gọn & nút mở mục tùy chỉnh thông tin hai người
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Người A: $genderLabelA · $canChiA ($safeCompatDayA/$compatMonthA/$compatSolarYearA DL)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "Người B: $genderLabelB · $canChiB ($safeCompatDayB/$compatMonthB/$compatSolarYearB DL)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        ClickOutlinedButton(
                            text = if (showCompatCustomize) "Xong · Ẩn tùy chỉnh" else "Chọn thông tin hai người",
                            onClick = { showCompatCustomize = !showCompatCustomize },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (showCompatCustomize) {
                            Text(
                                "Nhập ngày/tháng/năm Dương lịch — ứng dụng tự đổi chuẩn sang năm Can Chi Âm lịch (đặc biệt chính xác cho người sinh trước Tết).",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text("Người A", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            SelectorDropdownButton(
                                label = "Giới tính A",
                                selectedText = genderLabelA,
                                options = genderOptions,
                                onSelect = { compatMaleA = it }
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    SelectorDropdownButton(
                                        label = "Ngày A",
                                        selectedText = "Ngày $safeCompatDayA",
                                        options = compatDayOptionsA,
                                        onSelect = { compatDayA = it }
                                    )
                                }
                                Box(modifier = Modifier.weight(1f)) {
                                    SelectorDropdownButton(
                                        label = "Tháng A",
                                        selectedText = "Tháng $compatMonthA",
                                        options = monthOptions,
                                        onSelect = { compatMonthA = it }
                                    )
                                }
                            }
                            YearInputField(
                                label = "Năm sinh A (dương lịch)",
                                year = compatSolarYearA,
                                onYearChange = { compatSolarYearA = it }
                            )

                            Spacer(modifier = Modifier.height(4.dp))
                            Text("Người B", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            SelectorDropdownButton(
                                label = "Giới tính B",
                                selectedText = genderLabelB,
                                options = genderOptions,
                                onSelect = { compatMaleB = it }
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    SelectorDropdownButton(
                                        label = "Ngày B",
                                        selectedText = "Ngày $safeCompatDayB",
                                        options = compatDayOptionsB,
                                        onSelect = { compatDayB = it }
                                    )
                                }
                                Box(modifier = Modifier.weight(1f)) {
                                    SelectorDropdownButton(
                                        label = "Tháng B",
                                        selectedText = "Tháng $compatMonthB",
                                        options = monthOptions,
                                        onSelect = { compatMonthB = it }
                                    )
                                }
                            }
                            YearInputField(
                                label = "Năm sinh B (dương lịch)",
                                year = compatSolarYearB,
                                onYearChange = { compatSolarYearB = it }
                            )
                        }
                    }
                }

                val (compatScore, scoreLines) = remember(context, compatYearA, compatYearB, compatMaleA, compatMaleB) {
                    TuViAssets.scorePairCompatibility(context, compatYearA, compatYearB, compatMaleA, compatMaleB)
                }
                val compatLines = remember(context, compatYearA, compatYearB) {
                    TuViAssets.describePairCompatibility(context, compatYearA, compatYearB)
                }
                val btKuaObjA = remember(context, kuaA) { TuViAssets.batTrachKuaInfo(context, kuaA) }
                val btKuaObjB = remember(context, kuaB) { TuViAssets.batTrachKuaInfo(context, kuaB) }
                val phiCungLabelA = remember(compatYearA, compatMaleA) { LunarCalendar.batTrachPhiCungLabel(compatYearA, compatMaleA) }
                val phiCungLabelB = remember(compatYearB, compatMaleB) { LunarCalendar.batTrachPhiCungLabel(compatYearB, compatMaleB) }
                val tamNguonA = remember(compatYearA) { TuViAssets.batTrachTamNguonLabel(compatYearA) }
                val tamNguonB = remember(compatYearB) { TuViAssets.batTrachTamNguonLabel(compatYearB) }
                val duTinhStar = remember(context, kuaA, kuaB) { TuViAssets.batTrachPairStar(context, kuaA, kuaB) }
                val duTinhObj = remember(context, duTinhStar) {
                    if (duTinhStar.isNotBlank()) TuViAssets.batTrachDuNienDetail(context, duTinhStar) else null
                }
                val duTinhGuide = remember(context, duTinhStar) {
                    if (duTinhStar.isNotBlank()) TuViAssets.guideEntryText(context, "DU_TINH_COMPAT_DETAIL", duTinhStar) else ""
                }
                val dongTuSet = setOf(1, 3, 4, 9)
                val nhomA = btKuaObjA?.optString("nhom", if (kuaA in dongTuSet) "Đông tứ Trạch" else "Tây tứ Trạch").orEmpty()
                val nhomB = btKuaObjB?.optString("nhom", if (kuaB in dongTuSet) "Đông tứ Trạch" else "Tây tứ Trạch").orEmpty()
                val sameTrachGroup = (kuaA in dongTuSet) == (kuaB in dongTuSet)
                val trachStatus = when {
                    sameTrachGroup && kuaA in dongTuSet -> "Cùng Đông tứ Trạch"
                    sameTrachGroup -> "Cùng Tây tứ Trạch"
                    else -> "Khác nhóm Đông – Tây tứ Trạch"
                }
                val tenHonNhan = duTinhObj?.optString("tenHonNhan", duTinhStar).orEmpty().ifBlank { duTinhStar }
                val capBac = duTinhObj?.optString("capBac", "").orEmpty()
                val saoDuNien = duTinhObj?.optString("sao", "").orEmpty()
                val hanhDuNien = duTinhObj?.optString("hanh", "").orEmpty()
                val ungNien = duTinhObj?.optString("ungNienNgoat", "").orEmpty()
                val nghiemQuai = duTinhObj?.optString("nghiemQuai", "").orEmpty()
                val honNhonA = btKuaObjA?.optString("honNhon", "").orEmpty()
                val honNhonB = btKuaObjB?.optString("honNhon", "").orEmpty()
                val nameKuaA = btKuaObjA?.optString("name", kuaNameA).orEmpty()
                val nameKuaB = btKuaObjB?.optString("name", kuaNameB).orEmpty()

                // Thẻ Cung Phi Hôn nhơn — chỉ riêng nguồn Bát-Trạch Minh-Cảnh (1964), chỉ hiện đúng cung của 2 người
                val pairCungTitle = if (tenHonNhan.isNotBlank() && tenHonNhan != duTinhStar) {
                    "$tenHonNhan ($duTinhStar)"
                } else {
                    duTinhStar.ifBlank { "Đang tra cứu" }
                }
                val card1Short = listOf(
                    "A ($genderLabelA · $canChiA): $phiCungLabelA · $nhomA",
                    "B ($genderLabelB · $canChiB): $phiCungLabelB · $nhomB",
                    "Cung hiệp: $pairCungTitle${if (capBac.isNotBlank()) " — $capBac" else ""} · $trachStatus"
                )
                val card1Detail = buildList {
                    if (saoDuNien.isNotBlank()) {
                        add("Cửu Tinh: $saoDuNien ($hanhDuNien)${if (ungNien.isNotBlank()) " · Ứng năm/tháng: $ungNien" else ""}")
                    }
                    if (nghiemQuai.isNotBlank()) add("Nghiệm quái: $nghiemQuai")
                    add("Tam Ngươn A: $tamNguonA · Tam Ngươn B: $tamNguonB")
                    if (honNhonA.isNotBlank()) add("Mạng Định Cục — Hôn nhơn cung $nameKuaA (A): $honNhonA")
                    if (honNhonB.isNotBlank()) add("Mạng Định Cục — Hôn nhơn cung $nameKuaB (B): $honNhonB")
                    if (duTinhGuide.isNotBlank()) add("Luận ứng dụng ($duTinhStar): $duTinhGuide")
                    add("Nguồn: Kim-Oanh-Ký: Bát-Trạch Minh-Cảnh (Thái-Kim-Oanh, Bình-Dương, 1964).")
                }

                // Thẻ riêng Bát San Giao Hợp — chỉ riêng nguồn Huỳnh Liên, chỉ hiện đúng 1 bài thơ của cặp cung này
                val isOppositePair = compatMaleA != compatMaleB
                val bsKuaNam = if (isOppositePair) { if (compatMaleA) kuaA else kuaB } else kuaA
                val bsKuaNu = if (isOppositePair) { if (compatMaleA) kuaB else kuaA } else kuaB
                val bsLabelNam = if (isOppositePair) { if (compatMaleA) nameKuaA else nameKuaB } else nameKuaA
                val bsLabelNu = if (isOppositePair) { if (compatMaleA) nameKuaB else nameKuaA } else nameKuaB
                val bsVerse = remember(context, bsKuaNam, bsKuaNu) {
                    TuViAssets.batSanGiaoHopVerse(context, bsKuaNam, bsKuaNu)
                }
                val dongCungPoem = remember(context, kuaA, kuaB) {
                    if (kuaA == kuaB) TuViAssets.batSanSummaryPoems(context).firstOrNull().orEmpty() else ""
                }
                val bsShort = buildList {
                    val pairLabel = if (isOppositePair) "Nam $bsLabelNam × Nữ $bsLabelNu" else "Cung $bsLabelNam × Cung $bsLabelNu"
                    add("Cặp cung: $pairLabel")
                    if (bsVerse.isNotBlank()) add(bsVerse)
                    else add("Chưa có bài thơ cho cặp cung này trong bản gốc.")
                }
                val bsDetail = buildList {
                    if (dongCungPoem.isNotBlank()) {
                        add(dongCungPoem)
                    }
                    add("Nguồn: Sách Số Coi Tuổi Làm Nhà và Dựng Vợ Gả Chồng (Chiêm Tinh Gia Huỳnh Liên).")
                }

                // Thẻ Ngũ Hành Nạp Âm, Thiên Can & Địa Chi
                val napAmA = remember(compatYearA) { LunarCalendar.napAmOfYear(compatYearA) }
                val napAmB = remember(compatYearB) { LunarCalendar.napAmOfYear(compatYearB) }
                val card2Short = listOf(
                    "A ($canChiA): ${napAmA.first} (${napAmA.second})",
                    "B ($canChiB): ${napAmB.first} (${napAmB.second})"
                ) + compatLines
                val card2Detail = listOf(
                    "Nguyên tắc xét: Nạp Âm xét tương sinh/tương khắc/đồng hành; Thiên Can xét Tương Hợp và Tương Xung; Địa Chi xét Tam Hợp, Lục Hợp, Lục Xung, Lục Hại và Tứ Hành Xung.",
                    "Nguồn: Quy ước lịch pháp cổ truyền Can Chi & Nạp Âm 60 Hoa Giáp (đối chiếu bảng Ngũ hành tương sanh/tương khắc, Thiên Can, Địa Chi trích từ Kim-Oanh-Ký — Thái-Kim-Oanh)."
                )

                // Thẻ Tổng hợp tham khảo X/10
                val summaryHeader = scoreLines.firstOrNull().orEmpty()
                val breakdownLines = scoreLines.drop(1)
                val reconcileNote = if (!sameTrachGroup || compatScore <= 5) {
                    "Gợi ý dung hòa: Với cặp khác nhóm trạch hoặc gặp hung tinh, sách Bát-Trạch Minh-Cảnh khuyên đặt hướng bếp/phòng theo nguyên tắc tọa hung hướng cát (lấy Sanh-khí giáng Ngũ-quỷ, Thiên-y chế Tuyệt-mạng, Diên-niên yểm Lục-sát)."
                } else {
                    "Nhận định chung: Cặp cùng nhóm trạch, dễ đồng điệu nhịp sinh hoạt; vẫn nên giữ giao tiếp thẳng thắn và tôn trọng lẫn nhau."
                }
                val card3Short = listOf(summaryHeader) + breakdownLines.take(2)
                val card3Detail = listOf(
                    "Lưu ý: Điểm $compatScore/10 là chỉ số tổng hợp tham khảo nội bộ của Tam Tinh để dễ so sánh nhanh, không phải thang điểm trong sách cổ."
                ) + breakdownLines + listOf(reconcileNote)

                // Thẻ riêng Nam can thú Nữ chi (chỉ hiện khi là cặp một Nam – một Nữ)
                val showNamCanNuChi = compatMaleA != compatMaleB
                val namYear = if (compatMaleA) compatYearA else compatYearB
                val nuYear = if (compatMaleA) compatYearB else compatYearA
                val namCanName = LunarCalendar.CAN[LunarCalendar.canIndex(namYear)]
                val nuChiName = LunarCalendar.CHI[LunarCalendar.chiIndex(nuYear)]
                val ncObj = remember(context, showNamCanNuChi, namCanName, nuChiName) {
                    if (showNamCanNuChi) TuViAssets.namCanThuNuChiEntry(context, namCanName, nuChiName) else null
                }
                val ncShort = if (ncObj != null) {
                    val grp = ncObj.optString("group", "").takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                    listOf(
                        "Nam Can $namCanName × Nữ Chi $nuChiName$grp",
                        "Câu phê gốc: \"${ncObj.optString("quote", "")}\""
                    )
                } else {
                    listOf(
                        "Nam Can $namCanName × Nữ Chi $nuChiName",
                        "Bản in gốc của sách không ghi mục riêng cho cặp Can–Chi này."
                    )
                }
                val ncDetail = buildList {
                    val intro = TuViAssets.loadHopTuoiHuynhLien(context)?.optJSONObject("namCanThuNuChi")?.optString("intro", "").orEmpty()
                    if (intro.isNotBlank()) add(intro)
                    if (ncObj != null) {
                        add("Nghĩa nguyên văn: ${ncObj.optString("meaning", "")}")
                        val extraSrc = ncObj.optString("source", "").trim()
                        val mergedSrc = if (extraSrc.isNotBlank()) {
                            "Nguồn: Sách Số Coi Tuổi Làm Nhà và Dựng Vợ Gả Chồng (Chiêm Tinh Gia Huỳnh Liên); $extraSrc."
                        } else {
                            "Nguồn: Sách Số Coi Tuổi Làm Nhà và Dựng Vợ Gả Chồng (Chiêm Tinh Gia Huỳnh Liên)."
                        }
                        add(mergedSrc)
                    } else {
                        add("Lưu ý: Không tự suy diễn lời phê cho những cặp bị khuyết trong bản in gốc.")
                        add("Nguồn: Sách Số Coi Tuổi Làm Nhà và Dựng Vợ Gả Chồng (Chiêm Tinh Gia Huỳnh Liên).")
                    }
                }

                val tab2Speech = (
                    listOf("Hợp tuổi $canChiA và $canChiB.") +
                        listOf("Cung Phi Hôn nhơn.") + card1Short + card1Detail +
                        listOf("Bát San Giao Hợp.") + bsShort + bsDetail +
                        listOf("Ngũ Hành Nạp Âm, Thiên Can và Địa Chi.") + card2Short +
                        listOf("Tổng hợp điểm tham khảo.") + card3Short + listOf(reconcileNote) +
                        if (showNamCanNuChi) listOf("Nam can thú Nữ chi.") + ncShort + ncDetail else emptyList()
                    ).joinToString(" ")
                LaunchedEffect(tab2Speech) { onActiveSpeechTextChanged(tab2Speech) }

                val compatResetKey = "tab2-$compatYearA-$compatMaleA-$compatYearB-$compatMaleB"
                InterpretationExpandAndSpeakCard(
                    title = "Cung Phi Hôn nhơn — $pairCungTitle",
                    shortLines = card1Short,
                    detailLines = card1Detail,
                    speechText = (card1Short + card1Detail).joinToString(" "),
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = "$compatResetKey-cp"
                )
                InterpretationExpandAndSpeakCard(
                    title = "Bát San Giao Hợp — $bsLabelNam × $bsLabelNu",
                    shortLines = bsShort,
                    detailLines = bsDetail,
                    speechText = (bsShort + bsDetail).joinToString(" "),
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = "$compatResetKey-bs"
                )
                InterpretationExpandAndSpeakCard(
                    title = "Ngũ Hành Nạp Âm, Thiên Can & Địa Chi",
                    shortLines = card2Short,
                    detailLines = card2Detail,
                    speechText = (card2Short + card2Detail).joinToString(" "),
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = "$compatResetKey-cc"
                )
                InterpretationExpandAndSpeakCard(
                    title = "Tổng hợp tham khảo ($compatScore/10) — $canChiA & $canChiB",
                    shortLines = card3Short,
                    detailLines = card3Detail,
                    speechText = (listOf(summaryHeader) + card3Detail).joinToString(" "),
                    ttsManager = ttsManager,
                    speechRate = speechRate,
                    speechPitch = speechPitch,
                    speakFinishedSeq = speakFinishedSeq,
                    resetKey = "$compatResetKey-sum"
                )
                if (showNamCanNuChi) {
                    InterpretationExpandAndSpeakCard(
                        title = "Nam can thú Nữ chi — Nam $namCanName × Nữ $nuChiName",
                        shortLines = ncShort,
                        detailLines = ncDetail,
                        speechText = (ncShort + ncDetail).joinToString(" "),
                        ttsManager = ttsManager,
                        speechRate = speechRate,
                        speechPitch = speechPitch,
                        speakFinishedSeq = speakFinishedSeq,
                        resetKey = "$compatResetKey-ncnc"
                    )
                }
            }
            else -> {
                val useLateTyNextDay = birthHourIdx == 0 && isLateTy
                val chartSolarTuple = remember(safeBirthDay, birthMonth, birthYear, useLateTyNextDay) {
                    if (!useLateTyNextDay) {
                        Triple(safeBirthDay, birthMonth, birthYear)
                    } else {
                        val nextCal = Calendar.getInstance(java.util.TimeZone.getTimeZone("GMT+07:00")).apply {
                            set(Calendar.YEAR, birthYear)
                            set(Calendar.MONTH, birthMonth - 1)
                            set(Calendar.DAY_OF_MONTH, safeBirthDay)
                            add(Calendar.DAY_OF_MONTH, 1)
                        }
                        Triple(
                            nextCal.get(Calendar.DAY_OF_MONTH),
                            nextCal.get(Calendar.MONTH) + 1,
                            nextCal.get(Calendar.YEAR)
                        )
                    }
                }
                val chartAlmanac = remember(chartSolarTuple, birthHourIdx, useLateTyNextDay) {
                    if (!useLateTyNextDay) birthAlmanac
                    else LunarCalendar.evaluateDay(chartSolarTuple.first, chartSolarTuple.second, chartSolarTuple.third, 0)
                }
                val chartLunarYear = chartAlmanac.lunar.year
                val chartKuaOwner = remember(chartLunarYear, isMale) { LunarCalendar.kuaNumber(chartLunarYear, isMale) }
                val chartKuaNameOwner = remember(chartKuaOwner) { TuViAssets.kuaName(context, chartKuaOwner) }
                val chartTuoiMu = (targetLunarYear - chartLunarYear + 1).coerceAtLeast(1)
                val bLeap = if (chartAlmanac.lunar.leap) " (nhuận)" else ""
                val chart = remember(context, chartAlmanac.lunar, chartAlmanac.yearCanIdx, chartAlmanac.yearChiIdx, birthHourIdx, isMale, targetLunarYear, selectedSchool) {
                    if (birthHourIdx < 0) null
                    else TuViAssets.buildChart(
                        context = context,
                        birthLunar = chartAlmanac.lunar,
                        birthYearCanIdx = chartAlmanac.yearCanIdx,
                        birthYearChiIdx = chartAlmanac.yearChiIdx,
                        birthHourChiIdx = birthHourIdx,
                        isMale = isMale,
                        targetYear = targetLunarYear,
                        school = selectedSchool
                    )
                }
                val tanBienRoot = remember(context) { TuViAssets.loadTanBien(context) }
                val toanThuRoot = remember(context) { TuViAssets.loadToanThu(context) }
                val hourLabelShort = when {
                    birthHourIdx < 0 -> "Không rõ giờ"
                    birthHourIdx == 0 && isLateTy -> "Tý muộn (23h–24h)"
                    birthHourIdx == 0 -> "Tý sớm (0h–1h)"
                    else -> LunarCalendar.CHI[birthHourIdx]
                }

                when (bookSubTab) {
                    0 -> {
                        var showOverviewNotes by remember(selectedSchool, safeBirthDay, birthMonth, birthYear, birthHourIdx, isMale) {
                            mutableStateOf(false)
                        }
                        var showLapThanhFull by remember(selectedSchool) {
                            mutableStateOf(false)
                        }
                        val profileLines = buildList {
                            val lateTyNote = if (useLateTyNextDay) " (tính +1 ngày do Tý muộn)" else ""
                            add("${if (isMale) "Nam" else "Nữ"} · $safeBirthDay/$birthMonth/$birthYear (${chartAlmanac.lunar.day}/${chartAlmanac.lunar.month}$bLeap năm ${chartAlmanac.yearCanChi}) · Giờ $hourLabelShort$lateTyNote")
                            if (birthHourIdx < 0) {
                                add("Năm ${chartAlmanac.yearCanChi} · Tháng ${chartAlmanac.monthCanChi} · Ngày ${chartAlmanac.dayCanChi} (${chartAlmanac.dayNapAm})")
                                add("Chưa rõ giờ sinh nên chưa an cố định 12 cung.")
                            } else {
                                add("Năm ${chartAlmanac.yearCanChi} · Tháng ${chartAlmanac.monthCanChi} · Ngày ${chartAlmanac.dayCanChi} · Giờ ${chartAlmanac.hourCanChi}")
                            }
                            if (chart != null) {
                                val menhChiClean = chart.palacesOrdered.firstOrNull { it.isMenh }?.chi ?: chart.menhLabel
                                add("${chart.cucName} · ${chart.yinYangGender}")
                                add("Mệnh tại $menhChiClean · Thân cư ${chart.thanLabel}")
                                add("Chủ Mệnh: ${chart.chuMenh} · Chủ Thân: ${chart.chuThan}")
                                add("Tuần: ${chart.tuanLabel} · Triệt: ${chart.trietLabel}")
                            }
                            add("Cung Phi: $chartKuaNameOwner (quái $chartKuaOwner) · $chartTuoiMu tuổi mụ (năm $targetLunarYear)")
                        }
                        // Chỉ giữ thông số thuần trong Thẻ 2 (không trộn câu giải nghĩa tự biên)
                        val cachHoaFactLines = buildList {
                            if (chart != null) {
                                add("Cục: ${chart.cucName}")
                                if (chart.cachCucList.isNotEmpty()) {
                                    add("Cách cục nổi bật: ${chart.cachCucList.joinToString(", ")}")
                                }
                                if (chart.hoaSummary.isNotEmpty()) {
                                    add("Tứ Hóa bản mệnh: ${chart.hoaSummary.joinToString("; ")}")
                                }
                            }
                        }
                        val overviewGuideNotes = remember(context, chart) {
                            buildList {
                                if (chart != null) {
                                    val cucDesc = TuViAssets.stripPageAndInlineNotes(TuViAssets.guideEntryText(context, "CUC_DETAIL", chart.cucName))
                                    if (cucDesc.isNotBlank()) add("${chart.cucName}: $cucDesc")
                                    chart.cachCucList.forEach { cc ->
                                        val ccDesc = TuViAssets.stripPageAndInlineNotes(TuViAssets.guideEntryText(context, "CACH_CUC_DETAIL", cc))
                                        if (ccDesc.isNotBlank()) add("Cách $cc: $ccDesc")
                                    }
                                    if (chart.hoaSummary.isNotEmpty()) {
                                        listOf("Hóa Lộc", "Hóa Quyền", "Hóa Khoa", "Hóa Kỵ").forEach { th ->
                                            val desc = TuViAssets.stripPageAndInlineNotes(TuViAssets.guideEntryText(context, "TU_HOA_DETAIL", th))
                                            if (desc.isNotBlank()) add("$th: $desc")
                                        }
                                    }
                                    if (chart.schoolNote.isNotBlank()) {
                                        add("Ghi chú học thuật: ${TuViAssets.stripPageAndInlineNotes(chart.schoolNote)}")
                                    }
                                }
                            }
                        }
                        val hanLines = buildList {
                            if (chart != null) {
                                add(chart.tieuVanLabel)
                                if (chart.luuNienHoaSummary.isNotEmpty()) {
                                    add("Tứ Hóa Lưu Niên năm ${LunarCalendar.canChiYear(targetLunarYear)}: ${chart.luuNienHoaSummary.joinToString("; ")}")
                                }
                            }
                            add("Kim Lâu năm ${LunarCalendar.canChiYear(targetLunarYear)}: ${kimLau ?: "Không phạm"} · Hoang Ốc: $hoangOc · Tam Tai: ${if (tamTai) "Phạm" else "Không phạm"}")
                            if (saoChieu.isNotBlank()) add("Sao Cửu Diệu chiếu mệnh năm ${LunarCalendar.canChiYear(targetLunarYear)}: $saoChieu")
                        }
                        val tab0Speech = (
                            listOf("Bản mệnh ${chartAlmanac.yearCanChi}, ${chartAlmanac.yearNapAm}, hành ${chartAlmanac.yearElement}.") +
                                profileLines + cachHoaFactLines + hanLines
                            ).joinToString(" ")
                        LaunchedEffect(tab0Speech) { onActiveSpeechTextChanged(tab0Speech) }

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "${chartAlmanac.yearCanChi} — ${chartAlmanac.yearNapAm} (${chartAlmanac.yearElement})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                profileLines.forEach { line ->
                                    Text(line, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (cachHoaFactLines.isNotEmpty()) {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "Cách cục & Tứ Hóa bản mệnh",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    cachHoaFactLines.forEach { line ->
                                        Text(line, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "Hạn & Lưu niên năm ${LunarCalendar.canChiYear(targetLunarYear)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                hanLines.forEach { line ->
                                    Text(line, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "Nguyên bản sách tổng quan",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                if (selectedSchool == TuViSchool.TAN_BIEN) {
                                    val chuY = tanBienRoot?.optString("chuY", "").orEmpty()
                                    if (chuY.isNotBlank()) {
                                        Text(chuY, style = MaterialTheme.typography.bodySmall)
                                    }
                                } else {
                                    val menhChi = chart?.palacesOrdered?.firstOrNull { it.isMenh }?.chi
                                    val hop = if (!menhChi.isNullOrBlank()) {
                                        toanThuRoot?.optJSONObject("hopCachByChi")?.optString(menhChi, "").orEmpty()
                                    } else {
                                        toanThuRoot?.optString("hopCachQuyet", "").orEmpty()
                                    }
                                    if (hop.isNotBlank()) {
                                        Text(
                                            if (!menhChi.isNullOrBlank())
                                                "Đắc địa hợp cách quyết — Cung Mệnh ($menhChi):"
                                            else
                                                "Thập nhị cung chư tinh đắc địa hợp cách quyết:",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(hop, style = MaterialTheme.typography.bodySmall)
                                    }
                                    val pha = if (!menhChi.isNullOrBlank()) {
                                        toanThuRoot?.optJSONObject("phaCachByChi")?.optString(menhChi, "").orEmpty()
                                    } else {
                                        toanThuRoot?.optString("phaCachQuyet", "").orEmpty()
                                    }
                                    if (pha.isNotBlank()) {
                                        Text(
                                            if (!menhChi.isNullOrBlank())
                                                "Thất hãm phá cách quyết — Cung Mệnh ($menhChi):"
                                            else
                                                "Thập nhị cung chư tinh thất hãm phá cách quyết:",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(pha, style = MaterialTheme.typography.bodySmall)
                                    }
                                }

                                if (overviewGuideNotes.isNotEmpty()) {
                                    TextButton(
                                        onClick = {
                                            clickSound()
                                            showOverviewNotes = !showOverviewNotes
                                        },
                                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            if (showOverviewNotes) "Ẩn ghi chú & giải thích chi tiết" else "Ghi chú & giải thích chi tiết",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                    if (showOverviewNotes) {
                                        overviewGuideNotes.forEach { note ->
                                            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }

                                if (selectedSchool == TuViSchool.TAN_BIEN) {
                                    val lapThanh = tanBienRoot?.optString("lapThanh", "").orEmpty()
                                    if (lapThanh.isNotBlank()) {
                                        TextButton(
                                            onClick = {
                                                clickSound()
                                                showLapThanhFull = !showLapThanhFull
                                            },
                                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                if (showLapThanhFull) "Thu gọn Phần 1 — Lập thành" else "Xem Phần 1 — Lập thành (cách lập lá số gốc)",
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        }
                                        if (showLapThanhFull) {
                                            Text(lapThanh, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }

                                Text(
                                    if (selectedSchool == TuViSchool.TAN_BIEN)
                                        "Nguồn: Tử Vi Đẩu Số Tân Biên (Vân Đằng Thái Thứ Lang)."
                                    else
                                        "Nguồn: Tử Vi Đẩu Số Toàn Thư (Hi Di Trần Đoàn / bản dịch Vũ Tài Lục).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    1 -> {
                        val palaceNames = remember {
                            listOf("Mệnh", "Phụ Mẫu", "Phúc Đức", "Điền Trạch", "Quan Lộc", "Nô Bộc",
                                "Thiên Di", "Tật Ách", "Tài Bạch", "Tử Tức", "Phu Thê", "Huynh Đệ")
                        }
                        val activePalaceName = selectedPalaceDetail
                        if (activePalaceName == null) {
                            val listSpeech = remember(chart, palaceNames) {
                                buildString {
                                    append("Danh sách 12 cung. Chạm vào từng cung để xem và nghe chi tiết. ")
                                    palaceNames.forEach { pName ->
                                        val p = chart?.palacesOrdered?.firstOrNull { it.name == pName }
                                        if (p != null) {
                                            val mTxt = if (p.mainStars.isNotEmpty()) p.mainStars.joinToString(", ") else "Vô chính diệu"
                                            append("Cung $pName tại ${p.chi}: $mTxt. ")
                                        } else {
                                            append("Cung $pName. ")
                                        }
                                    }
                                }
                            }
                            LaunchedEffect(listSpeech) { onActiveSpeechTextChanged(listSpeech) }
                            palaceNames.forEach { pName ->
                                val p = chart?.palacesOrdered?.firstOrNull { it.name == pName }
                                val subtitle = if (p != null) {
                                    val tag = buildList {
                                        if (p.isMenh) add("Mệnh")
                                        if (p.isThan) add("Thân")
                                    }.joinToString("/").let { if (it.isNotEmpty()) " [$it]" else "" }
                                    val mTxt = if (p.mainStars.isNotEmpty()) p.mainStars.joinToString(", ") else "Vô chính diệu"
                                    "Chi ${p.chi}$tag · $mTxt · Đại vận ${p.daiVan}"
                                } else {
                                    "Chưa rõ giờ sinh — chạm để đọc nguyên bản sách"
                                }
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            clickSound()
                                            selectedPalaceDetail = pName
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("Cung $pName", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        } else {
                            BackHandler { selectedPalaceDetail = null }
                            var showPalaceNotes by remember(activePalaceName) { mutableStateOf(false) }
                            var showFullChapter by remember(activePalaceName) { mutableStateOf(false) }
                            val pickedPalace = chart?.palacesOrdered?.firstOrNull { it.name == activePalaceName }
                            val (tbHead, tbFullText) = remember(context, activePalaceName) {
                                TuViAssets.tanBienPalace(context, activePalaceName)
                            }
                            val tbMatchedStars = remember(context, activePalaceName, pickedPalace) {
                                if (pickedPalace != null) {
                                    TuViAssets.tanBienPalaceStars(context, activePalaceName, pickedPalace.mainStars)
                                } else emptyList()
                            }
                            val palaceSpeechLines = buildList {
                                add("Cung $activePalaceName.")
                                if (pickedPalace != null) {
                                    val mTxt = if (pickedPalace.mainStars.isNotEmpty()) pickedPalace.mainStars.joinToString(", ") else "Vô chính diệu"
                                    add("Chi ${pickedPalace.chi}. Chính tinh: $mTxt.")
                                    if (pickedPalace.subStars.isNotEmpty()) add("Phụ tinh: ${pickedPalace.subStars.joinToString(", ")}.")
                                    if (pickedPalace.bangTinhStars.isNotEmpty()) add("Bàng tinh: ${pickedPalace.bangTinhStars.joinToString(", ")}.")
                                    add("Tràng sinh: ${pickedPalace.trangSinh}. Đại vận: ${pickedPalace.daiVan}.")
                                }
                                if (selectedSchool == TuViSchool.TAN_BIEN) {
                                    if (tbMatchedStars.isNotEmpty()) {
                                        tbMatchedStars.forEach { add(it) }
                                    } else {
                                        if (tbHead.isNotBlank()) add(tbHead)
                                        if (tbFullText.isNotBlank()) add(tbFullText)
                                    }
                                } else {
                                    val ttPalaceDesc = TuViAssets.toanThuPalaceDescription(context, activePalaceName)
                                    if (ttPalaceDesc.isNotBlank()) add(ttPalaceDesc)
                                    pickedPalace?.mainStars?.forEach { sr ->
                                        val vd = TuViAssets.toanThuStarVanDap(context, sr)
                                        if (vd.isNotBlank()) add(vd)
                                    }
                                    if (!isMale) {
                                        val nu = toanThuRoot?.optString("nuMenhCotTuyPhu", "").orEmpty()
                                        if (nu.isNotBlank()) add(nu)
                                    }
                                }
                            }
                            LaunchedEffect(palaceSpeechLines) {
                                onActiveSpeechTextChanged(palaceSpeechLines.joinToString(" "))
                            }
                            OutlinedButton(
                                onClick = {
                                    clickSound()
                                    selectedPalaceDetail = null
                                }
                            ) {
                                Text("‹ Danh sách 12 cung")
                            }
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (pickedPalace != null) {
                                        val mTxt = if (pickedPalace.mainStars.isNotEmpty()) pickedPalace.mainStars.joinToString(", ") else "Vô chính diệu"
                                        Text(
                                            "Cung $activePalaceName (${pickedPalace.chi})",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text("Chính tinh: $mTxt", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        if (pickedPalace.subStars.isNotEmpty()) {
                                            Text("Phụ tinh: ${pickedPalace.subStars.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                                        }
                                        if (pickedPalace.bangTinhStars.isNotEmpty()) {
                                            Text("Bàng tinh: ${pickedPalace.bangTinhStars.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                                        }
                                        Text("Tràng sinh: ${pickedPalace.trangSinh} · Đại vận: ${pickedPalace.daiVan}", style = MaterialTheme.typography.bodySmall)
                                    } else {
                                        Text(
                                            "Cung $activePalaceName",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            "Chưa rõ giờ sinh nên chưa an sao cố định cho 12 cung — hiển thị nguyên bản chương cung này.",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }

                                    if (selectedSchool == TuViSchool.TAN_BIEN) {
                                        if (tbMatchedStars.isNotEmpty()) {
                                            tbMatchedStars.forEach { sec ->
                                                Text(sec, style = MaterialTheme.typography.bodySmall)
                                            }
                                            if (tbFullText.isNotBlank()) {
                                                TextButton(
                                                    onClick = {
                                                        clickSound()
                                                        showFullChapter = !showFullChapter
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
                                                ) {
                                                    Text(
                                                        if (showFullChapter) "Thu gọn toàn bộ chương cung này" else "Xem toàn bộ chương cung này trong sách",
                                                        style = MaterialTheme.typography.labelLarge
                                                    )
                                                }
                                                if (showFullChapter) {
                                                    Text(tbFullText, style = MaterialTheme.typography.bodySmall)
                                                }
                                            }
                                        } else {
                                            if (tbHead.isNotBlank()) {
                                                Text(tbHead, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                            }
                                            if (tbFullText.isNotBlank()) {
                                                Text(tbFullText, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    } else {
                                        val ttPalaceDesc = remember(context, activePalaceName) {
                                            TuViAssets.toanThuPalaceDescription(context, activePalaceName)
                                        }
                                        if (ttPalaceDesc.isNotBlank()) {
                                            Text(ttPalaceDesc, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        pickedPalace?.mainStars?.forEach { sr ->
                                            val vd = TuViAssets.toanThuStarVanDap(context, sr)
                                            if (vd.isNotBlank()) {
                                                Text(vd, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                        if (!isMale) {
                                            val nu = toanThuRoot?.optString("nuMenhCotTuyPhu", "").orEmpty()
                                            if (nu.isNotBlank()) {
                                                Text("Nữ mệnh cốt tủy phú:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                                Text(nu, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }

                                    // Ghi chú & giải thích chi tiết (mặc định thu gọn ở cuối, chạm mới mở)
                                    val guideNotes = remember(context, pickedPalace, activePalaceName) {
                                        buildList {
                                            if (pickedPalace != null) {
                                                pickedPalace.mainStars.forEach { sr ->
                                                    val sk = sr.substringBefore(" (").trim()
                                                    val desc = TuViAssets.stripPageAndInlineNotes(TuViAssets.guideEntryText(context, "MAIN_STAR_DETAIL", sk))
                                                    if (desc.isNotBlank()) add("$sk: $desc")
                                                }
                                                pickedPalace.subStars.forEach { sr ->
                                                    val sk = sr.substringBefore(" (").trim()
                                                    val desc = TuViAssets.stripPageAndInlineNotes(TuViAssets.guideEntryText(context, "SUB_STAR_DETAIL", sk))
                                                    if (desc.isNotBlank()) add("$sk: $desc")
                                                }
                                                val tsDesc = TuViAssets.stripPageAndInlineNotes(TuViAssets.guideEntryText(context, "TRANG_SINH_DETAIL", pickedPalace.trangSinh))
                                                if (tsDesc.isNotBlank()) add("Vòng Tràng Sinh (${pickedPalace.trangSinh}): $tsDesc")
                                            }
                                        }
                                    }
                                    if (guideNotes.isNotEmpty()) {
                                        TextButton(
                                            onClick = {
                                                clickSound()
                                                showPalaceNotes = !showPalaceNotes
                                            },
                                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                if (showPalaceNotes) "Ẩn ghi chú & giải thích chi tiết" else "Ghi chú & giải thích chi tiết",
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        }
                                        if (showPalaceNotes) {
                                            guideNotes.forEach { note ->
                                                Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }

                                    Text(
                                        if (selectedSchool == TuViSchool.TAN_BIEN)
                                            "Nguồn: Tử Vi Đẩu Số Tân Biên (Vân Đằng Thái Thứ Lang)."
                                        else
                                            "Nguồn: Tử Vi Đẩu Số Toàn Thư (Hi Di Trần Đoàn / bản dịch Vũ Tài Lục).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        val sortedDv = remember(chart) {
                            chart?.palacesOrdered?.sortedBy {
                                it.daiVan.substringBefore("-").substringBefore("–").trim().toIntOrNull() ?: 999
                            }.orEmpty()
                        }
                        val activeDvChi = selectedDaiVanChi
                        if (activeDvChi == null) {
                            val dvListSpeech = buildString {
                                if (chart != null) {
                                    append("${chart.tieuVanLabel}. ")
                                    if (chart.luuNienHoaSummary.isNotEmpty()) {
                                        append("Tứ Hóa Lưu Niên $targetLunarYear: ${chart.luuNienHoaSummary.joinToString("; ")}. ")
                                    }
                                    append("Danh sách đại vận theo tuổi: ")
                                    sortedDv.forEach { p ->
                                        val mTxt = if (p.mainStars.isNotEmpty()) p.mainStars.joinToString(", ") else "Vô chính diệu"
                                        append("Đại vận ${p.daiVan}, cung ${p.name}: $mTxt. ")
                                    }
                                } else {
                                    append("Chưa rõ giờ sinh — hãy bấm Ngày giờ người xem để chọn giờ sinh lập lộ trình đại vận.")
                                }
                            }
                            LaunchedEffect(dvListSpeech) { onActiveSpeechTextChanged(dvListSpeech) }

                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        if (selectedSchool == TuViSchool.TAN_BIEN) "Tiểu vận năm ${LunarCalendar.canChiYear(targetLunarYear)}" else "Tiểu hạn năm ${LunarCalendar.canChiYear(targetLunarYear)}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    YearInputField(
                                        label = "Năm xem Tiểu vận (âm lịch)",
                                        year = targetLunarYear,
                                        onYearChange = { targetLunarYear = it }
                                    )
                                    if (chart != null) {
                                        Text(chart.tieuVanLabel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
                                        if (chart.luuNienHoaSummary.isNotEmpty()) {
                                            Text("Tứ Hóa Lưu Niên ${LunarCalendar.canChiYear(targetLunarYear)}: ${chart.luuNienHoaSummary.joinToString("; ")}", style = MaterialTheme.typography.bodySmall)
                                        }
                                    } else {
                                        Text("Chưa rõ giờ sinh — bấm Ngày giờ người xem để chọn giờ sinh lập lộ trình 10 đại vận.", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            sortedDv.forEach { p ->
                                val mTxt = if (p.mainStars.isNotEmpty()) p.mainStars.joinToString(", ") else "Vô chính diệu"
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            clickSound()
                                            selectedDaiVanChi = p.chi
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("Đại vận ${p.daiVan} tuổi · Cung ${p.name} (${p.chi})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            Text(mTxt, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        } else {
                            BackHandler { selectedDaiVanChi = null }
                            val pickedDv = sortedDv.firstOrNull { it.chi == activeDvChi }
                            val vh = if (selectedSchool == TuViSchool.TAN_BIEN) tanBienRoot?.optString("vanHan", "").orEmpty() else ""
                            val dvSpeech = buildString {
                                if (pickedDv != null) {
                                    val mTxt = if (pickedDv.mainStars.isNotEmpty()) pickedDv.mainStars.joinToString(", ") else "Vô chính diệu"
                                    append("Đại vận ${pickedDv.daiVan} tuổi, cung ${pickedDv.name} chi ${pickedDv.chi}. Chính tinh: $mTxt. ")
                                    if (pickedDv.subStars.isNotEmpty()) append("Phụ tinh: ${pickedDv.subStars.joinToString(", ")}. ")
                                    if (pickedDv.bangTinhStars.isNotEmpty()) append("Bàng tinh: ${pickedDv.bangTinhStars.joinToString(", ")}. ")
                                    append("Tràng sinh: ${pickedDv.trangSinh}. ")
                                }
                                if (vh.isNotBlank()) append(vh)
                            }
                            LaunchedEffect(dvSpeech) { onActiveSpeechTextChanged(dvSpeech) }

                            OutlinedButton(
                                onClick = {
                                    clickSound()
                                    selectedDaiVanChi = null
                                }
                            ) {
                                Text("‹ Danh sách Đại vận")
                            }
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (pickedDv != null) {
                                        val mTxt = if (pickedDv.mainStars.isNotEmpty()) pickedDv.mainStars.joinToString(", ") else "Vô chính diệu"
                                        Text(
                                            "Đại vận ${pickedDv.daiVan} tuổi · Cung ${pickedDv.name} (${pickedDv.chi})",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text("Chính tinh: $mTxt", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        if (pickedDv.subStars.isNotEmpty()) {
                                            Text("Phụ tinh: ${pickedDv.subStars.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                                        }
                                        if (pickedDv.bangTinhStars.isNotEmpty()) {
                                            Text("Bàng tinh: ${pickedDv.bangTinhStars.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                                        }
                                        Text("Tràng sinh: ${pickedDv.trangSinh}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (vh.isNotBlank()) {
                                        Text("Nguyên bản Phần 3 — Luận đoán vận hạn:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                                        Text(vh, style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            "Nguồn: Tử Vi Đẩu Số Tân Biên (Vân Đằng Thái Thứ Lang).",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
        if (tab == 3) {
            val bottomSubTabs = if (selectedSchool == TuViSchool.TAN_BIEN) {
                listOf("Trọn đời", "12 Cung", "Đại & Tiểu vận")
            } else {
                listOf("Tổng cục", "12 Cung", "Đại & Tiểu hạn")
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                bottomSubTabs.forEachIndexed { sIdx, sLabel ->
                    val selected = bookSubTab == sIdx
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                clickSound()
                                bookSubTab = sIdx
                                selectedPalaceDetail = null
                                selectedDaiVanChi = null
                            }
                    ) {
                        Text(
                            text = sLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp)
                        )
                    }
                }
            }
        }
    }
    if (showLaSoInputDialog) {
        AlertDialog(
            onDismissRequest = { showLaSoInputDialog = false },
            title = { Text("Ngày giờ người cần xem") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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
                            selectedText = when {
                                birthHourIdx < 0 -> "Không rõ giờ"
                                birthHourIdx == 0 && isLateTy -> "Tý muộn (23h–24h)"
                                birthHourIdx == 0 -> "Tý sớm (0h–1h)"
                                else -> LunarCalendar.CHI[birthHourIdx]
                            },
                            options = birthHourOptions,
                            onSelect = { picked ->
                                if (picked == 12) {
                                    birthHourIdx = 0
                                    isLateTy = true
                                } else {
                                    birthHourIdx = picked
                                    isLateTy = false
                                }
                            },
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
                }
            },
            confirmButton = {
                TextButton(onClick = { showLaSoInputDialog = false }) {
                    Text("Xong")
                }
            }
        )
    }
    if (showDayPickerSheet) {
        DayPickerBottomSheet(
            day = safeViewDay,
            month = viewMonth,
            year = viewYear,
            hourIdx = viewHourIdx,
            optionalBirthYearText = optionalBirthYearText,
            dayOptions = viewDayOptions,
            monthOptions = monthOptions,
            viewHourOptions = viewHourOptions,
            onDayChange = { viewDay = it },
            onMonthChange = { viewMonth = it },
            onYearChange = { viewYear = it },
            onHourChange = { viewHourIdx = it },
            onOptionalBirthYearChange = { optionalBirthYearText = it },
            onDismiss = { showDayPickerSheet = false }
        )
    }
    if (showGoodDaysSheet && selectedDungSuRule != null) {
        val candidates = remember(hiepKyData, selectedDungSuRule, viewMonth, viewYear, optionalBirthLunarYear) {
            hiepKyData.findGoodDaysInMonth(selectedDungSuRule, viewMonth, viewYear, optionalBirthLunarYear)
        }
        GoodDaysBottomSheet(
            rule = selectedDungSuRule,
            solarMonth = viewMonth,
            solarYear = viewYear,
            candidates = candidates,
            onPickDay = { picked -> viewDay = picked },
            onDismiss = { showGoodDaysSheet = false }
        )
    }
}

@Composable
fun RitualScreen(
    ttsManager: TtsEngineManager,
    speechRate: Float,
    speechPitch: Float = 1.0f,
    speakFinishedSeq: Int = 0,
    onActiveSpeechTextChanged: (String) -> Unit = {}
) {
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
    val ritualSpeechText = remember(active.title, safeDay, selMonth, selYear, personalizedVi) {
        "${active.title}. Ngày $safeDay tháng $selMonth năm $selYear. $personalizedVi"
    }
    LaunchedEffect(ritualSpeechText) {
        onActiveSpeechTextChanged(ritualSpeechText)
    }

    val ritualOptions = remember(rituals) { rituals.mapIndexed { idx, r -> idx to r.title } }
    val dayOptions = remember(maxDay) { (1..maxDay).map { it to "Ngày $it" } }
    val monthOptions = remember { (1..12).map { it to "Tháng $it" } }
    val leapTxt = if (dayInfo.lunar.leap) " nhuận" else ""

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SelectorDropdownButton(
            label = "Bài khấn",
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
            ClickOutlinedButton(
                text = if (showCustomize) "Ẩn tùy chỉnh ngày & gia chủ" else "Tùy chỉnh ngày & gia chủ",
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
        Text(
            "Chi tiết: Thoát OS/ANR/OOM ${DiagEventTracker.formatSize(summary.exitBytes)} · Lỗi/Native ${DiagEventTracker.formatSize(summary.nativeBytes)} · Sự kiện ${DiagEventTracker.formatSize(summary.appBytes)}",
            style = MaterialTheme.typography.bodySmall
        )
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
