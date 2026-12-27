package com.storylistener

import android.content.Context
import android.content.Intent
import android.speech.tts.Voice
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private val LANGUAGES = listOf(
    "es-ES", "es-MX", "fr-FR", "de-DE", "it-IT", "pt-BR", "pt-PT", "nl-NL", "sv-SE", "pl-PL",
    "ru-RU", "el-GR", "tr-TR", "ar", "hi-IN", "ja-JP", "zh-CN", "zh-TW", "ko-KR", "en-GB",
)

private fun languageName(tag: String) = Locale.forLanguageTag(tag).getDisplayName(Locale.ENGLISH)

private fun base(tag: String) = TextProcessing.baseLanguage(tag)

private fun storyPrompt(language: String) = """
Write a story in $language at [A2] level, about [topic], in 3 chapters of about 300 words each.
Make it a PDF with selectable text (not an image), using a font that supports the language.
Start with the story title in large type. Give each chapter a numbered heading in $language (like "Chapter 1"), larger than the body text. No translations, headers or footers in the story.
After the story, add a section headed exactly STORY NOTES, written in English, in normal body-size text:
Level: (the CEFR level, A1 to C2)
Grammar: two or three sentences on how hard the grammar is and which tenses and structures it uses.
Vocabulary: one sentence on the themes and difficulty, then up to 12 key words, one bullet each with its meaning.
""".trim()

@OptIn(ExperimentalMaterial3Api::class)

@Composable
fun AppUi(app: App, incoming: Uri?, setIncoming: (Uri?) -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colors) {
        var openStory by rememberSaveable { mutableStateOf<Long?>(null) }
        var tab by rememberSaveable { mutableStateOf(0) }
        val context = LocalContext.current
        val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
        val version by app.store.version.collectAsState()
        val stories = remember(version) { app.store.stories() }
        var mode by rememberSaveable {
            mutableStateOf(base(prefs.getString("mode", null) ?: stories.firstOrNull()?.lang ?: LANGUAGES.first()))
        }
        fun setMode(tag: String) {
            mode = base(tag)
            prefs.edit().putString("mode", mode).apply()
        }

        incoming?.let { uri ->
            ImportDialog(app, uri, mode, onDismiss = { setIncoming(null) }) { id ->
                setIncoming(null)
                app.store.story(id)?.let { setMode(it.lang) }
                openStory = id
            }
        }

        val id = openStory
        if (id != null) {
            BackHandler { openStory = null }
            Reader(app, id) { openStory = null }
        } else {
            Scaffold(
                topBar = {
                    var menu by remember { mutableStateOf(false) }
                    TopAppBar(title = {
                        Box {
                            TextButton({ menu = true }) {
                                Text("${languageName(mode)} mode", style = MaterialTheme.typography.titleLarge)
                                Icon(Icons.Default.ArrowDropDown, "Change language")
                            }
                            DropdownMenu(menu, { menu = false }) {
                                // Languages you have stories in come first.
                                val mine = stories.map { base(it.lang) }.distinct().sortedBy { languageName(it) }
                                (mine + LANGUAGES.map(::base)).distinct().forEach { code ->
                                    val count = stories.count { base(it.lang) == code }
                                    DropdownMenuItem(
                                        { Text(languageName(code) + if (count > 0) " ($count)" else "") },
                                        { setMode(code); menu = false },
                                    )
                                }
                            }
                        }
                    })
                },
                bottomBar = {
                    NavigationBar {
                        NavigationBarItem(tab == 0, { tab = 0 },
                            { Icon(Icons.AutoMirrored.Filled.MenuBook, null) }, label = { Text("Stories") })
                        NavigationBarItem(tab == 1, { tab = 1 },
                            { Icon(Icons.Default.Translate, null) }, label = { Text("Words") })
                    }
                },
                floatingActionButton = {
                    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
                        if (it != null) setIncoming(it)
                    }
                    if (tab == 0) ExtendedFloatingActionButton(
                        onClick = { picker.launch(arrayOf("application/pdf")) },
                        icon = { Icon(Icons.Default.Add, null) },
                        text = { Text("Import PDF") },
                    )
                },
            ) { padding ->
                Box(Modifier.padding(padding).fillMaxSize()) {
                    if (tab == 0) Library(app, stories.filter { base(it.lang) == mode }, mode) { openStory = it }
                    else Words(app, mode)
                }
            }
        }
    }
}

