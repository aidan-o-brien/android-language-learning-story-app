package com.storylistener

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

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

/** A word saved for review. [lang] is the base language, such as "fr". */
data class Card(
    val lang: String, val word: String, val meaning: String, val sentence: String, val box: Int, val due: Long,
)

/** What was studied on one day. */
data class Day(val day: Long, val millis: Long, val words: Int, val reviews: Int)

class Store(context: Context) : SQLiteOpenHelper(context, "stories.db", null, SCHEMA) {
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
        createLearningTables(db)
    }

    private fun createLearningTables(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE cards(lang TEXT NOT NULL, word TEXT NOT NULL, meaning TEXT NOT NULL,
               sentence TEXT NOT NULL, box INTEGER NOT NULL DEFAULT 0, due INTEGER NOT NULL,
               seen INTEGER NOT NULL DEFAULT 0, added INTEGER NOT NULL, PRIMARY KEY(lang, word))"""
        )
        db.execSQL(
            """CREATE TABLE activity(day INTEGER NOT NULL, lang TEXT NOT NULL, millis INTEGER NOT NULL DEFAULT 0,
               words INTEGER NOT NULL DEFAULT 0, reviews INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(day, lang))"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE stories ADD COLUMN notes TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE sentences ADD COLUMN chapter TEXT")
        }
        if (oldVersion < 3) createLearningTables(db)
    }

    /** [opened] places the story in the library, most recent first. */
    fun addStory(
        title: String, lang: String, content: StoryContent, opened: Long = System.currentTimeMillis(),
    ): Long {
        var id = 0L
        write { db ->
            id = db.insertOrThrow("stories", null, ContentValues().apply {
                put("title", title)
                put("lang", lang)
                put("notes", content.notes)
                put("opened", opened)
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
    fun recordHeard(
        storyId: Long, index: Int, total: Int, lang: String, words: List<String>,
        millis: Long = 0, today: Long = Learning.today(),
    ) = write { db ->
        for (word in words) {
            db.execSQL("INSERT OR IGNORE INTO words(lang, word, count) VALUES(?, ?, 0)", arrayOf(lang, word))
            db.execSQL("UPDATE words SET count = count + 1 WHERE lang = ? AND word = ?", arrayOf(lang, word))
        }
        val finished = index >= total - 1
        db.execSQL(
            "UPDATE stories SET position = ?, furthest = MAX(furthest, ?), completions = completions + ? WHERE id = ?",
            arrayOf<Any>(if (finished) 0 else index + 1, index + 1, if (finished) 1 else 0, storyId)
        )
        addActivity(db, lang, today, millis, words.size, 0)
    }

    /** Listening that doesn't count the words again, such as a slow replay. */
    fun recordListening(lang: String, millis: Long, today: Long = Learning.today()) =
        write { addActivity(it, lang, today, millis, 0, 0) }

    private fun addActivity(db: SQLiteDatabase, lang: String, day: Long, millis: Long, words: Int, reviews: Int) {
        val base = TextProcessing.baseLanguage(lang)
        db.execSQL("INSERT OR IGNORE INTO activity(day, lang) VALUES(?, ?)", arrayOf<Any>(day, base))
        db.execSQL(
            "UPDATE activity SET millis = millis + ?, words = words + ?, reviews = reviews + ? WHERE day = ? AND lang = ?",
            arrayOf<Any>(millis, words, reviews, day, base)
        )
    }

    /** Study per day, for one base language or (null) all of them. */
    fun days(lang: String? = null): List<Day> = query(
        "SELECT day, SUM(millis), SUM(words), SUM(reviews) FROM activity " +
            (if (lang == null) "" else "WHERE lang = ? ") + "GROUP BY day ORDER BY day",
        if (lang == null) emptyArray() else arrayOf(lang)
    ) { Day(it.getLong(0), it.getLong(1), it.getInt(2), it.getInt(3)) }

    /** The review deck for a base language, the longest-unseen first. */
    fun cards(lang: String): List<Card> = query(
        "SELECT lang, word, meaning, sentence, box, due FROM cards WHERE lang = ? ORDER BY seen, added", arrayOf(lang)
    ) { Card(it.getString(0), it.getString(1), it.getString(2), it.getString(3), it.getInt(4), it.getLong(5)) }

    fun saveCard(lang: String, word: String, meaning: String, sentence: String, today: Long = Learning.today()) =
        write {
            it.execSQL(
                "INSERT OR IGNORE INTO cards(lang, word, meaning, sentence, due, added) VALUES(?, ?, ?, ?, ?, ?)",
                arrayOf<Any>(TextProcessing.baseLanguage(lang), word, meaning, sentence, today, System.currentTimeMillis())
            )
        }

    fun removeCard(lang: String, word: String) =
        write { it.delete("cards", "lang = ? AND word = ?", arrayOf(TextProcessing.baseLanguage(lang), word)) }

    fun review(card: Card, knew: Boolean, today: Long = Learning.today()) = write { db ->
        val (box, due) = Learning.review(card.box, knew, today)
        db.execSQL(
            "UPDATE cards SET box = ?, due = ?, seen = ? WHERE lang = ? AND word = ?",
            arrayOf<Any>(box, due, System.currentTimeMillis(), card.lang, card.word)
        )
        addActivity(db, card.lang, today, 0, 0, 1)
    }

    /** A sentence from one of the stories that uses [word], or "". */
    fun example(lang: String, word: String): String {
        val locale = Locale.forLanguageTag(lang)
        return query(
            "SELECT text FROM sentences JOIN stories ON stories.id = story_id WHERE lang LIKE ?",
            arrayOf("${TextProcessing.baseLanguage(lang)}%")
        ) { it.getString(0) }
            .firstOrNull { word in TextProcessing.words(it, locale) }.orEmpty()
    }

    /** Everything the app has stored (not settings or the API key), as text for a backup file. */
    fun export(): String {
        val backup = JSONObject().put("app", BACKUP_NAME).put("version", SCHEMA)
        for (table in TABLES) {
            val rows = JSONArray()
            readableDatabase.rawQuery("SELECT * FROM $table", null).use { c ->
                while (c.moveToNext()) {
                    val row = JSONObject()
                    for (i in 0 until c.columnCount) when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> {}
                        Cursor.FIELD_TYPE_INTEGER -> row.put(c.getColumnName(i), c.getLong(i))
                        else -> row.put(c.getColumnName(i), c.getString(i))
                    }
                    rows.put(row)
                }
            }
            backup.put(table, rows)
        }
        return backup.toString()
    }

    /** Replaces everything with a backup. Nothing changes if the backup can't be read. */
    fun restore(text: String) {
        val backup = runCatching { JSONObject(text) }.getOrNull()
        require(backup?.optString("app") == BACKUP_NAME) { "That isn't a Story Listener backup." }
        require(backup!!.getInt("version") <= SCHEMA) { "That backup is from a newer version of the app." }
        write { db ->
            TABLES.reversed().forEach { db.delete(it, null, null) }
            for (table in TABLES) {
                val columns = db.rawQuery("SELECT * FROM $table LIMIT 0", null).use { it.columnNames.toSet() }
                val rows = backup.getJSONArray(table)
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    val values = ContentValues()
                    row.keys().forEach { key ->
                        require(key in columns) { "The backup is damaged." }
                        when (val value = row.get(key)) {
                            is String -> values.put(key, value)
                            else -> values.put(key, row.getLong(key))
                        }
                    }
                    db.insertOrThrow(table, null, values)
                }
            }
        }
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
        const val SCHEMA = 3
        const val BACKUP_NAME = "storylistener"
        /** Parents before children. */
        val TABLES = listOf("stories", "sentences", "words", "cards", "activity")
        const val STORY_QUERY = """SELECT id, title, lang, position, furthest, completions,
            (SELECT COUNT(*) FROM sentences WHERE story_id = stories.id), notes FROM stories"""
    }
}
