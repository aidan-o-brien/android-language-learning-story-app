package com.storylistener

import java.text.BreakIterator
import java.util.Locale

/** [chapter] is the chapter's title on the sentence where a chapter begins, otherwise null. */
data class Sentence(val text: String, val startsParagraph: Boolean, val chapter: String? = null)

/** A story ready to store: what gets read aloud, and the study notes that don't. */
data class StoryContent(val sentences: List<Sentence>, val notes: String)

data class Chapter(val title: String, val start: Int, val end: Int)

/** One line of a PDF page. [y] is measured down from the top, [size] is the font size. */
data class PdfLine(val text: String, val page: Int, val y: Float, val size: Float)

/** Plain Kotlin, no Android dependencies, so it can be unit tested. */
object TextProcessing {
    /** Marker the PDF extractor puts at the start of each paragraph. */
    const val PARAGRAPH = "\u0001"

    private val pageNumber = Regex("""^(page\s*)?\d+(\s*(/|of)\s*\d+)?$""", RegexOption.IGNORE_CASE)
    private val cjk = Regex("""[\u3000-\u303F\u3040-\u30FF\u3400-\u9FFF\uF900-\uFAFF\uFF00-\uFF65]""")

    private val notesMarker = Regex("""^\W*story notes\W*$""", RegexOption.IGNORE_CASE)
    private val chapterLine = Regex(
        """^((chapter|chapitre|capítulo|capitolo|kapitel|hoofdstuk|rozdział|глава|κεφάλαιο|bölüm)""" +
            """\s+(\d+|[ivxl]+)(\s*[:.\-–—].*)?|第\s*[0-9０-９一二三四五六七八九十百]+\s*[章话話].*|제\s*\d+\s*장.*)$""",
        RegexOption.IGNORE_CASE
    )
    private val level = Regex("""\blevel\s*:\s*([ABC][12](\s*[-–/]\s*[ABC][12])?\+?)""", RegexOption.IGNORE_CASE)
    private val noteItem = Regex("""^([•●▪◦*\-–]\s|\d+[.)]\s|(level|grammar|vocabulary|summary)\s*:).*""", RegexOption.IGNORE_CASE)

    /** The CEFR level stated in the notes, e.g. "B1". */
    fun level(notes: String): String? = level.find(notes)?.groupValues?.get(1)?.uppercase()

    /** Turns the lines of a PDF into sentences with chapter starts, plus the study notes. */
    fun story(lines: List<PdfLine>, locale: Locale): StoryContent {
        val all = lines.map { it.copy(text = it.text.trim()) }
            .filterNot { it.text.isEmpty() || pageNumber.matches(it.text) }
        val marker = all.indexOfFirst { notesMarker.matches(it.text) }
        val text = if (marker < 0) all else all.take(marker)
        val notes = if (marker < 0) "" else notes(all.drop(marker + 1))
        if (text.isEmpty()) return StoryContent(emptyList(), notes)

        // The body size is the one most of the characters are set in.
        val body = text.groupBy { Math.round(it.size) }.maxByOrNull { e -> e.value.sumOf { it.text.length } }!!.key
        fun isHeading(l: PdfLine) =
            l.text.length < 100 && (l.size > body * 1.15f || chapterLine.matches(l.text))

        // Split into blocks: each heading (which may wrap) and each run of body text.
        class Block(val heading: Boolean, val lines: MutableList<PdfLine>)
        val blocks = mutableListOf<Block>()
        for (line in text) {
            val heading = isHeading(line)
            val last = blocks.lastOrNull()
            val joins = last != null && last.heading == heading && (!heading ||
                (kotlin.math.abs(last.lines.last().size - line.size) < 0.8f && !chapterLine.matches(line.text)))
            if (joins) last!!.lines.add(line) else blocks.add(Block(heading, mutableListOf(line)))
        }

        val sentences = mutableListOf<Sentence>()
        val headings = mutableListOf<Pair<Int, Block>>() // index of the heading's first sentence
        for (block in blocks) {
            val found = sentences(markParagraphs(block.lines), locale)
            if (block.heading) headings.add(sentences.size to block)
            sentences.addAll(found)
        }

        // A heading at the very top that outranks the others is the story's title, not a chapter.
        val first = headings.firstOrNull()
        val hasTitle = first != null && first.first == 0 && !chapterLine.matches(first.second.lines[0].text) &&
            headings.drop(1).all {
                it.second.lines[0].size < first.second.lines[0].size - 0.8f || chapterLine.matches(it.second.lines[0].text)
            }
        // Headings with no text between them ("Chapter 1" then its name) make one chapter.
        val chapters = mutableListOf<Pair<Int, String>>()
        var previousEnd = -1
        for ((index, block) in if (hasTitle) headings.drop(1) else headings) {
            val title = paragraphs(block.lines.joinToString("\n") { it.text }).joinToString(" ")
            val count = sentences(title, locale).size
            if (index == previousEnd) {
                chapters[chapters.lastIndex] = chapters.last().first to "${chapters.last().second} – $title"
            } else {
                chapters.add(index to title)
            }
            previousEnd = index + count
        }
        for ((index, title) in chapters) sentences[index] = sentences[index].copy(chapter = title)
        return StoryContent(sentences, notes)
    }