@Composable
private fun ImportDialog(app: App, uri: Uri, mode: String, onDismiss: () -> Unit, onDone: (Long) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var title by remember(uri) { mutableStateOf(runCatching { PdfImporter.title(context, uri) }.getOrDefault("Story")) }
    var lang by remember {
        // The last variant used (say es-MX) if it matches the mode, otherwise the mode's first.
        val last = prefs.getString("lang", null)?.takeIf { base(it) == mode }
        mutableStateOf(last ?: LANGUAGES.first { base(it) == mode })
    }
    var menu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember(uri) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Import story") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") })
                Box {
                    OutlinedButton({ menu = true }) { Text("Language: ${languageName(lang)}") }
                    DropdownMenu(menu, { menu = false }) {
                        LANGUAGES.forEach { tag ->
                            DropdownMenuItem({ Text(languageName(tag)) }, { lang = tag; menu = false })
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                error = null
                prefs.edit().putString("lang", lang).apply()
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { PdfImporter.import(context, app.store, uri, title.ifBlank { "Story" }, lang) }
                    }
                    busy = false
                    result.onSuccess(onDone).onFailure { error = it.message ?: "Couldn't read that PDF." }
                }
            }) { Text("Import") }
        },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text("Cancel") } },
    )
}

@Composable
private fun Library(app: App, stories: List<Story>, mode: String, onOpen: (Long) -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(mode) { mutableStateOf(false) }
    val copyPrompt = @Composable {
        TextButton({
            clipboard.setText(AnnotatedString(storyPrompt(languageName(mode))))
            copied = true
        }) {
            Text(if (copied) "Copied. Paste it into Claude." else "Copy a story prompt for Claude")
        }
    }
    var deleting by remember { mutableStateOf<Story?>(null) }

    if (stories.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No ${languageName(mode)} stories yet. Import a PDF, or share one to this app from Claude.")
                copyPrompt()
            }
        }
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
        if (stories.isNotEmpty()) item { Box(Modifier.padding(horizontal = 8.dp)) { copyPrompt() } }
        items(stories, key = { it.id }) { story ->
            ListItem(
                headlineContent = { Text(story.title) },
                supportingContent = {
                    Column {
                        val times = if (story.completions > 0) " · finished ${story.completions}×" else ""
                        val level = TextProcessing.level(story.notes)?.let { "Level $it · " } ?: ""
                        Text("$level${(story.progress * 100).toInt()}%$times")
                        LinearProgressIndicator(progress = { story.progress }, Modifier.fillMaxWidth())
                    }
                },
                trailingContent = {
                    IconButton({ deleting = story }) { Icon(Icons.Default.Delete, "Delete") }
                },
                modifier = Modifier.clickable { onOpen(story.id) },
            )
        }
    }
    deleting?.let { story ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"${story.title}\"?") },
            text = { Text("Your word counts are kept.") },
            confirmButton = {
                TextButton({
                    if (app.player.state.value.story?.id == story.id) app.player.close()
                    app.store.delete(story.id)
                    deleting = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Reader(app: App, storyId: Long, onBack: () -> Unit) {
    val player = app.player
    LaunchedEffect(storyId) { player.open(storyId) }
    val state by player.state.collectAsState()
    if (state.story?.id != storyId) return
    val chapters = remember(state.sentences) { TextProcessing.chapters(state.sentences) }
    val chapter = chapters.indexOfLast { it.start <= state.index }
    // Only the current chapter is shown.
    val from = chapters.getOrNull(chapter)?.start ?: 0
    val until = chapters.getOrNull(chapter)?.end ?: state.sentences.size
    val list = rememberLazyListState()
    LaunchedEffect(state.index, from) { list.animateScrollToItem((state.index - from - 2).coerceAtLeast(0)) }
    var chapterMenu by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    if (about) About(app, state.story!!, state.sentences) { about = false }
    var voices by remember { mutableStateOf(false) }
    if (voices) {
        BackHandler { voices = false }
        VoiceScreen(app, state.story!!.lang, state.sentences.getOrNull(state.index)?.text.orEmpty()) { voices = false }
        return
    }
    var tapped by remember { mutableStateOf<Pair<String, Int>?>(null) }
    tapped?.let { (word, index) ->
        WordSheet(app, word, state.story!!.lang, state.story!!.notes, { player.seek(index) }) { tapped = null }
    }
    val locale = remember(storyId) { Locale.forLanguageTag(state.story!!.lang) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.story!!.title, maxLines = 1) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    if (chapters.isNotEmpty()) Box {
                        IconButton({ chapterMenu = true }) { Icon(Icons.AutoMirrored.Filled.List, "Chapters") }
                        DropdownMenu(chapterMenu, { chapterMenu = false }) {
                            chapters.forEachIndexed { i, c ->
                                DropdownMenuItem(
                                    { Text(c.title, fontWeight = if (i == chapter) FontWeight.Bold else null) },
                                    { player.seek(c.start); chapterMenu = false },
                                )
                            }
                        }
                    }
                    IconButton({ player.pause(); voices = true }) { Icon(Icons.Default.RecordVoiceOver, "Voice") }
                    IconButton({ about = true }) { Icon(Icons.Default.Info, "Vocabulary and difficulty") }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    val part = if (chapters.isEmpty()) "" else "Chapter ${chapter + 1} of ${chapters.size} · "
                    Text("${part}sentence ${state.index - from + 1} of ${until - from}")
                    Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                        IconButton({ player.seek(state.index - 1) }) { Icon(Icons.Default.SkipPrevious, "Previous") }
                        FilledIconButton({ player.toggle() }, Modifier.size(64.dp)) {
                            Icon(
                                if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                if (state.playing) "Pause" else "Play",
                            )
                        }
                        IconButton({ player.seek(state.index + 1) }) { Icon(Icons.Default.SkipNext, "Next") }
                    }
                    var rate by remember(state.rate) { mutableStateOf(state.rate) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${"%.1f".format(rate)}×")
                        Slider(
                            rate, { rate = it }, Modifier.padding(start = 8.dp),
                            valueRange = 0.5f..1.5f, steps = 9,
                            onValueChangeFinished = { player.setRate(rate) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), list, PaddingValues(16.dp)) {
            itemsIndexed(state.sentences.subList(from, until)) { offset, sentence ->
                val i = from + offset
                val current = i == state.index
                val highlight = MaterialTheme.colorScheme.primary
                val text = buildAnnotatedString {
                    append(sentence.text)
                    val spoken = state.spoken
                    if (current && spoken != null && spoken.first >= 0 && spoken.last < sentence.text.length) {
                        addStyle(SpanStyle(color = highlight, fontWeight = FontWeight.Bold), spoken.first, spoken.last + 1)
                    }
                }
                var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
                Text(
                    text,
                    onTextLayout = { layout = it },
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (sentence.startsParagraph && offset > 0) 16.dp else 0.dp)
                        .background(
                            if (current) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surface
                        )
                        .padding(8.dp)
                        // Tap a word for its meaning; tap elsewhere or hold to read from this sentence.
                        .pointerInput(sentence, i) {
                            detectTapGestures(
                                onLongPress = { player.seek(i) },
                                onTap = { point ->
                                    val word = layout?.let { l ->
                                        val near = l.getOffsetForPosition(point)
                                        listOf(near, near - 1)
                                            .firstOrNull { it in sentence.text.indices && l.getBoundingBox(it).contains(point) }
                                            ?.let { TextProcessing.wordAt(sentence.text, it, locale) }
                                    }
                                    if (word == null) player.seek(i) else {
                                        player.pause()
                                        tapped = word to i
                                    }
                                },
                            )
                        },
                )
            }
        }
    }
}

@Composable
private fun About(app: App, story: Story, sentences: List<Sentence>, onClose: () -> Unit) {
    val locale = Locale.forLanguageTag(story.lang)
    val words = remember(sentences) { sentences.flatMap { TextProcessing.words(it.text, locale) } }
    val heard = remember {
        app.store.words().filter { it.lang == base(story.lang) }.map { it.word }.toSet()
    }
    val unique = words.groupingBy { it }.eachCount()
    val new = unique.filterKeys { it !in heard }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("About this story") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                val share = if (unique.isEmpty()) 0 else new.size * 100 / unique.size
                Text("${words.size} words, ${unique.size} different. ${new.size} are new to you ($share%).")
                if (new.isNotEmpty()) {
                    val top = new.entries.sortedByDescending { it.value }.take(15).joinToString { it.key }
                    Text("Most used new words: $top")
                }
                HorizontalDivider()
                Text(story.notes.ifEmpty {
                    "No grammar notes in this PDF. Use \"Copy a story prompt for Claude\" on the Stories screen " +
                        "so your next story includes them."
                })
            }
        },
        confirmButton = { TextButton(onClose) { Text("Close") } },
    )
}

