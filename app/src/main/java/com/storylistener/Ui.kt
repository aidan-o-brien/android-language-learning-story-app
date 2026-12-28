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

internal val LANGUAGES = listOf(
    "es-ES", "es-MX", "fr-FR", "de-DE", "it-IT", "pt-BR", "pt-PT", "nl-NL", "sv-SE", "pl-PL",
    "ru-RU", "el-GR", "tr-TR", "ar", "hi-IN", "ja-JP", "zh-CN", "zh-TW", "ko-KR", "en-GB",
)

internal fun languageName(tag: String) = Locale.forLanguageTag(tag).getDisplayName(Locale.ENGLISH)

internal fun base(tag: String) = TextProcessing.baseLanguage(tag)

@OptIn(ExperimentalMaterial3Api::class)

@Composable
fun AppUi(app: App, incoming: Uri?, setIncoming: (Uri?) -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colors) {
        var openStory by rememberSaveable { mutableStateOf<Long?>(null) }
        var tab by rememberSaveable { mutableStateOf(0) }
        var making by rememberSaveable { mutableStateOf(false) }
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

        val due = remember(version, mode) { app.store.cards(mode).count { it.due <= Learning.today() } }
        val id = openStory
        if (making) {
            BackHandler { making = false }
            NextStoryScreen(app, mode, onClose = { making = false }) {
                making = false
                app.store.story(it)?.let { story -> setMode(story.lang) }
                openStory = it
            }
        } else if (id != null) {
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
                        NavigationBarItem(tab == 1, { tab = 1 }, {
                            BadgedBox({ if (due > 0) Badge { Text("$due") } }) { Icon(Icons.Default.Style, null) }
                        }, label = { Text("Review") })
                        NavigationBarItem(tab == 2, { tab = 2 },
                            { Icon(Icons.Default.Translate, null) }, label = { Text("Words") })
                        NavigationBarItem(tab == 3, { tab = 3 },
                            { Icon(Icons.Default.Insights, null) }, label = { Text("Progress") })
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
                    when (tab) {
                        0 -> Library(
                            app, stories.filter { base(it.lang) == mode }, mode,
                            header = {
                                TodayCard(app, due, { tab = 1 }, { making = true }) {
                                    app.store.story(it)?.let { story -> setMode(story.lang) }
                                    openStory = it
                                }
                            },
                        ) { openStory = it }
                        1 -> ReviewScreen(app, mode)
                        2 -> Words(app, mode)
                        else -> ProgressScreen(app, mode)
                    }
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
private fun Library(
    app: App, stories: List<Story>, mode: String, header: @Composable () -> Unit, onOpen: (Long) -> Unit,
) {
    var deleting by remember { mutableStateOf<Story?>(null) }

    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
        item { header() }
        if (stories.isEmpty()) item {
            Text(
                "No ${languageName(mode)} stories yet. Tap \"Make my next story\", or import a PDF you already have.",
                Modifier.padding(32.dp),
            )
        }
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
        tapped?.let { WordSheet(app, it, tag, "", "", null) { tapped = null } }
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

