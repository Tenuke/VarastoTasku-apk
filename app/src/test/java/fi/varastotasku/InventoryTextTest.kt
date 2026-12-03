package fi.varastotasku

import org.junit.Assert.*
import org.junit.Test

class InventoryTextTest {
    @Test fun selectedBoxesAndAllTextsSurviveUtf8WithoutImageReferences() {
        val description = "Ääkköset öljy\nToinen rivi "+"Pitkä selite. ".repeat(300)
        val inventory = Inventory(listOf(Box("a","Laatikko Ä","Kellari","content://missing/cover","Talvi"),
            Box("b","Tyhjä","","",""),Box("c","Pois jätetty","","","")),
            mapOf("i" to Item("i","content://missing/item","Hanskat",description,"Villa\nTalvi")),mapOf("a" to listOf("i")))
        val text = InventoryText.create(inventory,listOf("a","b","a"))
        assertEquals(text,String(text.toByteArray(Charsets.UTF_8),Charsets.UTF_8))
        listOf("Laatikko Ä","Sijainti: Kellari","1. Hanskat","Tunnisteet: Villa,Talvi",description,"Laatikko on tyhjä.").forEach { assertTrue(text.contains(it)) }
        assertFalse(text.contains("content://")); assertFalse(text.contains("Pois jätetty"))
        assertEquals(1,Regex("Laatikko Ä").findAll(text).count())
        assertTrue(runCatching { InventoryText.create(inventory,emptyList()) }.isFailure)
        assertTrue(runCatching { InventoryText.create(inventory,listOf("missing")) }.isFailure)
    }
}
