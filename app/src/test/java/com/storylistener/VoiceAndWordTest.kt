package com.storylistener

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.DataInputStream
import java.io.IOException
import java.net.ServerSocket
import java.util.Base64
import java.util.Locale
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class VoiceAndWordTest {
    private val fr = Locale.forLanguageTag("fr-FR")

    @Test fun findsTheTappedWordAndItsGloss() {
        val text = "Le chat dort."
        assertEquals("chat", TextProcessing.wordAt(text, 4, fr))
        assertNull(TextProcessing.wordAt(text, 2, fr))
        assertNull(TextProcessing.wordAt(text, text.lastIndex, fr))
        val notes = "Level: A2\nVocabulary: pets.\n• le chat: cat\n• le lit - bed"
        assertEquals("cat", TextProcessing.gloss(notes, "Chat", fr))
        assertEquals("bed", TextProcessing.gloss(notes, "lit", fr))
        assertNull(TextProcessing.gloss(notes, "pets", fr))
    }

    /** A stand-in for Google's service, built from its documented request and reply shapes. */
    @Test fun talksToTheSpeechService() {
        var sent: JSONObject? = null
        val server = ServerSocket(0)
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { socket ->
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
                    val (status, reply) = when {
                        headers["x-goog-api-key"] != "good" -> 403 to """{"error":{"message":"API key not valid"}}"""
                        "/voices" in path -> 200 to
                            """{"voices":[{"name":"fr-FR-Standard-A"},{"name":"fr-FR-Chirp3-HD-Kore","ssmlGender":"FEMALE"}]}"""
                        else -> {
                            sent = JSONObject(String(body))
                            200 to """{"audioContent":"${Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))}"}"""
                        }
                    }
                    val bytes = reply.toByteArray()
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 $status X\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(bytes)
                        flush()
                    }
                }
            }
        }
        try {
            val cloud = CloudTts("http://127.0.0.1:${server.localPort}/v1")
            assertEquals(listOf(CloudVoice("fr-FR-Chirp3-HD-Kore", "Kore · female")), cloud.voices("good", "fr-FR"))
            assertArrayEquals(byteArrayOf(1, 2, 3), cloud.synthesize("good", "fr-FR-Chirp3-HD-Kore", "Salut"))
            assertEquals("Salut", sent!!.getJSONObject("input").getString("text"))
            assertEquals("fr-FR", sent!!.getJSONObject("voice").getString("languageCode"))
            val error = runCatching { cloud.voices("bad", "fr-FR") }.exceptionOrNull()
            assertEquals("API key not valid", (error as IOException).message)
        } finally {
            server.close()
        }
    }
}
