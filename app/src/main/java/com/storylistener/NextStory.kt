package com.storylistener

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/** Gets the next story from Claude, reusing the words being learned. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NextStoryScreen(app: App, mode: String, onClose: () -> Unit, onOpenStory: (Long) -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    // Start from the level last chosen, or that of the latest story.
    var level by remember {
        val latest = app.store.stories().filter { base(it.lang) == mode }
            .firstNotNullOfOrNull { TextProcessing.level(it.notes)?.take(2) }
        mutableStateOf(prefs.getString("level_$mode", null) ?: latest ?: "A2")
    }
    var topic by remember { mutableStateOf("") }
    var chapters by remember { mutableStateOf(prefs.getInt("chapters", 3)) }
    // The words that need the most practice.
    val learning = remember {
        app.store.cards(mode).filter { it.box < Learning.LEARNED_BOX }.sortedBy { it.box }.take(12).map { it.word }
    }
    var reuse by remember { mutableStateOf(true) }
    var copied by remember { mutableStateOf(false) }
    val prompt = Learning.storyPrompt(languageName(mode), level, topic, chapters, if (reuse) learning else emptyList())
    LaunchedEffect(prompt) { copied = false }

    val writing by app.writer.state.collectAsState()
    var key by remember { mutableStateOf(app.writer.key) }
    var typed by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(app.writer.model) }
    // Open the story if it was finished while this screen was watching.
    var watched by remember { mutableStateOf(false) }
    LaunchedEffect(writing) {
        val now = writing
        if (now == Writing.Running) watched = true
        if (now is Writing.Done && watched) {
            app.writer.clear()
            onOpenStory(now.storyId)
        }
    }
    fun write() {
        val last = prefs.getString("lang", null)?.takeIf { base(it) == mode }
        val tag = last ?: LANGUAGES.first { base(it) == mode }
        app.writer.start(
            StoryRequest(tag, languageName(mode), level, topic, chapters, if (reuse) learning else emptyList())
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Next ${languageName(mode)} story") },
                navigationIcon = { IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            Text("Level", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("A1", "A2", "B1", "B2", "C1", "C2").forEach {
                    FilterChip(level == it, { level = it; prefs.edit().putString("level_$mode", it).apply() }, { Text(it) })
                }
            }
            Text("Length", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1 to "Short", 3 to "Medium", 5 to "Long").forEach { (count, label) ->
                    FilterChip(chapters == count, { chapters = count; prefs.edit().putInt("chapters", count).apply() },
                        { Text(label) })
                }
            }
            OutlinedTextField(topic, { topic = it }, Modifier.fillMaxWidth(), label = { Text("What about? (optional)") })
            if (learning.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(reuse, { reuse = it })
                    Text("Reuse the words I'm learning", Modifier.padding(start = 8.dp))
                }
                Text(learning.joinToString(", "), style = MaterialTheme.typography.bodySmall)
            }
            val now = writing
            if (now is Writing.Failed) Text(now.message, color = MaterialTheme.colorScheme.error)
            if (now == Writing.Running) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Writing your story… this can take a minute or two. You can leave this screen.")
                OutlinedButton({ app.writer.cancel() }, Modifier.fillMaxWidth()) { Text("Cancel") }
            } else if (key.isNotEmpty()) {
                Text("Written by", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StoryModel.entries.forEach {
                        FilterChip(model == it, { model = it; app.writer.model = it }, { Text(it.label) })
                    }
                }
                Text(model.guide, style = MaterialTheme.typography.bodySmall)
                Button({ write() }, Modifier.fillMaxWidth()) { Text("Write my story") }
                TextButton({ app.writer.key = ""; key = "" }) { Text("Remove API key") }
            } else {
                Text("Write stories inside the app", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Add a Claude API key from platform.claude.com. API use is paid for separately from a " +
                        "Claude subscription, usually a few cents a story."
                )
                OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth(), label = { Text("Claude API key") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation())
                Button({ app.writer.key = typed; key = app.writer.key; typed = "" }, Modifier.fillMaxWidth(),
                    enabled = typed.isNotBlank()) { Text("Save key") }
            }

            if (now != Writing.Running) {
                HorizontalDivider()
                Text("Or use the Claude app", style = MaterialTheme.typography.titleMedium)
                Text("Send the request there, then share the PDF back to Story Listener.")
                OutlinedButton({
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, prompt)
                    context.startActivity(Intent.createChooser(send, "Send to Claude"))
                }, Modifier.fillMaxWidth()) { Text("Send to Claude") }
                TextButton({
                    clipboard.setText(AnnotatedString(prompt))
                    copied = true
                }) { Text(if (copied) "Copied" else "Copy the request instead") }
            }
        }
    }
}
