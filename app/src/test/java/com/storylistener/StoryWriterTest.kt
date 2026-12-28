package com.storylistener

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.DataInputStream
import java.net.ServerSocket
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A stand-in for Claude, built from the API's documented streaming events. */
private class FakeClaude : AutoCloseable {
    class Request(val path: String, val headers: Map<String, String>, val body: JSONObject)

    val requests = CopyOnWriteArrayList<Request>()
    var status = 200
    var error = ""
    /** One (reply text, stop reason) per request; the last repeats. */
    var replies = listOf(STORY to "end_turn")
    /** When set, the reply pauses half way until released. */
    var gate: CountDownLatch? = null
    /** When set, the connection closes before the reply is finished. */
    var cutShort = false

    private val server = ServerSocket(0)
    val url = "http://127.0.0.1:${server.localPort}"

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                val socket = server.accept()
                thread(isDaemon = true) { runCatching { socket.use { answer(it) } } }
            }
        }
    }

    private fun answer(socket: java.net.Socket) {
        val input = socket.getInputStream()
        fun line() = buildString {
            while (true) {
                val c = input.read()
                if (c < 0 || c == '\n'.code) break
                if (c != '\r'.code) append(c.toChar())
            }
        }
        val path = line().split(' ')[1]
        val headers = generateSequence { line().ifEmpty { null } }
            .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0)
        DataInputStream(input).readFully(body)
        val n = requests.size
        requests.add(Request(path, headers, JSONObject(String(body))))
        val out = socket.getOutputStream()
        fun send(text: String) {
            out.write(text.toByteArray())
            out.flush()
        }
        if (status != 200) {
            val bytes = """{"type":"error","error":{"type":"$error","message":"Explained by the server"}}"""
            send("HTTP/1.1 $status X\r\nContent-Type: application/json\r\nContent-Length: ${bytes.length}\r\n" +
                "x-should-retry: false\r\nConnection: close\r\n\r\n$bytes")
            return
        }
        send("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n")
        fun event(type: String, data: JSONObject) = send("event: $type\ndata: ${data.put("type", type)}\n\n")
        val (text, stop) = replies[minOf(n, replies.lastIndex)]
        event("message_start", JSONObject().put("message", JSONObject(
            """{"id":"msg_1","type":"message","role":"assistant","model":"m","content":[],
               "stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":1000,"output_tokens":1}}"""
        )))
        event("content_block_start", JSONObject("""{"index":0,"content_block":{"type":"text","text":""}}"""))
        fun delta(part: String) = event("content_block_delta",
            JSONObject().put("index", 0).put("delta", JSONObject().put("type", "text_delta").put("text", part)))
        val half = text.length / 2
        delta(text.take(half))
        gate?.await(10, TimeUnit.SECONDS)
        if (cutShort) return
        delta(text.drop(half))
        event("content_block_stop", JSONObject("""{"index":0}"""))
        event("message_delta", JSONObject(
            """{"delta":{"stop_reason":"$stop","stop_sequence":null},"usage":{"output_tokens":2000}}"""
        ))
        event("message_stop", JSONObject())
    }

    override fun close() = server.close()

    companion object {
        val STORY: String = JSONObject()
            .put("title", "Le chat perdu")
            .put("chapters", JSONArray()
                .put(JSONObject().put("title", "La nuit").put("paragraphs",
                    JSONArray().put("Le chat part. Il fait noir.").put("« Où es-tu ? » dit Lina.")))
                .put(JSONObject().put("title", "Le matin").put("paragraphs", JSONArray().put("Le chat revient."))))
            .put("level", "A2")
            .put("grammar", "Mostly the present tense.")
            .put("vocabulary", "Everyday words about home.")
            .put("key_words", JSONArray().put(JSONObject().put("word", "le chat").put("meaning", "cat")))
            .toString()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class StoryWriterTest {
    private val app = ApplicationProvider.getApplicationContext<App>()
    private val claude = FakeClaude()
    private val request = StoryRequest("fr-FR", "French", "A2", "a lost cat", 2, listOf("revient"))

    @After fun stop() = claude.close()

    private fun write(model: StoryModel = StoryModel.OPUS) = StoryWriter(claude.url).write("key", model, request)

    private fun failure() = runCatching { write() }.exceptionOrNull()!!.message!!

    @Test fun asksForAStoryAndReadsItBack() {
        val story = write()
        assertEquals("Le chat perdu", story.title)
        val sentences = story.content.sentences
        assertEquals(
            listOf("Le chat perdu", "La nuit", "Le chat part.", "Il fait noir.", "« Où es-tu ? » dit Lina.",
                "Le matin", "Le chat revient."),
            sentences.map { it.text },
        )
        assertEquals(listOf("La nuit" to 0, "Le matin" to 5),
            TextProcessing.chapters(sentences).map { it.title to it.start })
        assertEquals("A2", TextProcessing.level(story.content.notes))
        assertEquals("cat", TextProcessing.gloss(story.content.notes, "chat", Locale.forLanguageTag("fr")))
        assertEquals((1000 * 4 + 2000 * 20) / 1e6, story.cost, 1e-9)

        val sent = claude.requests.single()
        assertTrue(sent.path.startsWith("/v1/messages"))
        assertEquals("Bearer key", sent.headers["authorization"])
        assertTrue("server-side-fallback-2026-07-01" in sent.headers.getValue("anthropic-beta"))
        assertEquals("default", sent.body.getString("fallbacks"))
        assertEquals("claude-opus-5-6", sent.body.getString("model"))
        assertTrue(sent.body.getBoolean("stream"))
        val output = sent.body.getJSONObject("output_config")
        assertEquals("medium", output.getString("effort"))
        assertEquals("json_schema", output.getJSONObject("format").getString("type"))
        assertEquals("object", output.getJSONObject("format").getJSONObject("schema").getString("type"))
        val asked = sent.body.getJSONArray("messages").getJSONObject(0).get("content").toString()
        assertTrue("French at A2 level, about a lost cat, in 2 chapters" in asked)
        assertTrue("revient" in asked)
    }

    @Test fun haikuIsSentWithoutAFallback() {
        write(StoryModel.HAIKU)
        val sent = claude.requests.single()
        assertEquals("claude-haiku-5-5", sent.body.getString("model"))
        assertTrue(!sent.body.has("fallbacks"))
    }

    @Test fun aBrokenReplyIsAskedForAgain() {
        claude.replies = listOf("{\"title\":" to "schema_enforcement_failed", FakeClaude.STORY to "end_turn")
        assertEquals("Le chat perdu", write().title)
        assertEquals(2, claude.requests.size)
    }

    @Test fun failuresAreExplained() {
        claude.replies = listOf("" to "refusal")
        assertTrue("declined" in failure())
        claude.replies = listOf("{\"title\":" to "max_tokens")
        assertTrue("too long" in failure())
        claude.replies = listOf("not json" to "end_turn")
        assertTrue("couldn't be read" in failure())
        claude.cutShort = true
        assertTrue(failure(), "stopped before" in failure())
        claude.status = 401
        claude.error = "authentication_error"
        assertTrue("API key" in failure())
        claude.status = 400
        claude.error = "invalid_request_error"
        assertEquals("Claude couldn't write the story: Explained by the server", failure())
        claude.status = 529
        claude.error = "overloaded_error"
        assertTrue(failure(), "busy" in failure())
    }

    private fun waitFor(writer: Writer): Writing {
        repeat(1000) {
            val state = writer.state.value
            if (state != Writing.Running) return state
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        error("The story was never finished")
    }

    @Test fun theFinishedStoryGoesIntoTheLibrary() {
        val writer = Writer(app, app.store, StoryWriter(claude.url))
        writer.start(request)
        assertEquals(Writing.Idle, writer.state.value) // no key yet
        writer.key = " key \n"
        writer.start(request)
        val done = waitFor(writer) as Writing.Done
        val story = app.store.story(done.storyId)!!
        assertEquals("Le chat perdu" to "fr-FR", story.title to story.lang)
        assertEquals(7, app.store.sentences(done.storyId).size)
        assertEquals("Bearer key", claude.requests.single().headers["authorization"])
        writer.clear()
        assertEquals(Writing.Idle, writer.state.value)
    }

    @Test fun aCancelledStoryIsNotAdded() {
        val gate = CountDownLatch(1)
        claude.gate = gate
        val writer = Writer(app, app.store, StoryWriter(claude.url))
        writer.key = "key"
        writer.start(request)
        while (claude.requests.isEmpty()) Thread.sleep(10)
        writer.cancel()
        gate.countDown()
        Thread.sleep(500)
        assertEquals(Writing.Idle, writer.state.value)
        assertTrue(app.store.stories().isEmpty())
        assertNull(app.store.words().firstOrNull())
    }
}
