package com.storylistener

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

data class CloudVoice(val name: String, val label: String)

/** Google Cloud Text-to-Speech, "Chirp 3: HD" voices, using the user's own API key. */
class CloudTts(private val baseUrl: String = "https://texttospeech.googleapis.com/v1") {
    fun voices(key: String, tag: String): List<CloudVoice> {
        val list = request(key, "/voices?languageCode=${languageCode(tag)}", null).optJSONArray("voices")
            ?: return emptyList()
        return (0 until list.length()).map { list.getJSONObject(it) }
            .filter { "Chirp3-HD" in it.getString("name") }
            .map {
                val name = it.getString("name")
                CloudVoice(name, "${name.substringAfterLast('-')} · ${it.optString("ssmlGender").lowercase()}")
            }
            .sortedBy { it.label }
    }

    /** Returns MP3 audio. */
    fun synthesize(key: String, voice: String, text: String): ByteArray {
        val body = JSONObject()
            .put("input", JSONObject().put("text", text))
            .put("voice", JSONObject().put("name", voice).put("languageCode", voice.split('-').take(2).joinToString("-")))
            .put("audioConfig", JSONObject().put("audioEncoding", "MP3"))
        return Base64.getDecoder().decode(request(key, "/text:synthesize", body).getString("audioContent"))
    }

    private fun request(key: String, path: String, body: JSONObject?): JSONObject {
        val connection = URL(baseUrl + path).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 30_000
            // A header rather than a URL parameter, so the key doesn't end up in logs of addresses.
            connection.setRequestProperty("X-Goog-Api-Key", key)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            if (connection.responseCode !in 200..299) {
                val reply = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val reason = runCatching { JSONObject(reply).getJSONObject("error").getString("message") }
                    .getOrDefault("HTTP ${connection.responseCode}")
                throw IOException(reason)
            }
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** Google names a few languages differently from the phone. */
        fun languageCode(tag: String) = when (tag) {
            "ar" -> "ar-XA"
            "zh-CN" -> "cmn-CN"
            "zh-TW" -> "cmn-TW"
            else -> tag
        }
    }
}
