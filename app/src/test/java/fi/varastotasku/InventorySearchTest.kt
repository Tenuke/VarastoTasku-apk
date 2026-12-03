package fi.varastotasku

import org.junit.Assert.*
import org.junit.Test

class InventorySearchTest {
    @Test fun itemTagsFindTheirBoxAndCurrentLocation() {
        val box = Box("box", "Laatikko 1", "Kellarivarasto", "content://test/box", "")
        val gloves = Item("gloves", "content://test/gloves", "", "", "Talvihanskat\nLämpimät")
        val decorations = Item("decorations", "content://test/decorations", "", "", "Joulukoristeet")
        val inventory = Inventory(listOf(box), listOf(gloves,decorations).associateBy { it.id }, mapOf(box.id to listOf(gloves.id,decorations.id)))
        val hit = inventory.search("TALVIHANSKAT").single()
        assertEquals(gloves,hit.item)
        assertEquals("Laatikko 1",hit.box.name)
        assertEquals("Kellarivarasto",hit.box.location)
        assertEquals(gloves,inventory.search("LA\u0308MPIMA\u0308T").single().item)
        assertEquals(decorations,inventory.search("joulukoristeet").single().item)
        val moved = inventory.copy(boxes=listOf(box.copy(location="Autotalli")))
        assertEquals("Autotalli",moved.search("talvihanskat").single().box.location)
        assertEquals("Autotalli",moved.search("joulukoristeet").single().box.location)
        val edited = moved.copy(items=moved.items + (gloves.id to gloves.copy(tags="Rukkaset")))
        assertTrue(edited.search("talvihanskat").isEmpty())
        assertEquals(gloves.id,edited.search("rukkaset").single().item?.id)
        assertEquals(decorations,edited.search("joulukoristeet").single().item)
        val detached = edited.copy(links=mapOf(box.id to listOf(decorations.id)))
        assertTrue(detached.search("rukkaset").isEmpty())
        assertEquals(decorations,detached.search("joulukoristeet").single().item)
        assertTrue(detached.items.containsKey(gloves.id))
    }
}
