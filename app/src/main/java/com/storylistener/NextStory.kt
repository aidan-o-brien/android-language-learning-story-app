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
import androidx.compose.ui.unit.dp

/** Writes the request for Claude's next story, reusing the words being learned. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NextStoryScreen(app: App, mode: String, onClose: () -> Unit) {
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
            Button({
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, prompt)
                context.startActivity(Intent.createChooser(send, "Send to Claude"))
            }, Modifier.fillMaxWidth()) { Text("Send to Claude") }
            OutlinedButton({
                clipboard.setText(AnnotatedString(prompt))
                copied = true
            }, Modifier.fillMaxWidth()) { Text(if (copied) "Copied" else "Copy instead") }
            Text("When Claude has made the PDF, share it back to Story Listener.")
            Text(prompt, style = MaterialTheme.typography.bodySmall)
        }
    }
}