@Composable
private fun Words(app: App, mode: String) {
    val version by app.store.version.collectAsState()
    val all = remember(version, mode) { app.store.words().filter { it.lang == mode } }
    var search by rememberSaveable { mutableStateOf("") }

    if (all.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
            Text("${languageName(mode)} words you've heard will appear here with how often you've heard them.")
        }
        return
    }
    val words = all.filter { it.word.contains(search.trim(), ignoreCase = true) }
    Column {
        Text("${all.size} different words · ${all.sumOf { it.count }} heard in total", Modifier.padding(16.dp))
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            label = { Text("Search") }, singleLine = true)
        var tapped by remember { mutableStateOf<String?>(null) }
        val tag = LANGUAGES.first { base(it) == mode }
        tapped?.let { WordSheet(app, it, tag, "", null) { tapped = null } }
        LazyColumn {
            items(words, key = { it.word }) {
                ListItem(
                    headlineContent = { Text(it.word) },
                    trailingContent = { Text("${it.count}×") },
                    modifier = Modifier.clickable { tapped = it.word },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WordSheet(
    app: App, word: String, tag: String, notes: String, readFromHere: (() -> Unit)?, onClose: () -> Unit,
) {
    val locale = remember(tag) { Locale.forLanguageTag(tag) }
    var translation by remember(word) { mutableStateOf<Result<String>?>(null) }
    LaunchedEffect(word) { Translator.toEnglish(word, tag) { translation = it } }
    val heard = remember(word) {
        val key = TextProcessing.words(word, locale).singleOrNull()
        app.store.words().firstOrNull { it.lang == base(tag) && it.word == key }?.count ?: 0
    }
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
            Text(word, style = MaterialTheme.typography.headlineMedium)
            val result = translation
            if (result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else result.fold(
                { Text(it, style = MaterialTheme.typography.titleLarge) },
                { Text(it.message.orEmpty(), color = MaterialTheme.colorScheme.error) },
            )
            TextProcessing.gloss(notes, word, locale)?.let { Text("In this story's notes: $it") }
            Text("Heard $heard×")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ app.player.say(word, tag) }) { Text("Say it") }
                if (readFromHere != null) Button({ readFromHere(); onClose() }) { Text("Read from here") }
            }
            Text("Translated by Google", style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceScreen(app: App, tag: String, sample: String, onClose: () -> Unit) {
    val player = app.player
    val context = LocalContext.current
    var choice by remember { mutableStateOf(player.voiceChoice(tag)) }
    var key by remember { mutableStateOf(player.cloudKey) }
    var typed by remember { mutableStateOf("") }
    var cloud by remember { mutableStateOf<Result<List<CloudVoice>>?>(null) }
    val phone = remember { player.phoneVoices(tag) }
    val state by player.state.collectAsState()
    LaunchedEffect(key) {
        cloud = null
        if (key.isNotEmpty()) player.cloudVoices(tag) { cloud = it }
    }
    fun choose(value: String) {
        choice = value
        player.setVoiceChoice(tag, value)
        player.say(sample.take(200), tag)
    }

    @Composable
    fun option(label: String, value: String) {
        Row(Modifier.fillMaxWidth().clickable { choose(value) }, verticalAlignment = Alignment.CenterVertically) {
            RadioButton(choice == value, { choose(value) })
            Text(label)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${languageName(base(tag))} voice") },
                navigationIcon = { IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
            Column(
                Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                Arrangement.spacedBy(4.dp),
            ) {
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text("AI voice (most natural)", style = MaterialTheme.typography.titleMedium)
                if (key.isEmpty()) {
                    Text("Uses Google Cloud Text-to-Speech with your own API key. It needs internet, and Google charges beyond its monthly free allowance.")
                    OutlinedTextField(typed, { typed = it }, label = { Text("API key") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation())
                    TextButton({ player.cloudKey = typed; key = player.cloudKey }, enabled = typed.isNotBlank()) {
                        Text("Save key")
                    }
                } else {
                    val result = cloud
                    if (result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else result.fold(
                        { list ->
                            if (list.isEmpty()) Text("Google has no AI voice for this language.")
                            list.forEach { option(it.label, "cloud:${it.name}") }
                        },
                        { Text("Couldn't get voices: ${it.message}", color = MaterialTheme.colorScheme.error) },
                    )
                    TextButton({ player.cloudKey = ""; key = "" }) { Text("Remove API key") }
                }
                HorizontalDivider()
                Text("Phone voices (free)", style = MaterialTheme.typography.titleMedium)
                option("Automatic", "")
                phone.forEachIndexed { i, voice ->
                    val quality = if (voice.quality >= Voice.QUALITY_HIGH) " · high quality" else ""
                    val online = if (voice.isNetworkConnectionRequired) " · online" else ""
                    option("Voice ${i + 1} · ${voice.locale.country}$quality$online", "phone:${voice.name}")
                }
                TextButton({
                    runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
                }) { Text("Phone speech settings") }
        }
    }
}
