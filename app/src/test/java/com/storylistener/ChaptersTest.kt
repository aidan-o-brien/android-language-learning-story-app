package com.storylistener

import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ChaptersTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test fun splitsAPdfIntoChaptersAndKeepsNotesOutOfTheStory() {
        PDFBoxResourceLoader.init(context)
        val uri = Uri.parse("content://test/chapters.pdf")
        shadowOf(context.contentResolver)
            .registerInputStream(uri, javaClass.getResourceAsStream("/chapters.pdf"))
        val store = Store(context)
        val id = PdfImporter.import(context, store, uri, "Chat", "fr-FR")
        val sentences = store.sentences(id)
        val notes = store.story(id)!!.notes
        sentences.forEach { println("${it.chapter} | ${it.text}") }
        println(notes)

        val chapters = TextProcessing.chapters(sentences)
        assertEquals(listOf("Chapitre 1 – La maison", "Chapitre 2", "Chapitre 3"), chapters.map { it.title })
        assertEquals("Le chat perdu", sentences.first().text)
        assertEquals(0, chapters.first().start)
        assertEquals("Elle le trouve sous le lit.", sentences.last().text)
        assertEquals("A2", TextProcessing.level(notes))
        assertFalse(sentences.any { "NOTES" in it.text || "Grammar" in it.text })
        val noteLines = notes.lines()
        assertEquals("Level: A2", noteLines[0])
        assertEquals(5, noteLines.size) // level, grammar, vocabulary and two bullets
    }

    @Test fun chapterHeadingsAtBodySizeAreFoundToo() {
        fun line(text: String, y: Float) = PdfLine(text, 1, y, 10f)
        val story = TextProcessing.story(
            listOf(line("Capítulo 1", 10f), line("Hola a todos.", 22f),
                line("Capítulo 2: El fin", 34f), line("Adiós.", 46f)),
            Locale.forLanguageTag("es")
        )
        assertEquals(listOf("Capítulo 1", "Capítulo 2: El fin"), TextProcessing.chapters(story.sentences).map { it.title })
    }

    @Test fun upgradingKeepsStoriesProgressAndCounts() {
        context.openOrCreateDatabase("stories.db", 0, null).use { db: SQLiteDatabase ->
            listOf(
                "CREATE TABLE stories(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, lang TEXT NOT NULL, position INTEGER NOT NULL DEFAULT 0, furthest INTEGER NOT NULL DEFAULT 0, completions INTEGER NOT NULL DEFAULT 0, opened INTEGER NOT NULL)",
                "CREATE TABLE sentences(story_id INTEGER NOT NULL, idx INTEGER NOT NULL, text TEXT NOT NULL, paragraph INTEGER NOT NULL, PRIMARY KEY(story_id, idx))",
                "CREATE TABLE words(lang TEXT NOT NULL, word TEXT NOT NULL, count INTEGER NOT NULL, PRIMARY KEY(lang, word))",
                "INSERT INTO stories VALUES(1, 'Old', 'es-ES', 1, 1, 0, 5)",
                "INSERT INTO sentences VALUES(1, 0, 'Hola.', 1)",
                "INSERT INTO words VALUES('es-ES', 'hola', 2)",
                "INSERT INTO words VALUES('es-MX', 'hola', 3)",
            ).forEach(db::execSQL)
            db.version = 1
        }
        val store = Store(context)
        assertEquals(1, store.story(1)!!.position)
        assertEquals("", store.story(1)!!.notes)
        assertEquals("Hola.", store.sentences(1).single().text)
        assertEquals(listOf(WordCount("hola", "es", 5)), store.words())
    }
}
