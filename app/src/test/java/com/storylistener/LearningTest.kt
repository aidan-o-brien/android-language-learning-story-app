package com.storylistener

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class LearningTest {
    @Test fun cardsWaitLongerEachTimeTheyAreRemembered() {
        var box = 0
        val waits = (1..8).map {
            val (next, due) = Learning.review(box, true, 100)
            box = next
            due - 100
        }
        assertEquals(listOf(1L, 3, 7, 14, 30, 60, 60, 60), waits)
        assertEquals(0 to 100L, Learning.review(5, false, 100))
    }

    @Test fun streakSurvivesUntilAWholeDayIsMissed() {
        assertEquals(3, Learning.streak(setOf(8, 9, 10), 10))
        assertEquals(2, Learning.streak(setOf(8, 9), 10)) // nothing yet today
        assertEquals(0, Learning.streak(setOf(7, 8), 10))
        assertEquals(1, Learning.streak(setOf(8, 10), 10))
    }

    @Test fun repeatPauseFollowsSentenceLength() {
        assertEquals(1500, Learning.repeatPause(0))
        assertEquals(5200, Learning.repeatPause(4000))
        assertEquals(20_000, Learning.repeatPause(60_000))
    }

    @Test fun promptReusesWordsAndOnlyAsksForChaptersWhenThereAreSeveral() {
        val prompt = Learning.storyPrompt("French", "B1", " a heist ", 3, listOf("chat", "lit"))
        assertTrue("French at B1 level, about a heist, in 3 chapters" in prompt)
        assertTrue("use each of them naturally at least twice: chat, lit." in prompt)
        assertTrue("STORY NOTES" in prompt)
        val short = Learning.storyPrompt("French", "A1", "", 1, emptyList())
        assertFalse("Chapter 1" in short)
        assertFalse("I'm learning" in short)
    }

    @Test fun findsWhereWordsAreSoSavedOnesCanBeUnderlined() {
        assertEquals(
            listOf(0..1 to "le", 3..6 to "chat"),
            TextProcessing.wordRanges("Le Chat, 3!", Locale.forLanguageTag("fr"))
        )
    }
}
