package com.storylistener

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ExamplesTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val fr = Locale.forLanguageTag("fr-FR")

    @Test fun addsTheClassicsOnceBelowYourOwnStories() {
        val store = Store(context)
        store.addStory("Mine", "fr-FR", StoryContent(listOf(Sentence("Salut.", true)), ""))
        Examples.addNew(context, store)
        val stories = store.stories()
        assertEquals(
            listOf("Mine", "Le Comte de Monte-Cristo", "Les Misérables",
                "Le Tour du monde en quatre-vingts jours", "Le Fantôme de l’Opéra"),
            stories.map { it.title },
        )
        for (story in stories.drop(1)) {
            val sentences = store.sentences(story.id)
            assertEquals(story.title, 5, TextProcessing.chapters(sentences).size)
            assertEquals(story.title, "B1", TextProcessing.level(story.notes))
            val words = sentences.flatMap { TextProcessing.words(it.text, fr) }
            assertTrue("${story.title}: ${words.size}", words.size > 1200)
            // Nothing but punctuation would be read out as noise.
            assertTrue(sentences.none { s -> s.text.none { it.isLetterOrDigit() } })
            assertNotNull(TextProcessing.gloss(story.notes, story.notes.substringAfter("• ").substringBefore(':').substringAfterLast(' '), fr))
        }

        store.delete(stories[2].id)
        Examples.addNew(context, store)
        assertEquals(4, store.stories().size)
    }
}
