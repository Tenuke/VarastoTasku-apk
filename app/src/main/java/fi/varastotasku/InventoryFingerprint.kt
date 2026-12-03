package fi.varastotasku

import java.io.DataOutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

/** Vakaa sisältötunniste: järjestämättömät rivit lajitellaan, tavarajärjestys säilytetään. */
object InventoryFingerprint {
    fun calculate(inventory: Inventory, photoHash: (String) -> String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashes = mutableMapOf<String,String>()
        DataOutputStream(DigestOutputStream(java.io.OutputStream.nullOutputStream(),digest)).use { out ->
            fun text(value: String) {
                val bytes = value.toByteArray(Charsets.UTF_8)
                out.writeInt(bytes.size); out.write(bytes)
            }
            fun photo(value: String) = text(if (value.isBlank()) "" else hashes.getOrPut(value) { photoHash(value) })
            text("VarastoTasku-content-1")
            out.writeInt(inventory.boxes.size)
            inventory.boxes.sortedBy { it.id }.forEach {
                text(it.id); text(it.name); text(it.location); text(it.tags); photo(it.photo)
                val links = inventory.links[it.id].orEmpty()
                out.writeInt(links.size); links.forEach(::text)
            }
            out.writeInt(inventory.items.size)
            inventory.items.values.sortedBy { it.id }.forEach {
                text(it.id); text(it.name); text(it.description); text(it.tags); photo(it.photo)
            }
        }
        return "v1:" + digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    fun status(current: String?, copied: String?, exists: Boolean): String = when {
        !exists -> "Ei vielä luotua kopiota."
        copied == null -> "Ajantasaisuutta ei tunneta. Luo uusi kopio."
        current == null -> "Ajantasaisuutta ei voitu vielä varmistaa."
        current == copied -> "Kopio vastaa nykyistä varastoa."
        else -> "Varastoon on tehty muutoksia tämän kopion jälkeen."
    }
}
