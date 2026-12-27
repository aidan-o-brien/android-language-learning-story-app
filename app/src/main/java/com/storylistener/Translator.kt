package com.storylistener

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.nl.translate.Translator as MlTranslator

/** On-device translation into English. Each language downloads a model (about 30 MB) the first time. */
object Translator {
    private val clients = mutableMapOf<String, MlTranslator>()

    fun toEnglish(word: String, tag: String, onResult: (Result<String>) -> Unit) {
        val source = TranslateLanguage.fromLanguageTag(TextProcessing.baseLanguage(tag))
        if (source == null || source == TranslateLanguage.ENGLISH) {
            onResult(Result.failure(Exception("No translation is needed or available for this language.")))
            return
        }
        val failed = { _: Exception ->
            onResult(Result.failure(Exception("Couldn't translate. The first time needs an internet connection.")))
        }
        try {
            val client = clients.getOrPut(source) {
                Translation.getClient(
                    TranslatorOptions.Builder()
                        .setSourceLanguage(source)
                        .setTargetLanguage(TranslateLanguage.ENGLISH)
                        .build()
                )
            }
            client.downloadModelIfNeeded(DownloadConditions.Builder().build())
                .addOnSuccessListener {
                    client.translate(word)
                        .addOnSuccessListener { onResult(Result.success(it)) }
                        .addOnFailureListener(failed)
                }
                .addOnFailureListener(failed)
        } catch (e: Exception) {
            failed(e)
        }
    }
}
