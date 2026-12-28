package com.storylistener

import android.content.Context
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.speech.tts.Voice
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors

data class PlayerState(
    val story: Story? = null,
    val sentences: List<Sentence> = emptyList(),
    val index: Int = 0,
    val playing: Boolean = false,
    /** Characters of the current sentence being spoken, if the voice reports them. */
    val spoken: IntRange? = null,
    val rate: Float = 1f,
    val error: String? = null,
    /** Practice options: pause after each sentence to repeat it, and hear each one again slowly. */
    val repeatPause: Boolean = false,
    val slowReplay: Boolean = false,
    /** Stop after this many minutes; 0 for no timer. */
    val sleepMinutes: Int = 0,
    /** Quiet while the listener repeats the sentence. */
    val yourTurn: Boolean = false,
)

/** Reads a story one sentence at a time. All methods must be called on the main thread. */
class Player(private val context: Context, private val store: Store) {
    private val _state = MutableStateFlow(PlayerState())
    val state = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val audio = context.getSystemService(AudioManager::class.java)
    private var ready = false
    private val secrets = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)
    private val cloud = CloudTts()
    private val network = Executors.newFixedThreadPool(2)
    /** Plays the AI voice's audio. */
    private var media: MediaPlayer? = null
    /** Counts previews and single words, so a slow one doesn't play after something newer. */
    private var sample = 0
    private var playWhenReady = false
    private var sayWhenReady: (() -> Unit)? = null
    /** When the sentence being spoken started, to time listening. 0 if nothing is. */
    private var startedAt = 0L
    /** True for the slow second reading of a sentence. */
    private var replaying = false
    /** Where to carry on if paused after a sentence was counted but before the next one began. */
    private var resumeAt: Int? = null
    private var sleepAt = 0L
    /** Identifies the latest utterance, so callbacks from cancelled ones are ignored. */
    private var generation = 0

    private val tts: TextToSpeech = TextToSpeech(context) { status ->
        main.post {
            ready = status == TextToSpeech.SUCCESS
            if (!ready) fail("Text-to-speech isn't available on this phone.")
            else if (playWhenReady) speak()
            else sayWhenReady?.invoke()
            sayWhenReady = null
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
        _state.value = PlayerState(
            rate = prefs.getFloat("rate", 1f),
            repeatPause = prefs.getBoolean("repeat_pause", false),
            slowReplay = prefs.getBoolean("slow_replay", false),
        )
        tts.setAudioAttributes(attributes)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = onMain(id) { startedAt = SystemClock.elapsedRealtime() }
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
        forgetSentence()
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
        forgetSentence()
        val s = _state.value
        _state.value = PlayerState(rate = s.rate, repeatPause = s.repeatPause, slowReplay = s.slowReplay)
    }

    fun toggle() = if (_state.value.playing) pause() else play()

    fun play() {
        if (_state.value.sentences.isEmpty()) return
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        // A timer that ran out while paused shouldn't stop this new session.
        if (sleepAt != 0L && SystemClock.elapsedRealtime() >= sleepAt) setSleep(0)
        _state.value = _state.value.copy(playing = true, error = null)
        ContextCompat.startForegroundService(context, Intent(context, PlaybackService::class.java))
        speak()
    }

    fun pause() {
        playWhenReady = false
        if (!_state.value.playing) return
        generation++
        stopAudio()
        audio.abandonAudioFocusRequest(focus)
        val index = resumeAt ?: _state.value.index
        forgetSentence()
        _state.value = _state.value.copy(index = index, playing = false, spoken = null, yourTurn = false)
    }

    fun seek(index: Int) {
        val s = _state.value
        val story = s.story ?: return
        if (index !in s.sentences.indices) return
        generation++
        stopAudio()
        forgetSentence()
        store.setPosition(story.id, index)
        _state.value = s.copy(index = index, spoken = null, yourTurn = false)
        if (s.playing) speak()
    }

    fun setRepeatPause(on: Boolean) {
        prefs.edit().putBoolean("repeat_pause", on).apply()
        _state.value = _state.value.copy(repeatPause = on)
    }

    fun setSlowReplay(on: Boolean) {
        prefs.edit().putBoolean("slow_replay", on).apply()
        _state.value = _state.value.copy(slowReplay = on)
    }

    fun setSleep(minutes: Int) {
        sleepAt = if (minutes == 0) 0 else SystemClock.elapsedRealtime() + minutes * 60_000L
        _state.value = _state.value.copy(sleepMinutes = minutes)
    }

    private fun forgetSentence() {
        startedAt = 0
        replaying = false
        resumeAt = null
    }

    private val speed get() = _state.value.rate * if (replaying) 0.75f else 1f

    fun setRate(rate: Float) {
        prefs.edit().putFloat("rate", rate).apply()
        _state.value = _state.value.copy(rate = rate)
        if (_state.value.playing) speak()
    }

    var cloudKey: String
        get() = secrets.getString("cloud_key", "")!!
        set(value) = secrets.edit().putString("cloud_key", value.trim()).apply()

    /** "" for automatic, "phone:<name>" or "cloud:<name>". Chosen per language. */
    fun voiceChoice(tag: String): String = prefs.getString("voice_${TextProcessing.baseLanguage(tag)}", "")!!

    fun setVoiceChoice(tag: String, choice: String) {
        prefs.edit().putString("voice_${TextProcessing.baseLanguage(tag)}", choice).apply()
    }

    /** Installed phone voices for the language, best first. Empty until the speech engine has started. */
    fun phoneVoices(tag: String): List<Voice> {
        if (!ready) return emptyList()
        val wanted = Locale.forLanguageTag(tag)
        return runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet())
            .filter {
                it.locale.language == wanted.language &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
            }
            .sortedWith(
                compareByDescending<Voice> { it.locale.country == wanted.country }
                    .thenByDescending { it.quality }
                    .thenBy { it.isNetworkConnectionRequired }
                    .thenBy { it.name }
            )
    }

    fun cloudVoices(tag: String, onResult: (Result<List<CloudVoice>>) -> Unit) {
        val key = cloudKey
        network.execute {
            val result = runCatching { cloud.voices(key, tag) }
            main.post { onResult(result) }
        }
    }

    /** Says a word or a voice sample. Pauses the story first. */
    fun say(text: String, tag: String) {
        pause()
        stopAudio()
        _state.value = _state.value.copy(error = null)
        val number = ++sample
        val choice = voiceChoice(tag)
        if (usesCloud(choice)) {
            val key = cloudKey
            network.execute {
                val file = runCatching { audioFile(key, choice.removePrefix("cloud:"), text) }
                main.post {
                    if (number != sample || _state.value.playing) return@post
                    file.mapCatching { playFile(it) {} }
                        .onFailure { _state.value = _state.value.copy(error = "AI voice: ${it.message}") }
                }
            }
        } else if (!ready) {
            sayWhenReady = { say(text, tag) }
        } else if (usePhoneVoice(tag, choice)) {
            tts.setSpeechRate(_state.value.rate)
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "sample")
        } else {
            val language = Locale.forLanguageTag(tag).displayName
            _state.value = _state.value.copy(error = "No $language voice installed.")
        }
    }

    private fun usesCloud(choice: String) = choice.startsWith("cloud:") && cloudKey.isNotEmpty()

    private fun usePhoneVoice(tag: String, choice: String): Boolean {
        if (tts.setLanguage(Locale.forLanguageTag(tag)) < TextToSpeech.LANG_AVAILABLE) return false
        val voices = phoneVoices(tag)
        val chosen = voices.firstOrNull { "phone:${it.name}" == choice }
            // Automatic: move off the engine's default only for a clearly better offline voice.
            ?: tts.voice?.let { current ->
                voices.firstOrNull {
                    !it.isNetworkConnectionRequired && it.locale == current.locale && it.quality > current.quality
                }
            }
        if (chosen != null) tts.voice = chosen
        return true
    }

    private fun speak() {
        val s = _state.value
        val story = s.story ?: return
        val choice = voiceChoice(story.lang)
        if (usesCloud(choice)) {
            speakWithCloud(s, choice.removePrefix("cloud:"))
            return
        }
        if (!ready) {
            playWhenReady = true
            return
        }
        playWhenReady = false
        stopAudio()
        if (!usePhoneVoice(story.lang, choice)) {
            val language = Locale.forLanguageTag(story.lang).displayName
            fail("No $language voice installed. Add one in your phone's text-to-speech settings.")
            return
        }
        tts.setSpeechRate(speed)
        _state.value = s.copy(spoken = null, yourTurn = false)
        tts.speak(s.sentences[s.index].text, TextToSpeech.QUEUE_FLUSH, null, "${++generation}")
    }

    private fun speakWithCloud(s: PlayerState, voice: String) {
        stopAudio()
        _state.value = s.copy(spoken = null, yourTurn = false)
        val id = "${++generation}"
        val key = cloudKey
        val text = s.sentences[s.index].text
        val next = s.sentences.getOrNull(s.index + 1)?.text
        network.execute {
            val file = runCatching { audioFile(key, voice, text) }
            onMain(id) {
                file.mapCatching {
                    playFile(it) { onMain(id) { finishedSentence() } }
                    startedAt = SystemClock.elapsedRealtime()
                }
                    .onFailure { fail("AI voice: ${it.message}") }
            }
        }
        // Fetch the next sentence early to avoid a gap. Any error shows when it is played.
        if (next != null) network.execute { runCatching { audioFile(key, voice, next) } }
    }

    /** Audio is kept, so replaying a sentence doesn't use up the monthly allowance. */
    private fun audioFile(key: String, voice: String, text: String): File {
        val name = MessageDigest.getInstance("SHA-256").digest("$voice\n$text".toByteArray())
            .joinToString("") { "%02x".format(it) }
        val folder = File(context.cacheDir, "speech").apply { mkdirs() }
        val file = File(folder, "$name.mp3")
        if (!file.exists()) {
            val speech = cloud.synthesize(key, voice, text)
            val partial = File.createTempFile("part", null, folder)
            partial.writeBytes(speech)
            partial.renameTo(file)
        }
        return file
    }

    private fun playFile(file: File, onDone: () -> Unit) {
        stopAudio()
        media = MediaPlayer().apply {
            setAudioAttributes(attributes)
            setDataSource(file.path)
            prepare()
            playbackParams = playbackParams.setSpeed(speed)
            setOnCompletionListener { onDone() }
            start()
        }
    }

    private fun stopAudio() {
        tts.stop()
        media?.release()
        media = null
    }

    private fun finishedSentence() {
        val s = _state.value
        val story = s.story ?: return
        val spent = if (startedAt == 0L) 0L else SystemClock.elapsedRealtime() - startedAt
        startedAt = 0
        val again = s.slowReplay && !replaying
        if (again) {
            store.recordListening(story.lang, spent)
        } else {
            val locale = Locale.forLanguageTag(story.lang)
            store.recordHeard(
                story.id, s.index, s.sentences.size, story.lang,
                TextProcessing.words(s.sentences[s.index].text, locale), spent
            )
            resumeAt = if (s.index == s.sentences.lastIndex) 0 else s.index + 1
        }
        val slept = sleepAt != 0L && SystemClock.elapsedRealtime() >= sleepAt
        if (slept && !again) {
            setSleep(0)
            pause()
            return
        }
        // The slow replay follows straight on; the pause to repeat comes after the last reading.
        if (again || !s.repeatPause) {
            carryOn(again)
        } else {
            _state.value = _state.value.copy(yourTurn = true, spoken = null)
            val id = "${++generation}"
            main.postDelayed({ onMain(id) { carryOn(false) } }, Learning.repeatPause(spent))
        }
    }

    private fun carryOn(again: Boolean) {
        val s = _state.value
        replaying = again
        if (!again) {
            if (s.index == s.sentences.lastIndex) {
                pause()
                return
            }
            resumeAt = null
            _state.value = s.copy(index = s.index + 1, spoken = null)
        }
        speak()
    }

    private fun fail(message: String) {
        pause()
        _state.value = _state.value.copy(error = message)
    }

    private fun onMain(id: String, block: () -> Unit) {
        main.post { if (id == "$generation" && _state.value.playing) block() }
    }
}
