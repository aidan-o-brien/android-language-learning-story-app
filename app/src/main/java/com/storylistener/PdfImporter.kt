package com.storylistener

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.util.Locale

object PdfImporter {
    fun title(context: Context, uri: Uri): String {
        val name = context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        return (name ?: "Story").removeSuffix(".pdf").replace('_', ' ')
    }

    /** Returns the new story id. Throws with a readable message if the PDF has no usable text. */
    fun import(context: Context, store: Store, uri: Uri, title: String, lang: String): Long {
        val stream = context.contentResolver.openInputStream(uri) ?: error("Couldn't open the file")
        val lines = stream.use { input ->
            PDDocument.load(input).use { doc ->
                LineStripper().apply {
                    sortByPosition = true
                    getText(doc)
                }.lines
            }
        }
        val content = TextProcessing.story(lines, Locale.forLanguageTag(lang))
        require(content.sentences.isNotEmpty()) { "No text found. Scanned or image-only PDFs can't be read." }
        return store.addStory(title, lang, content)
    }
}

/** Collects each line of text with its position and font size. */
private class LineStripper : PDFTextStripper() {
    val lines = mutableListOf<PdfLine>()
    private val current = StringBuilder()
    private var y = 0f
    private var size = 0f

    override fun writeString(text: String, textPositions: List<TextPosition>) {
        val first = textPositions.firstOrNull()
        if (first != null) {
            if (size == 0f) y = first.yDirAdj
            size = maxOf(size, first.fontSizeInPt)
        }
        current.append(text)
    }

    override fun writeWordSeparator() {
        current.append(' ')
    }

    override fun writeLineSeparator() = endLine()

    override fun writePageEnd() = endLine()

    private fun endLine() {
        if (current.isNotBlank()) lines.add(PdfLine(current.toString(), currentPageNo, y, size))
        current.clear()
        size = 0f
    }
}
