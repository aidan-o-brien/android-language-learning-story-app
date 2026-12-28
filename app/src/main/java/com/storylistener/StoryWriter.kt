package com.storylistener

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.core.http.StreamResponse
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.helpers.BetaMessageAccumulator
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaRawMessageStreamEvent
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.Duration
import java.util.Locale

/** The models offered, with US dollars per million tokens. */
enum class StoryModel(val id: String, val label: String, val input: Double, val output: Double, val guide: String) {
    OPUS("claude-opus-5-6", "Opus 5.6", 4.0, 20.0, "Best writing. Roughly 5¢ a story."),
    SONNET("claude-sonnet-5-6", "Sonnet 5.6", 2.0, 10.0, "Very good. Roughly 3¢ a story."),
    HAIKU("claude-haiku-5-5", "Haiku 5.5", 0.1, 0.5, "Simplest and fastest. Well under 1¢ a story."),
}

data class StoryRequest(
    /** Such as "fr-FR". */
    val tag: String,
    /** The language's English name. */
    val language: String,
    val level: String,
    val topic: String,
    val chapters: Int,
    val reuse: List<String>,
)

data class WrittenStory(val title: String, val content: StoryContent, val cost: Double)

/** Asks Claude for a story, using the user's own API key. Blocking: call off the main thread. */
class StoryWriter(private val baseUrl: String? = null) {
    /** [onStarted] is given something that stops the request when closed. */
    fun write(key: String, model: StoryModel, request: StoryRequest, onStarted: (AutoCloseable) -> Unit = {}): WrittenStory {
        val client = AnthropicOkHttpClient.builder()
            .apiKey(key)
            .timeout(Duration.ofMinutes(10))
            .apply { if (baseUrl != null) baseUrl(baseUrl) }
            .build()
        return try {
            try {
                attempt(client, model, request, onStarted)
            } catch (e: BadOutput) {
                attempt(client, model, request, onStarted) // asking again usually works
            }
        } catch (e: UnauthorizedException) {
            throw IOException("Claude didn't accept the API key. Check it and try again.")
        } catch (e: PermissionDeniedException) {
            throw IOException("This API key isn't allowed to use ${model.label}.")
        } catch (e: RateLimitException) {
            throw IOException("Too many requests for now. Wait a minute and try again.")
        } catch (e: AnthropicServiceException) {
            val type = e.type().map { it.toString() }.orElse("")
            if (type == "overloaded_error" || e.statusCode() == 529) {
                throw IOException("Claude is busy just now. Try again in a minute.")
            }
            // The server's own message explains things such as running out of credit.
            throw IOException("Claude couldn't write the story: ${reason(e)}")
        } catch (e: AnthropicIoException) {
            throw IOException("Couldn't reach Claude. Check your internet connection.")
        } finally {
            client.close()
        }
    }

    private fun reason(e: AnthropicServiceException): String {
        val body = runCatching { e.body().convert(Map::class.java) }.getOrNull()
        val error = body?.get("error") as? Map<*, *>
        return error?.get("message") as? String ?: e.message.orEmpty()
    }

    private class BadOutput : IOException("Claude's reply couldn't be read. Try again.")

    private fun attempt(
        client: AnthropicClient, model: StoryModel, request: StoryRequest, onStarted: (AutoCloseable) -> Unit,
    ): WrittenStory {
        val params = MessageCreateParams.builder()
            .model(model.id)
            .maxTokens(64000L)
            .system(SYSTEM)
            .addUserMessage(Learning.storyRequest(request))
            .outputConfig(
                BetaOutputConfig.builder()
                    .effort(BetaOutputConfig.Effort.MEDIUM)
                    .format(BetaJsonOutputFormat.builder().schema(schema()).build())
                    .build()
            )
            .apply {
                // If a safety check wrongly declines, let another model answer. Haiku has no such option.
                if (model != StoryModel.HAIKU) {
                    fallbacksDefault()
                    addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                }
            }
            .build()

        val accumulator = BetaMessageAccumulator.create()
        client.beta().messages().createStreaming(params).use { stream: StreamResponse<BetaRawMessageStreamEvent> ->
            onStarted(stream)
            stream.stream().forEach { accumulator.accumulate(it) }
        }
        val message = runCatching { accumulator.message() }.getOrElse {
            throw IOException("The connection stopped before the story was finished. Try again.")
        }
        val stop = message.stopReason().orElse(null)
        if (stop == BetaStopReason.REFUSAL) throw IOException("Claude declined to write that. Try another topic.")
        if (stop == BetaStopReason.MAX_TOKENS) throw IOException("The story was too long. Try a shorter one.")
        if (stop != BetaStopReason.END_TURN) throw BadOutput()
        val json = message.content().mapNotNull { it.text().orElse(null)?.text() }.lastOrNull() ?: throw BadOutput()
        val cost = (message.usage().inputTokens() * model.input + message.usage().outputTokens() * model.output) / 1e6
        return runCatching { parse(json, request, cost) }.getOrElse { throw BadOutput() }
    }

    private fun parse(json: String, request: StoryRequest, cost: Double): WrittenStory {
        val story = JSONObject(json)
        val title = story.getString("title").trim()
        val chapters = story.getJSONArray("chapters").objects().map { chapter ->
            chapter.getString("title").trim() to chapter.getJSONArray("paragraphs").strings()
        }
        val notes = buildString {
            appendLine("Level: ${story.getString("level")}")
            appendLine("Grammar: ${story.getString("grammar")}")
            append("Vocabulary: ${story.getString("vocabulary")}")
            story.getJSONArray("key_words").objects().forEach {
                append("\n• ${it.getString("word")}: ${it.getString("meaning")}")
            }
        }
        val sentences = TextProcessing.fromChapters(title, chapters, Locale.forLanguageTag(request.tag))
        require(sentences.size > 1)
        return WrittenStory(title, StoryContent(sentences, notes), cost)
    }

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

    private fun JSONArray.strings() = (0 until length()).map { getString(it) }

    /** The shape the reply must take. */
    private fun schema(): BetaJsonOutputFormat.Schema {
        val string = mapOf("type" to "string")
        fun list(items: Any) = mapOf("type" to "array", "items" to items)
        fun obj(vararg fields: Pair<String, Any>) = mapOf(
            "type" to "object",
            "properties" to mapOf(*fields),
            "required" to fields.map { it.first },
            "additionalProperties" to false,
        )
        val root = obj(
            "title" to string,
            "chapters" to list(obj("title" to string, "paragraphs" to list(string))),
            "level" to mapOf("type" to "string", "enum" to listOf("A1", "A2", "B1", "B2", "C1", "C2")),
            "grammar" to string,
            "vocabulary" to string,
            "key_words" to list(obj("word" to string, "meaning" to string)),
        )
        return BetaJsonOutputFormat.Schema.builder()
            .apply { root.forEach { (name, value) -> putAdditionalProperty(name, JsonValue.from(value)) } }
            .build()
    }

    private companion object {
        const val SYSTEM = "You write graded stories that language learners listen to. Keep strictly to the " +
            "requested CEFR level in vocabulary and grammar, and make the story worth hearing to the end. The text " +
            "is read aloud by a text-to-speech voice, so write natural sentences and avoid abbreviations, symbols " +
            "and anything else a voice would stumble over."
    }
}
