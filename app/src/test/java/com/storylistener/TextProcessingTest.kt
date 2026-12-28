package com.storylistener

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class TextProcessingTest {
    private val p = TextProcessing.PARAGRAPH
    private val es = Locale.forLanguageTag("es-ES")

    @Test fun joinsWrappedLinesAndDropsPageNumbers() {
        val raw = "${p}El gato come\npescado. El perro\n2\nduerme.\n${p}Fin."
        assertEquals(
            listOf("El gato come pescado. El perro duerme.", "Fin."),
            TextProcessing.paragraphs(raw)
        )
    }

    @Test fun handlesHyphensAndCjkWraps() {
        assertEquals(listOf("peut-être"), TextProcessing.paragraphs("peut-\nêtre"))
        assertEquals(listOf("mariposa"), TextProcessing.paragraphs("mari\u00AD\nposa"))
        assertEquals(listOf("私は猫です"), TextProcessing.paragraphs("私は\n猫です"))
    }

    @Test fun splitsSentencesAndMarksParagraphs() {
        val s = TextProcessing.sentences("${p}¿Dónde está? Aquí.\n${p}Adiós.", es)
        assertEquals(listOf("¿Dónde está?", "Aquí.", "Adiós."), s.map { it.text })
        assertEquals(listOf(true, false, true), s.map { it.startsParagraph })
    }

    @Test fun countsRepeatsAndIgnoresPunctuationAndNumbers() {
        assertEquals(
            listOf("el", "gato", "y", "el", "perro"),
            TextProcessing.words("El gato, y el perro: 3!", es)
        )
    }

    @Test fun aClosingQuoteStaysWithItsSentence() {
        fun split(text: String, tag: String = "fr-FR") =
            TextProcessing.sentences(text, java.util.Locale.forLanguageTag(tag)).map { it.text }
        assertEquals(listOf("« Où es-tu ? » dit Lina."), split("« Où es-tu ? » dit Lina."))
        // Android breaks here before the closing mark; the computer running this test doesn't break at all.
        assertEquals(
            listOf("Il dit : « Viens. » ", "Puis il part."),
            TextProcessing.keepQuotesTogether(listOf("Il dit : « Viens. ", "» Puis il part.")),
        )
        // German opens a quote with », and its closing « can be broken off on its own.
        assertEquals(
            listOf("Er ruft. ", "»Komm her!«"),
            TextProcessing.keepQuotesTogether(listOf("Er ruft. ", "»Komm her!", "«")),
        )
    }
}
