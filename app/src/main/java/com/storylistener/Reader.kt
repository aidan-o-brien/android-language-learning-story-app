package com.storylistener

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Reader(app: App, storyId: Long, onBack: () -> Unit) {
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
        WordSheet(
            app, word, state.story!!.lang, state.story!!.notes, state.sentences[index].text, { player.seek(index) },
        ) { tapped = null }
    }
    val locale = remember(storyId) { Locale.forLanguageTag(state.story!!.lang) }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var hideText by remember { mutableStateOf(prefs.getBoolean("hide_text", false)) }
    var english by remember { mutableStateOf(prefs.getBoolean("english", false)) }
    val revealed = remember(storyId, hideText) { mutableStateListOf<Int>() }
    val version by app.store.version.collectAsState()
    val saved = remember(version, storyId) { app.store.cards(base(state.story!!.lang)).map { it.word }.toSet() }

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
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                        FilterChip(hideText, {
                            hideText = !hideText
                            prefs.edit().putBoolean("hide_text", hideText).apply()
                        }, { Text("Hide text") })
                        FilterChip(english, {
                            english = !english
                            prefs.edit().putBoolean("english", english).apply()
                        }, { Text("English") })
                        FilterChip(state.repeatPause, { player.setRepeatPause(!state.repeatPause) },
                            { Text("Pause to repeat") })
                        FilterChip(state.slowReplay, { player.setSlowReplay(!state.slowReplay) },
                            { Text("Slow replay") })
                        // Each tap moves to the next length: off, 10, 20, 30 minutes.
                        FilterChip(state.sleepMinutes > 0, { player.setSleep((state.sleepMinutes + 10) % 40) }, {
                            Text(if (state.sleepMinutes > 0) "Sleep ${state.sleepMinutes} min" else "Sleep timer")
                        })
                    }
                    val part = if (chapters.isEmpty()) "" else "Chapter ${chapter + 1} of ${chapters.size} · "
                    if (state.yourTurn) Text("Your turn: say it out loud", color = MaterialTheme.colorScheme.primary)
                    else Text("${part}sentence ${state.index - from + 1} of ${until - from}")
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
                val hidden = hideText && i !in revealed
                val block = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                val text = buildAnnotatedString {
                    append(sentence.text)
                    // Words saved for review are underlined.
                    if (saved.isNotEmpty()) TextProcessing.wordRanges(sentence.text, locale)
                        .filter { it.second in saved }
                        .forEach { addStyle(SpanStyle(textDecoration = TextDecoration.Underline), it.first.first, it.first.last + 1) }
                    val spoken = state.spoken
                    if (current && spoken != null && spoken.first >= 0 && spoken.last < sentence.text.length) {
                        addStyle(SpanStyle(color = highlight, fontWeight = FontWeight.Bold), spoken.first, spoken.last + 1)
                    }
                    // Listen first: the words are blanked out until you tap the sentence.
                    if (hidden) addStyle(SpanStyle(color = Color.Transparent, background = block), 0, sentence.text.length)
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
                        .pointerInput(sentence, i, hidden) {
                            detectTapGestures(
                                onLongPress = { player.seek(i) },
                                onTap = { point ->
                                    if (hidden) {
                                        revealed.add(i)
                                        return@detectTapGestures
                                    }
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
                if (english && current && !hidden) Translation(sentence.text, state.story!!.lang)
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
                    "No grammar notes in this PDF. Use \"Make my next story\" on the Stories screen " +
                        "so your next story includes them."
                })
            }
        },
        confirmButton = { TextButton(onClose) { Text("Close") } },
    )
}


/** The English for a sentence, shown under it. */
@Composable
fun Translation(text: String, tag: String) {
    var translation by remember(text) { mutableStateOf<Result<String>?>(null) }
    LaunchedEffect(text) { Translator.toEnglish(text, tag) { translation = it } }
    val shown = translation?.fold({ it }, { it.message.orEmpty() }) ?: "Translating…"
    Text(shown, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), fontStyle = FontStyle.Italic,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}
