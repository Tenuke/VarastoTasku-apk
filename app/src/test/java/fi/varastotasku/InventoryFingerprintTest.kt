package fi.varastotasku

import org.junit.Assert.*
import org.junit.Test

class InventoryFingerprintTest {
    @Test fun contentChangesAndRestoredPhotoPathsAreComparedCorrectly() {
        val a = Box("a","Laatikko","Kellari","cover","Tunniste")
        val b = Box("b","Toinen","Autotalli","","")
        val item = Item("i","photo","Hanskat","Villaa","Talvi")
        val other = Item("j","other","Lapaset","","")
        val original = Inventory(listOf(a,b),linkedMapOf("i" to item,"j" to other),mapOf("a" to listOf("i","j")))
        fun fingerprint(value: Inventory) = InventoryFingerprint.calculate(value) { it.removePrefix("restored-") }
        val expected = fingerprint(original)
        assertEquals(expected,fingerprint(original.copy(boxes=listOf(b,a),items=linkedMapOf("j" to other,"i" to item))))
        assertEquals(expected,fingerprint(original.copy(boxes=listOf(a.copy(photo="restored-cover"),b),
            items=mapOf("i" to item.copy(photo="restored-photo"),"j" to other))))
        val changes = listOf(
            original.copy(boxes=listOf(a.copy(location="Ullakko"),b)),
            original.copy(boxes=listOf(a.copy(name="Uusi"),b)),
            original.copy(boxes=listOf(a.copy(tags="Muutos"),b)),
            original.copy(items=original.items + ("i" to item.copy(tags="Kesä"))),
            original.copy(items=original.items + ("i" to item.copy(name="Uusi"))),
            original.copy(items=original.items + ("i" to item.copy(description="Uusi"))),
            original.copy(items=original.items + ("i" to item.copy(photo="changed-bytes"))),
            original.copy(links=mapOf("a" to listOf("j","i"))),
            original.copy(links=mapOf("b" to listOf("i","j"))),
            original.copy(boxes=listOf(a))
        )
        changes.forEach { assertNotEquals(expected,fingerprint(it)) }
        assertEquals(expected,fingerprint(original)) // Sama sisältö muutoksen perumisen jälkeen.
        assertTrue(InventoryFingerprint.status(expected,expected,true).contains("vastaa"))
        assertTrue(InventoryFingerprint.status(expected,"older",true).contains("muutoksia"))
        assertTrue(InventoryFingerprint.status(expected,null,true).contains("ei tunneta"))
        assertTrue(InventoryFingerprint.status(null,expected,true).contains("ei voitu"))
        assertTrue(InventoryFingerprint.status(expected,null,false).contains("Ei vielä"))
    }
}
