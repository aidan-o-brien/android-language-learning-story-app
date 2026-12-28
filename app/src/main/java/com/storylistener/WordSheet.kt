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
fun WordSheet(
    app: App, word: String, tag: String, notes: String, sentence: String,
    readFromHere: (() -> Unit)?, onClose: () -> Unit,
) {
    val locale = remember(tag) { Locale.forLanguageTag(tag) }
    var translation by remember(word) { mutableStateOf<Result<String>?>(null) }
    LaunchedEffect(word) { Translator.toEnglish(word, tag) { translation = it } }
    val heard = remember(word) {
        val key = TextProcessing.words(word, locale).singleOrNull()
        app.store.words().firstOrNull { it.lang == base(tag) && it.word == key }?.count ?: 0
    }
    val key = remember(word) { TextProcessing.words(word, locale).singleOrNull() }
    val version by app.store.version.collectAsState()
    val saved = remember(version, word) { app.store.cards(base(tag)).any { it.word == key } }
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
                if (readFromHere != null) OutlinedButton({ readFromHere(); onClose() }) { Text("Read from here") }
            }
            if (key != null) Button({
                if (saved) app.store.removeCard(tag, key) else {
                    // The meaning from the story notes knows the context; otherwise use the translation.
                    val meaning = TextProcessing.gloss(notes, word, locale) ?: translation?.getOrNull().orEmpty()
                    app.store.saveCard(tag, key, meaning, sentence.ifEmpty { app.store.example(tag, key) })
                }
            }) { Text(if (saved) "Saved · tap to remove" else "Save for review") }
            Text("Translated by Google", style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

