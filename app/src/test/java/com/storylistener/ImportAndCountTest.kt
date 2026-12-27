package com.storylistener

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ImportAndCountTest {
    @Test fun importsAPdfThenTracksProgressAndWordCounts() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        PDFBoxResourceLoader.init(context)
        val uri = Uri.parse("content://test/story.pdf")
        shadowOf(context.contentResolver)
            .registerInputStream(uri, javaClass.getResourceAsStream("/story.pdf"))
        val store = Store(context)

        val id = PdfImporter.import(context, store, uri, "Gato", "es-ES")
        val sentences = store.sentences(id)
        sentences.forEach { println("${it.startsParagraph} | ${it.text}") }

        assertEquals("El gato perdido", sentences.first().text)
        assertEquals("El gato vive en una casa pequeña cerca del río.", sentences[1].text)
        assertEquals("Por fin lo encuentra debajo de la cama.", sentences.last().text)
        assertEquals(8, sentences.size) // title + 4 + 3; the page number is dropped
        assertEquals(listOf(0, 1, 5), sentences.indices.filter { sentences[it].startsParagraph })

        val es = Locale.forLanguageTag("es-ES")
        fun hear(i: Int) = store.recordHeard(
            id, i, sentences.size, "es-ES", TextProcessing.words(sentences[i].text, es)
        )
        hear(0)
        hear(1)
        hear(1)
        assertEquals(3, store.words().first { it.word == "gato" }.count)
        assertEquals(2, store.story(id)!!.position)
        assertEquals(0.25f, store.story(id)!!.progress)

        hear(sentences.lastIndex)
        val done = store.story(id)!!
        assertEquals(1, done.completions)
        assertEquals(0, done.position)

        store.delete(id)
        assertTrue(store.sentences(id).isEmpty())
        assertTrue("counts survive deleting a story", store.words().isNotEmpty())
    }
}
