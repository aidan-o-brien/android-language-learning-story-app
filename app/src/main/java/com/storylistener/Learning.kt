package com.storylistener

import java.time.LocalDate

/** The rules for reviewing, streaks and story prompts. Plain Kotlin so it can be tested. */
object Learning {
    /** Days until a card comes back, by how many times in a row it has been remembered. */
    private val INTERVALS = longArrayOf(0, 1, 3, 7, 14, 30, 60)
    /** A card that now waits two weeks or more counts as learned. */
    const val LEARNED_BOX = 4

    fun today(): Long = LocalDate.now().toEpochDay()

    /** The card's new box and the day it is next due. A forgotten card starts again, today. */
    fun review(box: Int, knew: Boolean, today: Long): Pair<Int, Long> {
        if (!knew) return 0 to today
        val next = (box + 1).coerceAtMost(INTERVALS.lastIndex)
        return next to today + INTERVALS[next]
    }

    /** Days in a row with some study. Not having studied yet today doesn't break it. */
    fun streak(activeDays: Set<Long>, today: Long): Int {
        var day = if (today in activeDays) today else today - 1
        var count = 0
        while (day in activeDays) {
            count++
            day--
        }
        return count
    }

    /** How long to stay quiet so the listener can repeat a sentence that took [spoken] ms. */
    fun repeatPause(spoken: Long): Long = (spoken * 13 / 10).coerceIn(1500, 20_000)

    /** The request sent straight to Claude; the reply's shape is set separately. */
    fun storyRequest(r: StoryRequest): String {
        val about = r.topic.trim().ifEmpty { "a topic of your choice, something with a bit of suspense or humour" }
        val shape = if (r.chapters == 1) "as a single chapter of about 300 words"
        else "in ${r.chapters} chapters of about 300 words each"
        val words = if (r.reuse.isEmpty()) "" else
            "\nI'm learning these words, so use each of them naturally at least twice: ${r.reuse.joinToString(", ")}."
        return """
            |Write a story in ${r.language} at ${r.level} level, about $about, $shape.$words
            |Write the story title and the chapter titles in ${r.language}.
            |Then describe it in English: the CEFR level; two or three sentences on how hard the grammar is and which
            |tenses and structures it uses; one sentence on the themes and difficulty of the vocabulary; and up to
            |12 key words from the story, each with its meaning.
        """.trimMargin()
    }

    fun storyPrompt(language: String, level: String, topic: String, chapters: Int, reuse: List<String>): String {
        val about = topic.trim().ifEmpty { "a topic of your choice, something with a bit of suspense or humour" }
        val shape = if (chapters == 1) "about 300 words long" else "in $chapters chapters of about 300 words each"
        val headings = if (chapters == 1) "" else
            " Give each chapter a numbered heading in $language (like \"Chapter 1\"), larger than the body text."
        val words = if (reuse.isEmpty()) "" else
            "\nI'm learning these words, so use each of them naturally at least twice: ${reuse.joinToString(", ")}."
        return """
            |Write a story in $language at $level level, about $about, $shape.$words
            |Make it a PDF with selectable text (not an image), using a font that supports the language.
            |Start with the story title in large type.$headings No translations, headers or footers in the story.
            |After the story, add a section headed exactly STORY NOTES, written in English, in normal body-size text:
            |Level: (the CEFR level, A1 to C2)
            |Grammar: two or three sentences on how hard the grammar is and which tenses and structures it uses.
            |Vocabulary: one sentence on the themes and difficulty, then up to 12 key words, one bullet each with its meaning.
        """.trimMargin()
    }
}
