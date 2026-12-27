package com.storylistener

import android.content.Context
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class PlayerState(
    val story: Story? = null,
    val sentences: List<Sentence> = emptyList(),
    val index: Int = 0,
    val playing: Boolean = false,
    /** Characters of the current sentence being spoken, if the voice reports them. */
    val spoken: IntRange? = null,
    val rate: Float = 1f,
    val error: String? = null,
)

/** Reads a story one sentence at a time. All methods must be called on the main thread. */
class Player(private val context: Context, private val store: Store) {
    private val _state = MutableStateFlow(PlayerState())
    val state = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val audio = context.getSystemService(AudioManager::class.java)
    private var ready = false
    private var playWhenReady = false
    /** Identifies the latest utterance, so callbacks from cancelled ones are ignored. */
    private var generation = 0

    private val tts: TextToSpeech = TextToSpeech(context) { status ->
        main.post {
            ready = status == TextToSpeech.SUCCESS
            if (!ready) fail("Text-to-speech isn't available on this phone.")
            else if (playWhenReady) speak()
        }
    }

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes)
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener({ if (it < 0) pause() }, main)
        .build()

    init {
        _state.value = PlayerState(rate = prefs.getFloat("rate", 1f))
        tts.setAudioAttributes(attributes)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {}
            override fun onRangeStart(id: String, start: Int, end: Int, frame: Int) = onMain(id) {
                _state.value = _state.value.copy(spoken = start until end)
            }
            override fun onDone(id: String) = onMain(id) { finishedSentence() }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String) = onMain(id) { fail("The voice couldn't read this sentence.") }
        })
        // Pause when headphones are unplugged.
        ContextCompat.registerReceiver(context, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = pause()
        }, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun open(storyId: Long) {
        if (_state.value.story?.id == storyId) return
        pause()
        val story = store.story(storyId) ?: return
        val sentences = store.sentences(storyId)
        _state.value = _state.value.copy(
            story = story,
            sentences = sentences,
            index = story.position.coerceIn(0, (sentences.size - 1).coerceAtLeast(0)),
            spoken = null,
            error = null,
        )
    }

    fun close() {
        pause()
        _state.value = PlayerState(rate = _state.value.rate)
    }

    fun toggle() = if (_state.value.playing) pause() else play()

    fun play() {
        if (_state.value.sentences.isEmpty()) return
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        _state.value = _state.value.copy(playing = true, error = null)
        ContextCompat.startForegroundService(context, Intent(context, PlaybackService::class.java))
        speak()
    }

    fun pause() {
        playWhenReady = false
        if (!_state.value.playing) return
        generation++
        tts.stop()
        audio.abandonAudioFocusRequest(focus)
        _state.value = _state.value.copy(playing = false, spoken = null)
    }

    fun seek(index: Int) {
        val s = _state.value
        val story = s.story ?: return
        if (index !in s.sentences.indices) return
        generation++
        tts.stop()
        store.setPosition(story.id, index)
        _state.value = s.copy(index = index, spoken = null)
        if (s.playing) speak()
    }

    fun setRate(rate: Float) {
        prefs.edit().putFloat("rate", rate).apply()
        _state.value = _state.value.copy(rate = rate)
        if (_state.value.playing) speak()
    }

    private fun speak() {
        val s = _state.value
        val story = s.story ?: return
        if (!ready) {
            playWhenReady = true
            return
        }
        playWhenReady = false
        val locale = Locale.forLanguageTag(story.lang)
        if (tts.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) {
            fail("No ${locale.displayName} voice installed. Add one in your phone's text-to-speech settings.")
            return
        }
        tts.setSpeechRate(s.rate)
        _state.value = s.copy(spoken = null)
        tts.speak(s.sentences[s.index].text, TextToSpeech.QUEUE_FLUSH, null, "${++generation}")
    }

    private fun finishedSentence() {
        val s = _state.value
        val story = s.story ?: return
        val locale = Locale.forLanguageTag(story.lang)
        store.recordHeard(
            story.id, s.index, s.sentences.size, story.lang,
            TextProcessing.words(s.sentences[s.index].text, locale)
        )
        if (s.index == s.sentences.lastIndex) {
            pause()
            _state.value = _state.value.copy(index = 0)
        } else {
            _state.value = s.copy(index = s.index + 1, spoken = null)
            speak()
        }
    }

    private fun fail(message: String) {
        pause()
        _state.value = _state.value.copy(error = message)
    }

    private fun onMain(id: String, block: () -> Unit) {
        main.post { if (id == "$generation" && _state.value.playing) block() }
    }
}
