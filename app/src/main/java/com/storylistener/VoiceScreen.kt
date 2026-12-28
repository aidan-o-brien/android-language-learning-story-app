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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceScreen(app: App, tag: String, sample: String, onClose: () -> Unit) {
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