    private fun notes(lines: List<PdfLine>): String =
        paragraphs(markParagraphs(lines).lines().joinToString("\n") {
            if (noteItem.matches(it.removePrefix(PARAGRAPH))) PARAGRAPH + it.removePrefix(PARAGRAPH) else it
        }).joinToString("\n")

    /** Sentences for a story that arrives already divided into chapters and paragraphs. */
    fun fromChapters(title: String, chapters: List<Pair<String, List<String>>>, locale: Locale): List<Sentence> {
        val result = sentences(title, locale).toMutableList()
        for ((heading, paragraphs) in chapters) {
            val start = result.size
            if (chapters.size > 1) result.addAll(sentences(heading, locale))
            paragraphs.forEach { result.addAll(sentences(it, locale)) }
            if (chapters.size > 1 && start < result.size) result[start] = result[start].copy(chapter = heading)
        }
        return result
    }

    /** The chapters of a story; empty unless there are at least two. */
    fun chapters(sentences: List<Sentence>): List<Chapter> {
        val starts = sentences.indices.filter { sentences[it].chapter != null }
        if (starts.size < 2) return emptyList()
        return starts.mapIndexed { i, start ->
            // Anything before the first heading (such as the title) belongs to the first chapter.
            Chapter(sentences[start].chapter!!, if (i == 0) 0 else start, starts.getOrElse(i + 1) { sentences.size })
        }
    }

    /**
     * Marks where paragraphs start: a change of font size (a title or heading), or a gap
     * wider than the normal spacing between lines of that size.
     */
    fun markParagraphs(lines: List<PdfLine>): String {
        val text = lines.filterNot { it.text.isBlank() || pageNumber.matches(it.text.trim()) }
        fun sameStyle(a: PdfLine, b: PdfLine) = kotlin.math.abs(a.size - b.size) < 0.8f
        val spacing = text.zipWithNext()
            .filter { (a, b) -> a.page == b.page && sameStyle(a, b) && b.y - a.y > a.size * 0.5f }
            .groupBy({ (a, _) -> Math.round(a.size) }, { (a, b) -> b.y - a.y })
            .mapValues { it.value.min() }
        return text.mapIndexed { i, line ->
            val previous = text.getOrNull(i - 1)
            val starts = previous == null || !sameStyle(previous, line) || (previous.page == line.page && run {
                val gap = line.y - previous.y
                val normal = spacing[Math.round(previous.size)]
                (normal != null && gap > normal * 1.25f) ||
                    (gap > line.size * 1.6f && previous.text.trim().last() in ".!?…。！？\"”»")
            })
            if (starts) PARAGRAPH + line.text else line.text
        }.joinToString("\n")
    }

