package com.storylistener

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow

data class Story(
    val id: Long,
    val title: String,
    val lang: String,
    val position: Int,
    val furthest: Int,
    val completions: Int,
    val total: Int,
    /** Study notes from the PDF; empty if it had none. */
    val notes: String,
) {
    val progress: Float get() = if (completions > 0) 1f else if (total == 0) 0f else furthest.toFloat() / total
}

data class WordCount(val word: String, val lang: String, val count: Int)

class Store(context: Context) : SQLiteOpenHelper(context, "stories.db", null, 2) {
    /** Bumped on every change so screens know to reload. */
    val version = MutableStateFlow(0)

    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE stories(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL,
               lang TEXT NOT NULL, position INTEGER NOT NULL DEFAULT 0, furthest INTEGER NOT NULL DEFAULT 0,
               completions INTEGER NOT NULL DEFAULT 0, opened INTEGER NOT NULL,
               notes TEXT NOT NULL DEFAULT '')"""
        )
        db.execSQL(
            """CREATE TABLE sentences(story_id INTEGER NOT NULL REFERENCES stories(id) ON DELETE CASCADE,
               idx INTEGER NOT NULL, text TEXT NOT NULL, paragraph INTEGER NOT NULL, chapter TEXT,
               PRIMARY KEY(story_id, idx))"""
        )
        db.execSQL(
            """CREATE TABLE words(lang TEXT NOT NULL, word TEXT NOT NULL, count INTEGER NOT NULL,
               PRIMARY KEY(lang, word))"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE stories ADD COLUMN notes TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE sentences ADD COLUMN chapter TEXT")
        }
    }

    fun addStory(title: String, lang: String, content: StoryContent): Long {
        var id = 0L
        write { db ->
            id = db.insertOrThrow("stories", null, ContentValues().apply {
                put("title", title)
                put("lang", lang)
                put("notes", content.notes)
                put("opened", System.currentTimeMillis())
            })
            content.sentences.forEachIndexed { i, s ->
                db.insertOrThrow("sentences", null, ContentValues().apply {
                    put("story_id", id)
                    put("idx", i)
                    put("text", s.text)
                    put("paragraph", if (s.startsParagraph) 1 else 0)
                    put("chapter", s.chapter)
                })
            }
        }
        return id
    }

    fun stories(): List<Story> = query("$STORY_QUERY ORDER BY opened DESC", emptyArray(), ::story)

    fun story(id: Long): Story? = query("$STORY_QUERY WHERE id = ?", arrayOf("$id"), ::story).firstOrNull()

    fun sentences(storyId: Long): List<Sentence> = query(
        "SELECT text, paragraph, chapter FROM sentences WHERE story_id = ? ORDER BY idx", arrayOf("$storyId")
    ) { Sentence(it.getString(0), it.getInt(1) == 1, it.getString(2)) }

    fun delete(storyId: Long) = write { it.delete("stories", "id = ?", arrayOf("$storyId")) }

    fun setPosition(storyId: Long, position: Int) = write {
        it.execSQL(
            "UPDATE stories SET position = ?, opened = ? WHERE id = ?",
            arrayOf<Any>(position, System.currentTimeMillis(), storyId)
        )
    }

    /** Call when a sentence has been read to the end: counts its words and moves progress on. */
    fun recordHeard(storyId: Long, index: Int, total: Int, lang: String, words: List<String>) = write { db ->
        for (word in words) {
            db.execSQL("INSERT OR IGNORE INTO words(lang, word, count) VALUES(?, ?, 0)", arrayOf(lang, word))
            db.execSQL("UPDATE words SET count = count + 1 WHERE lang = ? AND word = ?", arrayOf(lang, word))
        }
        val finished = index >= total - 1
        db.execSQL(
            "UPDATE stories SET position = ?, furthest = MAX(furthest, ?), completions = completions + ? WHERE id = ?",
            arrayOf<Any>(if (finished) 0 else index + 1, index + 1, if (finished) 1 else 0, storyId)
        )
    }

    /** Counts per language, with regional variants (es-ES, es-MX) added together. */
    fun words(): List<WordCount> = query("SELECT word, lang, count FROM words", emptyArray()) {
        WordCount(it.getString(0), TextProcessing.baseLanguage(it.getString(1)), it.getInt(2))
    }
        .groupBy { it.lang to it.word }
        .map { (key, rows) -> WordCount(key.second, key.first, rows.sumOf { it.count }) }
        .sortedWith(compareByDescending<WordCount> { it.count }.thenBy { it.word })

    private fun story(c: Cursor) = Story(
        c.getLong(0), c.getString(1), c.getString(2), c.getInt(3), c.getInt(4), c.getInt(5), c.getInt(6), c.getString(7)
    )

    private fun <T> query(sql: String, args: Array<String>, map: (Cursor) -> T): List<T> =
        readableDatabase.rawQuery(sql, args).use { c ->
            buildList { while (c.moveToNext()) add(map(c)) }
        }

    private fun write(block: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            block(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        version.value++
    }

    private companion object {
        const val STORY_QUERY = """SELECT id, title, lang, position, furthest, completions,
            (SELECT COUNT(*) FROM sentences WHERE story_id = stories.id), notes FROM stories"""
    }
}
