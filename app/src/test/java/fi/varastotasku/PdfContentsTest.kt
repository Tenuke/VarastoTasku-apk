package fi.varastotasku

import org.junit.Assert.*
import org.junit.Test

class PdfContentsTest {
    @Test fun textOnlyIncludesSelectedContentsWithoutAnyPhotoReferences() {
        val longText = "Ääkköset ja pitkä selite. ".repeat(500)
        val inventory = Inventory(listOf(
            Box("a","Laatikko Ä","Kellari","cover","Talvi"),
            Box("b","Tyhjä","","",""),
            Box("c","Pois jätetty","Ullakko","excluded","")
        ),mapOf("i" to Item("i","missing-photo","Hanskat",longText,"Villa\nTalvi")),mapOf("a" to listOf("i")))
        val text = PdfContents.create(inventory,listOf("a","b","a"),false)
        assertTrue(text.none { it is PdfBlock.Photo })
        assertEquals(listOf("Laatikko Ä","Tyhjä"),text.filterIsInstance<PdfBlock.BoxStart>().map { it.name })
        val words = text.filterIsInstance<PdfBlock.Text>().map { it.value }
        assertTrue(words.containsAll(listOf("Laatikko Ä","Sijainti: Kellari","1. Hanskat","Tunnisteet: Villa,Talvi",longText,"Laatikko on tyhjä.")))
        assertFalse(words.contains("Pois jätetty"))
        val images = PdfContents.create(inventory,listOf("a","b"),true)
        assertEquals(listOf("cover","missing-photo"),images.filterIsInstance<PdfBlock.Photo>().map { it.uri })
        assertEquals(words,images.filterIsInstance<PdfBlock.Text>().map { it.value })
        assertTrue(runCatching { PdfContents.create(inventory,emptyList(),false) }.isFailure)
        assertTrue(runCatching { PdfContents.create(inventory,listOf("a","missing"),false) }.isFailure)
    }
}