    /** Rejoins wrapped PDF lines into paragraphs and drops page numbers. */
    fun paragraphs(raw: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.isNotBlank()) result.add(current.toString().trim())
            current.clear()
        }
        for (rawLine in raw.lines()) {
            var line = rawLine
            if (line.contains(PARAGRAPH) || line.isBlank()) flush()
            line = line.replace(PARAGRAPH, "").replace('\u00A0', ' ').trim()
            if (line.isEmpty() || pageNumber.matches(line)) continue
            if (current.isNotEmpty()) {
                val last = current.last()
                when {
                    // A soft hyphen means the word was split only to wrap the line.
                    last == '\u00AD' -> current.deleteCharAt(current.length - 1)
                    // A real hyphen is kept (e.g. French "peut-être").
                    last == '-' -> {}
                    // Chinese and Japanese don't put spaces between wrapped lines.
                    cjk.matches(last.toString()) && cjk.matches(line.first().toString()) -> {}
                    else -> current.append(' ')
                }
            }
            current.append(line)
        }
        flush()
        return result.map { it.replace("\u00AD", "") }
    }

    fun sentences(raw: String, locale: Locale): List<Sentence> = paragraphs(raw).flatMap { p ->
        keepQuotesTogether(split(p, BreakIterator.getSentenceInstance(locale)))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapIndexed { i, s -> Sentence(s, i == 0) }
    }

    private val closingMark = Regex("^([»”“)\\]]+)(\\s+|$|(?=\\p{P}))(.*)", RegexOption.DOT_MATCHES_ALL)

    /**
     * A sentence can be broken just before the mark that closes it, as in French « Viens ! » dit-il.
     * The mark goes back with its sentence, and so does the rest of the piece unless it starts a new one.
     */
    internal fun keepQuotesTogether(pieces: List<String>): List<String> {
        val result = mutableListOf<String>()
        for (piece in pieces) {
            val match = closingMark.find(piece)
            if (result.isNotEmpty() && piece.none { it.isLetterOrDigit() }) {
                result[result.lastIndex] += piece // a mark left on its own
                continue
            }
            if (match == null || result.isEmpty()) {
                result.add(piece)
                continue
            }
            val (mark, space, rest) = match.destructured
            if (rest.firstOrNull()?.let { it.isUpperCase() || it == '«' } == true) {
                result[result.lastIndex] += mark + space
                result.add(rest)
            } else {
                result[result.lastIndex] += piece
            }
        }
        return result
    }

    /** "es-MX" and "es-ES" are both Spanish mode. */
    fun baseLanguage(tag: String): String = tag.substringBefore('-')

    /** The words of a sentence, lower-cased, repeats included. Numbers and punctuation are skipped. */
    fun words(sentence: String, locale: Locale): List<String> =
        split(sentence, BreakIterator.getWordInstance(locale))
            .filter { token -> token.any { it.isLetter() } }
            .map { it.lowercase(locale).replace('’', '\'') }

    /** Where each word is in a sentence, with the word as [words] would return it. */
    fun wordRanges(sentence: String, locale: Locale): List<Pair<IntRange, String>> {
        var start = 0
        return split(sentence, BreakIterator.getWordInstance(locale)).mapNotNull { token ->
            val range = start until start + token.length
            start += token.length
            words(token, locale).singleOrNull()?.let { range to it }
        }
    }

    /** The word covering character [index], or null if that is a space, punctuation or a number. */
    fun wordAt(sentence: String, index: Int, locale: Locale): String? {
        var start = 0
        for (token in split(sentence, BreakIterator.getWordInstance(locale))) {
            if (index < start + token.length) return token.takeIf { index >= start && it.any(Char::isLetter) }
            start += token.length
        }
        return null
    }

    /** The meaning given for [word] in the key-word bullets of the story notes. */
    fun gloss(notes: String, word: String, locale: Locale): String? {
        val wanted = words(word, locale).singleOrNull() ?: return null
        return notes.lines()
            .filter { it.startsWith("•") || it.startsWith("- ") || it.startsWith("* ") }
            .map { it.drop(1).trim() }
            .firstOrNull { wanted in words(it.split(glossSeparator, 2)[0], locale) && glossSeparator in it }
            ?.split(glossSeparator, 2)?.get(1)?.trim()
    }

    private val glossSeparator = Regex("""\s*[:=—–]\s*|\s+-\s+""")

    private fun split(text: String, breaks: BreakIterator): List<String> {
        breaks.setText(text)
        val parts = mutableListOf<String>()
        var start = breaks.first()
        var end = breaks.next()
        while (end != BreakIterator.DONE) {
            parts.add(text.substring(start, end))
            start = end
            end = breaks.next()
        }
        return parts
    }
}
