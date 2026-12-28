package com.storylistener

import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech
import java.time.Duration
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PracticeTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private fun story(vararg text: String) = StoryContent(text.map { Sentence(it, false) }, "")

    @Test fun reviewingMovesCardsOnAndCountsAsStudy() {
        val store = Store(context)
        store.addStory("Chat", "fr-FR", story("Le chat dort."))
        assertEquals("Le chat dort.", store.example("fr", "chat"))
        store.saveCard("fr-FR", "chat", "cat", "Le chat dort.", today = 10)
        store.saveCard("fr", "chat", "other", "", today = 10) // already saved
        store.saveCard("fr", "dort", "", "", today = 10)

        store.review(store.cards("fr").first(), knew = false, today = 10)
        assertEquals(listOf("dort", "chat"), store.cards("fr").map { it.word }) // forgotten goes to the back
        store.review(store.cards("fr").first(), knew = true, today = 10)
        assertEquals(11L, store.cards("fr").first { it.word == "dort" }.due)
        assertEquals("cat", store.cards("fr").first { it.word == "chat" }.meaning)
        assertEquals(2, store.days("fr").single().reviews)

        store.removeCard("fr-FR", "chat")
        assertEquals(1, store.cards("fr").size)
    }

    @Test fun aBackupRestoresEverythingAndABadFileChangesNothing() {
        val store = Store(context)
        val id = store.addStory("Chat", "fr-FR", StoryContent(listOf(Sentence("Le chat.", true, "Un")), "Level: A2"))
        store.recordHeard(id, 0, 1, "fr-FR", listOf("le", "chat"), millis = 2000, today = 10)
        store.saveCard("fr", "chat", "cat", "Le chat.", today = 10)
        val backup = store.export()
        val before = listOf(store.stories(), store.sentences(id), store.words(), store.cards("fr"), store.days())

        store.delete(id)
        store.removeCard("fr", "chat")
        store.restore(backup)
        assertEquals(before, listOf(store.stories(), store.sentences(id), store.words(), store.cards("fr"), store.days()))

        for (bad in listOf("nonsense", "{}", backup.replace("\"cards\"", "\"gone\""), backup.replace("\"meaning\"", "\"x\""))) {
            assertTrue(runCatching { store.restore(bad) }.isFailure)
            assertEquals(before[0], store.stories())
            assertEquals(before[3], store.cards("fr"))
        }
    }

    @Test fun upgradingFromTheLastReleaseKeepsDataAndAddsTheNewTables() {
        context.openOrCreateDatabase("stories.db", 0, null).use { db: SQLiteDatabase ->
            listOf(
                "CREATE TABLE stories(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, lang TEXT NOT NULL, position INTEGER NOT NULL DEFAULT 0, furthest INTEGER NOT NULL DEFAULT 0, completions INTEGER NOT NULL DEFAULT 0, opened INTEGER NOT NULL, notes TEXT NOT NULL DEFAULT '')",
                "CREATE TABLE sentences(story_id INTEGER NOT NULL, idx INTEGER NOT NULL, text TEXT NOT NULL, paragraph INTEGER NOT NULL, chapter TEXT, PRIMARY KEY(story_id, idx))",
                "CREATE TABLE words(lang TEXT NOT NULL, word TEXT NOT NULL, count INTEGER NOT NULL, PRIMARY KEY(lang, word))",
                "INSERT INTO words VALUES('es-ES', 'hola', 2)",
            ).forEach(db::execSQL)
            db.version = 2
        }
        val store = Store(context)
        assertEquals(2, store.words().single().count)
        store.saveCard("es", "hola", "hello", "")
        assertEquals(1, store.cards("es").size)
        assertTrue(store.days().isEmpty())
    }

    /** A player with a story open, using Robolectric's stand-in for the phone's voice. */
    private fun player(store: Store, vararg text: String): Player {
        ShadowTextToSpeech.addLanguageAvailability(Locale.forLanguageTag("fr-FR"))
        val id = store.addStory("Chat", "fr-FR", story(*text))
        val player = Player(context, store)
        shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).onInitListener.onInit(TextToSpeech.SUCCESS)
        idle()
        player.open(id)
        return player
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private val spoken get() = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).spokenTextList
    private fun count(store: Store, word: String) = store.words().firstOrNull { it.word == word }?.count ?: 0

    @Test fun slowReplayReadsTwiceButCountsOnce() {
        val store = Store(context)
        val player = player(store, "Un.", "Deux.")
        player.setSlowReplay(true)
        player.play()
        idle()
        assertEquals(listOf("Un.", "Un.", "Deux.", "Deux."), spoken)
        assertEquals(1, count(store, "un"))
        assertEquals(1, count(store, "deux"))
        assertFalse(player.state.value.playing)
        assertEquals(1, store.stories().single().completions)
        player.setSlowReplay(false)
    }

    @Test fun pauseToRepeatWaitsAndResumesAtTheNextSentence() {
        val store = Store(context)
        val player = player(store, "Un.", "Deux.", "Trois.")
        player.setRepeatPause(true)
        player.play()
        idle()
        assertEquals(listOf("Un."), spoken)
        assertTrue(player.state.value.yourTurn)
        assertEquals(0, player.state.value.index) // still showing the sentence to repeat
        pass(1600)
        assertEquals(listOf("Un.", "Deux."), spoken)

        player.pause() // during "Deux."'s turn
        assertEquals(2, player.state.value.index)
        assertFalse(player.state.value.yourTurn)
        pass(5000)
        assertEquals(2, spoken.size) // the cancelled wait does nothing
        player.setRepeatPause(false)
        player.play()
        idle()
        assertEquals("Trois.", spoken.last())
        assertEquals(1, count(store, "deux"))
    }

    @Test fun sleepTimerStopsAtTheEndOfASentence() {
        val store = Store(context)
        val player = player(store, "Un.", "Deux.", "Trois.")
        player.setRepeatPause(true)
        player.setSleep(10)
        player.play()
        idle()
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(11))
        idle()
        assertFalse(player.state.value.playing)
        assertEquals(0, player.state.value.sleepMinutes)
        assertEquals(2, spoken.size)

        // A timer that ran out while paused doesn't stop the next session.
        player.setRepeatPause(false)
        player.setSleep(10)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(11))
        player.play()
        idle()
        assertEquals("Trois.", spoken.last())
        assertNull(player.state.value.error)
    }
}
