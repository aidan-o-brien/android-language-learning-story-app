package com.storylistener

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

/** What the story writer is doing. */
sealed interface Writing {
    data object Idle : Writing
    data object Running : Writing
    data class Done(val storyId: Long, val title: String, val tag: String, val cost: Double) : Writing
    data class Failed(val message: String) : Writing
}

/** Writes one story at a time in the background and adds it to the library. */
class Writer(
    private val context: Context,
    private val store: Store,
    private val claude: StoryWriter = StoryWriter(),
) {
    private val secrets = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val background = Executors.newCachedThreadPool()
    private val lock = Any()
    private var job = 0
    private var stream: AutoCloseable? = null

    private val _state = MutableStateFlow<Writing>(Writing.Idle)
    val state = _state.asStateFlow()

    var key: String
        get() = secrets.getString("claude_key", "")!!
        set(value) = secrets.edit().putString("claude_key", value.trim()).apply()

    var model: StoryModel
        get() = StoryModel.entries.firstOrNull { it.name == prefs.getString("story_model", null) } ?: StoryModel.OPUS
        set(value) = prefs.edit().putString("story_model", value.name).apply()

    fun start(request: StoryRequest) {
        val id: Int
        synchronized(lock) {
            if (_state.value == Writing.Running || key.isEmpty()) return
            id = ++job
            _state.value = Writing.Running
        }
        val apiKey = key
        val chosen = model
        // Keeps the app alive if you switch away or lock the phone while it writes.
        ContextCompat.startForegroundService(context, Intent(context, WritingService::class.java))
        background.execute {
            val result = runCatching {
                claude.write(apiKey, chosen, request) { open ->
                    synchronized(lock) { if (id == job) stream = open else open.close() }
                }
            }
            synchronized(lock) {
                if (id != job) return@execute // cancelled
                stream = null
                _state.value = result.mapCatching {
                    val storyId = store.addStory(it.title, request.tag, it.content)
                    Writing.Done(storyId, it.title, request.tag, it.cost)
                }.getOrElse { Writing.Failed(it.message ?: "Couldn't write the story.") }
            }
        }
    }

    fun cancel() {
        val open: AutoCloseable?
        synchronized(lock) {
            job++
            open = stream
            stream = null
            _state.value = Writing.Idle
        }
        // Closing a network stream can block, so not on the main thread.
        if (open != null) background.execute { runCatching { open.close() } }
    }

    /** Forgets a finished or failed story once it has been seen. */
    fun clear() {
        synchronized(lock) { if (_state.value != Writing.Running) _state.value = Writing.Idle }
    }
}
