package fi.varastotasku

/** UTF-8-tekstiluettelo käyttää samoja sisältötietoja kuin kuvaton PDF. */
object InventoryText {
    fun create(inventory: Inventory,boxes: List<String>): String = buildString {
        appendLine("VarastoTasku - sisältöluettelo")
        PdfContents.create(inventory,boxes,false).forEach { block ->
            when (block) {
                is PdfBlock.BoxStart, PdfBlock.Space -> appendLine()
                is PdfBlock.Text -> appendLine(block.value)
                is PdfBlock.Photo -> error("Tekstiluettelossa ei saa olla kuvia")
            }
        }
    }
}
