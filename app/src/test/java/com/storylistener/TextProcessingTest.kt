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
}
