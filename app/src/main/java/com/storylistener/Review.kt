package com.storylistener

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale

/** Flashcards for saved words, shown in the sentence they came from. */
@Composable
fun ReviewScreen(app: App, mode: String) {
    val version by app.store.version.collectAsState()
    val cards = remember(version, mode) { app.store.cards(mode) }
    val due = cards.filter { it.due <= Learning.today() }
    val card = due.firstOrNull()

    if (card == null) {
        Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
            Text(
                if (cards.isEmpty()) "Tap any word in a story and choose \"Save for review\". It will turn up here."
                else "All done for today. ${cards.size} words in your deck; come back tomorrow.",
                textAlign = TextAlign.Center,
            )
        }
        return
    }

    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var listenFirst by remember { mutableStateOf(prefs.getBoolean("listen_first", false)) }
    // Counts answers, so a card that comes straight back is face down again.
    var turn by remember { mutableStateOf(0) }
    var shown by remember(card.word, turn) { mutableStateOf(false) }
    val tag = LANGUAGES.first { base(it) == mode }
    val spoken = card.sentence.ifEmpty { card.word }
    val state by app.player.state.collectAsState()
    LaunchedEffect(card.word, turn, listenFirst) { if (listenFirst) app.player.say(spoken, tag) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("${due.size} to review")
            FilterChip(listenFirst, {
                listenFirst = !listenFirst
                prefs.edit().putBoolean("listen_first", listenFirst).apply()
            }, { Text("Listen first") })
        }
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                if (listenFirst && !shown) {
                    Text("Listen. What does it mean?")
                } else {
                    val locale = Locale.forLanguageTag(tag)
                    Text(
                        buildAnnotatedString {
                            append(spoken)
                            TextProcessing.wordRanges(spoken, locale).filter { it.second == card.word }.forEach {
                                addStyle(SpanStyle(fontWeight = FontWeight.Bold), it.first.first, it.first.last + 1)
                            }
                        },
                        style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
                    )
                }
                IconButton({ app.player.say(spoken, tag) }) { Icon(Icons.AutoMirrored.Filled.VolumeUp, "Hear it") }
                if (shown) {
                    HorizontalDivider()
                    Text(card.word, style = MaterialTheme.typography.headlineMedium)
                    if (card.meaning.isEmpty()) Translation(card.word, tag)
                    else Text(card.meaning, style = MaterialTheme.typography.titleLarge)
                    if (card.sentence.isNotEmpty()) Translation(card.sentence, tag)
                }
            }
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!shown) {
            Button({ shown = true }, Modifier.fillMaxWidth()) { Text("Show answer") }
        } else {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ app.store.review(card, false); turn++ }, Modifier.weight(1f)) { Text("Forgot") }
                Button({ app.store.review(card, true); turn++ }, Modifier.weight(1f)) { Text("Got it") }
            }
        }
        TextButton({ app.store.removeCard(tag, card.word) }) { Text("Remove this card") }
    }
}
