package fi.varastotasku

import org.junit.Assert.*
import org.junit.Test

class AttachCandidatesTest {
    @Test fun searchExcludesAlreadyAttachedItemsAndReturnsSharedItemOnce() {
        val item = Item("i","content://own/i","Talvihanskat","Villaa","Lämpimät")
        val existing = Item("j","content://own/j","Kengät","","")
        val inventory = Inventory(listOf(
            Box("target","Kohde","Ullakko","",""),
            Box("a","Laatikko Ä","Kellari","",""),
            Box("b","Toinen","Autotalli","","")
        ),mapOf("i" to item,"j" to existing),mapOf("target" to listOf("j"),"a" to listOf("i"),"b" to listOf("i")))
        assertEquals(listOf(item),inventory.attachCandidates("target",""))
        listOf("TALVIHANSKAT","lämpimät","villaa","laatikko ä","kellari","autotalli","hanskat kellari").forEach {
            assertEquals(listOf(item),inventory.attachCandidates("target",it))
        }
        assertTrue(inventory.attachCandidates("target","Kengät").isEmpty())
        assertTrue(inventory.attachCandidates("target","puuttuva").isEmpty())
        val linked = inventory.copy(links=inventory.links + ("target" to listOf("j","i")))
        assertTrue(linked.attachCandidates("target","").isEmpty())
        assertEquals(item,linked.contents("a").single())
        assertEquals(item,linked.contents("b").single())
    }
}
