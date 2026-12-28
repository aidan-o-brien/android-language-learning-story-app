package com.storylistener

import android.content.Context
import java.util.Locale

/**
 * The stories that come with the app, in assets/stories as <language tag>_<name>.txt. Each is a "# Title"
 * line, "## Chapter" headings, one paragraph per line, then "NOTES" and the study notes.
 */
object Examples {
    private const val FOLDER = "stories"

    /** Adds any story not offered before, so one that has been deleted doesn't come back. */
    fun addNew(context: Context, store: Store) {
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val offered = prefs.getStringSet("examples", emptySet())!!
        val all = context.assets.list(FOLDER).orEmpty().sorted()
        val new = all - offered
        if (new.isEmpty()) return

        val existing = store.stories().map { it.title to it.lang }.toSet()
        new.forEachIndexed { i, name ->
            val tag = name.substringBefore('_')
            val text = context.assets.open("$FOLDER/$name").bufferedReader().use { it.readText() }
            val (title, content) = parse(text, Locale.forLanguageTag(tag))
            // Dated long ago, so your own stories are listed first.
            if (title to tag !in existing) store.addStory(title, tag, content, opened = (new.size - i).toLong())
        }
        prefs.edit().putStringSet("examples", offered + new).apply()
    }

    fun parse(text: String, locale: Locale): Pair<String, StoryContent> {
        val lines = text.lines()
        val end = lines.indexOf("NOTES")
        var title = ""
        val chapters = mutableListOf<Pair<String, MutableList<String>>>()
        for (line in lines.take(end)) {
            when {
                line.startsWith("## ") -> chapters.add(line.removePrefix("## ").trim() to mutableListOf())
                line.startsWith("# ") -> title = line.removePrefix("# ").trim()
                line.isNotBlank() -> chapters.last().second.add(line.trim())
            }
        }
        val notes = lines.drop(end + 1).joinToString("\n").trim()
        return title to StoryContent(TextProcessing.fromChapters(title, chapters, locale), notes)
    }
}
