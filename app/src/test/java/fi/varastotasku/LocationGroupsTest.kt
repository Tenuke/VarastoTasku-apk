package fi.varastotasku

import org.junit.Assert.*
import org.junit.Test

class LocationGroupsTest {
    @Test fun boxesAreGroupedByLocationWithUnlocatedLast() {
        val boxes = listOf(
            Box("1","Laatikko B","Kellari","",""),
            Box("2","Laatikko A","kellari ","",""),
            Box("3","Työkalut","Autotalli","",""),
            Box("4","Muu laatikko","","",""),
            Box("5","Ääkköset","Yla\u0308hylly","","")
        )
        val inventory = Inventory(boxes,emptyMap(),emptyMap())
        val groups = inventory.locationGroups()
        assertEquals(listOf("Autotalli","Kellari","Yla\u0308hylly",""),groups.map { it.location })
        assertEquals(listOf("2","1"),groups[1].boxes.map { it.id })
        assertEquals(boxes.size,groups.sumOf { it.boxes.size })
        assertEquals(boxes,inventory.boxes)
        assertTrue(inventory.copy(boxes=emptyList()).locationGroups().isEmpty())
    }
}
