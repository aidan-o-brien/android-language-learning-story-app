package com.storylistener

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

private fun minutes(millis: Long) = (millis / 60_000).toInt()

private fun streakOf(days: List<Day>) =
    Learning.streak(days.filter { it.millis > 0 || it.reviews > 0 }.map { it.day }.toSet(), Learning.today())

private fun goalOf(context: Context) =
    context.getSharedPreferences("settings", Context.MODE_PRIVATE).getInt("goal", 10)

/** The streak, today's goal and what to do next, at the top of the story list. */
@Composable
fun TodayCard(app: App, due: Int, onReview: () -> Unit, onNewStory: () -> Unit, onOpenStory: (Long) -> Unit) {
    val writing by app.writer.state.collectAsState()
    val context = LocalContext.current
    val version by app.store.version.collectAsState()
    val days = remember(version) { app.store.days() }
    val goal = goalOf(context)
    val today = minutes(days.firstOrNull { it.day == Learning.today() }?.millis ?: 0)
    ElevatedCard(Modifier.fillMaxWidth().padding(16.dp, 8.dp)) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.LocalFireDepartment, null, tint = MaterialTheme.colorScheme.primary)
                Text("${streakOf(days)}-day streak · $today of $goal minutes today")
            }
            LinearProgressIndicator(progress = { (today.toFloat() / goal).coerceAtMost(1f) }, Modifier.fillMaxWidth())
            if (due > 0) Button(onReview, Modifier.fillMaxWidth()) { Text(if (due == 1) "Review 1 word" else "Review $due words") }
            when (val now = writing) {
                Writing.Running -> OutlinedButton(onNewStory, Modifier.fillMaxWidth()) { Text("Writing your story…") }
                is Writing.Done -> {
                    Text(
                        "\"${now.title}\" is ready. It cost about ${"%.1f".format(now.cost * 100)}¢.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button({ app.writer.clear(); onOpenStory(now.storyId) }, Modifier.fillMaxWidth()) { Text("Listen") }
                    OutlinedButton(onNewStory, Modifier.fillMaxWidth()) { Text("Make another story") }
                }
                else -> {
                    if (now is Writing.Failed) Text(now.message, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onNewStory, Modifier.fillMaxWidth()) { Text("Make my next story") }
                }
            }
        }
    }
}

@Composable
fun ProgressScreen(app: App, mode: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by app.store.version.collectAsState()
    val days = remember(version) { app.store.days() }
    val mine = remember(version, mode) { app.store.days(mode) }
    val words = remember(version, mode) { app.store.words().filter { it.lang == mode } }
    val cards = remember(version, mode) { app.store.cards(mode) }
    val finished = remember(version, mode) { app.store.stories().filter { base(it.lang) == mode }.sumOf { it.completions } }
    var goal by remember { mutableStateOf(goalOf(context)) }
    var message by remember { mutableStateOf<String?>(null) }
    var restoring by remember { mutableStateOf<android.net.Uri?>(null) }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            message = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(app.store.export().toByteArray()) }
                }.fold({ "Backup saved." }, { "Couldn't save the backup: ${it.message}" })
            }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { restoring = it }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Text("${streakOf(days)}-day streak", style = MaterialTheme.typography.headlineMedium)

        Text("Daily goal", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 10, 20, 30).forEach {
                FilterChip(goal == it, {
                    goal = it
                    context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putInt("goal", it).apply()
                }, { Text("$it min") })
            }
        }

        Text("Minutes listened, last 7 days", style = MaterialTheme.typography.titleMedium)
        val week = (6 downTo 0).map { Learning.today() - it }
        val byDay = days.associateBy { it.day }
        val most = maxOf(goal, week.maxOf { minutes(byDay[it]?.millis ?: 0) })
        Row(Modifier.fillMaxWidth().height(140.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
            week.forEach { day ->
                val value = minutes(byDay[day]?.millis ?: 0)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$value", style = MaterialTheme.typography.labelSmall)
                    Box(
                        Modifier.fillMaxWidth().height((2 + 90 * value / most).dp)
                            .background(
                                if (value >= goal) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.primaryContainer
                            )
                    )
                    Text(LocalDate.ofEpochDay(day).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.ENGLISH))
                }
            }
        }

        HorizontalDivider()
        Text("In ${languageName(mode)}", style = MaterialTheme.typography.titleMedium)
        Text("${minutes(mine.sumOf { it.millis })} minutes listened")
        Text("${words.sumOf { it.count }} words heard, ${words.size} different")
        Text("${cards.size} words saved, ${cards.count { it.box >= Learning.LEARNED_BOX }} learned")
        Text("$finished stories finished")

        HorizontalDivider()
        Text("Backup", style = MaterialTheme.typography.titleMedium)
        Text("Saves your stories, progress, word counts and review deck to a file. Your API key is left out.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ save.launch("story-listener-backup-${LocalDate.now()}.json") }) { Text("Save backup") }
            OutlinedButton({ open.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) {
                Text("Restore")
            }
        }
        message?.let { Text(it) }
    }

    restoring?.let { uri ->
        AlertDialog(
            onDismissRequest = { restoring = null },
            title = { Text("Restore this backup?") },
            text = { Text("It replaces everything now in the app.") },
            confirmButton = {
                TextButton({
                    restoring = null
                    app.player.close()
                    message = runCatching {
                        val text = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                        app.store.restore(text)
                    }.fold({ "Backup restored." }, { "Couldn't restore: ${it.message}" })
                }) { Text("Restore") }
            },
            dismissButton = { TextButton({ restoring = null }) { Text("Cancel") } },
        )
    }
}
