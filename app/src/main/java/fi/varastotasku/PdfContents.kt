package fi.varastotasku

sealed interface PdfBlock {
    data class BoxStart(val name: String): PdfBlock
    data class Text(val value: String,val size: Float = 11f,val bold: Boolean = false): PdfBlock
    data class Photo(val uri: String): PdfBlock
    data object Space: PdfBlock
}

/** Sisällön valinta on erillään Androidin piirtämisestä ja kuvien lukemisesta. */
object PdfContents {
    fun create(inventory: Inventory,boxIds: List<String>,photos: Boolean): List<PdfBlock> {
        require(boxIds.isNotEmpty()) { "Valitse vähintään yksi laatikko" }
        return buildList {
            fun text(value: String,size: Float = 11f,bold: Boolean = false) { add(PdfBlock.Text(value,size,bold)) }
            fun photo(uri: String) { if (photos && uri.isNotBlank()) add(PdfBlock.Photo(uri)) }
            boxIds.distinct().forEach { id ->
                val box = inventory.boxes.firstOrNull { it.id == id } ?: error("Laatikkoa ei löydy")
                add(PdfBlock.BoxStart(box.name))
                text(box.name,19f,true)
                text("Sijainti: ${box.location.ifBlank { "Ei annettu" }}")
                if (box.tags.isNotBlank()) text("Laatikon tunnisteet: ${box.tags.replace('\n',',')}")
                photo(box.photo)
                val items = inventory.contents(box.id)
                text("Tavarat: ${items.size}",13f,true)
                if (items.isEmpty()) text("Laatikko on tyhjä.")
                items.forEachIndexed { index,item ->
                    text("${index+1}. ${item.label}",13f,true)
                    if (item.tags.isNotBlank()) text("Tunnisteet: ${item.tags.replace('\n',',')}")
                    if (item.description.isNotBlank()) text(item.description)
                    photo(item.photo)
                    add(PdfBlock.Space)
                }
            }
        }
    }
}
